#if DEBUG && targetEnvironment(simulator)
  import AlarmKit
  import Foundation

  // Test the host's actual AlarmKit registry without playing an unexpected sound.
  // Available only in a debug build on a specifically named disposable simulator.
  extension Bridge {
    func checkClockIfRequested() async {
      guard ProcessInfo.processInfo.arguments.contains("--verify-clock"),
        ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.hasPrefix("BridgeAlarmBeta")
          == true
      else { return }
      var lines: [String] = []
      let result = URL.documentsDirectory.appending(path: "clock-check.txt")
      func check(_ value: Bool, _ title: String) throws {
        lines.append((value ? "PASS " : "FAIL ") + title)
        if !value { throw BridgeIssue.unavailable }
      }
      do {
        refresh()
        let before = try AlarmManager.shared.alarms
        try check(authorized, "AlarmKit access")
        let armed = book.alarms.filter { $0.enabled }
        try check(
          Set(before.map(\.id)) == Set(armed.map(\.activeID)), "No orphan or missing alarms")
        for row in armed {
          guard let current = before.first(where: { $0.id == row.activeID }),
            case .fixed(let date) = current.schedule
          else { continue }
          try check(
            abs(date.timeIntervalSince(row.next)) < 1,
            "System matches \(row.origin.rawValue) at \(date.shortTime)")
        }
        var wake = Wake(
          label: "Simulator test", time: Date.now.addingTimeInterval(10800), mode: .fixed,
          phrase: "On time")
        defer {
          if let original = book.alarms.first(where: { $0.id == wake.id }) { try? delete(original) }
        }
        try await save(wake)
        try check(try PhoneClock.read()[wake.id] == .scheduled, "One time alarm accepted")
        wake.time = wake.time.addingTimeInterval(600)
        try await save(wake)
        let moved = try AlarmManager.shared.alarms.filter { $0.id == wake.id }
        guard case .fixed(let next) = moved.first?.schedule else { throw BridgeIssue.unavailable }
        try check(
          moved.count == 1 && abs(next.timeIntervalSince(wake.time)) < 1,
          "Edit changes the only system entry")
        _ = try await SnoozeBridgeAlarm(wake.id).perform()
        guard let snoozed = book.alarms.first(where: { $0.id == wake.id }),
          let child = snoozed.snoozeID
        else { throw BridgeIssue.unavailable }
        let timers = try PhoneClock.read()
        try check(
          timers[wake.id] == nil && timers[child] == .scheduled
            && abs(snoozed.next.timeIntervalSinceNow - 300) < 5,
          "Snooze intent schedules only a five-minute child")
        _ = try await StopBridgeAlarm(child).perform()
        try check(try PhoneClock.read()[child] == nil, "Ending snooze cancels its system entry")
        try check(
          pending.contains(where: {
            $0.id == wake.id && $0.phrase == "On time" && $0.finished == nil
          }), "Stop leaves the phrase unfinished")
        complete(wake, skipped: false)
        try check(
          !pending.contains(where: { $0.id == wake.id }), "Answer clears the pending challenge")
        try delete(wake)
        wake.cycle = .weekdays
        wake.time = Cycle.weekdays.next(time: wake.time)
        try await save(wake)
        let series = try AlarmManager.shared.alarms.first { $0.id == wake.id }
        if case .relative(let spec) = series?.schedule, case .weekly(let days) = spec.repeats {
          try check(
            Set(days) == Set(Cycle.weekdays.weekdays), "Repeating series contains Monday to Friday")
        } else {
          throw BridgeIssue.unavailable
        }
        try delete(wake)
        try check(
          Set(try PhoneClock.read().keys) == Set(before.map(\.id)), "All test schedules removed")
      } catch { lines.append("FAIL \(error.localizedDescription)") }
      try? (lines.joined(separator: "\n") + "\n").write(
        to: result, atomically: true, encoding: .utf8)
    }
  }
#endif
