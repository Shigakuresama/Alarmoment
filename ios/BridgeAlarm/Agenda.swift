import AlarmKit
import EventKit
import Foundation

@MainActor extension Bridge {
  func style(_ row: Wake) -> Style {
    if row.origin == .calendar {
      return book.sources.first(where: { $0.id == row.source })?.style
        ?? Style(name: t("Calendar", "Calendario"))
    }
    if !row.local {
      let name = GroupSync.shared.view?.groups.first(where: { $0.id == row.source })?.name
      return Style(
        name: name ?? t("Shared", "Compartida"), tint: 2,
        symbol: row.origin == .friend ? "person.badge.key" : "person.2")
    }
    return Style(name: t("Personal", "Personal"), tint: 1, symbol: "alarm")
  }

  func refreshSources() {
    access = EKEventStore.authorizationStatus(for: .event) == .fullAccess
    calendars =
      access
      ? events.calendars(for: .event).sorted {
        $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending
      } : []
  }
  func requestCalendars() async {
    do {
      guard try await events.requestFullAccessToEvents() else { throw BridgeIssue.permission }
      refreshSources()
      await scan()
    } catch { fail(BridgeIssue.permission) }
  }

  func appointments(_ id: String) throws -> [Appointment] {
    guard access, EKEventStore.authorizationStatus(for: .event) == .fullAccess,
      let calendar = events.calendar(withIdentifier: id)
    else { throw BridgeIssue.calendars }
    let now = Date.now
    let until = Calendar.current.date(byAdding: .day, value: 45, to: now) ?? now
    let filter = events.predicateForEvents(withStart: now, end: until, calendars: [calendar])
    let list = events.events(matching: filter)
    guard EKEventStore.authorizationStatus(for: .event) == .fullAccess,
      events.calendar(withIdentifier: id) != nil
    else { throw BridgeIssue.calendars }
    var seen = Set<String>()
    var result: [Appointment] = []
    for event in list {
      guard !event.isAllDay, event.status != .canceled, let start = event.startDate, start > now,
        event.attendees?.contains(where: { $0.isCurrentUser && $0.participantStatus == .declined })
          != true
      else { continue }
      var key = event.calendarItemIdentifier
      if event.hasRecurrenceRules || event.isDetached {
        key += "@" + String(Int((event.occurrenceDate ?? start).timeIntervalSince1970))
      }
      guard seen.insert(key).inserted else { continue }
      result.append(Appointment(id: key, name: event.title?.clean ?? "", start: start))
    }
    return result.sorted { $0.start < $1.start }
  }

  func preview(_ rule: SourceRule, _ list: [Appointment]) -> Revision {
    Revision.plan(
      rule, appointments: list, current: book.alarms, now: .now,
      protected: Set(active.compactMap { $0.value == .alerting ? $0.key : nil }))
  }

  func connect(_ rule: SourceRule, review: Revision? = nil) async throws {
    try await update {
      let revision = preview(rule, try appointments(rule.id))
      if let review, !revision.agrees(with: review) { throw BridgeIssue.changed }
      let missing = revision.keep.filter { active[$0.id] == nil && $0.time > Date.now }
      if !revision.add.isEmpty || !revision.change.isEmpty || !missing.isEmpty {
        if review == nil && !authorized { throw BridgeIssue.denied }
        try await PhoneClock.allow()
      }
      let original = book
      var touched = Set<UUID>()
      do {
        for row in revision.remove {
          try discard(row)
          touched.insert(row.id)
        }
        for row in revision.change + revision.add + missing {
          try await apply(row)
          touched.insert(row.id)
        }
        if let i = book.sources.firstIndex(where: { $0.id == rule.id }) {
          book.sources[i] = rule
        } else {
          book.sources.append(rule)
        }
        book.lastScan = .now
        try persist()
      } catch {
        for id in touched { try? PhoneClock.cancel(id) }
        book = original
        for row in original.alarms where touched.contains(row.id) && row.enabled {
          try? await PhoneClock.schedule(row)
        }
        try persist()
        throw error
      }
    }
  }

  func detach(_ id: String) throws {
    guard !busy else { throw BridgeIssue.busy }
    let rows = book.alarms.filter { $0.source == id && $0.origin == .calendar }
    guard !rows.contains(where: { $0.snoozeID != nil || active[$0.id] == .alerting }) else {
      throw BridgeIssue.busy
    }
    for row in rows where row.pending == nil { try discard(row) }
    book.sources.removeAll { $0.id == id }
    try persist()
    refresh()
  }

  func scan() async {
    refreshSources()
    guard access, !busy, readable else { return }
    for rule in book.sources {
      guard calendars.contains(where: { $0.calendarIdentifier == rule.id }) else { continue }
      do { try await connect(rule) } catch { if !(error is CancellationError) { fail(error) } }
    }
  }
}
