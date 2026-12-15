import XCTest

// Ordered cross-platform lab. Use only with the disposable local server and
// Android AVD in the test guide. No network is needed beyond loopback.
@MainActor final class GroupUITests: XCTestCase {
  let app = XCUIApplication()
  func launch() throws {
    #if !targetEnvironment(simulator)
      throw XCTSkip("Local simulator only.")
    #else
      guard
        ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.hasPrefix("BridgeAlarmBeta")
          == true
      else { throw XCTSkip("Use a disposable BridgeAlarmBeta simulator.") }
      continueAfterFailure = false
      app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
      app.launch()
      XCTAssertTrue(app.buttons["newAlarm"].waitForExistence(timeout: 30))
      app.tabBars.buttons["Groups"].tap()
    #endif
  }
  func snap(_ name: String) {
    let s = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
    s.name = name
    s.lifetime = .keepAlways
    add(s)
  }
  func tap(_ id: String, seconds: TimeInterval = 10) {
    let element = app.buttons[id].firstMatch
    XCTAssertTrue(element.waitForExistence(timeout: seconds), id)
    if !element.isHittable { app.swipeUp() }
    element.tap()
  }
  func type(_ key: String, _ value: String) {
    let text = app.textFields[key]
    XCTAssertTrue(text.waitForExistence(timeout: 10))
    text.tap()
    text.typeText(value + "\n")
  }
  func group() {
    tap("pair-Morning crew", seconds: 24)
  }
  func testAccount() throws {
    try launch()
    if app.textFields["username"].waitForExistence(timeout: 5) {
      snap("iPhone sign up")
      type("username", "rio")
      let field = app.secureTextFields["password"]
      field.tap()
      field.typeText("Disposable test login 593\n")
      tap("enter")
      XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 5))
      app.alerts.buttons["Confirm"].tap()
    }
    XCTAssertTrue(app.buttons["invite"].waitForExistence(timeout: 20))
    snap("iPhone groups")
  }
  func testInvite() throws {
    try launch()
    if !app.buttons["pair-Morning crew"].waitForExistence(timeout: 3) {
      tap("invite")
      type("groupName", "Morning crew")
      type("guest", "alex")
      snap("iPhone rights")
      tap("review")
      XCTAssertTrue(app.buttons["confirmChange"].waitForExistence(timeout: 6))
      snap("iPhone invite")
      tap("confirmChange")
    }
    XCTAssertTrue(app.buttons["pair-Morning crew"].waitForExistence(timeout: 15))
    snap("iPhone invited")
  }
  func testSchedule() throws {
    try launch()
    group()
    XCTAssertTrue(app.staticTexts["Walk the dog"].firstMatch.waitForExistence(timeout: 15))
    XCTAssertTrue(app.staticTexts["Scheduled on both"].firstMatch.waitForExistence(timeout: 20))
    snap("iPhone both")
    app.tabBars.buttons["Alarms"].tap()
    let label = app.buttons.containing(NSPredicate(format: "label CONTAINS 'Walk the dog'"))
      .firstMatch
    if !label.isHittable { app.swipeUp() }
    snap("iPhone shared home")
  }
  func testNewAlarm() throws {
    try launch()
    group()
    if !app.staticTexts["Sunrise walk"].firstMatch.waitForExistence(timeout: 2) {
      tap("sharedAdd")
      type("groupLabel", "Sunrise walk")
      tap("review")
      XCTAssertTrue(app.buttons["confirmChange"].waitForExistence(timeout: 6))
      snap("iPhone add")
      tap("cancelChange")
      tap("review")
      tap("confirmChange")
    }
    XCTAssertTrue(app.staticTexts["Sunrise walk"].firstMatch.waitForExistence(timeout: 10))
  }
  func testShare() throws {
    try launch()
    group()
    tap("share")
    tap("preview-Projects")
    XCTAssertTrue(app.buttons["confirmChange"].waitForExistence(timeout: 6))
    snap("iPhone calendar review")
    tap("confirmChange")
    XCTAssertTrue(app.buttons["disconnect"].firstMatch.waitForExistence(timeout: 14))
    app.swipeUp()
    snap("iPhone shared calendar")
  }
  func testRemove() throws {
    try launch()
    group()
    scrollTo("remove-Sunrise walk")
    tap("remove-Sunrise walk")
    snap("iPhone delete")
    tap("confirmChange")
    XCTAssertTrue(app.staticTexts["Sunrise walk"].firstMatch.waitForNonExistence(timeout: 15))
  }
  func scrollTo(_ id: String) {
    for _ in 0..<4 {
      if app.buttons[id].firstMatch.isHittable { return }
      app.swipeUp()
    }
  }
  func testAlerts() throws {
    try launch()
    if app.buttons["notify"].waitForExistence(timeout: 4) {
      tap("notify")
      let alert = XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch
      if alert.waitForExistence(timeout: 8) {
        snap("iPhone alerts")
        if alert.buttons["Allow"].exists { alert.buttons["Allow"].tap() }
      }
    }
    XCTAssertTrue(app.buttons["notify"].waitForNonExistence(timeout: 10))
  }
  func testHelp() throws {
    try launch()
    group()
    scrollTo("acceptCheck")
    snap("iPhone helper ask")
    tap("acceptCheck")
    XCTAssertTrue(app.buttons["confirmChange"].waitForExistence(timeout: 6))
    snap("iPhone helper confirm")
    tap("confirmChange")
    XCTAssertTrue(app.buttons["acceptCheck"].waitForNonExistence(timeout: 10))
    XCTAssertTrue(app.buttons["Cancel check-in"].waitForExistence(timeout: 12))
    snap("iPhone helper agreed")
  }
  func testReply() throws {
    try launch()
    group()
    scrollTo("sendCode")
    tap("sendCode")
    tap("confirmChange")
    XCTAssertTrue(app.staticTexts["Code shared"].waitForExistence(timeout: 12))
  }
  func testLeave() throws {
    try launch()
    group()
    scrollTo("leave")
    tap("leave")
    tap("confirmChange")
    XCTAssertTrue(app.buttons["invite"].waitForExistence(timeout: 14))
    XCTAssertFalse(app.buttons["pair-Morning crew"].exists)
    snap("iPhone left")
  }
}
