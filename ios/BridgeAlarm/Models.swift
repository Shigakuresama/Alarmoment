import Foundation

func t(_ english: String, _ spanish: String) -> String {
  Locale.preferredLanguages.first?.starts(with: "es") == true ? spanish : english
}

extension String {
  var clean: String {
    trimmingCharacters(in: .whitespacesAndNewlines).precomposedStringWithCanonicalMapping
  }
  func usable(_ limit: Int) -> Bool {
    guard !clean.isEmpty, utf16.count <= limit else { return false }
    let allowed = CharacterSet.alphanumerics.union(.punctuationCharacters).union(.symbols)
    return unicodeScalars.contains(where: allowed.contains)
      && rangeOfCharacter(from: .controlCharacters.union(.newlines)) == nil
  }
}

enum AnswerMode: String, Codable, CaseIterable, Identifiable {
  case smart, fixed, neutral
  var id: Self { self }
  var title: String {
    switch self {
    case .smart: t("Smart", "Inteligente")
    case .fixed: t("Fixed", "Fija")
    case .neutral: t("Private", "Privada")
    }
  }
  func phrase(label: String, custom: String, existing: Wake? = nil) -> String? {
    if self == .fixed { return custom.clean.usable(60) ? custom.clean : nil }
    if existing?.mode == self, existing?.label == label.clean || self == .neutral, let existing {
      return existing.phrase
    }
    let neutral = t("I am ready for today", "Estoy listo para hoy")
    if self == .neutral || label.clean.isEmpty { return neutral }
    let words = label.clean.lowercased().folding(options: .diacriticInsensitive, locale: .current)
    if ["call mom", "call my mom", "llamar a mama", "llamar a mi mama"].contains(words) {
      return t("Time to call my mom", "Es hora de llamar a mi mamá")
    }
    let topics = Set(words.split(whereSeparator: { !$0.isLetter }).map(String.init))
    if !topics.isDisjoint(with: ["doctor", "dentist", "appointment", "dentista", "cita"]) {
      return t("I am ready for my appointment", "Estoy listo para mi cita")
    }
    if !topics.isDisjoint(with: ["gym", "yoga", "workout", "run", "correr", "gimnasio"]) {
      return t("Time to get moving", "Es hora de moverme")
    }
    if !topics.isDisjoint(with: ["meeting", "review", "reunion", "work", "trabajo"]) {
      return t("I will start focused", "Voy a empezar con atención")
    }
    let answer = t("Time for ", "Es hora de ") + label.clean
    return answer.usable(60) ? answer : neutral
  }
}

enum Cycle: String, Codable, Identifiable, CaseIterable {
  case once, daily, weekdays, weekend
  var id: Self { self }
  var name: String {
    switch self {
    case .once: t("Once", "Una vez")
    case .daily: t("Daily", "Diaria")
    case .weekdays: t("Mon–Fri", "Lun–vie")
    case .weekend: t("Weekend", "Fin de semana")
    }
  }
  var weekdays: [Locale.Weekday] {
    switch self {
    case .once: []
    case .weekdays: [.monday, .tuesday, .wednesday, .thursday, .friday]
    case .weekend: [.saturday, .sunday]
    case .daily: [.sunday, .monday, .tuesday, .wednesday, .thursday, .friday, .saturday]
    }
  }
  func next(time: Date, now: Date = .now, calendar: Calendar = .current) -> Date {
    let components = calendar.dateComponents([.hour, .minute], from: time)
    let all: [Locale.Weekday] = [
      .sunday, .monday, .tuesday, .wednesday, .thursday, .friday, .saturday,
    ]
    var base = now
    for _ in 0...7 {
      guard
        let date = calendar.nextDate(
          after: base, matching: components, matchingPolicy: .nextTimePreservingSmallerComponents,
          repeatedTimePolicy: .first)
      else { break }
      if self == .once || weekdays.contains(all[calendar.component(.weekday, from: date) - 1]) {
        return date
      }
      base = date
    }
    return time
  }
}

enum Origin: String, Codable { case manual, calendar, group, friend }
struct Wake: Identifiable, Codable, Equatable {
  var id = UUID()
  var label: String
  var time: Date
  var mode: AnswerMode = .smart
  var phrase: String
  var cycle: Cycle = .once
  var enabled = true
  var origin: Origin = .manual
  var source = ""
  var key = ""
  var start: Date?
  var lead = 0
  var version = 0
  var pending: Date?
  var finished: Date?
  var skipped: Date?
  var snoozeID: UUID?
  var snoozeTime: Date?
  var next: Date {
    if let snoozeTime { return snoozeTime }
    return cycle == .once ? time : cycle.next(time: time)
  }
  var name: String { label.isEmpty ? t("Alarm", "Alarma") : label }
  var local: Bool { origin == .manual || origin == .calendar }
  var activeID: UUID { snoozeID ?? id }
}

enum Match {
  static let defaults = ["Bridge Alarm", "Alarma Reto"]
  static func prefix(_ title: String, _ custom: String?) -> String? {
    let text = title.clean
    for key in custom.map({ [$0.clean] }) ?? defaults where key.usable(40) {
      guard let range = text.range(of: key, options: [.anchored, .caseInsensitive]) else {
        continue
      }
      let tail = text[range.upperBound...]
      guard let first = tail.first, let last = key.last else { return key }
      if !(last.isNumber || last.isLetter) || first.isWhitespace || ":.,-–—".contains(first) {
        return key
      }
    }
    return nil
  }
  static func content(_ title: String, _ key: String?) -> String {
    let text = title.clean
    guard let match = prefix(title, key),
      let span = text.range(of: match, options: [.anchored, .caseInsensitive])
    else { return text }
    return String(
      text[span.upperBound...].drop(while: { $0.isWhitespace || ":.,-–—".contains($0) }))
  }
  static func fire(_ start: Date, lead: Int, now: Date) -> Date? {
    guard start > now else { return nil }
    let earlier = start.addingTimeInterval(TimeInterval(-60 * lead))
    return earlier > now ? earlier : start
  }
}

struct Style: Codable, Equatable {
  var name: String
  var tint: Int = 0
  var symbol: String = "calendar"
  static let symbols = [
    "briefcase", "sun.max", "house", "heart", "airplane", "book", "leaf", "music.note", "person.2",
    "figure.run", "alarm", "calendar",
  ]
}

struct SourceRule: Identifiable, Codable, Equatable {
  var id: String
  var style: Style
  var all = false
  var prefix: String?
  var lead = 0
  func accepts(_ title: String) -> Bool { all || Match.prefix(title, prefix) != nil }
  var detail: String {
    all
      ? t("All timed events", "Todas las citas")
      : (prefix ?? Match.defaults.joined(separator: " / "))
  }
}

struct Appointment: Identifiable, Equatable {
  let id: String
  let name: String
  let start: Date
}

struct Notebook: Codable {
  var alarms: [Wake] = []
  var sources: [SourceRule] = []
  var lastScan: Date?
  var reminders = Reminder()
}

struct ReminderTiming: Codable, Equatable {
  var random = true
  var every = 30
  var minimum = 30
  var maximum = 60
  var valid: Bool {
    if !random { return (1...1440).contains(every) }
    return minimum > 0 && maximum <= 1440 && minimum < maximum
  }
  var description: String {
    if random {
      return t("Random · \(minimum)–\(maximum) min", "Al azar · \(minimum)–\(maximum) min")
    }
    return t("Every \(every) min", "Cada \(every) min")
  }
}

struct Reminder: Codable, Equatable {
  var enabled = false
  var text = ""
  var opacity = 0.85
  var font = 0
  var motion = 0
  var from = 9
  var until = 18
  // Optional so older notebooks decode without losing alarms or calendar rules.
  var timing: ReminderTiming?
  var cadence: ReminderTiming { timing ?? ReminderTiming() }
  var planned: Date?

  func next(after date: Date, calendar: Calendar = .current) -> Date? {
    let rate = cadence
    guard enabled, rate.valid, text.clean.usable(80) else { return nil }
    let seconds =
      rate.random
      ? Int.random(in: (rate.minimum * 60)...(rate.maximum * 60)) : rate.every * 60
    let target = date.addingTimeInterval(TimeInterval(seconds))
    if includes(calendar.component(.hour, from: target)) { return target }
    return calendar.nextDate(
      after: target, matching: DateComponents(hour: from, minute: 0, second: 0),
      matchingPolicy: .nextTime)
  }

  mutating func advance(at now: Date, eligible: Bool, calendar: Calendar = .current) -> Bool {
    guard enabled else { return false }
    if timing == nil {
      // The old daily limit may have postponed the next cue until tomorrow.
      timing = ReminderTiming()
      planned = nil
    }
    guard let due = planned, due.timeIntervalSince(now) <= 72 * 3600,
      includes(calendar.component(.hour, from: due))
    else {
      planned = next(after: now, calendar: calendar)
      return false
    }
    guard now >= due else { return false }
    let fresh = now.timeIntervalSince(due) <= 5
    planned = next(after: fresh && !cadence.random ? due : now, calendar: calendar)
    return planned != nil && fresh && eligible && includes(calendar.component(.hour, from: now))
  }

  func includes(_ hour: Int) -> Bool {
    if from == until { return true }
    return from < until ? (from..<until).contains(hour) : hour >= from || hour < until
  }
}

struct Revision: Equatable {
  var add: [Wake] = []
  var remove: [Wake] = []
  var change: [Wake] = []
  var keep: [Wake] = []
  var matches: [Wake] { (add + change + keep).sorted { $0.next < $1.next } }
  var total: Int { add.count + remove.count + change.count }
  var summary: String {
    t(
      "Add \(add.count) · Remove \(remove.count) · Update \(change.count)",
      "Añadir \(add.count) · Quitar \(remove.count) · Actualizar \(change.count)")
  }
  static func plan(
    _ source: SourceRule, appointments: [Appointment], current: [Wake], now: Date,
    protected: Set<UUID> = []
  ) -> Self {
    var result = Revision()
    var remaining = Dictionary(
      current.filter { $0.origin == .calendar && $0.source == source.id }.map { ($0.key, $0) },
      uniquingKeysWith: { first, _ in first })
    for item in appointments where source.accepts(item.name) {
      guard let when = Match.fire(item.start, lead: source.lead, now: now) else { continue }
      let old = remaining.removeValue(forKey: item.id)
      let name = source.all ? item.name : Match.content(item.name, source.prefix)
      let phrase = AnswerMode.smart.phrase(label: name, custom: "") ?? ""
      if var row = old {
        if row.pending != nil || row.snoozeID != nil || protected.contains(row.id) || !row.enabled {
          continue
        }
        if row.label == name && row.start == item.start && row.lead == source.lead {
          result.keep.append(row)
        } else {
          if row.label != name { row.phrase = phrase }
          row.time = when
          row.label = name
          row.start = item.start
          row.lead = source.lead
          result.change.append(row)
        }
      } else {
        result.add.append(
          Wake(
            label: name, time: when, phrase: phrase, origin: .calendar, source: source.id,
            key: item.id, start: item.start, lead: source.lead))
      }
    }
    result.remove = remaining.values.filter {
      $0.enabled && $0.pending == nil && $0.snoozeID == nil && !protected.contains($0.id)
    }.sorted { $0.time < $1.time }
    return result
  }
  func agrees(with other: Revision) -> Bool {
    func items(_ rows: [Wake]) -> [Appointment] {
      rows.map { Appointment(id: $0.key, name: $0.label, start: $0.time) }.sorted { $0.id < $1.id }
    }
    return items(add) == items(other.add) && items(change) == items(other.change)
      && items(remove) == items(other.remove) && items(keep) == items(other.keep)
  }
}
