import AlarmKit
import SwiftUI

struct SettingsLinkButton: View {
  @Environment(\.openURL) private var open
  var body: some View {
    Button(t("Open iPhone Settings", "Abrir ajustes del iPhone")) {
      if let url = URL(string: UIApplication.openSettingsURLString) { open(url) }
    }
  }
}

struct Preferences: View {
  @Environment(Bridge.self) var bridge
  var body: some View {
    NavigationStack {
      List {
        Section(t("On this iPhone", "En este iPhone")) {
          LabeledContent(
            t("Alarms", "Alarmas"),
            value: bridge.authorized ? t("Allowed", "Permitidas") : t("Not active", "Sin activar"))
          LabeledContent(
            t("Calendars", "Calendarios"),
            value: bridge.access ? t("Allowed", "Permitidos") : t("Not active", "Sin activar"))
          LabeledContent(
            t("Scheduled in iOS", "Programadas en iOS"), value: "\(bridge.active.count)")
          SettingsLinkButton()
        }
        Section {
          NavigationLink {
            ReminderForm(original: bridge.book.reminders)
          } label: {
            Label(t("Bubble reminder", "Recordatorio flotante"), systemImage: "bubble.left")
          }
          if bridge.book.reminders.enabled {
            Button(t("Pause reminders", "Pausar recordatorios")) { bridge.pauseReminders() }
          }
        } footer: {
          Text(
            t(
              "Only inside Bridge while this screen is active. Reminders never appear over games or other apps.",
              "Solo dentro de Bridge con la pantalla activa. Nunca aparecen sobre juegos ni otras apps."
            ))
        }
        Section(t("Privacy", "Privacidad")) {
          Text(
            t(
              "Groups are optional. Your chosen server receives account names, shared labels, permissions, times, time zones, delivery status and check-in results. Connected calendars share matching times and group-specific IDs. Your event titles and filters stay here.",
              "Los grupos son opcionales. El servidor elegido recibe usuarios, etiquetas compartidas, permisos, horarios, zonas horarias, entregas y resultados. Cada calendario compartido envía horas e identificadores exclusivos del grupo. Títulos y filtros se quedan aquí."
            ))
          Text(
            t(
              "Signing out removes group schedules on this phone. Delete your account in Groups to end sharing. Reports stay on the server for up to 30 days.",
              "Al salir de tu cuenta se eliminan las alarmas compartidas de este teléfono. Borra la cuenta en Grupos para dejar de compartir. Los reportes se conservan hasta 30 días."
            ))
          Text(
            t(
              "Your personal alarms, answers and calendar rules stay on this iPhone. No account is required.",
              "Las alarmas personales, respuestas y reglas se quedan en este iPhone. No necesitas una cuenta."
            ))
          Text(
            t(
              "An iPhone can silence an alarm before you finish. Open Bridge to complete any pending phrase.",
              "El iPhone permite silenciar una alarma antes de terminar. Abre Bridge para completar las frases pendientes."
            ))
        }
      }.navigationTitle(t("Settings", "Ajustes"))
    }
  }
}

struct ReminderForm: View {
  @Environment(Bridge.self) var bridge
  @Environment(\.dismiss) var dismiss
  @State private var item: Reminder
  @State private var play = false
  init(original: Reminder) { _item = State(initialValue: original) }
  var body: some View {
    Form {
      Section {
        Toggle(t("Show reminders", "Mostrar recordatorios"), isOn: $item.enabled)
        TextField(t("Reminder phrase", "Frase para recordar"), text: $item.text)
          .accessibilityIdentifier("reminder")
        if !item.text.clean.usable(80) && item.enabled {
          Text(t("Type 1–80 characters.", "Usa de 1 a 80 caracteres."))
        }
        Picker(t("Font", "Letra"), selection: $item.font) {
          Text(t("Rounded", "Redondeada")).tag(0)
          Text("Serif").tag(1)
          Text(t("Mono", "Monoespaciada")).tag(2)
        }
        VStack(alignment: .leading) {
          Text(
            t("Opacity", "Opacidad") + " · "
              + item.opacity.formatted(.percent.precision(.fractionLength(0))))
          Slider(value: $item.opacity, in: 0.55...1, step: 0.05).accessibilityLabel(
            t("Opacity", "Opacidad"))
        }
        Picker(t("Motion", "Movimiento"), selection: $item.motion) {
          Text(t("From top", "Desde arriba")).tag(0)
          Text(t("From bottom", "Desde abajo")).tag(1)
          Text(t("Still", "Sin movimiento")).tag(2)
        }
        Button(t("Preview", "Vista previa")) { play = true }.disabled(!item.text.clean.usable(80))
      }
      Section {
        hour(t("From", "Desde"), $item.from)
        hour(t("Until", "Hasta"), $item.until)
      } footer: {
        Text(
          t(
            "Up to 3 times a day, 30–60 minutes apart. Matching hours allow the whole day. Missed cues are skipped.",
            "Hasta 3 veces al día, cada 30–60 minutos. Horas iguales permiten todo el día. Se omiten los avisos perdidos."
          ))
      }
    }.navigationTitle(t("Bubble reminder", "Recordatorio flotante")).navigationBarTitleDisplayMode(
      .inline
    )
    .toolbar {
      Button(t("Save", "Guardar")) {
        var change = item
        change.text = item.text.clean
        change.planned =
          change.enabled ? Date.now.addingTimeInterval(Double.random(in: 1800...3600)) : nil
        bridge.book.reminders = change
        do {
          try bridge.persist()
          dismiss()
        } catch { bridge.fail(error) }
      }.disabled(item.enabled && !item.text.clean.usable(80))
    }
    .overlay { if play { Bubble(text: item) { play = false } } }
  }
  @ViewBuilder func hour(_ name: String, _ value: Binding<Int>) -> some View {
    Picker(name, selection: value) {
      ForEach(0..<24, id: \.self) { h in Text(String(format: "%02d:00", h)).tag(h) }
    }
  }
}

struct Bubble: View {
  let text: Reminder
  let finish: () -> Void
  @Environment(\.accessibilityReduceMotion) var reduced
  @State private var settling = false
  var body: some View {
    GeometryReader { frame in
      Text(text.text.clean).font(
        .system(
          .headline, design: text.font == 1 ? .serif : text.font == 2 ? .monospaced : .rounded)
      )
      .multilineTextAlignment(.center)
      .foregroundStyle(Color.white).padding(.horizontal, 22).padding(.vertical, 16)
      .background(Color.sea.opacity(text.opacity), in: RoundedRectangle(cornerRadius: 25))
      .shadow(color: .black.opacity(0.12), radius: 8, y: 5)
      .padding(.horizontal, 32).frame(maxWidth: .infinity, maxHeight: .infinity)
      .offset(
        y: reduced || text.motion == 2 || settling
          ? 0 : frame.size.height * (text.motion == 1 ? 0.37 : -0.37)
      )
      .accessibilityAddTraits(.isStaticText)
      .task {
        withAnimation(reduced ? nil : .easeOut(duration: 0.55)) { settling = true }
        try? await Task.sleep(for: .seconds(5))
        finish()
      }
    }.allowsHitTesting(false)
  }
}

@MainActor extension Bridge {
  func pauseReminders() {
    book.reminders.enabled = false
    book.reminders.planned = nil
    do { try persist() } catch { fail(error) }
  }

  func showIfDue(now: Date = .now) -> Bool {
    var item = book.reminders
    guard item.enabled, let due = item.planned, now >= due else { return false }
    let calendar = Calendar.current
    if !calendar.isDate(item.lastDay, inSameDayAs: now) { item.count = 0 }
    item.planned = now.addingTimeInterval(Double.random(in: 1800...3600))
    let show =
      now.timeIntervalSince(due) < 15 && item.count < 3
      && item.includes(calendar.component(.hour, from: now))
      && pending.isEmpty && !active.values.contains(.alerting) && !busy
    if show {
      item.count += 1
      item.lastDay = now
    }
    book.reminders = item
    do { try persist() } catch {
      fail(error)
      return false
    }
    return show
  }
}

struct Bubbles: View {
  @Environment(Bridge.self) var bridge
  @Environment(\.scenePhase) var phase
  @State private var play = false
  var body: some View {
    ZStack {
      if play && phase == .active && bridge.book.reminders.enabled {
        Bubble(text: bridge.book.reminders) { play = false }
      }
    }.allowsHitTesting(false).task(id: phase) {
      guard phase == .active else {
        play = false
        return
      }
      while !Task.isCancelled {
        do { try await Task.sleep(for: .seconds(8)) } catch { return }
        guard phase == .active else { return }
        if bridge.showIfDue() { play = true }
      }
    }
  }
}
