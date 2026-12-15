import AlarmKit
import AppIntents
import SwiftUI

struct RingMetadata: AlarmMetadata {
  let occurrence: UUID
}

enum BridgeIssue: LocalizedError {
  case denied, expired, changed, unavailable, busy, calendars, file, permission, limit
  var errorDescription: String? {
    switch self {
    case .denied:
      t(
        "Allow Alarms for Bridge in Settings before scheduling.",
        "Permite las alarmas para Bridge en Configuración.")
    case .expired: t("That time has passed. Pick a new time.", "Esa hora ya pasó. Elige otra hora.")
    case .changed:
      t(
        "The schedule changed. Review the times again.",
        "El horario cambió. Revisa las horas de nuevo.")
    case .busy:
      t(
        "An alarm is being updated. Try again in a moment.",
        "Hay un cambio en progreso. Vuelve a intentarlo.")
    case .calendars:
      t(
        "This calendar is unavailable. Existing times are unchanged.",
        "Calendario no disponible. Se conservan las horas guardadas.")
    case .permission:
      t(
        "Allow full calendar access in Settings to check events.",
        "Permite el acceso total al calendario para revisar los eventos.")
    case .file:
      t(
        "Unable to save on this phone. Check free space before continuing.",
        "No se pudo guardar en el teléfono. Comprueba el espacio disponible.")
    case .limit:
      t(
        "This iPhone is at its alarm limit. Remove unused alarms and try again.",
        "Este iPhone alcanzó su límite. Elimina las alarmas que ya no uses.")
    case .unavailable:
      t(
        "iPhone couldn’t confirm the change. Check your alarms before relying on them.",
        "El iPhone no pudo confirmar el cambio. Revisa las alarmas antes de usarlas.")
    }
  }
}

@MainActor
enum PhoneClock {
  static var status: AlarmManager.AuthorizationState { AlarmManager.shared.authorizationState }
  static func allow() async throws {
    let granted = try await AlarmManager.shared.requestAuthorization()
    guard granted == .authorized else { throw BridgeIssue.denied }
  }
  static func read() throws -> [UUID: Alarm.State] {
    Dictionary(uniqueKeysWithValues: try AlarmManager.shared.alarms.map { ($0.id, $0.state) })
  }
  static func cancel(_ id: UUID) throws {
    if try read()[id] != nil { try AlarmManager.shared.cancel(id: id) }
  }
  static func finish(_ id: UUID, row: Wake) throws {
    guard let state = try read()[id] else { return }
    if state == .alerting {
      try AlarmManager.shared.stop(id: id)
    } else if row.snoozeID == id || row.cycle == .once {
      try cancel(id)
    }
  }
  static func schedule(_ row: Wake, snoozed: Bool = false) async throws {
    let id = snoozed ? row.activeID : row.id
    let schedule: Alarm.Schedule
    if !snoozed && row.cycle != .once {
      let cal = Calendar.current
      let time = Alarm.Schedule.Relative.Time(
        hour: cal.component(.hour, from: row.time), minute: cal.component(.minute, from: row.time))
      schedule = .relative(.init(time: time, repeats: .weekly(row.cycle.weekdays)))
    } else {
      let date = snoozed ? (row.snoozeTime ?? row.time) : row.time
      guard date > Date.now else { throw BridgeIssue.expired }
      schedule = .fixed(date)
    }
    let snooze = AlarmButton(
      text: "\(t("5 more minutes","5 minutos más"))", textColor: .white, systemImageName: "zzz")
    let alert: AlarmPresentation.Alert
    // No personal labels or answers on the lock screen or in intent parameters.
    if #available(iOS 26.1, *) {
      alert = .init(
        title: "Bridge Alarm", secondaryButton: snooze, secondaryButtonBehavior: .custom)
    } else {
      let stop = AlarmButton(
        text: "\(t("Stop","Parar"))", textColor: .white, systemImageName: "stop.fill")
      alert = .init(
        title: "Bridge Alarm", stopButton: stop, secondaryButton: snooze,
        secondaryButtonBehavior: .custom)
    }
    let attributes = AlarmAttributes(
      presentation: AlarmPresentation(alert: alert),
      metadata: RingMetadata(occurrence: row.id),
      tintColor: Color(red: 0.27, green: 0.90, blue: 0.70))
    let configuration = AlarmManager.AlarmConfiguration.alarm(
      schedule: schedule, attributes: attributes,
      stopIntent: StopBridgeAlarm(id), secondaryIntent: SnoozeBridgeAlarm(id))
    do {
      let result = try await AlarmManager.shared.schedule(id: id, configuration: configuration)
      guard result.id == id else { throw BridgeIssue.unavailable }
    } catch AlarmManager.AlarmError.maximumLimitReached { throw BridgeIssue.limit }
  }
}

struct StopBridgeAlarm: LiveActivityIntent {
  static let title: LocalizedStringResource = "Stop Bridge alarm"
  static let isDiscoverable = false
  @Parameter(title: "Alarm") var alarm: String
  init() {}
  init(_ id: UUID) { alarm = id.uuidString }
  @MainActor func perform() async throws -> some IntentResult {
    if let id = UUID(uuidString: alarm) { Bridge.shared.stop(id) }
    return .result()
  }
}

struct SnoozeBridgeAlarm: LiveActivityIntent {
  static let title: LocalizedStringResource = "Snooze Bridge alarm"
  static let isDiscoverable = false
  @Parameter(title: "Alarm") var alarm: String
  init() {}
  init(_ id: UUID) { alarm = id.uuidString }
  @MainActor func perform() async throws -> some IntentResult {
    if let id = UUID(uuidString: alarm) { try await Bridge.shared.snooze(id) }
    return .result()
  }
}
