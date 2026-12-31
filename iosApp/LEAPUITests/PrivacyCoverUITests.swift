import XCTest

/// 시뮬레이터에서 임시 기록으로만 공유 상태를 재현한다. 실제 녹화나 미러링을 켜지는 않는다.
@MainActor
final class PrivacyCoverUITests: XCTestCase {
    private func launch(_ screen: String) -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-empty", "-screen", screen, "-simulate-sharing"]
        app.launch()
        return app
    }

    private func shot(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = "flow-privacy-\(name)"
        picture.lifetime = .keepAlways
        add(picture)
    }

    /// 홈으로 나갈 때 공유를 켜고 돌아온다. 이미 켜져 있었다면 계속 가려져 있어야 한다.
    private func share(_ app: XCUIApplication, covering content: XCUIElement, name: String) -> XCUIElement {
        XCUIDevice.shared.press(.home)
        app.activate()
        let notice = app.staticTexts["sharing-notice"].firstMatch
        XCTAssertTrue(notice.waitForExistence(timeout: 8))
        XCTAssertFalse(content.exists)
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        shot(name)
        return notice
    }

    func testSharingKeepsTheDraftAcrossAppSwitches() {
        let app = launch("ask-amount")
        let field = app.textFields["assetAmount"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("500000")
        let entered = field.value as? String
        XCTAssertEqual(entered, "500,000")
        shot("before")
        _ = share(app, covering: field, name: "editing")
        let notice = share(app, covering: field, name: "return")
        notice.tap()
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        XCTAssertEqual(field.value as? String, entered)
        field.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 8))
        shot("resumed")
    }

    func testSharingCoversTheConfirmationAndLeavesItOpen() {
        let app = launch("data")
        let erase = app.buttons["모든 기록 지우기"].firstMatch
        XCTAssertTrue(erase.waitForExistence(timeout: 8))
        if !erase.isHittable { app.swipeUp() }
        erase.tap()
        let cancel = app.alerts.buttons["취소"].firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: 8))
        let notice = share(app, covering: cancel, name: "confirmation")
        notice.tap()
        XCTAssertTrue(cancel.waitForExistence(timeout: 8))
        shot("confirmation-resumed")
        cancel.tap()
        XCTAssertTrue(cancel.waitForNonExistence(timeout: 8))
    }
}
