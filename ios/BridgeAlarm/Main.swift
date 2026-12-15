import AlarmKit
import EventKit
import SwiftUI

@main
struct BridgeAlarmApp: App {
  @State private var bridge = Bridge.shared
  @State private var sharing = GroupSync.shared
  var body: some Scene {
    WindowGroup {
      Root().environment(bridge).environment(sharing).tint(Color.bridge)
    }
  }
}

struct Root: View {
  @Environment(Bridge.self) var bridge
  @Environment(\.scenePhase) var phase
  @Environment(GroupSync.self) var sharing
  @State private var choice = 0
  @State private var firstPass = true
  var body: some View {
    @Bindable var model = bridge
    TabView(selection: $choice) {
      Tab(t("Alarms", "Alarmas"), systemImage: "alarm", value: 0) { Home() }
      Tab(t("Calendars", "Calendarios"), systemImage: "calendar", value: 1) { CalendarHome() }
      Tab(t("Groups", "Grupos"), systemImage: "person.2", value: 3) { GroupsHome() }.badge(
        sharing.view?.waiting ?? 0)
      Tab(t("Settings", "Ajustes"), systemImage: "slider.horizontal.3", value: 2) { Preferences() }
    }.onChange(of: sharing.routed, initial: true) {
      if sharing.routed > 0 { choice = 3 }
    }.task(id: "\(choice)-\(phase == .active)") {
      guard phase == .active else { return }
      while !Task.isCancelled {
        await sharing.refresh()
        try? await Task.sleep(for: .seconds(choice == 3 ? 5 : 16))
      }
    }.task {
      for await _ in AlarmManager.shared.alarmUpdates {
        if Task.isCancelled { break }
        bridge.refresh()
      }
    }.task(id: phase) {
      guard phase == .active else { return }
      bridge.refresh()
      await bridge.scan()
      #if DEBUG && targetEnvironment(simulator)
        if firstPass { await bridge.checkClockIfRequested() }
      #endif
      firstPass = false
    }.onReceive(NotificationCenter.default.publisher(for: .EKEventStoreChanged)) {
      _ in
      guard phase == .active && !firstPass else { return }
      Task { await bridge.scan() }
    }.alert(
      t("Check your alarms", "Revisa las alarmas"),
      isPresented: Binding(get: { bridge.problem != nil }, set: { if !$0 { bridge.problem = nil } })
    ) {
      Button(t("Close", "Cerrar"), role: .cancel) {}
    } message: {
      Text(bridge.problem ?? "")
    }
    .overlay { Bubbles() }
  }
}

struct Home: View {
  @Environment(Bridge.self) var bridge
  @State private var allDates = false
  @State private var adding = false
  @State private var selected: Wake?
  @State private var challenge: Wake?
  @State private var why: Wake?
  var body: some View {
    NavigationStack {
      Shelf {
        ForEach(bridge.pending) { row in
          Button {
            challenge = row
          } label: {
            Tile {
              Label(
                row.origin == .friend
                  ? t("Complete friend check-in", "Completa el reto con amigo")
                  : t("Finish your phrase", "Completa tu frase"), systemImage: "text.bubble"
              )
              .font(.headline).foregroundStyle(Color.bridge)
              Text(row.name + " · " + (row.pending?.withDay ?? "")).font(.subheadline)
            }
          }.buttonStyle(.plain)
        }
        Sunrise(next: bridge.scheduled.first)
        if bridge.book.alarms.isEmpty {
          Button {
            adding = true
          } label: {
            Label(t("Create an alarm", "Crear alarma"), systemImage: "plus")
          }
          .buttonStyle(Primary())
        } else {
          if !bridge.scheduled.isEmpty {
            Text(t("Scheduled", "Programadas")).font(.title3.bold()).padding(.leading, 4).padding(
              .top, 4)
            let scheduled = bridge.scheduled
            let nextDates = scheduled.nextPerSeries()
            if nextDates.count < scheduled.count {
              Button(
                allDates
                  ? t("Show next date only", "Ver solo la próxima fecha")
                  : t("Show all repeat dates", "Ver todas las repeticiones")
              ) {
                allDates.toggle()
              }.frame(minHeight: 44)
            }
            ForEach(allDates ? scheduled : nextDates) { row in card(row, true) }
          }
          if !bridge.others.isEmpty {
            Text(t("Off or finished", "Inactivas o terminadas")).font(.headline).padding(
              .leading, 4)
            ForEach(bridge.others) { row in card(row, false) }
          }
        }
      }.navigationTitle("Bridge Alarm")
        .toolbar {
          ToolbarItem(placement: .primaryAction) {
            Button(t("New alarm", "Nueva alarma"), systemImage: "plus") { adding = true }
              .accessibilityIdentifier("newAlarm")
          }
        }
        .sheet(isPresented: $adding) { AlarmEditor(existing: nil) }
        .sheet(item: $selected) { AlarmEditor(existing: $0) }
        .sheet(item: $challenge) { row in
          if row.origin == .friend {
            CheckInView(wake: row)
          } else {
            AnswerView(phrase: row.phrase, wake: row)
          }
        }
        .sheet(item: $why) { row in WhyTime(row: row) }
    }
  }
  @ViewBuilder func card(_ row: Wake, _ set: Bool) -> some View {
    let style = bridge.style(row)
    Tile {
      HStack(alignment: .center, spacing: 12) {
        Button {
          if row.origin == .manual && row.snoozeID == nil { selected = row } else { why = row }
        } label: {
          HStack(spacing: 12) {
            Badge(style: style)
            VStack(alignment: .leading, spacing: 3) {
              Text(row.name).font(.headline).multilineTextAlignment(.leading)
              Text(style.name + " · " + (set ? row.next.dayText : row.cycle.name)).font(
                .subheadline
              ).foregroundStyle(.secondary)
              Text(row.next.shortTime).font(.title.bold().monospacedDigit()).minimumScaleFactor(0.8)
            }
            Spacer(minLength: 0)
          }.contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityIdentifier("wake-" + row.id.uuidString)
        if row.origin == .manual && row.snoozeID == nil {
          Toggle(
            row.name,
            isOn: Binding(
              get: { set },
              set: { enabled in
                var changed = row
                changed.enabled = enabled
                if enabled { changed.time = changed.cycle.next(time: changed.time) }
                let change = changed
                Task { do { try await bridge.save(change) } catch { bridge.fail(error) } }
              })
          ).labelsHidden().disabled(bridge.busy || row.pending != nil)
        }
      }
      if row.enabled && !set {
        Label(
          t(
            "No iPhone confirmation. Check access in Settings.",
            "Sin confirmación. Revisa el acceso en Ajustes."),
          systemImage: "exclamationmark.triangle"
        ).font(.subheadline)
      }
      if bridge.active[row.activeID] == .alerting {
        Button(row.local ? t("Stop sound", "Parar sonido") : t("Stop mine", "Parar la mía")) {
          bridge.stop(row.activeID)
          if row.origin == .friend { challenge = row }
        }
        Button(
          row.local
            ? t("Snooze for 5 minutes", "Posponer 5 minutos")
            : t("Snooze mine · 5 min", "Posponer la mía · 5 min")
        ) {
          Task { do { try await bridge.snooze(row.activeID) } catch { bridge.fail(error) } }
        }
      } else if row.snoozeID != nil {
        Button(t("End snooze", "Cancelar pausa")) { bridge.stop(row.activeID) }
      } else if set {
        Button(t("Why this time?", "¿Por qué a esta hora?")) { why = row }.font(
          .subheadline.weight(.semibold)
        ).frame(minHeight: 34)
      }
    }
  }
}

struct WhyTime: View {
  let row: Wake
  @Environment(Bridge.self) var bridge
  @Environment(\.dismiss) var dismiss
  var body: some View {
    NavigationStack {
      List {
        Section(row.name) {
          Label(bridge.style(row).name, systemImage: bridge.style(row).symbol)
          if let start = row.start,
            row.origin == .calendar || (row.origin == .group && row.lead > 0)
          {
            LabeledContent(t("Event", "Evento"), value: start.withDay)
            LabeledContent(t("Notice", "Anticipación"), value: "\(row.lead) min")
            if row.lead > 0 && row.time == start {
              Text(
                t(
                  "The early reminder had passed, so this rings at the start.",
                  "La hora del aviso ya pasó. La alarma sonará al inicio."))
            }
          } else {
            if row.origin == .group,
              let pair = GroupSync.shared.view?.groups.first(where: { $0.id == row.source }),
              let rule = pair.alarms.first(where: { row.key.hasPrefix($0.id + "/") })
            {
              LabeledContent(
                t("Repeat", "Repetir"),
                value: rule.days == 0
                  ? t("Once", "Una vez") : t("See group schedule", "Ver horario del grupo"))
              Text(
                t(
                  "You and your partner stop and snooze independently.",
                  "Cada uno puede detener o posponer la suya."))
            } else {
              LabeledContent(t("Repeat", "Repetir"), value: row.cycle.name)
            }
          }
          LabeledContent(t("Alarm", "Alarma"), value: row.next.withDay)
          Text(TimeZone.current.identifier).foregroundStyle(.secondary)
        }
        if row.origin == .friend {
          Text(
            t(
              "Your helper can share a code when the alarm is due.",
              "Tu amigo puede compartir el código cuando suene."))
        } else {
          Section(t("Your phrase", "Tu frase")) { Text(row.phrase) }
        }
      }.navigationTitle(t("Why this time?", "¿Por qué a esta hora?")).navigationBarTitleDisplayMode(
        .inline
      )
      .toolbar { Button(t("Done", "Listo")) { dismiss() } }
    }.presentationDetents([.medium, .large])
  }
}
