import CryptoKit
import Foundation

extension Date {
  var millis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}
extension Int64 {
  var date: Date { Date(timeIntervalSince1970: Double(self) / 1000) }
}

// Only these fields cross the wire. In particular a calendar scan can send
// two values per occurrence and cannot include a title or a personal answer.
struct SharedEntry: Codable, Hashable {
  let key: String
  let at: Int64
}
struct Registration: Encodable {
  var action: String
  var name: String
  var password: String
  var confirm: Bool
}
struct GroupCommand: Encodable {
  var action: String
  var group: String?
  var rev: Int?
  var op: String?
  var confirm: Bool?
  var phoneZone: String?
  var name: String?
  var guest: String?
  var grants: Int?
  var title: String?
  var alarm: String?
  var days: Int?
  var at: Int64?
  var zone: String?
  var others: Int?
  var date: String?
  var scope: String?
  var feed: String?
  var source: String?
  var rule: String?
  var lead: Int?
  var entries: [SharedEntry]?
  var complete: Bool?
  var generation: Int?
  var muted: Bool?
  var report: String?
  var after: Int?
  var receipts: [Delivery]?
  var check: String?
  var code: String?
  var outcome: String?

  static func change(_ name: String, _ pair: Pair? = nil) -> Self {
    Self(
      action: name, group: pair?.id, rev: pair?.rev, op: UUID().uuidString, confirm: true,
      phoneZone: ["invite", "join"].contains(name) ? TimeZone.current.identifier : nil)
  }
  static func sync(_ seq: Int, _ receipts: [Delivery]? = nil) -> Self {
    Self(action: "sync", zone: TimeZone.current.identifier, after: seq, receipts: receipts)
  }
}

// The service uses a Monday-first mask and resolves skipped wall times forward.
// Review the first matching occurrence, including when today is not selected.
func firstGroupTime(_ selected: Date, days: Int, zone: TimeZone) -> Date {
  var calendar = Calendar(identifier: .gregorian)
  calendar.timeZone = zone
  let rounded = Date(
    timeIntervalSince1970: (selected.timeIntervalSince1970 / 60).rounded(.down) * 60)
  guard days > 0 else { return rounded }
  for offset in 0...7 {
    guard let date = calendar.date(byAdding: .day, value: offset, to: rounded) else { continue }
    let weekday = (calendar.component(.weekday, from: date) + 5) % 7
    if days & (1 << weekday) != 0 { return date }
  }
  return rounded
}

struct SharedRule: Codable, Identifiable {
  let id, by, title, zone: String
  let at: Int64
  let days, others: Int
}
struct GroupFeed: Codable, Identifiable {
  let id, by, source, rule: String
  let lead, generation: Int
  let checked: Int64
}
struct CheckIn: Codable, Identifiable {
  let id, by, title, state: String
  let at: Int64
  let revision: Int
  let asked, sent: Bool
  var code: String?
  var remaining: Int?
  func due(_ now: Int64) -> Bool { state == "accepted" && at <= now && now < at + 1_800_000 }
}
struct SharedInstant: Codable, Identifiable {
  let id: String
  let revision: Int
  let at: Int64
  var lead: Int = 0
  var title, date, alarm, feed: String?
  var requested: Int64 { at - Int64(lead) * 60000 }
  var label: String { title ?? t("Calendar reminder", "Aviso de calendario") }
}
struct PartnerStatus: Codable {
  let name, event, state: String
  let revision: Int
  let at, seen: Int64
  func current(_ item: SharedInstant, now: Int64) -> Bool {
    event == item.id && revision == item.revision && state == "armed" && at > now
      && (at == item.at || at == item.requested) && (-60000...1_800_000).contains(now - seen)
  }
}
struct Delivery: Codable, Equatable {
  let group, event: String
  let revision: Int
  let at: Int64
  let state: String
}
struct GroupUpdate: Codable {
  let by, kind: String
  let at: Int64
}
enum Access: Int, CaseIterable, Identifiable {
  case add = 1
  case calendar = 2
  case edit = 4
  case delete = 8
  var id: Int { rawValue }
  var text: String {
    switch self {
    case .add: t("Add alarms", "Añadir alarmas")
    case .calendar: t("Connect a calendar", "Conectar un calendario")
    case .edit: t("Edit group alarms", "Editar alarmas del grupo")
    case .delete: t("Delete group alarms", "Eliminar alarmas del grupo")
    }
  }
  static func summary(_ grants: Int) -> String {
    let labels = allCases.filter { $0.rawValue & grants != 0 }.map(\.text)
    return labels.isEmpty ? t("Receive only", "Solo recibir") : labels.joined(separator: " · ")
  }
}
struct Pair: Codable, Identifiable {
  let id, name, owner, guest: String
  let rev, grants: Int
  let joined: Bool
  let expires: Int64?
  let zones: [String: String]
  let history: [GroupUpdate]
  let alarms: [SharedRule]
  let feeds: [GroupFeed]
  var checks: [CheckIn]
  let events: [SharedInstant]
  let receipts: [PartnerStatus]
  var people: String { "@\(owner) + @\(guest)" }
  func other(_ me: String) -> String { me == owner ? guest : owner }
  func can(_ me: String, _ right: Access, _ alarm: SharedRule? = nil) -> Bool {
    guard me == owner || (joined && me == guest && (grants & right.rawValue) != 0) else {
      return false
    }
    guard let alarm else { return true }
    return me == alarm.by || (alarm.others & right.rawValue) != 0
  }
  func status(_ who: String, _ item: SharedInstant) -> PartnerStatus? {
    receipts.first { $0.name == who && $0.event == item.id }
  }
  func both(_ item: SharedInstant, now: Int64) -> Bool {
    guard joined, let a = status(owner, item), let b = status(guest, item) else { return false }
    return a.current(item, now: now) && b.current(item, now: now) && a.at == b.at
  }
  func valid(for me: String) -> Bool {
    guard owner != guest, me == owner || me == guest, UUID(uuidString: id) != nil,
      (0...15).contains(grants), name.usable(32), alarms.count <= 20, feeds.count <= 4,
      events.count <= 500, Set(events.map(\.id)).count == events.count
    else { return false }
    let feedIDs = Set(feeds.map(\.id))
    let alarmIDs = Set(alarms.map(\.id))
    return events.allSatisfy { item in
      (0...60).contains(item.lead) && item.revision > 0 && item.at > 0
        && item.at < 4_102_444_800_000
        && (item.feed.map(feedIDs.contains) ?? item.alarm.map(alarmIDs.contains) ?? false)
    }
      && checks.allSatisfy {
        UUID(uuidString: $0.id) != nil && $0.at > 0 && $0.at < 4_102_444_800_000
      }
  }
}
struct Notice: Codable {
  let seq: Int
  let kind, gid: String
  let at: Int64
}
struct GroupSnapshot: Codable {
  let name, uid: String
  let now, expires: Int64
  let muted: Bool
  var groups: [Pair]
  var notices: [Notice]
  let `protocol`: Int
  var valid: Bool {
    `protocol` == 1 && UUID(uuidString: uid) != nil && groups.count <= 10
      && Set(groups.map(\.id)).count == groups.count && groups.allSatisfy { $0.valid(for: name) }
  }
  var waiting: Int {
    groups.filter { !$0.joined && $0.guest == name }.count
      + groups.flatMap(\.checks).filter { $0.state == "pending" && $0.by != name }.count
  }
  func sanitized() -> Self {
    var copy = self
    for i in copy.groups.indices {
      for j in copy.groups[i].checks.indices { copy.groups[i].checks[j].code = nil }
    }
    copy.notices = []
    return copy
  }
  func excluding(_ ids: Set<String>) -> Self {
    var copy = self
    copy.groups.removeAll { ids.contains($0.id) }
    copy.notices.removeAll { ids.contains($0.gid) }
    return copy
  }
}

func fingerprint(_ parts: String...) -> String {
  SHA256.hash(data: Data(parts.joined(separator: "\u{0}").utf8)).map { String(format: "%02x", $0) }
    .joined()
}
struct FrozenRule: Codable, Identifiable {
  let id: String
  let group: String
  let calendar: SourceRule
  let token: String
  var source: String { fingerprint("source", group, calendar.id) }
  init(_ rule: SourceRule, group: String, feed: String? = nil) {
    self.id = feed ?? UUID().uuidString.lowercased()
    self.group = group
    self.calendar = rule
    self.token = fingerprint(UUID().uuidString)
  }
  func entries(_ appointments: [Appointment], now: Date) throws -> [SharedEntry] {
    var items: [SharedEntry] = []
    for item in appointments where item.start > now && calendar.accepts(item.name) {
      items.append(SharedEntry(key: fingerprint("event", group, item.id), at: item.start.millis))
    }
    items.sort { a, b in a.at == b.at ? a.key < b.key : a.at < b.at }
    guard items.count <= 60, Set(items.map(\.key)).count == items.count else {
      throw SharingIssue("calendar_limit")
    }
    return items
  }
  func command(_ pair: Pair, _ items: [SharedEntry], republish: GroupFeed? = nil) -> GroupCommand {
    if let f = republish {
      return GroupCommand(
        action: "publish", group: group, feed: id, rule: token, entries: items, complete: true,
        generation: f.generation)
    }
    var change = GroupCommand.change(
      pair.feeds.contains(where: { $0.id == id }) ? "changeFeed" : "connect", pair)
    change.source = source
    change.rule = token
    change.feed = id
    change.lead = calendar.lead
    change.entries = items
    return change
  }
}

struct SharingIssue: LocalizedError {
  let reason: String
  init(_ reason: String) { self.reason = reason }
  var errorDescription: String? {
    switch reason {
    case "login": t("Check your username and password.", "Revisa tu usuario y contraseña.")
    case "session": t("Your session ended. Sign in again.", "Tu sesión terminó. Vuelve a entrar.")
    case "name_used": t("That username is taken.", "Ese usuario ya existe.")
    case "handle":
      t(
        "Use 3–24 letters, numbers or underscores. Start with a letter.",
        "Usa 3–24 letras, números o guiones bajos. Empieza con una letra.")
    case "password":
      t("Use 12–128 characters for the password.", "Usa una contraseña de 12 a 128 caracteres.")
    case "no_match", "self":
      t(
        "Check the other person’s username and invitation settings.",
        "Revisa el otro usuario y si acepta invitaciones.")
    case "permission": t("Your group does not allow this change.", "El grupo no permite el cambio.")
    case "recent_login":
      t(
        "Sign out and back in before deleting this account.",
        "Cierra la sesión y vuelve a entrar antes de eliminar tu cuenta.")
    case "stale", "missing", "unavailable":
      t(
        "Something changed. Refresh and review again.",
        "Hubo un cambio. Actualiza y vuelve a revisar.")
    case "offline":
      t(
        "No connection. The last schedule may still ring. Reopen Bridge on both phones to catch up.",
        "Sin conexión. Puede sonar el último horario. Abre Bridge en ambos teléfonos para actualizar."
      )
    case "limit", "calendar_limit":
      t(
        "Limit reached. Try a smaller group schedule or a narrower calendar filter.",
        "Se alcanzó el límite. Reduce las alarmas o las coincidencias del filtro.")
    case "slow":
      t("Too many changes. Wait one minute and retry.", "Muchos cambios. Espera un minuto.")
    case "duplicate":
      t("That group or calendar is already connected.", "Ya existe ese grupo o calendario.")
    case "time":
      t("Choose a future time within the next year.", "Elige una hora futura dentro de un año.")
    case "storage":
      t(
        "Unlock this phone and check available storage.",
        "Desbloquea el teléfono y verifica el espacio.")
    case "endpoint":
      t(
        "Use a trusted HTTPS address without a path.",
        "Usa una dirección HTTPS de confianza sin ruta.")
    case "clock":
      t(
        "Set your phone’s time automatically before syncing.",
        "Activa el ajuste automático de la hora antes de sincronizar.")
    default:
      t(
        "The change could not be confirmed. Refresh before trying again.",
        "No se confirmó el cambio. Actualiza antes de volver a intentarlo.")
    }
  }
}
