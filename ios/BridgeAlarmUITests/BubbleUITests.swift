import XCTest

@MainActor final class BubbleUITests: XCTestCase {
  func testPreviewAndFrequency() throws {
    #if !targetEnvironment(simulator)
      throw XCTSkip("Use a disposable iPhone simulator.")
    #else
      guard
        ProcessInfo.processInfo.environment["SIMULATOR_DEVICE_NAME"]?.hasPrefix("BridgeAlarmBeta") == true
      else {
        throw XCTSkip("Use a new BridgeAlarmBeta simulator for this settings test.")
      }
      let app = XCUIApplication()
      continueAfterFailure = false
      app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
      func openForm() {
        app.launch()
        XCTAssertTrue(app.tabBars.buttons["Settings"].waitForExistence(timeout: 20))
        app.tabBars.buttons["Settings"].tap()
        XCTAssertTrue(app.buttons["Bubble reminder"].waitForExistence(timeout: 5))
        app.buttons["Bubble reminder"].tap()
      }
      func snap(_ title: String) {
        let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        shot.name = title
        shot.lifetime = .keepAlways
        add(shot)
      }
      openForm()
      let phrase = app.textFields["reminder"]
      XCTAssertTrue(phrase.waitForExistence(timeout: 8))
      let message = "Relax your shoulders"
      if phrase.value as? String != message {
        phrase.coordinate(withNormalizedOffset: CGVector(dx: 0.99, dy: 0.5)).tap()
        let saved = phrase.value as? String ?? ""
        let count = saved == phrase.placeholderValue ? 0 : saved.count
        phrase.typeText(
          String(repeating: XCUIKeyboardKey.delete.rawValue, count: count) + message + "\n")
      }
      XCTAssertEqual(phrase.value as? String, message)
      app.buttons["testBubble"].tap()
      XCTAssertTrue(app.staticTexts["Bubble preview"].waitForExistence(timeout: 5))
      XCTAssertTrue(app.staticTexts["Relax your shoulders"].exists)
      app.buttons["Replay"].tap()
      snap("Test before saving")
      app.buttons["endBubbleTest"].tap()
      XCTAssertTrue(app.buttons["Fixed"].waitForExistence(timeout: 5))
      app.buttons["Fixed"].tap()
      let gap = app.textFields["everyMinutes"]
      XCTAssertTrue(gap.waitForExistence(timeout: 5))
      gap.coordinate(withNormalizedOffset: CGVector(dx: 0.99, dy: 0.5)).tap()
      let digits = (gap.value as? String ?? "").count
      gap.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: digits) + "15")
      XCTAssertEqual(gap.value as? String, "15")
      snap("Fixed")
      app.buttons["saveBubble"].tap()
      app.terminate()
      openForm()
      XCTAssertTrue(gap.waitForExistence(timeout: 5))
      XCTAssertEqual(gap.value as? String, "15")
      XCTAssertEqual(phrase.value as? String, "Relax your shoulders")
      app.buttons["Random"].tap()
      XCTAssertTrue(app.textFields["minMinutes"].waitForExistence(timeout: 4))
      XCTAssertTrue(app.textFields["maxMinutes"].exists)
      snap("Random")
      let enabled = app.switches["Show reminders"].firstMatch
      if enabled.value as? String != "1" {
        enabled.coordinate(withNormalizedOffset: CGVector(dx: 0.93, dy: 0.5)).tap()
      }
      app.buttons["saveBubble"].tap()
      let pause = app.buttons["Pause reminders"]
      XCTAssertTrue(pause.waitForExistence(timeout: 5))
      XCTAssertTrue(app.staticTexts["Random · 30–60 min"].exists)
      pause.tap()
      XCTAssertTrue(pause.waitForNonExistence(timeout: 5))
    #endif
  }
}
