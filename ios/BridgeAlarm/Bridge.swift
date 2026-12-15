import AlarmKit
import EventKit
import Foundation
import Observation

@MainActor @Observable
final class Bridge {
  static let shared = Bridge()
  private static let location = URL.applicationSupportDirectory.appending(path: "bridge-beta.json")
  var book = Notebook()
  var busy = false
  var problem: String?
  var active: [UUID: Alarm.State] = [:]
  var authorized = false
  var readable = true
  var access = false
  var calendars: [EKCalendar] = []
  let events = EKEventStore()
  var pending: [Wake] { book.alarms.filter { $0.pending != nil } }
  var scheduled: [Wake] {
    book.alarms.filter { $0.enabled && active[$0.activeID] != nil }.sorted { $0.next < $1.next }
  }
  var others: [Wake] {
    book.alarms.filter { !($0.enabled && active[$0.activeID] != nil) }.sorted { $0.time > $1.time }
  }

  private init() {
    do {
      let manager = FileManager.default
      try manager.createDirectory(
        at: URL.applicationSupportDirectory, withIntermediateDirectories: true)
      if manager.fileExists(atPath: Self.location.path) {
        book = try JSONDecoder().decode(Notebook.self, from: Data(contentsOf: Self.location))
      }
    } catch {
      readable = false
      problem = BridgeIssue.file.localizedDescription
    }
    refresh()
  }

  func persist() throws {
    guard readable else { throw BridgeIssue.file }
    do {
      let url = Self.location
      try JSONEncoder().encode(book).write(
        to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
      var localURL = url
      var values = URLResourceValues()
      values.isExcludedFromBackup = true
      try localURL.setResourceValues(values)
    } catch { throw BridgeIssue.file }
  }
  func fail(_ error: Error) {
    problem = (error as? BridgeIssue ?? .unavailable).localizedDescription
  }

  func refresh() {
    guard !busy else { return }
    authorized = PhoneClock.status == .authorized
    if authorized {
      do { active = try PhoneClock.read() } catch {
        active = [:]
        fail(error)
        return
      }
    } else {
      active = [:]
    }
    // A hardware stop can bypass the app intent. Keep the phrase separate
    // from system audio. Never infer a successful answer from a missing alarm.
    let before = book.alarms
    for i in book.alarms.indices {
      var row = book.alarms[i]
      let when = row.snoozeTime ?? row.time
      guard row.enabled, when <= Date.now, active[row.activeID] != .alerting else { continue }
      if row.pending == nil { row.pending = when }
      row.snoozeID = nil
      row.snoozeTime = nil
      if row.cycle == .once {
        row.enabled = false
      } else {
        row.time = row.cycle.next(time: row.time)
      }
      book.alarms[i] = row
    }
    if before != book.alarms {
      do { try persist() } catch { fail(error) }
    }
  }

  func update(_ action: () async throws -> Void) async throws {
    guard readable else { throw BridgeIssue.file }
    guard !busy else { throw BridgeIssue.busy }
    busy = true
    defer {
      busy = false
      refresh()
    }
    try await action()
  }

  func apply(_ row: Wake) async throws {
    let previous = book.alarms.first { $0.id == row.id }
    let state = try PhoneClock.read()[row.id]
    guard previous?.snoozeID == nil, state != .alerting else { throw BridgeIssue.busy }
    let changed =
      row.enabled != (state != nil)
      || row.enabled && (previous?.time != row.time || previous?.cycle != row.cycle)
    // AlarmKit rejects duplicate identifiers. Only replace system entries for
    // timing changes. A title or phrase change is a local file edit.
    if changed && state != nil { try PhoneClock.cancel(row.id) }
    do {
      if changed && row.enabled { try await PhoneClock.schedule(row) }
      if let i = book.alarms.firstIndex(where: { $0.id == row.id }) {
        book.alarms[i] = row
      } else {
        book.alarms.append(row)
      }
      try persist()
    } catch {
      book.alarms.removeAll { $0.id == row.id }
      if let previous { book.alarms.append(previous) }
      if changed {
        try? PhoneClock.cancel(row.id)
        if let previous, previous.enabled, state != nil { try? await PhoneClock.schedule(previous) }
      }
      throw error
    }
  }
  func save(_ row: Wake) async throws {
    try await update {
      if row.enabled { try await PhoneClock.allow() }
      try await apply(row)
    }
  }
  func discard(_ row: Wake) throws {
    if let child = row.snoozeID { try PhoneClock.cancel(child) }
    try PhoneClock.cancel(row.id)
    book.alarms.removeAll { $0.id == row.id }
    try persist()
  }
  func delete(_ row: Wake) throws {
    guard !busy else { throw BridgeIssue.busy }
    try discard(row)
    refresh()
  }

  func stop(_ id: UUID) {
    guard let i = book.alarms.firstIndex(where: { $0.activeID == id }), book.alarms[i].enabled
    else { return }
    var row = book.alarms[i]
    do { try PhoneClock.finish(id, row: row) } catch {
      fail(error)
      return
    }
    let when = row.snoozeTime ?? row.time
    if row.pending == nil { row.pending = when }
    row.snoozeID = nil
    row.snoozeTime = nil
    if row.cycle == .once {
      row.enabled = false
    } else {
      row.time = row.cycle.next(time: row.time, now: max(Date.now, when))
    }
    book.alarms[i] = row
    do { try persist() } catch { fail(error) }
    refresh()
  }
  func snooze(_ id: UUID) async throws {
    try await update {
      guard let i = book.alarms.firstIndex(where: { $0.activeID == id }) else {
        throw BridgeIssue.changed
      }
      let old = book.alarms[i]
      var row = old
      row.snoozeID = UUID()
      row.snoozeTime = .now.addingTimeInterval(300)
      row.enabled = true
      row.pending = nil
      try await PhoneClock.schedule(row, snoozed: true)
      book.alarms[i] = row
      do {
        try persist()
        try PhoneClock.finish(id, row: old)
      } catch {
        book.alarms[i] = old
        try? persist()
        try? PhoneClock.cancel(row.activeID)
        throw error
      }
    }
  }
  func complete(_ row: Wake, skipped: Bool) {
    guard let i = book.alarms.firstIndex(where: { $0.id == row.id }), book.alarms[i].pending != nil
    else { return }
    if skipped { book.alarms[i].skipped = .now } else { book.alarms[i].finished = .now }
    book.alarms[i].pending = nil
    do { try persist() } catch { fail(error) }
  }
}
