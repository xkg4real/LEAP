import XCTest

@MainActor
final class LaunchUITests: XCTestCase {
    /// 긴 장면과 짧은 장면 모두 끝난 뒤에 누름이 가로막히지 않는다.
    func testOpeningHandsControlToTabs() {
        for length in ["full", "short"] {
            let app = XCUIApplication()
            app.launchArguments = ["-sample", "-launch", length]
            app.launch()
            let spaces = app.tabBars.buttons["공간"].firstMatch
            XCTAssertTrue(spaces.waitForExistence(timeout: 8))
            spaces.tap()
            XCTAssertTrue(app.staticTexts["나의 공간"].firstMatch.waitForExistence(timeout: 8))
            app.terminate()
        }
    }
}
