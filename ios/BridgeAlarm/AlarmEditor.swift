import SwiftUI

struct AlarmEditor: View {
  let existing: Wake?
  @Environment(\.dismiss) var dismiss
  @Environment(Bridge.self) var bridge
  @Environment(\.accessibilityReduceMotion) var reduced
  @State private var label: String
  @State private var time: Date
  @State private var cycle: Cycle
  @State private var mode: AnswerMode
  @State private var fixed: String
  @State private var practice = false
  @State private var removing = false
  @State private var issue: String?
  @FocusState private var writing: Bool
  init(existing: Wake?) {
    self.existing = existing
    _label = State(initialValue: existing?.label ?? "")
    _time = State(
      initialValue: existing?.time ?? Calendar.current.date(
        bySettingHour: 7, minute: 0, second: 0, of: .now) ?? Date.now)
    _cycle = State(initialValue: existing?.cycle ?? .once)
    _mode = State(initialValue: existing?.mode ?? .smart)
    _fixed = State(initialValue: existing?.mode == .fixed ? existing?.phrase ?? "" : "")
  }
  private var answer: String? { mode.phrase(label: label, custom: fixed, existing: existing) }
  var body: some View {
    NavigationStack {
      Form {
        Section {
          TextField(t("Alarm label", "Nombre de alarma"), text: $label)
            .focused($writing).accessibilityIdentifier("label").onSubmit { writing = false }
          if !label.clean.isEmpty && !label.clean.usable(64) {
            Text(
              t("Use a short label, up to 64 characters.", "Usa un nombre de hasta 64 caracteres.")
            ).font(.footnote)
          }
          DatePicker(t("Time", "Hora"), selection: $time, displayedComponents: .hourAndMinute)
          Picker(t("Repeat", "Repetir"), selection: $cycle) {
            ForEach(Cycle.allCases) { item in Text(item.name).tag(item) }
          }
        } footer: {
          Label(cycle.next(time: time).withDay, systemImage: "alarm")
        }
        Section {
          Picker(t("Answer", "Respuesta"), selection: $mode) {
            ForEach(AnswerMode.allCases) { item in Text(item.title).tag(item) }
          }
          .pickerStyle(.segmented).listRowInsets(.horizontal, 8).accessibilityIdentifier("mode")
          if mode == .fixed {
            TextField(t("Your phrase", "Tu frase"), text: $fixed).focused($writing)
              .textInputAutocapitalization(.never).autocorrectionDisabled()
              .accessibilityIdentifier("phrase").onSubmit { writing = false }
          }
          if let answer {
            VStack(alignment: .leading, spacing: 8) {
              Text(t("You’ll type", "Escribirás")).font(.subheadline)
              Text(answer).font(.title3.weight(.semibold)).accessibilityIdentifier("answer")
              Button {
                writing = false
                practice = true
              } label: {
                Label(t("Practice silently", "Practicar en silencio"), systemImage: "play.circle")
              }
              .buttonStyle(.borderless).foregroundStyle(Color.sea).frame(minHeight: 42)
              .accessibilityIdentifier("practice")
            }.foregroundStyle(Color.sea).padding(.vertical, 6)
              .listRowBackground(Color.foam)
          } else {
            Text(
              t(
                "Enter a visible phrase of up to 60 characters.",
                "Escribe una frase visible de hasta 60 caracteres.")
            ).font(.subheadline)
          }
        } header: {
          Text(t("Phrase challenge", "Reto de frase"))
        } footer: {
          VStack(alignment: .leading, spacing: 8) {
            Text(
              mode == .smart
                ? t(
                  "Suggested from the label on this phone.",
                  "Sugerida en este teléfono a partir del nombre.")
                : mode == .fixed
                  ? t(
                    "These words stay the same if you rename the alarm.",
                    "Las palabras se conservan si cambias el nombre.")
                  : t(
                    "A neutral phrase keeps the topic private.", "Una frase neutra oculta el tema.")
            )
            Text(
              t(
                "Stop the sound on your iPhone, then open Bridge to finish the phrase. The lock screen only shows Bridge Alarm.",
                "Detén el sonido en tu iPhone y abre Bridge para completar la frase. La pantalla bloqueada solo muestra Bridge Alarm."
              ))
          }
        }
        if existing != nil {
          Section {
            Button(t("Delete alarm", "Eliminar alarma"), role: .destructive) { removing = true }
              .accessibilityIdentifier("deleteAlarm")
          }
        }
      }.scrollDismissesKeyboard(.interactively).navigationTitle(
        existing == nil ? t("New alarm", "Nueva alarma") : t("Edit alarm", "Editar alarma")
      )
      .navigationBarTitleDisplayMode(.inline)
      .animation(reduced ? nil : .easeOut(duration: 0.12), value: mode)
      .toolbar {
        ToolbarItem(placement: .cancellationAction) {
          Button(t("Cancel", "Cancelar")) { dismiss() }
        }
        ToolbarItem(placement: .confirmationAction) {
          Button(t("Save", "Guardar")) { save() }.disabled(
            answer == nil || bridge.busy || !(label.clean.isEmpty || label.clean.usable(64))
          )
          .accessibilityIdentifier("save")
        }
        ToolbarItemGroup(placement: .keyboard) {
          Spacer()
          Button(t("Done", "Listo")) { writing = false }
        }
      }
      .interactiveDismissDisabled(bridge.busy)
      .sheet(isPresented: $practice) { if let answer { AnswerView(phrase: answer, wake: nil) } }
      .alert(t("Delete this alarm?", "¿Eliminar esta alarma?"), isPresented: $removing) {
        Button(t("Delete", "Eliminar"), role: .destructive) {
          if let existing {
            do {
              try bridge.delete(existing)
              dismiss()
            } catch { issue = error.localizedDescription }
          }
        }
        Button(t("Cancel", "Cancelar"), role: .cancel) {}
      }
      .alert(
        t("Unable to save", "No se pudo guardar"),
        isPresented: Binding(get: { issue != nil }, set: { if !$0 { issue = nil } })
      ) {
        if issue == BridgeIssue.denied.localizedDescription { SettingsLinkButton() }
        Button(t("Close", "Cerrar"), role: .cancel) {}
      } message: {
        Text(issue ?? "")
      }
    }
  }
  func save() {
    guard let answer else { return }
    var row = existing ?? Wake(label: label.clean, time: time, phrase: answer)
    row.label = label.clean
    row.phrase = answer
    row.time = cycle.next(time: time)
    row.cycle = cycle
    row.mode = mode
    row.enabled = true
    let saved = row
    Task {
      do {
        try await bridge.save(saved)
        dismiss()
      } catch { issue = (error as? BridgeIssue ?? .unavailable).localizedDescription }
    }
  }
}

struct AnswerView: View {
  let phrase: String
  let wake: Wake?
  @Environment(Bridge.self) var bridge
  @Environment(\.dismiss) var dismiss
  @State private var input = ""
  @State private var succeeded = false
  @FocusState private var writing: Bool
  var matches: Bool { input.clean == phrase }
  var body: some View {
    NavigationStack {
      Shelf {
        Tile {
          Label(
            wake == nil
              ? t("Silent practice", "Práctica en silencio")
              : t("Finish the phrase", "Completa la frase"), systemImage: "text.bubble"
          ).foregroundStyle(Color.bridge)
          Text(phrase).font(.title2.bold())
          if succeeded {
            Label(t("That’s right", "Correcto"), systemImage: "checkmark.circle.fill").font(
              .headline
            ).foregroundStyle(Color.bridge)
          } else {
            TextField(t("Type the words above", "Escribe la frase"), text: $input)
              .textFieldStyle(.roundedBorder).autocorrectionDisabled().textInputAutocapitalization(
                .never
              )
              .focused($writing).onSubmit { submit() }.accessibilityIdentifier("reply")
            Button(t("Check phrase", "Comprobar frase")) { submit() }.buttonStyle(Primary())
              .disabled(!matches).opacity(matches ? 1 : 0.48).accessibilityIdentifier("check")
          }
        }
        if let wake, !succeeded {
          Button(t("Skip this challenge", "Omitir reto"), role: .destructive) {
            bridge.complete(wake, skipped: true)
            dismiss()
          }.padding()
        }
      }.toolbar { Button(t("Done", "Listo")) { dismiss() }.accessibilityIdentifier("endPractice") }
        .onAppear { writing = true }
    }
  }
  func submit() {
    guard matches else { return }
    if let wake { bridge.complete(wake, skipped: false) }
    succeeded = true
    writing = false
  }
}
