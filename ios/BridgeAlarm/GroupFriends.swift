import SwiftUI

extension CheckIn {
  var status: String {
    switch state {
    case "accepted": t("Accepted", "Aceptado")
    case "pending": t("Waiting for consent", "Esperando aceptación")
    case "declined": t("Declined", "Rechazado")
    case "cancelled": t("Cancelled", "Cancelado")
    case "confirmed": t("Friend confirmed", "Confirmado por tu amigo")
    case "backup": t("Backup used", "Se usó la alternativa")
    case "skipped": t("Skipped", "Omitido")
    default: t("Expired", "Vencido")
    }
  }
}
struct Friends: View {
  @Environment(\.scenePhase) var phase
  @Environment(GroupSync.self) var sync
  @Environment(Bridge.self) var bridge
  let pair: Pair
  let me: String
  @State private var creating = false
  @State private var review: GroupReview?
  @State private var due: Wake?
  var body: some View {
    Tile {
      Label(t("Friend check-ins", "Retos con amigo"), systemImage: "person.badge.key")
        .font(.headline)
      Text(
        t(
          "Only the requester’s phone rings. Each check-in requires separate consent.",
          "Solo sonará el teléfono del solicitante. Cada reto requiere una aceptación aparte.")
      ).font(.subheadline)
      Button(t("Ask for a friend code", "Pedir código a un amigo")) { creating = true }
        .accessibilityIdentifier("friend")
      ForEach(pair.checks.reversed()) { check in
        Divider()
        checkInfo(check)
      }
    }
    .sheet(isPresented: $creating) { GroupAlarmEditor(pair, me: me, friend: true) }
    .sheet(item: $review) { item in ConfirmGroup(review: item) }
    .sheet(item: $due) { row in CheckInView(wake: row) }
  }
  @ViewBuilder func checkInfo(_ item: CheckIn) -> some View {
    let mine = item.by == me
    let now = Date.now.millis
    let other = pair.other(me)
    Text(item.title + " · " + item.at.date.withDay).font(.headline)
    Text(item.status + " · @" + other).font(.subheadline)
    if item.state == "pending" && !mine {
      Button(t("Agree to help", "Aceptar ayudar")) {
        decide(
          item, "acceptCheck", t("Help @\(other)?", "¿Ayudar a @\(other)?"),
          t(
            "Open Groups at the alarm time to give your friend a single-use code. They can use a backup or an immediate safety stop.",
            "Abre Grupos a la hora de la alarma para darle un código de un solo uso. Puede usar una frase de respaldo o salir de inmediato."
          ))
      }.buttonStyle(Primary()).accessibilityIdentifier("acceptCheck")
      Button(t("Decline", "Rechazar")) {
        decide(
          item, "declineCheck", t("Decline this request?", "¿Rechazar esta solicitud?"),
          t("No check-in alarm will ring.", "No sonará la alarma del reto."))
      }
    }
    if item.state == "accepted" && !mine && !sync.notifications {
      Button(t("Enable check-in alerts", "Activar avisos de retos")) {
        Task { await sync.alerts() }
      }
    }
    if item.due(now) {
      if mine {
        if let row = bridge.book.alarms.first(where: { $0.origin == .friend && $0.key == item.id })
        {
          Button(t("Complete check-in", "Completar reto")) { due = row }.buttonStyle(Primary())
        }
      } else {
        if item.asked {
          Text(t("I’m awake. Please send my code.", "Ya desperté. Envíame mi código."))
        }
        if let pin = item.code, phase == .active, !sync.offline {
          Text(pin).font(.title.monospacedDigit().bold()).tracking(4).privacySensitive()
          if !item.sent {
            Button(t("Send code", "Enviar código")) {
              decide(
                item, "sendCode", t("Share this code?", "¿Compartir este código?"),
                t(
                  "Only @\(other) can use it for this check-in.",
                  "Solo @\(other) lo podrá usar para este reto."))
            }.buttonStyle(Primary()).accessibilityIdentifier("sendCode")
          } else {
            Text(t("Code shared", "Código enviado"))
          }
        } else {
          Text(t("Reconnect to get the code.", "Vuelve a conectarte para obtener el código."))
        }
      }
    }
    if (item.state == "pending" && mine) || (item.state == "accepted" && (!mine || now < item.at)) {
      Button(t("Cancel check-in", "Cancelar reto"), role: .destructive) {
        decide(
          item, "cancelCheck", t("Cancel this check-in?", "¿Cancelar este reto?"),
          t("This ends this code request for both people.", "Se anula la solicitud para ambos."))
      }
    }
  }
  func decide(_ item: CheckIn, _ kind: String, _ title: String, _ detail: String) {
    var command = GroupCommand.change(kind, pair)
    command.check = item.id
    review = GroupReview(
      title: title, detail: "\(pair.people)\n\(item.title) · \(item.at.date.withDay)\n\n\(detail)",
      command: command)
  }
}

struct CheckInView: View {
  @Environment(\.scenePhase) var phase
  @Environment(GroupSync.self) var sync
  @Environment(Bridge.self) var bridge
  @Environment(\.dismiss) var dismiss
  let wake: Wake
  @State private var answer = ""
  @State private var phrase = ""
  @State private var review: GroupReview?
  var group: Pair? { sync.view?.groups.first(where: { $0.id == wake.source }) }
  var check: CheckIn? { group?.checks.first(where: { $0.id == wake.key }) }
  var body: some View {
    NavigationStack {
      Shelf {
        Tile {
          Text(check?.title ?? wake.name).font(.title2.bold())
          Text(
            t(
              "iPhone can stop the sound separately. Complete the check-in here.",
              "El iPhone puede silenciar la alarma por separado. Completa aquí el reto.")
          ).font(.subheadline)
          Button(t("Safety stop · Skip", "Salir ahora · Omitir"), role: .destructive) {
            sync.finish(wake, skip: true)
            dismiss()
          }.frame(minHeight: 44)
        }
        if let item = check, let pair = group, item.state == "accepted" {
          Tile {
            Text("@" + pair.other(item.by)).font(.headline)
            if !item.asked && !item.sent {
              Button(t("Ask for my code", "Pedir mi código")) {
                var command = GroupCommand.change("askCode", pair)
                command.check = item.id
                review = GroupReview(
                  title: t("Ask @\(pair.other(item.by))?", "¿Pedir a @\(pair.other(item.by))?"),
                  detail: t("I’m awake. Please send my code.", "Ya desperté. Envíame mi código."),
                  command: command)
              }
            } else if !item.sent {
              Text(t("Message sent", "Mensaje enviado"))
            }
            if let code = item.code, phase == .active, !sync.offline, item.due(Date.now.millis) {
              Text(code).font(.title.monospacedDigit().bold()).tracking(5).privacySensitive()
            }
            SecureField(t("Six-digit code", "Código de seis dígitos"), text: $answer)
              .textFieldStyle(.roundedBorder).keyboardType(.numberPad)
            Button(t("Verify code", "Verificar código")) {
              var action = GroupCommand.change("verifyCode", pair)
              action.check = item.id
              action.code = answer.clean
              answer = ""
              Task {
                if await sync.change(action) {
                  if bridge.active[wake.activeID] == .alerting { bridge.stop(wake.activeID) }
                  bridge.complete(wake, skipped: false)
                  dismiss()
                }
              }
            }.buttonStyle(Primary()).disabled(
              sync.busy || (item.remaining ?? 5) == 0
                || answer.clean.range(of: "^[0-9]{6}$", options: .regularExpression) == nil)
            Text(t("One use · 30 minutes · Five attempts", "Un uso · 30 minutos · Cinco intentos"))
              .font(.footnote)
            if let problem = sync.problem { Text(problem) }
            if sync.offline {
              Text(
                t("Reconnect to verify the code.", "Vuelve a conectarte para verificar el código."))
            }
          }
        }
        Tile {
          TimelineView(.periodic(from: .now, by: 1)) { clock in
            let remaining = Int(
              (wake.time.addingTimeInterval(120).timeIntervalSince(clock.date)).rounded(.up))
            if remaining > 0 {
              Text(
                t(
                  "Backup available in \(remaining) seconds",
                  "Frase alternativa en \(remaining) segundos"))
            } else {
              Text(wake.phrase).bold()
              TextField(t("Backup phrase", "Frase alternativa"), text: $phrase).textFieldStyle(
                .roundedBorder)
              Button(t("Use backup", "Usar frase alternativa")) {
                sync.finish(wake, skip: false)
                dismiss()
              }.disabled(phrase.clean != wake.phrase)
            }
          }
        }
      }.navigationTitle(t("Friend check-in", "Reto con amigo")).navigationBarTitleDisplayMode(
        .inline
      )
      .toolbar { Button(t("Back", "Volver")) { dismiss() } }
      .sheet(item: $review) { choice in ConfirmGroup(review: choice) }
    }.task {
      while !Task.isCancelled {
        await sync.refresh()
        try? await Task.sleep(for: .seconds(4))
      }
    }
    .onChange(of: check?.state) { if check?.state != "accepted" { dismiss() } }
  }
}
