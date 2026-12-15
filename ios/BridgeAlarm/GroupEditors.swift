import Foundation
import SwiftUI

extension Pair {
  func time(_ value: Int64, _ who: String) -> String {
    guard let name = zones[who], let zone = TimeZone(identifier: name) else {
      return value.date.withDay
    }
    let fmt = DateFormatter()
    fmt.timeZone = zone
    fmt.dateStyle = .medium
    fmt.timeStyle = .short
    return fmt.string(from: value.date) + " · " + name.replacingOccurrences(of: "_", with: " ")
  }
  func bothTimes(_ value: Int64) -> String {
    if zones[owner] == zones[guest] { return people + "\n" + time(value, owner) }
    return "@" + owner + " · " + time(value, owner) + "\n@" + guest + " · " + time(value, guest)
  }
}

struct RightsFields: View {
  @Binding var bits: Int
  var options: [Access] = Access.allCases
  var body: some View {
    ForEach(options) { right in
      Toggle(
        right.text,
        isOn: Binding(
          get: { bits & right.rawValue != 0 },
          set: { if $0 { bits |= right.rawValue } else { bits &= ~right.rawValue } }
        )
      ).accessibilityIdentifier("right-" + String(right.rawValue))
    }
  }
}

struct PermissionEditor: View {
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  var me: String
  var pair: Pair?
  @State private var title: String
  @State private var guest: String
  @State private var grants: Int
  @State private var review: GroupReview?
  init(me: String, pair: Pair?) {
    self.me = me
    self.pair = pair
    _title = State(initialValue: pair?.name ?? "")
    _guest = State(initialValue: pair?.guest ?? "")
    _grants = State(initialValue: pair?.grants ?? 3)
  }
  var body: some View {
    NavigationStack {
      Form {
        if pair == nil {
          Section {
            TextField(t("Group name", "Nombre del grupo"), text: $title).accessibilityIdentifier(
              "groupName")
            TextField(t("Friend’s username", "Usuario de tu amigo"), text: $guest)
              .textInputAutocapitalization(.never).autocorrectionDisabled().accessibilityIdentifier(
                "guest")
          } footer: {
            Text(
              t(
                "Use a Bridge username on this server.",
                "Usa un nombre de usuario de Bridge en este servidor."))
          }
        }
        Section {
          RightsFields(bits: $grants)
        } header: {
          Text(t("Member permissions", "Permisos del miembro"))
        } footer: {
          Text(
            t(
              "If Delete is off, the member cannot delete even an alarm they added. You can both leave at any time.",
              "Si desactivas Eliminar, el miembro tampoco podrá borrar las alarmas que añada. Ambos pueden salir cuando quieran."
            ))
        }
        if let problem = sync.problem { Text(problem) }
      }.navigationTitle(pair == nil ? t("New group", "Nuevo grupo") : t("Permissions", "Permisos"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
          ToolbarItem(placement: .cancellationAction) {
            Button(t("Cancel", "Cancelar")) { dismiss() }
          }
          ToolbarItem(placement: .confirmationAction) {
            Button(t("Review", "Revisar")) { request() }
              .disabled(
                !title.clean.usable(32) || !guest.clean.usable(24) || guest.clean.lowercased() == me
                  || pair?.grants == grants
              )
              .accessibilityIdentifier("review")
          }
        }.sheet(item: $review) { item in ConfirmGroup(review: item) { dismiss() } }
    }
  }
  func request() {
    let who = guest.clean.lowercased()
    var command = GroupCommand.change(pair == nil ? "invite" : "rights", pair)
    if pair == nil {
      command.name = title.clean
      command.guest = who
    }
    command.grants = grants
    let info =
      "\(title.clean) · @\(me) + @\(who)\n\n@\(who)\n\(Access.summary(grants))\n\n"
      + t(
        "After joining, every group alarm goes to both phones. Stops and snoozes are independent.",
        "Al unirse, cada alarma llega a ambos teléfonos. Cada uno puede parar o posponer la suya.")
    review = GroupReview(
      title: pair == nil
        ? t("Invite @\(who)?", "¿Invitar a @\(who)?")
        : t("Change permissions?", "¿Cambiar permisos?"), detail: info, command: command)
  }
}

struct GroupAlarmEditor: View {
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  let pair: Pair
  let me: String
  let alarm: SharedRule?
  let friend: Bool
  @State private var title: String
  @State private var time: Date
  @State private var days: Int
  @State private var others: Int
  @State private var review: GroupReview?
  init(_ pair: Pair, me: String, alarm: SharedRule? = nil, friend: Bool = false) {
    self.pair = pair
    self.me = me
    self.alarm = alarm
    self.friend = friend
    _title = State(initialValue: alarm?.title ?? "")
    let next = pair.events.first(where: {
      $0.alarm == alarm?.id && $0.at > Date.now.millis && alarm != nil
    })?.at.date
    let hour = Date(
      timeIntervalSince1970: (Date.now.timeIntervalSince1970 / 60).rounded(.down) * 60 + 3600)
    _time = State(initialValue: next ?? hour)
    _days = State(initialValue: alarm?.days ?? 0)
    _others = State(initialValue: alarm?.others ?? 12)
  }
  var zone: TimeZone { alarm.flatMap { TimeZone(identifier: $0.zone) } ?? .current }
  var repeats: String {
    switch days {
    case 0: t("Once", "Una vez")
    case 127: t("Daily", "A diario")
    case 31: t("Weekdays", "Entre semana")
    case 96: t("Weekend", "Fin de semana")
    default: t("Selected days", "Días elegidos")
    }
  }
  var body: some View {
    NavigationStack {
      Form {
        Section {
          TextField(t("Alarm label", "Etiqueta"), text: $title).accessibilityIdentifier(
            "groupLabel")
          DatePicker(
            t("When", "Cuándo"), selection: $time,
            in: Date.now...Date.now.addingTimeInterval(365 * 86400)
          )
          .environment(\.timeZone, zone)
          Text(zone.identifier).font(.footnote).foregroundStyle(.secondary)
          if !friend {
            Picker(t("Repeat", "Repetir"), selection: $days) {
              Text(t("Once", "Una vez")).tag(0)
              Text(t("Daily", "A diario")).tag(127)
              Text(t("Weekdays", "Entre semana")).tag(31)
              Text(t("Weekend", "Fin de semana")).tag(96)
              if ![0, 127, 31, 96].contains(days) { Text(repeats).tag(days) }
            }
          }
        } footer: {
          Text(
            friend
              ? t(
                "Only your phone rings. Your helper must agree first. They can send a code at the alarm time.",
                "Solo suena tu teléfono. Tu amigo debe aceptar antes y podrá enviar el código al sonar."
              )
              : t(
                "Both phones schedule the same instant. Repeats follow the selected time zone.",
                "Los dos programan el mismo instante. Las repeticiones usan la zona indicada."))
        }
        if !friend && (alarm == nil || alarm?.by == me) {
          Section {
            RightsFields(bits: $others, options: [.edit, .delete])
          } header: {
            Text(t("Allow @\(pair.other(me)) to", "Permitir a @\(pair.other(me))"))
          } footer: {
            Text(t("Group permissions also apply.", "También se aplican los permisos del grupo."))
          }
        }
        if let issue = sync.problem { Text(issue) }
      }.navigationTitle(
        friend
          ? t("Friend check-in", "Reto con amigo")
          : alarm == nil ? t("Add alarm", "Añadir alarma") : t("Edit alarm", "Editar alarma")
      )
      .navigationBarTitleDisplayMode(.inline)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button(t("Cancel", "Cancelar")) { dismiss() }
        }
        ToolbarItem(placement: .confirmationAction) {
          Button(t("Review", "Revisar")) { request() }
            .disabled(
              !title.clean.usable(48) || firstGroupTime(time, days: days, zone: zone) <= Date.now
            ).accessibilityIdentifier("review")
        }
      }.sheet(item: $review) { item in ConfirmGroup(review: item) { dismiss() } }
    }
  }
  func request() {
    var action = GroupCommand.change(friend ? "requestCheck" : alarm == nil ? "add" : "edit", pair)
    let value = firstGroupTime(time, days: days, zone: zone).millis
    action.title = title.clean
    action.at = value
    var detail = pair.name + " · " + title.clean + "\n" + pair.bothTimes(value)
    if !friend {
      action.alarm = alarm?.id
      action.others = others
      action.days = days
      action.zone = zone.identifier
      detail += "\n" + repeats
      if alarm != nil {
        detail +=
          "\n"
          + t(
            "Changes the remaining schedule on both phones.",
            "Cambia el horario restante en ambos teléfonos.")
      }
      let other = pair.other(me)
      if alarm == nil || alarm?.by == me {
        let effective = other == pair.owner ? others : others & pair.grants
        let rights =
          effective == 0
          ? t("Can’t edit or delete this alarm", "No puede modificar ni borrar esta alarma")
          : Access.summary(effective)
        detail += "\n\n@" + other + " · " + rights
      }
    } else {
      detail +=
        "\n"
        + t(
          "Only @\(me) rings after the helper agrees. Results are shared. You can use a backup after two minutes or exit immediately.",
          "Solo sonará para @\(me) si acepta tu amigo. Se comparte el resultado. Podrás usar una frase tras dos minutos o salir de inmediato."
        )
    }
    let question =
      friend
      ? t("Ask @\(pair.other(me)) to help?", "¿Pedir ayuda a @\(pair.other(me))?")
      : alarm == nil
        ? t("Add for both?", "¿Añadir para ambos?") : t("Change for both?", "¿Cambiar para ambos?")
    review = GroupReview(title: question, detail: detail, command: action)
  }
}
