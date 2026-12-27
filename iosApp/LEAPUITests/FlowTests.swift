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

    /// 같은 말로 끝나거나 그 말을 설명에 적은 다른 행이 있으면 이름의 첫머리로 고른다.
    private func tap(rowStarting text: String, file: StaticString = #filePath, line: UInt = #line) {
        tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", text)), text, file, line)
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

    private func select(_ tab: String) {
        app.tabBars.buttons[tab].firstMatch.tap()
    }

    private func type(_ text: String, into field: String) { type(text, into: app.textFields[field].firstMatch, field) }

    private func type(_ text: String, into target: XCUIElement, _ field: String) {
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

    func testEveryTabOpensItsScreen() {
        launch("-sample")
        for (tab, title) in [
            ("공간", "나의 공간"), ("LEAP AI", "묻거나, 말로 기록하세요"), ("목표", "나의 목표"), ("내 정보", "내 정보와 설정"), ("오늘", "이번 달 정기지출"),
        ] {
            select(tab)
            expect(title)
        }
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
        type("32", into: "결제일, 일")
        XCTAssertFalse(save.isEnabled)
        tap("완료")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        expect("1일부터 31일 사이의 날짜")
        shot("flow-day-problem")
        // 가운데를 누르면 커서가 숫자 앞으로 가므로 오른쪽 끝을 누른다.
        let day = app.textFields["결제일, 일"].firstMatch
        day.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)).tap()
        day.typeText(XCUIKeyboardKey.delete.rawValue + "1")
        expect("해당 날짜가 없는 달에는")
        save.tap()
        expect("17,000원")

        // 고친 내용은 확인한 뒤에만 버린다.
        select("공간")
        tap(row: "정기지출")
        tap(rowStarting: "이번 달 정기지출")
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
        tap("확인")
        save.tap()

        // 저장하면 그 기록을 연다. 오늘이 예정일이라 바로 확인할 수 있다.
        expect("추가로 결제된 내역이 있나요?")
        tap("결제 내역이 있어요")
        tap("문구 복사하기")
        expect("복사했어요")
        tap("문의가 해결됐어요")
        expect("문의를 마쳤어요")
        app.swipeUp()
        tap("기록 삭제")
        app.alerts.buttons["삭제"].tap()
        // 시작한 오늘 화면으로 돌아온다. 구독 화면에는 없는 글로 확인한다.
        expect("구독 해지 안내")
    }

    func testAskingAQuestion() {
        launch("-sample", "-screen", "assistant")
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "묻거나")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("넷플릭스 해지 방법 알려줘")
        shot("flow-typing")
        tap("보내기")
        // 예시의 해지 기록에 결제처가 있어 다시 고르지 않고 그 순서를 연다.
        tap("해지 방법 보기")
        expect("해지 신청 기록하기")
        tap("닫기")
        tap("대화 지우기")
        expect("묻거나, 말로 기록하세요")
    }

    /// 결제처를 모르면 고르게 하고, 대화에서 말했으면 그 순서를 바로 연다. 거기서 해지 기록으로 이어진다.
    func testOpeningTheGuideOfAChannel() {
        launch("-empty", "-screen", "assistant")
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "묻거나")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("챗GPT 해지하고 싶어")
        tap("보내기")
        tap("해지 방법 보기")
        expect("어디에서 결제했나요?")
        tap("닫기")
        tap("App Store에서 결제했어")
        // 앞의 답에도 같은 단추가 남아 있어 새 답의 것을 누른다.
        let latest = app.buttons.matching(identifier: "해지 방법 보기").element(boundBy: 1)
        XCTAssertTrue(latest.waitForExistence(timeout: 8))
        latest.tap()
        expect("해지 신청 기록하기")
        shot("flow-guide")
    }

    /// 말한 내용은 확인을 눌러야 저장하고, 같은 자리에서 되돌린다.
    func testRecordingByChat() {
        launch("-empty", "-screen", "assistant")
        tap("넷플릭스 17,000원 매달 5일")
        tap("보내기")
        expect("이렇게 기록할까요?")
        shot("flow-record")
        tap("기록하기")
        tap("되돌리기")
        expect("되돌렸어요")
        // 다른 탭을 다녀와도 대화는 남는다.
        select("오늘")
        select("LEAP AI")
        expect("되돌렸어요")
    }

    func testMakingAGoalAndACheck() {
        launch("-empty", "-screen", "goals")
        tap("첫 목표 설정")
        let save = app.buttons["목표 저장"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 8))
        XCTAssertFalse(save.isEnabled)
        type("가족 여행", into: "목표 이름")
        type("1000000", into: "목표 금액, 원")
        save.tap()
        expect("목표를 만들었어요")
        // 방금 만든 목표를 되돌리면 처음 모습으로 돌아간다.
        tap("되돌리기")
        expect("어떤 목표를 세워 볼까요?")

        tap(row: "점검 일정")
        tap("점검 추가")
        type("명세서 확인", into: "점검 이름")
        tap("점검 저장")
        expect("명세서 확인")
        shot("flow-task")
    }

    /// 예시를 둘러보고 돌아와도 내 기록은 그대로다.
    func testVisitingAnExample() {
        launch("-empty", "-screen", "scenarios")
        tap("선택한 상황 체험하기")
        app.alerts.buttons["다시 시작"].tap()
        expect("이번 달 정기지출")
        select("내 정보")
        tap(row: "내 기록으로 돌아가기")
        expect("정기지출 추가")
        XCTAssertFalse(element("이번 달 정기지출").exists)
    }

    func testBackingUpAndErasing() {
        launch("-sample", "-screen", "data")
        tap(row: "백업 파일 만들기")
        let save = app.buttons["저장할 위치 고르기"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 8))
        type("synthetic pass", into: app.secureTextFields["비밀번호 (8자 이상)"].firstMatch, "비밀번호")
        XCTAssertFalse(save.isEnabled)
        type("synthetic pass", into: app.secureTextFields["비밀번호 확인"].firstMatch, "비밀번호 확인")
        XCTAssertTrue(save.isEnabled)
        shot("flow-backup")
        tap("취소")

        tap("모든 기록 지우기")
        app.alerts.buttons["취소"].tap()
        expect("백업 파일 만들기")
        tap("모든 기록 지우기")
        shot("flow-erase")
        app.alerts.buttons["모두 지우기"].tap()
        expect("모든 기록을 지웠어요")
        XCTAssertFalse(element("이번 달 정기지출").exists)
    }

    /// 읽지 못한 기록 파일은 지우지 않고, 되살리거나 새로 시작하는 길을 알려 준다.
    func testAnUnreadableFile() {
        launch("-broken")
        expect("기록을 열 수 없어요")
        shot("flow-broken")
        tap("백업에서 되살리기")
        expect("백업 파일 고르기")
        tap("취소")
        tap("모두 지우고 새로 시작")
        app.alerts.buttons["모두 지우기"].tap()
        expect("정기지출 추가")
    }

    /// 긴 화면을 끝까지 밀면 마지막 단추가 떠 있는 탭 막대 위로 올라와야 한다.
    func testLongScreensEndAboveTheTabBar() {
        for (screen, last) in [("today", "해지 방법 찾기"), ("expenses", "정기지출 추가"), ("assets", "CMA 이체 일정 추가")] {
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
