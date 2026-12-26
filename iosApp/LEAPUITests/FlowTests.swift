import XCTest

/// 실제로 눌러 봐야 아는 흐름만 확인한다. 계산과 저장 규칙은 `shared`와 `LEAPTests`가 확인한다.
@MainActor
final class FlowTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
    }

    private func launch(_ arguments: String...) {
        app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
    }

    private func element(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    private func expect(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element(text).waitForExistence(timeout: 8), "‘\(text)’이(가) 보이지 않아요", file: file, line: line)
    }

    /// 입력 화면 뒤에 같은 이름의 단추가 있을 수 있어, 누를 수 있는 것을 고른다.
    private func tap(_ button: String, file: StaticString = #filePath, line: UInt = #line) {
        tap(app.buttons.matching(identifier: button), button, file, line)
    }

    /// 이름과 금액을 함께 읽는 행을 이름의 일부로 찾아 누른다.
    private func tap(row text: String, file: StaticString = #filePath, line: UInt = #line) {
        tap(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text)), text, file, line)
    }

    private func tap(_ matches: XCUIElementQuery, _ name: String, _ file: StaticString, _ line: UInt) {
        XCTAssertTrue(matches.firstMatch.waitForExistence(timeout: 8), "‘\(name)’ 단추가 없어요", file: file, line: line)
        // 아래에 붙인 단추 뒤에 있으면 사람처럼 화면을 밀어 올려 찾는다.
        for _ in 0..<4 {
            if let target = matches.allElementsBoundByIndex.first(where: \.isHittable) { return target.tap() }
            app.swipeUp()
        }
        XCTFail("‘\(name)’ 단추를 누를 수 없어요", file: file, line: line)
    }

    private func type(_ text: String, into field: String) {
        let target = app.textFields[field].firstMatch
        XCTAssertTrue(target.waitForExistence(timeout: 8), "‘\(field)’ 입력란이 없어요")
        target.tap()
        target.typeText(text)
    }

    private func shot(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }

    func testAddingAndDeletingAnExpense() {
        launch("-empty")
        tap("정기지출 추가")
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 8))
        search.tap()
        search.typeText("넷플")
        tap("넷플릭스")
        let save = app.buttons["지출 저장"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 8))
        XCTAssertFalse(save.isEnabled)

        type("17000", into: "월 금액, 원")
        shot("flow-typing-amount")
        tap("완료")
        type("32", into: "매월 결제일, 일")
        XCTAssertFalse(save.isEnabled)
        tap("완료")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        expect("1일부터 31일 사이의 날짜")
        shot("flow-day-problem")
        // 가운데를 누르면 커서가 숫자 앞으로 가므로 오른쪽 끝을 누른다.
        let day = app.textFields["매월 결제일, 일"].firstMatch
        day.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)).tap()
        day.typeText(XCUIKeyboardKey.delete.rawValue + "1")
        expect("해당 날짜가 없는 달에는")
        save.tap()
        expect("17,000원")

        // 고친 내용은 확인한 뒤에만 버린다.
        app.tabBars.buttons["공간"].firstMatch.tap()
        tap(row: "구독·고정비")
        tap(row: "넷플릭스")
        type("0", into: "월 금액, 원")
        tap("취소")
        tap("버리기")
        expect("17,000원")

        tap(row: "넷플릭스")
        // 가려져 있어도 누를 수 있다고 나와, 뒤가 아니라 앞의 저장 단추가 눌린다.
        XCTAssertTrue(app.buttons["지출 삭제"].firstMatch.waitForExistence(timeout: 8))
        app.swipeUp()
        tap("지출 삭제")
        shot("flow-delete")
        expect("실제 구독이나 자동이체는 유지돼요")
        app.alerts.buttons["삭제"].tap()
        expect("등록한 정기지출이 없어요")
    }

    func testRecordingACancellationAndAnExtraCharge() {
        launch("-empty")
        tap("해지 방법 찾기")
        tap("넷플릭스")
        tap("서비스 직접 결제")
        tap("해지 신청 기록하기")
        let save = app.buttons["기록 저장"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 8))
        XCTAssertFalse(save.isEnabled)
        tap(row: "다음 결제 예정일")
        XCTAssertTrue(app.datePickers.firstMatch.waitForExistence(timeout: 8))
        shot("flow-calendar")
        save.tap()

        // 저장하면 해지 기록 목록으로 간다. 오늘이 예정일이라 바로 확인할 수 있다.
        expect("명세서 확인 필요")
        tap(row: "명세서 확인 필요")
        tap("결제 내역이 있어요")
        tap("문구 복사하기")
        expect("복사했어요")
        tap("문의가 해결됐어요")
        expect("문의를 마쳤어요")
        app.swipeUp()
        tap("기록 삭제")
        app.alerts.buttons["삭제"].tap()
        expect("해지 기록이 없어요")
    }

    func testAskingAQuestion() {
        launch("-sample", "-screen", "assistant")
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "질문")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("넷플릭스 해지 방법 알려줘")
        shot("flow-typing")
        tap("보내기")
        tap("해지 방법 보기")
        expect("어디에서 결제했나요?")
        tap("닫기")
        tap("대화 지우기")
        expect("무엇이 궁금하세요?")
    }

    /// 긴 화면을 끝까지 밀면 마지막 단추가 떠 있는 탭 막대 위로 올라와야 한다.
    func testLongScreensEndAboveTheTabBar() {
        for (screen, last) in [("today", "해지 방법 찾기"), ("expenses", "정기지출 추가"), ("assets", "자산 추가")] {
            launch("-sample", "-screen", screen)
            let button = app.buttons[last].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 8), "\(screen)에 ‘\(last)’ 단추가 없어요")
            for page in 1...3 {
                app.swipeUp()
                shot("flow-\(screen)-\(page)")
            }
            XCTAssertLessThan(button.frame.maxY, app.tabBars.firstMatch.frame.minY, "\(screen)의 마지막 단추가 가려져요")
        }
    }

    /// 앱 전환 화면에 금액이 보이면 안 된다. 시스템이 찍은 그림이라 사진으로만 확인한다.
    func testAppSwitcherHidesTheScreen() {
        launch("-sample")
        expect("이번 달 정기지출")
        let bottom = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.998))
        bottom.press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55)), withVelocity: .slow, thenHoldForDuration: 1.5)
        shot("flow-app-switcher")
        app.activate()
        expect("이번 달 정기지출")
    }
}
