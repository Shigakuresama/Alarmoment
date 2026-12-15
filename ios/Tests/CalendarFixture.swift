// A separate, simulator-only fixture app. Never linked into Bridge Alarm.
#if targetEnvironment(simulator)
  import SwiftUI
  import EventKit

  @main
  struct CalendarFixture: App {
    @State var result = "Preparing an offline calendar"
    var body: some Scene {
      WindowGroup {
        Text(result).task {
          do { result = try makeEvents() } catch { result = error.localizedDescription }
          try? result.write(
            to: URL.documentsDirectory.appending(
              path: (ProcessInfo.processInfo.environment["FIXTURE_MARKER"] ?? "fixture") + ".txt"),
            atomically: true, encoding: .utf8)
        }
      }
    }
    @MainActor func makeEvents() throws -> String {
      let env = ProcessInfo.processInfo.environment
      guard env["SIMULATOR_DEVICE_NAME"]?.hasPrefix("BridgeAlarmBeta") == true,
        EKEventStore.authorizationStatus(for: .event) == .fullAccess
      else { return "Use a new BridgeAlarmBeta simulator with local event access." }
      let store = EKEventStore()
      guard let source = store.sources.first(where: { $0.sourceType == .local }) else {
        return "No local calendar source"
      }
      let label = "Studio · Bridge fixture"
      let cal = Calendar.current
      let base = cal.startOfDay(for: Date.now).addingTimeInterval(86400 + 8 * 3600)
      if let existing = store.calendars(for: .event).first(where: {
        $0.title == label && $0.source.sourceIdentifier == source.sourceIdentifier
      }) {
        let filter = store.predicateForEvents(
          withStart: .now, end: base.addingTimeInterval(48 * 3600), calendars: [existing])
        let list = store.events(matching: filter)
        if env["FIXTURE_ACTION"] == "move",
          let event = list.first(where: { $0.title == "Focus: Design review" })
        {
          let start = base.addingTimeInterval(5400)
          event.startDate = start
          event.endDate = start.addingTimeInterval(1800)
          try store.save(event, span: .thisEvent, commit: true)
          return "Moved Studio design review to 09:30"
        }
        if env["FIXTURE_ACTION"] == "cancel",
          let event = list.first(where: { $0.title == "Focus: Prepare proposal" })
        {
          try store.remove(event, span: .thisEvent, commit: true)
          return "Cancelled Studio proposal"
        }
        return "Existing fixtures \(list.count)"
      }
      let calendar = EKCalendar(for: .event, eventStore: store)
      calendar.title = label
      calendar.source = source
      try store.saveCalendar(calendar, commit: true)
      let titles = [
        "Focus: Design review", "Bridge Alarm: Daily briefing", "Focus: Prepare proposal",
        "Bridge Alarm: Team meeting", "Alarma Reto: Resumen", "Focusing today", "Team Focus",
        "Focus: All day",
      ]
      for (i, title) in titles.enumerated() {
        let event = EKEvent(eventStore: store)
        event.calendar = calendar
        event.title = title
        let start = base.addingTimeInterval(Double(i) * 3600)
        event.startDate = start
        event.endDate = start.addingTimeInterval(1800)
        event.isAllDay = i == titles.count - 1
        try store.save(event, span: .thisEvent, commit: false)
      }
      try store.commit()
      return "Created \(titles.count) offline events"
    }
  }
#endif
