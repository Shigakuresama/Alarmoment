import Foundation

extension Array where Element == Wake {
  // Calendar occurrences have a separate opaque key. Group only manual
  // repeats, which use a date suffix, and keep active snoozes visible.
  func nextPerSeries() -> [Wake] {
    var seen = Set<String>()
    return filter { row in
      guard row.origin == .group, row.snoozeID == nil,
        let slash = row.key.lastIndex(of: "/"),
        String(row.key[row.key.index(after: slash)...]).range(
          of: "^[0-9]{4}-[0-9]{2}-[0-9]{2}$", options: .regularExpression) != nil
      else { return true }
      return seen.insert(row.source + "/" + String(row.key[..<slash])).inserted
    }
  }
}

// Accepting a group opts into the entire stream. Device responses are private
// state transitions. A new server version must not undo a snooze or a stop.
struct GroupPlan {
  var place: [Wake] = []
  var cancel: [Wake] = []
  var slots: [Slot] = []
  struct Slot {
    let group: String
    let item: SharedInstant
    let local: UUID?
    func receipt(
      _ rows: [UUID: Wake], _ armed: Set<UUID>, ringing: Set<UUID>, allowed: Bool, now: Date
    ) -> Delivery {
      let row = local.flatMap { rows[$0] }
      let fire = row?.next.millis ?? item.requested
      let status: String
      if let row {
        if ringing.contains(row.activeID) {
          status = "ringing"
        } else if row.pending != nil || row.finished != nil || row.skipped != nil {
          status = "stopped"
        } else if !allowed {
          status = "permission"
        } else if row.snoozeID != nil && armed.contains(row.activeID) {
          status = "snoozed"
        } else if !row.enabled || fire <= now.millis {
          status = "missed"
        } else if !armed.contains(row.activeID) {
          status = "queued"
        } else if row.origin == .group && row.version != item.revision {
          status = "unavailable"
        } else if fire != item.requested && fire != item.at {
          status = "personal"
        } else {
          status = "armed"
        }
      } else if item.at <= now.millis {
        status = "missed"
      } else {
        status = allowed ? "queued" : "permission"
      }
      return Delivery(
        group: group, event: item.id, revision: item.revision, at: fire, state: status)
    }
  }
  static func make(
    _ snapshot: GroupSnapshot?, saved: [Wake], now: Date, ringing: Set<UUID> = [],
    resolved: Set<String> = []
  ) -> Self {
    var plan = Self()
    let previous = saved.filter { !$0.local }
    var keep = Set<UUID>()
    guard let snap = snapshot else {
      plan.cancel = previous.filter { !ringing.contains($0.activeID) }
      return plan
    }
    let calendars = Dictionary(grouping: saved.filter { $0.origin == .calendar }, by: \.source)
    for group in snap.groups where group.joined {
      var matches: [String: Wake] = [:]
      for (source, rows) in calendars {
        guard
          let feed = group.feeds.first(where: {
            $0.source == fingerprint("source", group.id, source)
          })
        else { continue }
        for row in rows {
          matches[feed.id + "/" + fingerprint("event", group.id, row.key)] = row
        }
      }
      func include(_ item: SharedInstant, friend: Bool) {
        let old = previous.first { $0.source == group.id && $0.key == item.id }
        // A restored app may have lost a prior local stop. Recover only this account's
        // occurrence, never affecting a live challenge, a partner, or a personal clock.
        if !friend, group.status(snap.name, item)?.state == "stopped",
          old?.pending == nil, old?.finished == nil, old?.skipped == nil,
          old.map({ !ringing.contains($0.activeID) }) ?? true
        {
          return
        }
        let locked =
          old.map {
            ringing.contains($0.activeID) || $0.snoozeID != nil || $0.pending != nil
              || $0.finished != nil || $0.skipped != nil
          } ?? false
        let name = friend ? t("Friend check-in", "Reto con amigo") : item.label
        if !friend, !locked, let row = matches[item.id], row.start?.millis == item.at {
          plan.slots.append(Slot(group: group.id, item: item, local: row.id))
          return
        }
        var row = old
        if !locked {
          let start = item.at.date
          if let fire = Match.fire(start, lead: item.lead, now: now) {
            if row == nil || row?.time != fire || row?.lead != item.lead || row?.start != start {
              let phrase =
                friend
                ? t("I am awake and ready", "Estoy despierto y listo")
                : t("I am ready for today", "Estoy listo para hoy")
              row = Wake(
                id: old?.id ?? UUID(), label: name, time: fire, mode: .neutral, phrase: phrase,
                origin: friend ? .friend : .group, source: group.id, key: item.id,
                start: start, lead: item.lead, version: item.revision)
            }
            row?.label = name
            row?.version = item.revision
          } else if friend && row == nil && now.millis < item.at + 1_800_000 {
            // A late check may still be answered. Do not manufacture a late alarm.
            row = Wake(
              label: name, time: start, mode: .neutral,
              phrase: t("I am awake and ready", "Estoy despierto y listo"),
              enabled: false, origin: .friend, source: group.id, key: item.id, start: start,
              version: item.revision, pending: start)
          }
        }
        if let row {
          keep.insert(row.id)
          plan.place.append(row)
        }
        if !friend { plan.slots.append(Slot(group: group.id, item: item, local: row?.id)) }
      }
      for item in group.events { include(item, friend: false) }
      for check in group.checks
      where check.by == snap.name && check.state == "accepted" && !resolved.contains(check.id) {
        include(SharedInstant(id: check.id, revision: check.revision, at: check.at), friend: true)
      }
    }
    plan.place.sort { $0.next < $1.next }
    plan.cancel = previous.filter { !keep.contains($0.id) && !ringing.contains($0.activeID) }
    return plan
  }
}
