import Foundation
import UserNotifications

// Local scheduling only. An invitation is discovered at sync. Once a check
// is accepted its helper can be reminded by iOS even if Bridge is closed.
final class GroupAlerts: NSObject, UNUserNotificationCenterDelegate {
  @MainActor static let shared = GroupAlerts()
  private static let key = "bridge-helper-"
  func userNotificationCenter(
    _ center: UNUserNotificationCenter,
    didReceive response: UNNotificationResponse
  ) async {
    await MainActor.run { GroupSync.shared.routed += 1 }
  }
  func userNotificationCenter(
    _ center: UNUserNotificationCenter, willPresent notification: UNNotification
  )
    async -> UNNotificationPresentationOptions
  { [.banner, .list] }
  @MainActor static func enabled() async -> Bool {
    let status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    return status == .authorized || status == .provisional
  }
  @MainActor static func update(_ model: GroupSnapshot?, since: Int) async {
    let center = UNUserNotificationCenter.current()
    let pending = await center.pendingNotificationRequests().filter { $0.identifier.hasPrefix(key) }
    var wants: [String: Int64] = [:]
    if let model {
      for pair in model.groups where pair.joined {
        for item in pair.checks
        where item.by != model.name && item.state == "accepted" && item.at > Date.now.millis {
          wants[key + item.id] = item.at
        }
      }
    }
    let ids = pending.map(\.identifier)
    center.removePendingNotificationRequests(withIdentifiers: ids.filter { wants[$0] == nil })
    if model == nil {
      center.removeAllDeliveredNotifications()
      return
    }
    guard await enabled() else { return }
    for (id, time) in wants where !ids.contains(id) {
      let content = UNMutableNotificationContent()
      content.title = "Bridge Alarm"
      content.body = t(
        "Your friend’s check-in is due. Open Groups to help.",
        "Llegó la hora del reto. Abre Grupos para ayudar.")
      let delay = time.date.timeIntervalSinceNow
      if delay > 0 {
        let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(delay, 1), repeats: false)
        try? await center.add(
          UNNotificationRequest(identifier: id, content: content, trigger: trigger))
      }
    }
    guard let model else { return }
    let updates = model.notices.filter { $0.seq > since }
    guard
      let item = updates.last(where: { $0.kind == "invitation" || $0.kind == "check_invite" })
        ?? updates.last
    else { return }
    let note = UNMutableNotificationContent()
    note.title = "Bridge Alarm"
    note.body =
      switch item.kind {
      case "invitation": t("You have a group invitation.", "Tienes una invitación a un grupo.")
      case "check_invite":
        t("A friend asked you to help with an alarm.", "Un amigo necesita tu ayuda con una alarma.")
      case "code_requested", "code_shared":
        t("Open Groups to see a private reply.", "Abre Grupos para ver una respuesta privada.")
      default: t("Open Groups to see an update.", "Abre Grupos para revisar un cambio.")
      }
    try? await center.add(
      UNNotificationRequest(identifier: "bridge-inbox", content: note, trigger: nil))
  }
}
