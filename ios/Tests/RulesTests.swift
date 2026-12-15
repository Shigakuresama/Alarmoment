import Foundation

@main struct RulesTests {
  static func main() throws {
    var count = 0
    func check(_ value: Bool, _ title: String) {
      guard value else { fatalError(title) }
      count += 1
    }
    check(
      AnswerMode.smart.phrase(label: "Call Mom", custom: "")
        == t("Time to call my mom", "Es hora de llamar a mi mamá"), "Call Mom")
    check(AnswerMode.fixed.phrase(label: "", custom: "   ") == nil, "Blank phrase")
    check(AnswerMode.fixed.phrase(label: "", custom: "\u{200b}\u{200d}") == nil, "Invisible phrase")
    check(
      AnswerMode.fixed.phrase(label: "", custom: "  Passport, wallet, keys ")
        == "Passport, wallet, keys", "Trim")
    check(
      AnswerMode.fixed.phrase(label: "", custom: String(repeating: "A", count: 61)) == nil, "Length"
    )
    check(AnswerMode.fixed.phrase(label: "", custom: "two\nlines") == nil, "Multiple lines")
    check(
      AnswerMode.neutral.phrase(label: "Bank", custom: "")
        == AnswerMode.smart.phrase(label: "", custom: ""), "Private")
    let when = Date(timeIntervalSince1970: 1_861_920_000)
    let saved = Wake(label: "Gym", time: when, phrase: "Keep this")
    check(
      AnswerMode.smart.phrase(label: "Gym", custom: "", existing: saved) == saved.phrase,
      "Keep exact stored phrase")
    check(
      AnswerMode.smart.phrase(label: "Run", custom: "", existing: saved) != saved.phrase,
      "Regenerate after rename")
    check(Match.prefix(" focus: New ", "  Focus ") != nil, "Case and spaces")
    check(
      Match.prefix("Focusing", "Focus") == nil && Match.prefix("Team Focus", "Focus") == nil,
      "Prefix boundaries")
    check(Match.prefix("Fócus — Do", "fo\u{301}cus") != nil, "Unicode")
    check(
      Match.prefix("Alarma Reto - Entrenar", nil) != nil
        && Match.prefix("Bridge Alarm", nil) != nil, "Bilingual defaults")
    check(Match.prefix("Bridge Alarm", "") == nil, "Empty")
    check(Match.content("[!]Review", "[!]") == "Review", "Literal")
    check(Match.content("Focus: Meet", "Focus") == "Meet", "Smart input")
    check(
      Match.fire(when, lead: 10, now: when.addingTimeInterval(-300)) == when, "Missed lead time")
    check(Match.fire(when, lead: 10, now: when) == nil, "Skip late alarm")
    let now = when.addingTimeInterval(-7200)
    let titles = [
      "Bridge Alarm: a", "Bridge Alarm: b", "Alarma Reto: c", "Focus: d", "Focus: e", "Team Focus",
      "Focusing",
    ]
    let list = titles.enumerated().map {
      Appointment(
        id: String($0.offset), name: $0.element,
        start: when.addingTimeInterval(Double($0.offset) * 3600))
    }
    var source = SourceRule(id: "studio", style: Style(name: "Projects"))
    let first = Revision.plan(source, appointments: list, current: [], now: now)
    check(first.add.count == 3, "Defaults")
    source.prefix = "Focus"
    let second = Revision.plan(source, appointments: list, current: first.add, now: now)
    check(second.add.count == 2 && second.remove.count == 3, "Focus impact")
    source.style = Style(name: "Life", tint: 3, symbol: "leaf")
    check(
      Revision.plan(source, appointments: list, current: second.add, now: now).total == 0,
      "Style cannot reschedule")
    let earlier = Appointment(id: "3", name: "Focus: d", start: when)
    let third = Revision.plan(source, appointments: [earlier], current: second.add, now: now)
    check(
      third.change.count == 1 && third.change[0].id == second.add[0].id && third.remove.count == 1,
      "Move event and cancel")
    var answered = second.add[0]
    answered.enabled = false
    check(
      Revision.plan(source, appointments: [earlier], current: [answered], now: now).total == 0,
      "A completed alarm stays off")
    let active = Revision.plan(
      source, appointments: [], current: second.add, now: now, protected: Set(second.add.map(\.id)))
    check(active.remove.isEmpty, "Never cancel an alerting row")
    var bubble = Reminder()
    bubble.from = 22
    bubble.until = 3
    check(
      bubble.includes(0) && bubble.includes(22) && !bubble.includes(3) && !bubble.includes(8),
      "Overnight window")
    let legacy = Data(
      #"{"enabled":true,"text":"Stretch","opacity":0.75,"font":1,"motion":2,"from":9,"until":9,"count":3,"lastDay":51000}"#
        .utf8)
    var upgraded = try JSONDecoder().decode(Reminder.self, from: legacy)
    check(
      upgraded.cadence.random && upgraded.cadence.minimum == 30 && upgraded.cadence.maximum == 60,
      "Preserve legacy timing without the cap")
    upgraded.planned = now.addingTimeInterval(15 * 3600)
    check(
      !upgraded.advance(at: now, eligible: true)
        && (1800...3600).contains(upgraded.planned?.timeIntervalSince(now) ?? -1),
      "Recalculate the next legacy cue within the new interval")
    upgraded.timing = ReminderTiming(random: false, every: 1)
    upgraded.planned = now
    var onTime = true
    for i in 0..<12 {
      let instant = now.addingTimeInterval(Double(i * 60))
      if !upgraded.advance(at: instant.addingTimeInterval(1.4), eligible: true)
        || upgraded.planned != instant.addingTimeInterval(60)
      {
        onTime = false
      }
    }
    check(onTime, "Fixed gaps do not drift or hit a daily cap")
    check(
      !upgraded.advance(at: now.addingTimeInterval(12 * 60), eligible: false),
      "Suppress a blocked reminder")
    check(
      !upgraded.advance(at: now.addingTimeInterval(20 * 60), eligible: true),
      "Never replay old reminders")
    let roundTrip = try JSONDecoder().decode(Reminder.self, from: JSONEncoder().encode(upgraded))
    check(roundTrip == upgraded, "Timing survives an app restart")
    check(
      !ReminderTiming(minimum: 4, maximum: 4).valid
        && !ReminderTiming(random: false, every: 0).valid, "Reject invalid ranges")
    upgraded.timing = ReminderTiming(minimum: 2, maximum: 8)
    let waits = (0..<40).compactMap { _ in upgraded.next(after: now)?.timeIntervalSince(now) }
    check(
      waits.count == 40 && waits.allSatisfy { (120...480).contains($0) },
      "Random interval respects both limits")
    var cal = Calendar(identifier: .gregorian)
    cal.timeZone = TimeZone(identifier: "America/Los_Angeles")!
    func date(_ month: Int, _ day: Int, _ hour: Int, _ minute: Int) -> Date {
      cal.date(
        from: DateComponents(year: 2027, month: month, day: day, hour: hour, minute: minute))!
    }
    check(
      Cycle.weekdays.next(time: date(3, 12, 7, 0), now: date(3, 12, 7, 1), calendar: cal)
        == date(3, 15, 7, 0), "Weekday across DST")
    check(
      Cycle.weekend.next(time: date(3, 12, 7, 0), now: date(3, 12, 5, 0), calendar: cal)
        == date(3, 13, 7, 0), "Weekend")
    check(
      Cycle.daily.next(time: date(3, 13, 2, 30), now: date(3, 13, 3, 0), calendar: cal)
        == date(3, 14, 3, 30), "Spring hour")
    let data = try JSONEncoder().encode(Notebook(alarms: [saved], sources: [source]))
    let reopened = try JSONDecoder().decode(Notebook.self, from: data)
    check(reopened.sources == [source] && reopened.alarms == [saved], "Persistence")
    print("Passed \(count) iPhone rule checks")
  }
}
