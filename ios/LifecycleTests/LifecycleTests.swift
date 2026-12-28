import XCTest

/// Opens the app as a widget tap does, leaves it and comes back. The figures and the server are those of `-AIGlancesDemo`
/// (debug builds only), which sends nothing over the network.
@MainActor
final class LifecycleTests: XCTestCase {
    private let app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() async throws {
        continueAfterFailure = false
        app.launchArguments = ["-AIGlancesDemo"]
    }

    override func tearDown() async throws {
        guard let run = testRun, run.failureCount > 0 else { return }
        for (name, element) in [("app", app), ("springboard", springboard)] where element.state != .notRunning {
            let attachment = XCTAttachment(string: element.debugDescription)
            attachment.name = "\(name)-elements"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
        let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        screenshot.name = "failure"
        screenshot.lifetime = .keepAlways
        add(screenshot)
    }

    /// Cold launch from a widget link: the app is terminated, then opened through the system URL handler.
    func testColdLaunchByLink() {
        app.launchArguments = ["-AIGlancesDemo", "-AIGlancesDemoStays"]
        app.launch()
        find(app.buttons["Refresh"])
        app.terminate()
        XCTAssertEqual(app.state, .notRunning)

        XCUIDevice.shared.system.open(URL(string: "aiglances://provider/copilot")!)
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 20))
        assertCopilotIsConnected()
        app.buttons["Close"].tap()
        XCTAssertTrue(app.navigationBars["GitHub Copilot"].waitForNonExistence(timeout: 10))
        find(app.buttons["Refresh"])
        XCTAssertFalse(app.buttons["Close"].exists)
    }

    /// Warm launch from a link while in the background, switching to another provider while a sheet is open,
    /// and returning from the background without losing or doubling the sheet.
    func testWarmLaunchAndBackgroundReturn() {
        app.launch()
        find(app.buttons["Refresh"])
        leave()

        XCUIDevice.shared.system.open(URL(string: "aiglances://provider/claude")!)
        find(app.navigationBars["Claude"])
        leave()

        XCUIDevice.shared.system.open(URL(string: "aiglances://provider/copilot")!)
        assertCopilotIsConnected()
        XCTAssertFalse(app.navigationBars["Claude"].exists)
        leave()

        app.activate()
        assertCopilotIsConnected()
        app.buttons["Close"].tap()
        XCTAssertTrue(app.navigationBars["GitHub Copilot"].waitForNonExistence(timeout: 10))
        find(app.buttons["Refresh"])
        XCTAssertFalse(app.buttons["Close"].exists)
    }

    /// The server's QR code holds the token and must disappear once the app goes to the background.
    func testTheServersCodeIsGoneAfterLeavingTheApp() {
        app.launch()
        find(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '192.168.1.20'")).firstMatch).tap()
        let share = app.buttons["Share with another phone"]
        find(share).tap()
        let code = app.images.matching(NSPredicate(format: "label BEGINSWITH 'QR code'")).firstMatch
        find(code)
        leave()

        app.activate()
        XCTAssertTrue(code.waitForNonExistence(timeout: 5))
        find(share)
        XCTAssertFalse(code.exists)
    }

    private func assertCopilotIsConnected() {
        find(app.navigationBars["GitHub Copilot"])
        XCTAssertEqual(find(app.textFields["Monthly allowance"]).value as? String, "7000")
        XCTAssertFalse(app.buttons["Connect"].exists, "It asks for a key")
    }

    private func leave() {
        XCUIDevice.shared.press(.home)
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 10) || app.state == .runningBackgroundSuspended)
    }

    @discardableResult
    private func find(_ element: XCUIElement) -> XCUIElement {
        XCTAssertTrue(element.waitForExistence(timeout: 20), "\(element) isn't there")
        return element
    }
}
