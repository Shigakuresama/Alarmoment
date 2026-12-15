import Foundation

@main struct GroupTests {
  static func main() throws {
    var count = 0
    func check(_ value: Bool, _ what: String) {
      guard value else { fatalError(what) }
      count += 1
    }
    let now = Date(timeIntervalSince1970: 1_797_332_400)
    let owner = "rio"
    let guest = "alex"
    let id = UUID().uuidString
    let uid = UUID().uuidString
    let at = now.millis + 3_600_000
    let rule = SharedRule(
      id: "rule", by: guest, title: "Get ready", zone: "UTC", at: at, days: 127, others: 12)
    let item = SharedInstant(
      id: "rule/monday", revision: 3, at: at, title: rule.title, date: "monday", alarm: rule.id)
    func status(
      _ who: String, revision: Int = 3, time: Int64? = nil, age: Int64 = 0, action: String = "armed"
    ) -> PartnerStatus {
      PartnerStatus(
        name: who, event: item.id, state: action, revision: revision, at: time ?? at,
        seen: now.millis - age)
    }
    func pair(
      _ joined: Bool = true, _ receipts: [PartnerStatus] = [], event: SharedInstant? = nil,
      feeds: [GroupFeed] = [], checks: [CheckIn] = []
    ) -> Pair {
      Pair(
        id: id, name: "Morning", owner: owner, guest: guest, rev: 3, grants: 3, joined: joined,
        expires: nil, zones: [:],
        history: [], alarms: [rule], feeds: feeds, checks: checks, events: [event ?? item],
        receipts: receipts)
    }
    func view(_ group: Pair, me: String = "alex") -> GroupSnapshot {
      GroupSnapshot(
        name: me, uid: uid, now: now.millis, expires: at + 60000, muted: false, groups: [group],
        notices: [], protocol: 1)
    }
    let g = pair()
    let member = view(g)
    check(member.valid && !view(g, me: "other").valid, "cannot use another account")
    check(g.can(guest, .calendar) && g.can(guest, .add), "default grants")
    check(!g.can(guest, .delete, rule) && !g.can(guest, .edit, rule), "author cannot exceed grants")
    check(g.can(owner, .edit, rule) && g.can(owner, .delete, rule), "owner allowed by author")
    let protected = SharedRule(
      id: "id", by: guest, title: "Alarm", zone: "UTC", at: at, days: 0, others: 4)
    check(
      !g.can(owner, .delete, protected) && g.can(owner, .edit, protected), "further restriction")
    check(!pair(false).can(guest, .add), "pending")
    check(pair(true, [status(owner), status(guest)]).both(item, now: now.millis), "both")
    for stale in [
      status(guest, revision: 2), status(guest, time: at - 60000), status(guest, age: 1_800_001),
      status(guest, action: "queued"), status(guest, action: "permission"),
      status(guest, action: "stopped"),
    ] {
      check(
        !pair(true, [status(owner), stale]).both(item, now: now.millis),
        "not both for stale receipt")
    }
    check(
      GroupPlan.make(view(pair(false)), saved: [], now: now).place.isEmpty,
      "no clocks pending consent")
    let projection = GroupPlan.make(member, saved: [], now: now)
    let row = projection.place[0]
    let slot = projection.slots[0]
    var repeat1 = row
    repeat1.key = "rule/2026-12-15"
    var repeat2 = repeat1
    repeat2.id = UUID()
    repeat2.key = "rule/2026-12-16"
    check([repeat1, repeat2].nextPerSeries() == [repeat1], "summarize manual repeat dates")
    repeat1.snoozeID = UUID()
    check([repeat1, repeat2].nextPerSeries().count == 2, "keep snooze in summary")
    check(row.time.millis == at && slot.local == row.id, "alarm received")
    check(GroupPlan.make(member, saved: [row], now: now).place == [row], "idempotent sync")
    check(
      slot.receipt([row.id: row], [row.id], ringing: [], allowed: true, now: now).state == "armed",
      "armed only after iOS")
    check(
      slot.receipt([row.id: row], [], ringing: [], allowed: true, now: now).state == "queued",
      "capacity")
    check(
      slot.receipt([:], [], ringing: [], allowed: false, now: now).state == "permission", "denied")
    let moved = SharedInstant(
      id: item.id, revision: 4, at: at + 3_600_000, title: "Changed", alarm: rule.id)
    let edit = view(pair(event: moved))
    let rescheduled = GroupPlan.make(edit, saved: [row], now: now).place[0]
    check(
      rescheduled.id == row.id && rescheduled.time.millis == moved.at && rescheduled.version == 4,
      "move")
    var snoozed = row
    snoozed.snoozeID = UUID()
    snoozed.snoozeTime = now.addingTimeInterval(300)
    check(
      GroupPlan.make(edit, saved: [snoozed], now: now).place == [snoozed],
      "preserve snooze on remote edit")
    let completed = view(pair(true, [status(guest, action: "stopped")]))
    check(GroupPlan.make(completed, saved: [], now: now).place.isEmpty, "no replay after restoring")
    let recovery = GroupPlan.make(completed, saved: [snoozed], now: now)
    check(recovery.cancel == [snoozed] && recovery.place.isEmpty, "remove obsolete snooze")
    let theirs = view(pair(true, [status(owner, action: "stopped")]))
    check(GroupPlan.make(theirs, saved: [], now: now).place.count == 1, "independent stop")
    let ongoing = GroupPlan.make(completed, saved: [row], now: now, ringing: [row.activeID])
    check(ongoing.cancel.isEmpty, "never remotely silence a ringing device")
    var stopped = row
    stopped.enabled = false
    stopped.finished = now
    check(GroupPlan.make(edit, saved: [stopped], now: now).place == [stopped], "preserve stop")
    check(
      GroupPlan.make(nil, saved: [row], now: now, ringing: [row.id]).cancel.isEmpty,
      "no remote stop")
    check(GroupPlan.make(nil, saved: [row], now: now).cancel == [row], "leave")
    let late = GroupPlan.make(member, saved: [], now: at.date.addingTimeInterval(1))
    check(late.place.isEmpty && late.slots[0].local == nil, "no late ring")
    let source = SourceRule(
      id: "secret-source", style: Style(name: "Private Studio"), prefix: "Focus", lead: 10)
    let shared = FrozenRule(source, group: g.id)
    let meeting = Appointment(
      id: "original item", name: "Focus: private appointment", start: at.date)
    let entries = try shared.entries(
      [meeting, Appointment(id: "other", name: "Focusing", start: at.date)], now: now)
    let submit = shared.command(g, entries)
    let json = String(decoding: try JSONEncoder().encode(submit), as: UTF8.self)
    check(entries.count == 1 && submit.confirm == true && submit.rev == 3, "confirmed sharing")
    for sensitive in [
      "Focus", "private appointment", "secret-source", "Private Studio", "original item",
    ] {
      check(!json.contains(sensitive), "no private text")
    }
    check(shared.source != FrozenRule(source, group: "other").source, "group scoped")
    let feed = GroupFeed(
      id: shared.id, by: guest, source: shared.source, rule: shared.token, lead: 10, generation: 1,
      checked: now.millis)
    let time = SharedInstant(
      id: shared.id + "/" + entries[0].key, revision: 5, at: at, lead: 10, feed: shared.id)
    let connected = view(pair(event: time, feeds: [feed]))
    let local = Wake(
      label: "Dentist", time: time.requested.date, phrase: "mine", origin: .calendar,
      source: source.id, key: meeting.id, start: at.date, lead: 10)
    let match = GroupPlan.make(connected, saved: [local], now: now)
    check(match.place.isEmpty && match.slots[0].local == local.id, "reuse true calendar duplicate")
    check(
      GroupPlan.make(nil, saved: [row, local], now: now).cancel == [row], "leave preserves personal"
    )
    let unknown = GroupPlan.make(connected, saved: [row], now: now)
    check(
      unknown.place.first?.time == time.requested.date
        && unknown.place.first?.label == t("Calendar reminder", "Aviso de calendario"),
      "private time only")
    check(
      GroupPlan.make(connected, saved: [], now: at.date.addingTimeInterval(-20)).place[0].time
        == at.date, "late lead uses start")
    let request = CheckIn(
      id: UUID().uuidString, by: guest, title: "Concert", state: "accepted", at: at, revision: 7,
      asked: true, sent: true, code: "006256", remaining: 3)
    let friend = pair(checks: [request])
    check(
      GroupPlan.make(view(friend), saved: [], now: now).place.contains { $0.origin == .friend },
      "requester rings")
    check(
      !GroupPlan.make(view(friend, me: owner), saved: [], now: now).place.contains {
        $0.origin == .friend
      }, "helper does not ring")
    let redacted = try JSONEncoder().encode(view(friend).sanitized())
    check(!String(decoding: redacted, as: UTF8.self).contains("006256"), "no saved code")
    check(request.due(at) && !request.due(at + 1_800_000), "code window")
    check(view(friend).excluding([friend.id]).groups.isEmpty, "offline exit")
    let zone = TimeZone(identifier: "America/Los_Angeles")!
    let friday = ISO8601DateFormatter().date(from: "2026-12-18T15:00:00Z")!
    check(
      firstGroupTime(friday, days: 96, zone: zone) == friday.addingTimeInterval(86400),
      "weekend preview")
    check(
      firstGroupTime(friday, days: 1, zone: zone) == friday.addingTimeInterval(3 * 86400),
      "Monday preview")
    for invalid in [
      "http://host", "https://user@host", "https://local/path", "https://local?token=a",
      "https://local#token", "https://a:0",
    ] {
      check((try? GroupHTTP.endpoint(invalid)) == nil, "unsafe endpoint")
    }
    let good = try GroupHTTP.endpoint("https://example.org")
    check(good.absoluteString == "https://example.org/v1", "endpoint")
    print("Passed \(count) iPhone sharing checks")
  }
}
