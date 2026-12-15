import XCTest

final class BridgeAlarmUITests: XCTestCase {
  @MainActor
  private func launch(_ arguments: [String] = []) throws -> XCUIApplication {
    #if !targetEnvironment(simulator)
      throw XCTSkip("Use a disposable iPhone simulator.")
    #else
      continueAfterFailure = false
      let app = XCUIApplication()
      app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"] + arguments
      app.launch()
      XCTAssertTrue(app.buttons["newAlarm"].waitForExistence(timeout: 20))
      return app
    #endif
  }
  @MainActor
  private func capture(_ name: String) {
    let image = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    image.name = name
    image.lifetime = .keepAlways
    add(image)
  }
  @MainActor
  private func allow(_ names: [String]) {
    let spring = XCUIApplication(bundleIdentifier: "com.apple.springboard")
    let popup = spring.alerts.firstMatch
    if popup.waitForExistence(timeout: 5) {
      capture("iPhone permission")
      for title in names where popup.buttons[title].exists {
        popup.buttons[title].tap()
        return
      }
    }
  }
  @MainActor
  func testAlarm() throws {
    let app = try launch()
    app.buttons["newAlarm"].tap()
    let label = app.textFields["label"]
    XCTAssertTrue(label.waitForExistence(timeout: 6))
    label.tap()
    label.typeText("Call Mom\n")
    XCTAssertTrue(app.staticTexts["Time to call my mom"].waitForExistence(timeout: 6))
    capture("Smart")
    app.buttons["Fixed"].tap()
    XCTAssertFalse(app.buttons["save"].isEnabled)
    let phrase = app.textFields["phrase"]
    phrase.tap()
    phrase.typeText("  Passport, wallet, keys  \n")
    XCTAssertTrue(app.staticTexts["Passport, wallet, keys"].waitForExistence(timeout: 4))
    capture("Fixed")
    app.buttons["practice"].tap()
    let reply = app.textFields["reply"]
    XCTAssertTrue(reply.waitForExistence(timeout: 4))
    reply.tap()
    reply.typeText("Passport, wallet, keys")
    app.buttons["check"].tap()
    XCTAssertTrue(app.staticTexts["That’s right"].waitForExistence(timeout: 6))
    capture("Practice")
    app.buttons["endPractice"].tap()
    app.buttons["save"].tap()
    allow(["Allow", "Allow Alarms", "OK"])
    XCTAssertTrue(app.staticTexts["Scheduled"].waitForExistence(timeout: 12))
    capture("AlarmKit")
    app.terminate()
    app.launch()
    XCTAssertTrue(app.staticTexts["Scheduled"].waitForExistence(timeout: 12))
    let card = app.buttons.matching(
      NSPredicate(format: "identifier BEGINSWITH 'wake-' AND label CONTAINS 'Call Mom'")
    ).firstMatch
    XCTAssertTrue(card.waitForExistence(timeout: 4))
    capture("Reopened")
    card.tap()
    XCTAssertTrue(app.staticTexts["Passport, wallet, keys"].waitForExistence(timeout: 4))
    app.buttons["Cancel"].tap()
  }
  @MainActor
  func testAlarmSettings() throws {
    let app = try launch()
    app.tabBars.buttons["Settings"].tap()
    app.buttons["Open iPhone Settings"].tap()
    let settings = XCUIApplication(bundleIdentifier: "com.apple.Preferences")
    XCTAssertTrue(settings.wait(for: .runningForeground, timeout: 10))
    if !settings.navigationBars["Bridge Alarm"].waitForExistence(timeout: 4)
      && !settings.staticTexts["Bridge Alarm"].exists
    {
      capture("Opened Settings")
      let apps = settings.staticTexts["Apps"]
      if !apps.exists || !apps.isHittable { settings.swipeUp() }
      if apps.waitForExistence(timeout: 4) {
        apps.tap()
        let option = settings.staticTexts["Bridge Alarm"]
        if option.waitForExistence(timeout: 6) { option.tap() }
      }
    }
    let alarm = settings.switches.matching(NSPredicate(format: "label CONTAINS[c] 'Alarm'"))
      .firstMatch
    let found = alarm.waitForExistence(timeout: 6)
    capture("Access controls")
    XCTAssertTrue(found)
    if alarm.value as? String == "0" {
      print("Selected alarm setting", alarm.frame)
      alarm.coordinate(withNormalizedOffset: CGVector(dx: 0.91, dy: 0.5)).tap()
    }
    let changed =
      XCTWaiter.wait(
        for: [
          XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == '1'"), object: alarm)
        ], timeout: 6) == .completed
    capture("Alarm access")
    XCTAssertTrue(changed)
    app.activate()
    XCTAssertTrue(app.buttons["Open iPhone Settings"].waitForExistence(timeout: 5))
  }
  @MainActor
  func testCustomCalendar() throws {
    let app = try launch()
    app.tabBars.buttons["Calendars"].tap()
    let fixture = app.buttons["connect-Studio · Bridge fixture"]
    try XCTSkipUnless(
      fixture.waitForExistence(timeout: 6),
      "Run Tests/fixture.sh on a fresh BridgeAlarmBeta simulator")
    fixture.tap()
    let name = app.textFields["categoryName"]
    XCTAssertTrue(name.waitForExistence(timeout: 6))
    name.tap()
    name.typeText(
      String(repeating: XCUIKeyboardKey.delete.rawValue, count: "Studio · Bridge fixture".count)
        + "Projects\n")
    app.buttons["leafIcon"].tap()
    capture("Category")
    app.buttons["reviewRule"].tap()
    XCTAssertTrue(app.staticTexts["Add 3 · Remove 0 · Update 0"].waitForExistence(timeout: 6))
    app.buttons["confirmRule"].tap()
    let rules = app.buttons["Category and rules"]
    XCTAssertTrue(rules.waitForExistence(timeout: 10))
    XCTAssertTrue(app.staticTexts["Projects"].exists)
    rules.tap()
    let prefix = app.textFields["prefix"]
    XCTAssertTrue(prefix.waitForExistence(timeout: 8))
    prefix.tap()
    prefix.typeText("Focus\n")
    app.swipeUp()
    XCTAssertTrue(app.staticTexts["Add 2 · Remove 3 · Update 0"].waitForExistence(timeout: 6))
    capture("Prefix")
    app.buttons["reviewRule"].tap()
    XCTAssertTrue(app.staticTexts["Add 2 · Remove 3 · Update 0"].waitForExistence(timeout: 6))
    capture("Rule confirmation")
    app.navigationBars["Review changes"].buttons["Cancel"].tap()
    XCTAssertTrue(app.buttons["reviewRule"].waitForExistence(timeout: 4))
    app.buttons["reviewRule"].tap()
    let confirm = app.buttons["confirmRule"]
    XCTAssertTrue(confirm.waitForExistence(timeout: 5))
    if !confirm.isHittable { app.swipeUp() }
    confirm.tap()
    XCTAssertTrue(rules.waitForExistence(timeout: 10))
    XCTAssertTrue(app.staticTexts["Focus · 2 scheduled"].exists)
    capture("Connected")
    app.buttons["Agenda"].tap()
    let design = app.buttons.matching(NSPredicate(format: "label CONTAINS 'Design review'"))
      .firstMatch
    XCTAssertTrue(design.waitForExistence(timeout: 6))
    capture("Agenda")
    app.terminate()
    app.launch()
    XCTAssertTrue(app.staticTexts["Scheduled"].waitForExistence(timeout: 10))
    app.tabBars.buttons["Calendars"].tap()
    XCTAssertTrue(app.staticTexts["Focus · 2 scheduled"].waitForExistence(timeout: 6))
  }
  @MainActor
  func testCalendarPermission() throws {
    let app = try launch()
    app.tabBars.buttons["Calendars"].tap()
    let ask = app.buttons["chooseCalendars"]
    if ask.waitForExistence(timeout: 3) {
      capture("Read only")
      ask.tap()
      allow(["Allow Full Access", "Allow", "OK"])
    }
    XCTAssertTrue(app.buttons["Check calendars"].waitForExistence(timeout: 10))
    capture("Calendar access")
  }
}
