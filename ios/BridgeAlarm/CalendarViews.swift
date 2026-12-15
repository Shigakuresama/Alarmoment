import EventKit
import SwiftUI

struct CalendarHome: View {
  @Environment(Bridge.self) var bridge
  @State private var selection = 0
  @State private var editing: SourceRule?
  @State private var details: Wake?
  @State private var detach: SourceRule?
  @State private var showList = false
  private var agenda: [Wake] { bridge.scheduled.filter { $0.origin == .calendar } }
  private var available: [EKCalendar] {
    bridge.calendars.filter { source in
      !bridge.book.sources.contains(where: { $0.id == source.calendarIdentifier })
    }
  }
  var body: some View {
    NavigationStack {
      Shelf {
        Picker(t("View", "Vista"), selection: $selection) {
          Text(t("Categories", "Categorías")).tag(0)
          Text(t("Agenda", "Agenda")).tag(1)
        }.pickerStyle(.segmented)
        if !bridge.access {
          Tile {
            Badge(style: Style(name: ""))
            Text(t("Choose what wakes you", "Elige qué te despierta")).font(.title2.bold())
            Text(
              t(
                "iPhone asks for full calendar access to read events. Bridge only checks calendars you choose and never edits events.",
                "El iPhone pide acceso total para leer tus eventos. Bridge solo revisa los calendarios que elijas y nunca modifica las citas."
              ))
            Button(t("Choose calendars", "Elegir calendarios")) {
              Task { await bridge.requestCalendars() }
            }
            .buttonStyle(Primary()).accessibilityIdentifier("chooseCalendars")
            if EKEventStore.authorizationStatus(for: .event) == .denied {
              SettingsLinkButton()
            }
          }
        }
        if selection == 0 {
          ForEach(bridge.book.sources) { source in category(source) }
          if bridge.access {
            if available.isEmpty && bridge.book.sources.isEmpty {
              Tile {
                Text(
                  t(
                    "Add a calendar in the Calendar app first.",
                    "Añade primero un calendario en la app Calendario."))
              }
            } else if !available.isEmpty {
              Tile {
                DisclosureGroup(
                  isExpanded: Binding(
                    get: { showList || bridge.book.sources.isEmpty }, set: { showList = $0 })
                ) {
                  ForEach(available, id: \.calendarIdentifier) { item in
                    Button {
                      editing = SourceRule(
                        id: item.calendarIdentifier,
                        style: Style(name: String(item.title.prefix(28))))
                    } label: {
                      HStack {
                        Image(systemName: "plus.circle").imageScale(.large)
                        VStack(alignment: .leading) {
                          Text(item.title).font(.headline)
                          Text(item.source.title).font(.subheadline).foregroundStyle(.secondary)
                        }
                        Spacer()
                      }.padding(.vertical, 8).contentShape(Rectangle())
                    }.accessibilityIdentifier("connect-" + item.title)
                  }
                } label: {
                  Label(
                    t("Connect a calendar", "Conectar calendario"),
                    systemImage: "calendar.badge.plus"
                  ).font(.headline)
                }
              }
            }
            Text(
              t(
                "Checks the next 45 days while Bridge is open. All-day events are skipped.",
                "Revisa los próximos 45 días al abrir Bridge. Se omiten los eventos de todo el día."
              )
            )
            .foregroundStyle(.secondary).font(.footnote).padding(.horizontal, 8)
          }
        } else {
          if agenda.isEmpty {
            Tile {
              Text(t("No upcoming calendar alarms", "No hay alarmas de calendario pendientes"))
            }
          }
          ForEach(agenda) { row in
            Button {
              details = row
            } label: {
              Tile {
                HStack(spacing: 14) {
                  Badge(style: bridge.style(row))
                  VStack(alignment: .leading, spacing: 4) {
                    Text(row.name).font(.headline)
                    Text(bridge.style(row).name).font(.subheadline).foregroundStyle(.secondary)
                    Text(row.next.withDay).font(.headline.monospacedDigit()).foregroundStyle(
                      Color.bridge)
                  }
                  Spacer()
                  Image(systemName: "chevron.right").foregroundStyle(.secondary)
                }
              }
            }.buttonStyle(.plain)
          }
        }
      }.navigationTitle(t("Calendars", "Calendarios"))
        .refreshable { await bridge.scan() }
        .toolbar {
          if bridge.access {
            Button(t("Check calendars", "Revisar calendarios"), systemImage: "arrow.clockwise") {
              Task { await bridge.scan() }
            }
          }
        }
        .sheet(item: $editing) { source in SourceEditor(rule: source) }
        .sheet(item: $details) { row in WhyTime(row: row) }
        .alert(
          t("Disconnect calendar?", "¿Desconectar calendario?"),
          isPresented: Binding(get: { detach != nil }, set: { if !$0 { detach = nil } }),
          presenting: detach
        ) { item in
          Button(t("Disconnect", "Desconectar"), role: .destructive) {
            do { try bridge.detach(item.id) } catch { bridge.fail(error) }
          }
          Button(t("Cancel", "Cancelar"), role: .cancel) {}
        } message: { item in
          let count = bridge.book.alarms.filter { $0.source == item.id && $0.enabled }.count
          Text(
            t(
              "Remove \(count) local alarms for \(item.style.name)? Your events will stay in Calendar.",
              "¿Quitar \(count) alarmas de \(item.style.name)? Las citas se conservarán en Calendario."
            ))
        }
    }
  }
  @ViewBuilder private func category(_ source: SourceRule) -> some View {
    let calendar = bridge.calendars.first { $0.calendarIdentifier == source.id }
    let rows = agenda.filter { $0.source == source.id }
    Tile {
      HStack(spacing: 12) {
        Badge(style: source.style)
        VStack(alignment: .leading, spacing: 3) {
          Text(source.style.name).font(.title3.bold())
          if let calendar {
            Text(calendar.title + " · " + calendar.source.title).font(.subheadline).foregroundStyle(
              .secondary)
          } else {
            Text(t("Unavailable · Last times kept", "Sin acceso · Se conservan las horas")).font(
              .subheadline)
          }
        }
        Spacer()
        Menu {
          Button(t("Disconnect", "Desconectar"), systemImage: "minus.circle", role: .destructive) {
            detach = source
          }
        } label: {
          Image(systemName: "ellipsis").frame(width: 44, height: 44)
        }.accessibilityLabel(t("Calendar actions", "Opciones"))
      }
      Text(source.detail + " · \(rows.count) " + t("scheduled", "programadas")).font(.subheadline)
      if let next = rows.first { Text(next.next.withDay + " · " + next.name).font(.headline) }
      Button(t("Category and rules", "Categoría y reglas")) { editing = source }.disabled(
        calendar == nil
      )
      .frame(minHeight: 40)
    }
  }
}

struct SourceEditor: View {
  @Environment(Bridge.self) var bridge
  @Environment(\.dismiss) var dismiss
  @Environment(\.accessibilityReduceMotion) var reduced
  @State var rule: SourceRule
  @State private var matches: [Appointment]?
  @State private var reviewing: Revision?
  @State private var issue: String?
  @State private var sample = ""
  @FocusState private var writing: Bool

  private var valid: Bool {
    rule.style.name.clean.usable(28) && (rule.all || (rule.prefix?.clean.usable(40) ?? true))
  }
  private var final: SourceRule {
    var saved = rule
    saved.style.name = rule.style.name.clean
    saved.prefix = rule.prefix?.clean
    if saved.all, saved.prefix?.isEmpty == true { saved.prefix = nil }
    return saved
  }
  var body: some View {
    let impact = bridge.preview(final, matches ?? [])
    NavigationStack {
      Form {
        Section(t("Category", "Categoría")) {
          HStack {
            Badge(style: rule.style)
            TextField(t("Name", "Nombre"), text: $rule.style.name).focused($writing)
              .accessibilityIdentifier("categoryName")
          }
          if !rule.style.name.clean.usable(28) {
            Text(
              t("Choose a name of up to 28 characters.", "Elige un nombre de hasta 28 caracteres.")
            ).font(.footnote)
          }
          palette
        }
        Section(t("Create alarms for", "Crear alarmas para")) {
          Picker(t("Which events", "Qué eventos"), selection: $rule.all) {
            Text(t("Prefix", "Prefijo")).tag(false)
            Text(t("All timed", "Con hora")).tag(true)
          }.pickerStyle(.segmented)
          if !rule.all {
            TextField(
              t("Type a prefix", "Escribe un prefijo"),
              text: Binding(get: { rule.prefix ?? "" }, set: { rule.prefix = $0 })
            )
            .focused($writing).autocorrectionDisabled().accessibilityIdentifier("prefix")
            if rule.prefix == nil {
              Text(t("Using Bridge Alarm or Alarma Reto.", "Usando Bridge Alarm o Alarma Reto."))
                .font(.footnote)
            } else {
              if rule.prefix?.clean.usable(40) != true {
                Text(
                  t(
                    "Type 1–40 characters or restore defaults.",
                    "Usa de 1 a 40 caracteres o restaura los originales.")
                ).font(.subheadline)
              }
              Button(t("Use defaults", "Restaurar originales")) { rule.prefix = nil }
            }
            TextField(t("Try an event title", "Probar título"), text: $sample).focused($writing)
              .autocorrectionDisabled()
            let example =
              sample.isEmpty
              ? (rule.prefix?.clean ?? "Bridge Alarm") + t(": Design review", ": Revisar diseño")
              : sample
            Label(
              example,
              systemImage: final.accepts(example) ? "checkmark.circle.fill" : "xmark.circle"
            ).font(.subheadline)
              .foregroundStyle(final.accepts(example) ? Color.bridge : Color.secondary)
          }
          Picker(t("Notice", "Anticipación"), selection: $rule.lead) {
            ForEach([0, 5, 10, 15, 30, 60], id: \.self) { value in
              Text(value == 0 ? t("At start", "Al inicio") : "\(value) min").tag(value)
            }
          }
        }
        if valid, matches != nil {
          Section(t("Next 45 days", "Próximos 45 días")) {
            Text(impact.summary).font(.headline).accessibilityIdentifier("impact")
            ForEach(impact.matches.prefix(3)) { row in
              VStack(alignment: .leading) {
                Text(row.name)
                Text(row.time.withDay).font(.subheadline).foregroundStyle(.secondary)
              }
            }
          }
        }
      }.navigationTitle(t("Category and rules", "Categoría y reglas"))
        .navigationBarTitleDisplayMode(.inline)
        .scrollDismissesKeyboard(.interactively)
        .toolbar {
          ToolbarItem(placement: .cancellationAction) {
            Button(t("Cancel", "Cancelar")) { dismiss() }
          }
          ToolbarItem(placement: .confirmationAction) {
            Button(t("Review", "Revisar")) {
              writing = false
              reviewing = impact
            }
            .disabled(!valid || matches == nil || bridge.busy).accessibilityIdentifier("reviewRule")
          }
          ToolbarItemGroup(placement: .keyboard) {
            Spacer()
            Button(t("Done", "Listo")) { writing = false }
          }
        }
        .task { load() }
        .sheet(item: $reviewing) { review in
          NavigationStack {
            List {
              Section(final.style.name) {
                Text(final.detail)
                Text(review.summary).font(.headline)
              }
              reviewed(review.add, t("Add", "Añadir"))
              reviewed(review.change, t("Update", "Actualizar"))
              reviewed(review.remove, t("Remove", "Quitar"))
              Section {
                Button(t("Confirm on this iPhone", "Confirmar en este iPhone")) {
                  Task {
                    do {
                      try await bridge.connect(final, review: review)
                      reviewing = nil
                      dismiss()
                    } catch {
                      reviewing = nil
                      issue = error.localizedDescription
                      load()
                    }
                  }
                }.disabled(bridge.busy).accessibilityIdentifier("confirmRule")
              } footer: {
                Text(t("This won’t edit your calendar events.", "Tus eventos no se modificarán."))
              }
            }.navigationTitle(t("Review changes", "Revisar cambios")).navigationBarTitleDisplayMode(
              .inline
            )
            .toolbar { Button(t("Cancel", "Cancelar")) { reviewing = nil }.disabled(bridge.busy) }
            .interactiveDismissDisabled(bridge.busy)
          }
        }
        .alert(
          t("Check calendar", "Revisa el calendario"),
          isPresented: Binding(get: { issue != nil }, set: { if !$0 { issue = nil } })
        ) {
          Button(t("Close", "Cerrar")) {}
        } message: {
          Text(issue ?? "")
        }
    }
  }
  @ViewBuilder func reviewed(_ rows: [Wake], _ name: String) -> some View {
    if !rows.isEmpty {
      Section(name) {
        ForEach(rows) { row in
          VStack(alignment: .leading) {
            Text(row.name)
            Text(row.time.withDay).font(.subheadline)
          }
        }
      }
    }
  }
  var palette: some View {
    LazyVGrid(columns: [GridItem(.adaptive(minimum: 44), spacing: 6)], spacing: 8) {
      ForEach(Style.palette.indices, id: \.self) { i in
        Button {
          rule.style.tint = i
        } label: {
          Circle().fill(Style.palette[i].1).frame(width: 40, height: 40)
            .overlay {
              if rule.style.tint == i { Image(systemName: "checkmark").foregroundStyle(Color.sea) }
            }
            .frame(width: 44, height: 44)
        }.buttonStyle(.plain).accessibilityLabel(Style.palette[i].0)
          .accessibilityAddTraits(rule.style.tint == i ? .isSelected : [])
      }
      ForEach(Style.symbols.indices, id: \.self) { i in
        let item = Style.symbols[i]
        Button {
          rule.style.symbol = item
        } label: {
          Image(systemName: item).frame(width: 44, height: 44)
            .foregroundStyle(rule.style.symbol == item ? Color.sea : Color.primary)
            .background(rule.style.symbol == item ? rule.style.color : Color.clear, in: .circle)
        }.buttonStyle(.plain).accessibilityLabel(Style.names[i]).accessibilityIdentifier(
          item + "Icon"
        )
        .accessibilityAddTraits(rule.style.symbol == item ? .isSelected : [])
      }
    }.animation(reduced ? nil : .easeOut(duration: 0.12), value: rule.style)
  }
  func load() {
    do { matches = try bridge.appointments(rule.id) } catch {
      issue = error.localizedDescription
      matches = nil
    }
  }
}

extension Revision: Identifiable {
  var id: String { summary }
}
