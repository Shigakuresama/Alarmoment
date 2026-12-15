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
            Text(bridge.book.reminders.cadence.description).foregroundStyle(.secondary)
            if let target = bridge.book.reminders.planned {
              LabeledContent(t("Next", "Siguiente")) { Text(target, style: .time) }
            }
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
  @State private var random: Bool
  @State private var every: String
  @State private var minimum: String
  @State private var maximum: String
  @FocusState private var editing: Bool

  init(original: Reminder) {
    _item = State(initialValue: original)
    _random = State(initialValue: original.cadence.random)
    _every = State(initialValue: String(original.cadence.every))
    _minimum = State(initialValue: String(original.cadence.minimum))
    _maximum = State(initialValue: String(original.cadence.maximum))
  }

  private var cadence: ReminderTiming {
    ReminderTiming(
      random: random, every: random ? item.cadence.every : Int(every) ?? 0,
      minimum: random ? Int(minimum) ?? 0 : item.cadence.minimum,
      maximum: random ? Int(maximum) ?? 0 : item.cadence.maximum)
  }

  private func minuteField(_ title: String, _ value: Binding<String>, _ id: String) -> some View {
    HStack {
      Text(title)
      Spacer()
      TextField("1–1440", text: value)
        .keyboardType(.numberPad).multilineTextAlignment(.trailing).focused($editing)
        .accessibilityLabel(title).accessibilityIdentifier(id)
      Text("min").foregroundStyle(.secondary)
    }
  }

  private var frequency: some View {
    Section {
      Picker(t("Frequency", "Frecuencia"), selection: $random) {
        Text(t("Fixed", "Fija")).tag(false)
        Text(t("Random", "Aleatoria")).tag(true)
      }.pickerStyle(.segmented)
      if random {
        minuteField(t("Minimum", "Mínimo"), $minimum, "minMinutes")
        minuteField(t("Maximum", "Máximo"), $maximum, "maxMinutes")
      } else {
        minuteField(t("Every", "Cada"), $every, "everyMinutes")
      }
    } header: {
      Text(t("Frequency", "Frecuencia"))
    } footer: {
      if cadence.valid {
        Text(cadence.description)
      } else {
        Text(
          t(
            "Enter 1–1440 minutes. A random maximum must be greater than its minimum.",
            "Usa de 1 a 1440 minutos. El máximo aleatorio debe ser mayor que el mínimo.")
        )
        .foregroundStyle(.red)
      }
    }
  }

  var body: some View {
    Form {
      Section {
        Toggle(t("Show reminders", "Mostrar recordatorios"), isOn: $item.enabled)
        TextField(t("Reminder phrase", "Frase para recordar"), text: $item.text)
          .autocorrectionDisabled().accessibilityIdentifier("reminder")
        Button {
          editing = false
          play = true
        } label: {
          Label(t("Test bubble", "Probar burbuja"), systemImage: "play.circle")
        }.accessibilityIdentifier("testBubble")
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
      }
      frequency
      Section {
        hour(t("From", "Desde"), $item.from)
        hour(t("Until", "Hasta"), $item.until)
      } footer: {
        Text(
          t(
            "Matching hours allow the whole day. Missed reminders are skipped.",
            "Horas iguales permiten todo el día. Se omiten los avisos perdidos."
          ))
      }
    }.navigationTitle(t("Bubble reminder", "Recordatorio flotante")).navigationBarTitleDisplayMode(
      .inline
    )
    .toolbar {
      Button(t("Save", "Guardar")) {
        var change = item
        change.text = item.text.clean
        let original = bridge.book.reminders
        change.timing = cadence
        if !change.enabled {
          change.planned = nil
        } else if !original.enabled || original.cadence != cadence || original.from != change.from
          || original.until != change.until || (change.planned ?? .distantPast) <= .now
        {
          change.planned = change.next(after: .now)
        }
        bridge.book.reminders = change
        do {
          try bridge.persist()
          dismiss()
        } catch {
          bridge.book.reminders = original
          bridge.fail(error)
        }
      }.disabled(!cadence.valid || (item.enabled && !item.text.clean.usable(80)))
        .accessibilityIdentifier("saveBubble")
    }
    .scrollDismissesKeyboard(.interactively)
    .fullScreenCover(isPresented: $play) {
      ReminderPreview(item: item)
    }
  }
  @ViewBuilder func hour(_ name: String, _ value: Binding<Int>) -> some View {
    Picker(name, selection: value) {
      ForEach(0..<24, id: \.self) { h in Text(String(format: "%02d:00", h)).tag(h) }
    }
  }
}

struct ReminderPreview: View {
  let item: Reminder
  @Environment(\.dismiss) var dismiss
  @State private var replay = 0
  var phrase: Reminder {
    var sample = item
    if !sample.text.clean.usable(80) { sample.text = t("Take a stretch", "Estírate un poco") }
    return sample
  }
  var body: some View {
    VStack(spacing: 16) {
      Text(t("Bubble preview", "Vista previa")).font(.title2.bold())
      Text(t("Test only · Schedule unchanged", "Solo prueba · Sin cambiar el horario"))
        .font(.subheadline).foregroundStyle(.secondary)
      ZStack {
        LinearGradient(
          colors: [
            Color(red: 0.06, green: 0.24, blue: 0.32),
            Color(red: 0.16, green: 0.38, blue: 0.40), Color.sea, Color.sea,
          ],
          startPoint: .top, endPoint: .bottom)
        Canvas { context, size in
          for i in 1...54 {
            let x = size.width * CGFloat(i * 53 % 101) / 101
            let y = size.height * CGFloat(i * i * 11 % 79) / 110
            let r = CGFloat(1 + i % 2)
            context.fill(
              Path(ellipseIn: CGRect(x: x, y: y, width: r, height: r)),
              with: .color(.white.opacity(0.55)))
          }
        }
        VStack(spacing: 0) {
          Spacer(minLength: 0)
          Image("Horizon").resizable().scaledToFit().accessibilityHidden(true)
        }
        Bubble(text: phrase, preview: true) {}.id(replay)
      }.clipShape(RoundedRectangle(cornerRadius: 30)).padding(.horizontal, 16)
      HStack {
        Button(t("Replay", "Repetir")) { replay += 1 }.buttonStyle(.bordered)
        Button(t("Done", "Listo")) { dismiss() }.buttonStyle(.borderedProminent)
          .accessibilityIdentifier("endBubbleTest")
      }.controlSize(.large)
    }.padding(.vertical, 22)
  }
}

struct Bubble: View {
  let text: Reminder
  var preview = false
  let finish: () -> Void
  @Environment(\.accessibilityReduceMotion) var reduced
  @State private var position: CGFloat = -1
  private func offset(height: CGFloat) -> CGFloat {
    if reduced || text.motion == 2 { return 0 }
    return position * max(0, height * 0.5 - 80) * (text.motion == 1 ? -1 : 1)
  }

  var body: some View {
    GeometryReader { frame in
      Text(text.text.clean).font(
        .system(
          .headline, design: text.font == 1 ? .serif : text.font == 2 ? .monospaced : .rounded)
      )
      .multilineTextAlignment(.center)
      .foregroundStyle(Color.white).padding(.horizontal, 22).padding(.vertical, 16)
      .background(Color.sea.opacity(text.opacity), in: RoundedRectangle(cornerRadius: 25))
      .overlay(RoundedRectangle(cornerRadius: 25).stroke(.white.opacity(0.36)))
      .shadow(color: .black.opacity(0.12), radius: 8, y: 5)
      .padding(.horizontal, 32).frame(maxWidth: .infinity, maxHeight: .infinity)
      .offset(y: offset(height: frame.size.height))
      .accessibilityAddTraits(.isStaticText)
      .task {
        let moving = !reduced && text.motion != 2
        withAnimation(moving ? .linear(duration: 8) : nil) { position = 1 }
        do { try await Task.sleep(for: .seconds(8)) } catch { return }
        if preview {
          withAnimation(moving ? .easeInOut(duration: 1.5) : nil) { position = 0 }
        } else {
          finish()
        }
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

  func showIfDue(now: Date = .now, canShow: Bool = true) -> Bool {
    var item = book.reminders
    let eligible = canShow && pending.isEmpty && !active.values.contains(.alerting) && !busy
    let show = item.advance(at: now, eligible: eligible)
    if item == book.reminders { return false }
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
      // Opening the app must not replay reminders missed while inactive.
      _ = bridge.showIfDue(canShow: false)
      while !Task.isCancelled {
        do { try await Task.sleep(for: .seconds(2)) } catch { return }
        guard phase == .active else { return }
        if bridge.showIfDue() { play = true }
      }
    }
  }
}
