import AlarmKit
import Foundation
import Observation
import UserNotifications

@MainActor @Observable final class GroupSync {
  static let shared = GroupSync()
  private var account: PilotSession?
  private var cache: SyncCache?
  private var lastSent: [Delivery] = []
  private var sentAt = Date.distantPast
  private var lastSaved = Date.distantPast
  var view: GroupSnapshot? { cache?.view }
  var grants: [FrozenRule] { cache?.rules ?? [] }
  var address: String { account?.address ?? GroupHTTP.initialAddress }
  var departures: Int { cache?.leaving.count ?? 0 }
  var resolutions: Int { cache?.resolutions.count ?? 0 }
  var updating = false
  var busy = false
  var offline = false
  var last: Date?
  var paused = Set<String>()
  var notifications = false
  var routed = 0
  var message: String?
  var problem: String?

  private init() {
    UNUserNotificationCenter.current().delegate = GroupAlerts.shared
    do {
      if let (session, local) = try GroupVault.restore() {
        account = session
        cache = local
        last = local.view.now.date
        offline = true
      }
    } catch { problem = SharingIssue("storage").localizedDescription }
  }
  func alerts() async {
    _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [
      .alert, .sound,
    ])
    notifications = await GroupAlerts.enabled()
    if notifications { await GroupAlerts.update(view, since: cache?.seq ?? 0) }
  }

  private func clear() async throws {
    _ = try await Bridge.shared.groupSchedule(nil)
    try GroupVault.erase()
    await GroupAlerts.update(nil, since: 0)
    account = nil
    cache = nil
    last = nil
    lastSent = []
    sentAt = .distantPast
    offline = false
    paused = []
    message = nil
  }
  private func failure(_ error: Error) async {
    if Task.isCancelled || (error as? URLError)?.code == .cancelled { return }
    if error is URLError {
      offline = true
      if account == nil { problem = SharingIssue("offline").localizedDescription }
    } else if let issue = error as? SharingIssue {
      if issue.reason == "session" {
        do { try await clear() } catch {
          problem = SharingIssue("storage").localizedDescription
          return
        }
      }
      problem = issue.localizedDescription
    } else if let issue = error as? BridgeIssue {
      problem = issue.localizedDescription
    } else {
      problem = SharingIssue("server").localizedDescription
    }
  }
  func signIn(address: String, user: String, password: String, create: Bool) async {
    guard !busy, account == nil else { return }
    busy = true
    defer { busy = false }
    problem = nil
    do {
      let form = Registration(
        action: create ? "register" : "login", name: user.clean.lowercased(), password: password,
        confirm: true)
      let (auth, response) = try await GroupHTTP.enter(address.clean, form)
      let local = SyncCache(view: response)
      try GroupVault.use(auth)
      try GroupVault.save(local)
      account = auth
      cache = local
      await refreshState(auth, response)
    } catch { await failure(error) }
  }
  func signOut(delete: Bool) async {
    guard let session = account, await reserve() else { return }
    defer { busy = false }
    do {
      if delete {
        try await GroupHTTP.exit(session, delete: true)
      } else {
        try? await GroupHTTP.exit(session, delete: false)
      }
      try await clear()
      problem = nil
    } catch { await failure(error) }
  }
  // A tap waits for a pending read instead of racing a stale read against
  // the user's mutation. The server separately checks the reviewed revision.
  private func reserve() async -> Bool {
    guard !busy else { return false }
    busy = true
    while updating && !Task.isCancelled { try? await Task.sleep(for: .milliseconds(60)) }
    guard !Task.isCancelled, account != nil else {
      busy = false
      return false
    }
    problem = nil
    message = nil
    return true
  }
  @discardableResult func change(_ action: GroupCommand, rule: FrozenRule? = nil) async -> Bool {
    guard await reserve(), let auth = account, var local = cache else { return false }
    defer { busy = false }
    do {
      if let rule {
        guard let pair = local.view.groups.first(where: { $0.id == rule.group }),
          pair.rev == action.rev,
          let source = Bridge.shared.book.sources.first(where: { $0.id == rule.calendar.id }),
          source == rule.calendar,
          action.entries == (try rule.entries(Bridge.shared.appointments(source.id), now: .now))
        else {
          throw SharingIssue("stale")
        }
        local.rules.append(rule)
        try GroupVault.save(local)
        cache = local
      }
      if action.action == "leave", action.scope == "membership", let group = action.group {
        local.leaving.insert(group)
        local.view = local.view.excluding(local.leaving)
        local.rules.removeAll { $0.group == group }
        try GroupVault.save(local)
        cache = local
        _ = try await Bridge.shared.groupSchedule(local.view)
        await GroupAlerts.update(local.view, since: local.seq)
        try await sync(auth)
        return true
      }
      let response = try await GroupHTTP.request(auth, action)
      await refreshState(auth, response)
      if action.action == "verifyCode",
        let remaining = response.groups.first(where: { $0.id == action.group })?.checks.first(
          where: { $0.id == action.check }), remaining.state != "confirmed"
      {
        problem = t(
          "That code didn’t match. \(remaining.remaining ?? 0) attempts left.",
          "El código no coincide. Quedan \(remaining.remaining ?? 0) intentos.")
        return false
      }
      return true
    } catch {
      await failure(error)
      return false
    }
  }

  // A safety stop always silences the local alarm before networking.
  func finish(_ row: Wake, skip: Bool) {
    let phone = Bridge.shared
    if phone.active[row.activeID] == .alerting || row.enabled { phone.stop(row.activeID) }
    phone.complete(row, skipped: skip)
    guard var local = cache else { return }
    local.resolutions[row.key] = skip ? "skipped" : "backup"
    do { try GroupVault.save(local) } catch {
      problem = SharingIssue("storage").localizedDescription
    }
    cache = local
    Task { await refresh() }
  }
  func refresh() async {
    guard let auth = account, !busy, !updating, !Bridge.shared.busy else { return }
    updating = true
    defer { updating = false }
    do { try await sync(auth) } catch { await failure(error) }
  }
  private func sync(_ auth: PilotSession) async throws {
    let response = try await GroupHTTP.request(auth, .sync(cache?.seq ?? 0))
    await refreshState(auth, response)
  }
  private func refreshState(_ auth: PilotSession, _ initial: GroupSnapshot) async {
    do { try await apply(auth, initial) } catch { await failure(error) }
  }
  private func apply(_ auth: PilotSession, _ initial: GroupSnapshot) async throws {
    guard var local = cache, local.view.uid == auth.uid else { throw SharingIssue("session") }
    guard abs(initial.now.date.timeIntervalSinceNow) < 120 else { throw SharingIssue("clock") }
    var reply = initial
    for id in local.leaving {
      if let pair = reply.groups.first(where: { $0.id == id }) {
        var leave = GroupCommand.change("leave", pair)
        leave.scope = "membership"
        reply = try await GroupHTTP.request(auth, leave)
      }
      local.leaving.remove(id)
    }
    for (id, state) in local.resolutions {
      if let pair = reply.groups.first(where: {
        $0.checks.contains(where: { $0.id == id && $0.state == "accepted" })
      }) {
        var finish = GroupCommand.change("finishCheck", pair)
        finish.check = id
        finish.outcome = state
        reply = try await GroupHTTP.request(auth, finish)
      }
      local.resolutions[id] = nil
    }
    var invalid = Set<String>()
    let phone = Bridge.shared
    for pair in reply.groups where pair.joined {
      for feed in pair.feeds where feed.by == reply.name {
        guard
          let rule = local.rules.first(where: {
            $0.token == feed.rule && $0.id == feed.id && $0.source == feed.source
          }),
          phone.book.sources.contains(where: { $0.id == rule.calendar.id }),
          let items = try? rule.entries(phone.appointments(rule.calendar.id), now: .now)
        else {
          invalid.insert(feed.id)
          continue
        }
        let current = pair.events.filter { $0.feed == feed.id && $0.at > Date.now.millis }.map {
          SharedEntry(key: String($0.id.dropFirst(feed.id.count + 1)), at: $0.at)
        }
        if Set(items) != Set(current) || reply.now - feed.checked > 600000 {
          reply = try await GroupHTTP.request(auth, rule.command(pair, items, republish: feed))
        }
      }
    }
    let statuses = try await phone.groupSchedule(
      reply, resolved: Set((cache?.resolutions ?? [:]).keys))
    if !statuses.isEmpty && (lastSent != statuses || Date.now.timeIntervalSince(sentAt) > 300) {
      let versions = reply.groups.map { $0.id + "#" + String($0.rev) }
      for index in stride(from: 0, to: statuses.count, by: 240) {
        let page = Array(statuses[index..<min(index + 240, statuses.count)])
        reply = try await GroupHTTP.request(auth, .sync(local.seq, page))
      }
      if versions != reply.groups.map({ $0.id + "#" + String($0.rev) }) {
        _ = try await phone.groupSchedule(reply, resolved: Set((cache?.resolutions ?? [:]).keys))
        lastSent = []
      } else {
        lastSent = statuses
      }
      sentAt = .now
    } else if statuses.isEmpty {
      lastSent = []
    }
    await GroupAlerts.update(reply, since: local.seq)
    notifications = await GroupAlerts.enabled()
    local.rules.removeAll { rule in
      !reply.groups.contains(where: {
        $0.id == rule.group && $0.feeds.contains(where: { $0.rule == rule.token })
      })
    }
    // A local exit or safety stop can arrive while the request is in flight.
    for (key, value) in cache?.resolutions ?? [:]
    where local.view.groups.contains(where: { $0.checks.contains(where: { $0.id == key }) }) {
      if reply.groups.contains(where: {
        $0.checks.contains(where: { $0.id == key && $0.state == "accepted" })
      }) {
        local.resolutions[key] = value
      }
    }
    local.seq = max(local.seq, reply.notices.map(\.seq).max() ?? 0)
    local.view = reply
    if cache?.view.groups.map(\.rev) != reply.groups.map(\.rev) || cache?.seq != local.seq
      || cache?.view.muted != reply.muted || cache?.resolutions != local.resolutions
      || cache?.leaving != local.leaving || cache?.rules.count != local.rules.count || last == nil
      || offline || Date.now.timeIntervalSince(sentAt) < 2
      || Date.now.timeIntervalSince(lastSaved) > 300
    {
      try GroupVault.save(local)
      lastSaved = .now
    }
    cache = local
    last = .now
    paused = invalid
    offline = false
  }
}
