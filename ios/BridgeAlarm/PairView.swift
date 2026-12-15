import SwiftUI

extension SharedInstant {
  func next(_ now: Int64) -> Int64 { requested < now ? at : requested }
}
struct StatusTag: View {
  @Environment(GroupSync.self) var sync
  let pair: Pair
  let item: SharedInstant
  var body: some View {
    let both = !sync.offline && pair.both(item, now: Date.now.millis)
    Label(
      both
        ? t("Scheduled on both", "Programada en ambos")
        : t("Waiting for update", "Esperando actualización"),
      systemImage: both ? "checkmark.circle.fill" : "clock"
    )
    .font(.subheadline.bold()).foregroundStyle(both ? Color.bridge : Color.secondary)
  }
}
struct DeliveryInfo: View {
  let pair: Pair
  let item: SharedInstant
  var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      StatusTag(pair: pair, item: item)
      ForEach([pair.owner, pair.guest], id: \.self) { name in
        let receipt = pair.status(name, item)
        Text("@" + name + " · " + status(name, receipt)).font(.footnote).foregroundStyle(.secondary)
      }
    }
  }
  func status(_ who: String, _ receipt: PartnerStatus?) -> String {
    guard let r = receipt else { return t("Waiting for phone", "Esperando al teléfono") }
    let when = pair.time(r.at, who)
    if r.revision != item.revision || (r.state == "armed" && !r.current(item, now: Date.now.millis))
    {
      return t("Last set for ", "Última programación ") + when + " · "
        + t("waiting for update", "esperando cambios")
    }
    switch r.state {
    case "armed": return when
    case "permission": return t("Needs permission", "Necesita permiso")
    case "queued": return t("Waiting for space", "Esperando espacio")
    case "personal": return t("Using a personal alarm · ", "Usa una alarma personal · ") + when
    case "missed": return t("Missed", "Perdida")
    case "ringing": return t("Ringing", "Sonando")
    case "stopped": return t("Stopped", "Detenida")
    case "snoozed": return t("Snoozed · ", "Pospuesta · ") + when
    default: return t("Waiting for phone", "Esperando al teléfono")
    }
  }
}

private enum PairEditor: Identifiable {
  case add
  case edit(SharedRule)
  case rights
  var id: String {
    switch self {
    case .add: "add"
    case .edit(let rule): rule.id
    case .rights: "rights"
    }
  }
}

struct PairView: View {
  @Environment(GroupSync.self) var sync
  @Environment(\.dismiss) var dismiss
  let pair: Pair
  let me: String
  @State private var edit: PairEditor?
  @State private var review: GroupReview?
  var isOwner: Bool { pair.owner == me }
  var other: String { pair.other(me) }
  var body: some View {
    Shelf {
      SharingStatus()
      Tile {
        HStack {
          Badge(style: Style(name: pair.name, symbol: "person.2"))
          VStack(alignment: .leading, spacing: 5) {
            Text(pair.people).font(.headline)
            Text(t("Created by @", "Creado por @") + pair.owner).font(.subheadline).foregroundStyle(
              .secondary)
          }
        }
        Text("@" + pair.guest + " · " + Access.summary(pair.grants)).font(.subheadline)
        if !pair.joined {
          invitation
        } else {
          Text(
            t(
              "Every group alarm goes to both phones. Stop and snooze affect only yours.",
              "Cada alarma llega a ambos. Solo paras o pospones la tuya.")
          ).font(.subheadline)
        }
      }
      if pair.joined || isOwner {
        if pair.can(me, .add) {
          Button {
            edit = .add
          } label: {
            Label(t("Add alarm", "Añadir alarma"), systemImage: "plus")
          }
          .buttonStyle(Primary()).accessibilityIdentifier("sharedAdd")
          if pair.joined {
            Button(t("Test both phones in one minute", "Probar ambos en un minuto")) {
              testMinute()
            }
            .frame(maxWidth: .infinity, minHeight: 46).accessibilityIdentifier("testMinute")
          }
        }
      }
      if !pair.alarms.isEmpty {
        Text(t("Alarms", "Alarmas")).font(.title3.bold()).padding(.leading, 6)
        ForEach(pair.alarms) { alarm in sharedCard(alarm) }
      }
      if pair.joined {
        GroupCalendars(pair: pair, me: me)
        Friends(pair: pair, me: me)
      }
      membership
    }.navigationTitle(pair.name)
      .toolbar {
        Button(t("Sync now", "Actualizar"), systemImage: "arrow.clockwise") {
          Task { await sync.refresh() }
        }
        .disabled(sync.updating)
      }
      .sheet(item: $edit) { editor in
        switch editor {
        case .add: GroupAlarmEditor(pair, me: me)
        case .edit(let alarm): GroupAlarmEditor(pair, me: me, alarm: alarm)
        case .rights: PermissionEditor(me: me, pair: pair)
        }
      }.sheet(item: $review) { choice in
        ConfirmGroup(review: choice) {
          if ["leave", "decline", "block"].contains(choice.command.action) { dismiss() }
        }
      }
  }
  @ViewBuilder var invitation: some View {
    if let expires = pair.expires {
      Text(t("Expires ", "Vence ") + expires.date.withDay).font(.footnote)
    }
    if !isOwner {
      Text(
        t(
          "Accept once. All existing and future group alarms will ring on your phone. You can leave at any time.",
          "Al aceptar recibirás todas las alarmas actuales y futuras del grupo. Puedes salir en cualquier momento."
        ))
      Button(t("Join group", "Unirme al grupo")) {
        let next = pair.events.prefix(5).map {
          $0.label + " · " + $0.next(Date.now.millis).date.withDay
        }.joined(separator: "\n")
        review = GroupReview(
          title: t("Join \(pair.name)?", "¿Unirte a \(pair.name)?"),
          detail: pair.people + "\n" + Access.summary(pair.grants) + "\n" + next + "\n"
            + t(
              "Current and future alarms go to both phones. You share your phone’s time zone and schedule status. Personal calendars remain private until you share one.",
              "Se programarán las alarmas actuales y futuras en ambos teléfonos. Se comparten tu zona horaria y estado de programación. Solo se comparten calendarios cuando lo elijas."
            ), command: .change("join", pair))
      }.buttonStyle(Primary()).accessibilityIdentifier("join")
      Button(t("Decline", "Rechazar")) {
        review = GroupReview(
          title: t("Decline invitation?", "¿Rechazar invitación?"),
          detail: pair.name + " · " + pair.people + "\n"
            + t("No alarms will be added.", "No se añadirán alarmas."),
          command: .change("decline", pair), danger: true)
      }
    } else {
      Text(t("Alarms wait until @\(other) accepts.", "Las alarmas esperan a que @\(other) acepte."))
    }
  }
  @ViewBuilder func sharedCard(_ alarm: SharedRule) -> some View {
    let item =
      pair.events.first(where: { $0.alarm == alarm.id && $0.at > Date.now.millis })
      ?? pair.events.last(where: { $0.alarm == alarm.id })
    Tile {
      Text(alarm.title).font(.headline)
      if let item {
        Text(item.at.date.withDay).font(.title2.bold().monospacedDigit())
        Text(
          (alarm.days == 0 ? t("Once", "Una vez") : t("Repeats", "Se repite")) + " · @" + alarm.by
        )
        .font(.subheadline).foregroundStyle(.secondary)
        if pair.joined { DeliveryInfo(pair: pair, item: item) }
      } else {
        Text(t("No upcoming occurrence", "Sin próxima alarma"))
      }
      if pair.can(me, .edit, alarm) {
        Button(t("Edit alarm", "Editar alarma")) { edit = .edit(alarm) }
      }
      if pair.can(me, .delete, alarm) {
        if alarm.days != 0, let item, item.at > Date.now.millis {
          Button(t("Cancel this date", "Cancelar esta fecha"), role: .destructive) {
            cancel(alarm, item)
          }
        }
        Button(
          alarm.days == 0
            ? t("Delete alarm", "Eliminar alarma")
            : t("End future repeats", "Terminar repeticiones"), role: .destructive
        ) { cancel(alarm, nil) }
        .accessibilityIdentifier("remove-" + alarm.title)
      }
    }
  }
  @ViewBuilder var membership: some View {
    Tile {
      if isOwner {
        Button(t("Member permissions", "Permisos del miembro")) { edit = .rights }
          .accessibilityIdentifier("permissions")
      }
      if isOwner || pair.joined {
        Button(
          pair.joined
            ? t("Leave group", "Salir del grupo") : t("Withdraw invitation", "Retirar invitación"),
          role: .destructive
        ) {
          var action = GroupCommand.change("leave", pair)
          if pair.joined { action.scope = "membership" }
          review = GroupReview(
            title: pair.joined
              ? t("Leave this group?", "¿Salir del grupo?")
              : t("Withdraw invitation?", "¿Retirar invitación?"),
            detail: pair.name + " · " + pair.people + "\n"
              + t(
                "This ends the group for both of you. Personal alarms stay. A disconnected phone may still ring.",
                "Se cierra el grupo para ambos. Las alarmas personales quedan. Un teléfono sin conexión aún podría sonar."
              ), command: action, danger: true)
        }.accessibilityIdentifier("leave")
      }
      Button(t("Report and block @", "Reportar y bloquear a @") + other, role: .destructive) {
        var action = GroupCommand.change("block", pair)
        action.report = "abuse"
        review = GroupReview(
          title: t("Report and block @\(other)?", "¿Reportar y bloquear a @\(other)?"),
          detail: t(
            "All groups with this user will end. The server keeps both usernames and an abuse report for up to 30 days. No messages are sent to a moderator.",
            "Terminarán todos los grupos con este usuario. El servidor guarda los dos usuarios y el reporte de abuso por hasta 30 días. No se envía a un moderador."
          ), command: action, danger: true)
      }
    }.buttonStyle(.borderless)
    if !pair.history.isEmpty {
      Tile {
        DisclosureGroup(t("Recent changes", "Cambios recientes")) {
          ForEach(Array(pair.history.reversed().enumerated()), id: \.offset) { _, entry in
            Text("@" + entry.by + " · " + updateLabel(entry.kind) + " · " + entry.at.date.withDay)
              .font(.footnote).frame(maxWidth: .infinity, alignment: .leading).padding(.top, 6)
          }
        }
      }
    }
  }
  func updateLabel(_ kind: String) -> String {
    switch kind {
    case "add": t("Added alarm", "Añadió una alarma")
    case "edit": t("Changed alarm", "Cambió una alarma")
    case "remove": t("Cancelled alarm", "Canceló una alarma")
    case "join": t("Joined", "Se unió")
    case "rights": t("Updated permissions", "Cambió permisos")
    case "connect", "changeFeed", "calendar", "disconnect":
      t("Updated calendar", "Actualizó calendario")
    default: t("Updated check-in", "Actualizó el reto")
    }
  }
  func cancel(_ alarm: SharedRule, _ occurrence: SharedInstant?) {
    var action = GroupCommand.change("remove", pair)
    action.alarm = alarm.id
    action.scope = occurrence == nil ? "series" : "date"
    action.date = occurrence?.date
    let detail =
      pair.name + " · " + alarm.title + "\n"
      + (occurrence.map { pair.bothTimes($0.at) } ?? pair.people)
    let question =
      occurrence != nil
      ? t("Cancel only this date?", "¿Cancelar solo esta fecha?")
      : alarm.days == 0
        ? t("Delete for both?", "¿Eliminar para ambos?")
        : t("Cancel future repeats for both?", "¿Cancelar futuras repeticiones para ambos?")
    review = GroupReview(title: question, detail: detail, command: action, danger: true)
  }
  func testMinute() {
    let when = Date.now.addingTimeInterval(60).millis
    var action = GroupCommand.change("add", pair)
    action.title = t("One-minute test", "Prueba de un minuto")
    action.at = when
    action.zone = TimeZone.current.identifier
    action.days = 0
    action.others = 12
    review = GroupReview(
      title: t("Test both phones?", "¿Probar ambos?"),
      detail: pair.bothTimes(when) + "\n\n"
        + t(
          "Keep Bridge open on both phones. This is a real one-time alarm. If you wait more than one minute, start again.",
          "Mantén Bridge abierta en ambos. Es una alarma real de una sola vez. Si tardas más de un minuto, empieza de nuevo."
        ), command: action)
  }
}
