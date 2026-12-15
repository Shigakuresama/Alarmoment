import AlarmKit
import Foundation

@MainActor extension Bridge {
  func groupSchedule(_ snapshot: GroupSnapshot?, resolved: Set<String> = []) async throws
    -> [Delivery]
  {
    refresh()
    let now = Date.now
    let sounding = Set(active.compactMap { $0.value == .alerting ? $0.key : nil })
    let plan = GroupPlan.make(
      snapshot, saved: book.alarms, now: now, ringing: sounding, resolved: resolved)
    let existing = Dictionary(uniqueKeysWithValues: book.alarms.map { ($0.id, $0) })
    let changed = plan.place.filter {
      existing[$0.id] != $0 || ($0.enabled && active[$0.activeID] == nil)
    }
    if !plan.cancel.isEmpty || !changed.isEmpty {
      try await update {
        for row in plan.cancel {
          if authorized {
            try discard(row)
          } else {
            book.alarms.removeAll { $0.id == row.id }
            try persist()
          }
        }
        var room = true
        for row in changed {
          if row.snoozeID != nil || sounding.contains(row.activeID) { continue }
          if !row.enabled {
            if existing[row.id] == nil {
              book.alarms.append(row)
              try persist()
            }
            continue
          }
          if !authorized || !room || row.time <= Date.now { continue }
          do { try await apply(row) } catch BridgeIssue.limit { room = false } catch BridgeIssue
            .expired
          { continue }
        }
      }
    }
    let saved = Dictionary(uniqueKeysWithValues: book.alarms.map { ($0.id, $0) })
    let alarms = Set(active.keys)
    let alerting = Set(active.compactMap { $0.value == .alerting ? $0.key : nil })
    return plan.slots.map {
      $0.receipt(saved, alarms, ringing: alerting, allowed: authorized, now: .now)
    }
  }
}
