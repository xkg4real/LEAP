import XCTest

/// 실제로 눌러 봐야 아는 흐름만 확인한다. 계산과 저장 규칙은 `shared`와 `LEAPTests`가 확인한다.
@MainActor
final class FlowTests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() async throws {
        continueAfterFailure = false
    }

    override func tearDown() async throws {
        // 맥에서만 도는 시험이라, 실패했을 때의 그림과 화면의 구조를 작업 기록에 남긴다.
        if let run = testRun, run.totalFailureCount > 0, app?.state == .runningForeground {
            let test = name.split(separator: " ").last?.replacing("]", with: "") ?? ""
            shot("flow-stuck-\(test)")
            let buttons = app.buttons.allElementsBoundByIndex.map { "\($0.label): \($0.isHittable ? "누를 수 있음" : "없음")" }
            print("실패한 화면의 구조\n\(app.debugDescription)\n단추\n\(buttons.joined(separator: "\n"))")
        }
        XCUIDevice.shared.orientation = .portrait
    }

    private func launch(_ arguments: String...) {
        app = XCUIApplication()
        app.launchArguments = arguments
        app.launch()
    }

    private func element(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// 안드로이드의 testTag와 같은 이름을 붙인 것.
    private func named(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    private func expect(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        if !element(text).waitForExistence(timeout: 8) { stuck("‘\(text)’이(가) 보이지 않아요", file, line) }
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
        stuck("‘\(name)’ 단추를 누를 수 없어요", file, line)
    }

    /// 무엇이 보였는지 실패의 까닭에 함께 적는다.
    private func stuck(_ message: String, _ file: StaticString, _ line: UInt) {
        let shown = app.staticTexts.allElementsBoundByIndex.prefix(16).map(\.label).joined(separator: " | ")
        XCTFail("\(message). 보이는 글: \(shown)", file: file, line: line)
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

    /// 지금 묻는 말. 답한 줄이 아니라 제목이 바뀌었는지 본다.
    private func asks(_ question: String, file: StaticString = #filePath, line: UInt = #line) {
        let title = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", question)).firstMatch
        if !title.waitForExistence(timeout: 8) { stuck("‘\(question)’ 질문이 없어요", file, line) }
    }

    /// 적는 질문에 답하고 다음으로 간다. `field`는 안드로이드의 testTag와 같은 이름이다.
    private func answer(_ text: String, into field: String, then next: String = "다음") {
        type(text, into: field)
        tap(next)
    }

    /// 확인 한 장의 한 줄만 고친다. 창이 열리면 적혀 있던 금액은 모두 골라져 있고 이름은 끝에 커서가 있으므로, 입력란을 누르지 않고 바로 적는다.
    private func fix(_ row: String, _ field: String, _ text: String) {
        tap(rowStarting: row)
        XCTAssertTrue(app.textFields[field].firstMatch.waitForExistence(timeout: 8), "‘\(field)’ 입력란이 없어요")
        app.typeText(text)
        shot("flow-fix-\(field)")
        tap("바꾸기")
    }

    /// 이름이 같은 단추가 여럿이면 가장 나중 것, 곧 맨 앞에 뜬 화면이나 마지막 답의 단추를 누른다.
    private func tapLast(_ button: String, file: StaticString = #filePath, line: UInt = #line) {
        let matches = app.buttons.matching(identifier: button)
        XCTAssertTrue(matches.firstMatch.waitForExistence(timeout: 8), "‘\(button)’ 단추가 없어요", file: file, line: line)
        guard let last = matches.allElementsBoundByIndex.last(where: \.isHittable) else {
            return stuck("‘\(button)’ 단추를 누를 수 없어요", file, line)
        }
        last.tap()
    }

    /// 날짜를 고르는 달력에서 오늘을 읽는 말. "2026년 12월 29일, 오늘"이다.
    private var today: String {
        let day = Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: .now)
        return "\(day.year!)년 \(day.month!)월 \(day.day!)일, 오늘"
    }

    /// 왼쪽 끝에서 밀어 앞 화면으로 돌아간다. 뒤로 단추의 이름은 앞 화면과 iOS 판에 따라 다르다.
    private func goBack() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0.5))
            .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.9, dy: 0.5)))
    }

    /// 단추가 있는 자리를 손가락처럼 누른다. 흐려졌다 돌아온 단추를 누를 수 없다고 잘못 판정할 때 쓴다. 까닭은 docs/chat-and-calendar.md 7절에 있다.
    private func touch(_ button: XCUIElement) {
        XCTAssertTrue(button.waitForExistence(timeout: 8))
        button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
    }

    /// 0.3초보다 오래, 쉬지 않고 여러 번 누른다.
    private func hurry(_ button: String, file: StaticString = #filePath, line: UInt = #line) {
        let target = app.buttons[button].firstMatch
        XCTAssertTrue(target.waitForExistence(timeout: 8), "‘\(button)’ 단추가 없어요", file: file, line: line)
        // 카드가 길면 단추가 입력란 뒤에 있는데, `isHittable`은 그때도 참이다. 자리를 견줘 사람처럼 화면을 밀어 올린다.
        for _ in 0..<4 where target.frame.maxY > chatBottom { app.swipeUp() }
        guard target.frame.maxY <= chatBottom else { return stuck("‘\(button)’ 단추가 입력란에 가려 있어요", file, line) }
        target.tap(withNumberOfTaps: 6, numberOfTouches: 1)
    }

    /// 대화에서 가려지지 않는 곳의 아래 끝. 입력란 위에는 이어서 물을 말이 있을 수 있고, 가로 화면에서 사이트를 적는 동안에는 글자판뿐이다.
    private var chatBottom: CGFloat {
        let follow = named("follow-ups"), question = named("assistant-input")
        if follow.exists { return follow.frame.minY }
        // 이 이름은 여백을 뺀 글자 칸에 붙어 있다.
        return question.exists ? question.frame.minY - 30 : app.keyboards.firstMatch.frame.minY
    }

    /// 큰 글자에서는 대화 위에 처리 장소도 한 줄을 차지한다.
    private var chatTop: CGFloat {
        let places = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "기기에서만 처리"))
        let bottom = places.allElementsBoundByIndex.filter(\.isHittable).map(\.frame.maxY).max() ?? 0
        return max(app.navigationBars.firstMatch.frame.maxY, bottom)
    }

    /// 카드의 끝이 아니라 첫머리로 가야 금액부터 읽을 수 있다. 연달아 눌러도 결정하지 않는다.
    private func reviewCard(_ status: String, _ name: String) {
        let review = app.buttons["내용 보기"].firstMatch
        XCTAssertTrue(review.waitForExistence(timeout: 12))
        XCTAssertTrue(review.wait(for: \.isHittable, toEqual: true, timeout: 8))
        XCTAssertGreaterThanOrEqual(review.frame.minY, chatTop - 1)
        XCTAssertLessThanOrEqual(review.frame.maxY, named("assistant-input").frame.minY)
        review.tap(withNumberOfTaps: 3, numberOfTouches: 1)
        shot("flow-largest-\(name)-start")
        let heading = element(status)
        XCTAssertTrue(heading.waitForExistence(timeout: 8))
        XCTAssertGreaterThanOrEqual(heading.frame.minY, chatTop - 1)
        XCTAssertLessThanOrEqual(heading.frame.maxY, chatBottom + 1)
        XCTAssertFalse(app.buttons["되돌리기"].exists)
    }

    /// 확인한 뒤 카드 안을 직접 밀어 입력란에 가리지 않은 단추를 누른다.
    private func tapCardAction(_ label: String, _ name: String) {
        let button = app.buttons[label].firstMatch
        XCTAssertTrue(button.waitForExistence(timeout: 8))
        for _ in 0..<8 {
            if button.frame.maxY <= chatBottom + 1 { break }
            app.swipeUp(velocity: .slow)
        }
        shot("flow-largest-\(name)-actions")
        XCTAssertGreaterThanOrEqual(button.frame.minY, chatTop - 1)
        XCTAssertLessThanOrEqual(button.frame.maxY, chatBottom + 1)
        XCTAssertGreaterThanOrEqual(button.frame.height, 47.5)
        XCTAssertTrue(button.isEnabled && button.isHittable)
        button.tap()
    }

    /// 창의 제목을 잡고 화면 아래까지 끌어내린다. 가로 화면에서 화면 전체를 쓸어내리면 알림 센터가 내려온다.
    private func pullDown(_ title: XCUIElement) {
        title.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(
            forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.98)), withVelocity: .fast, thenHoldForDuration: 0
        )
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
            ("공간", "나의 공간"), ("LEAP AI", "대화는 저장하지 않아요"), ("목표", "나의 목표"), ("내 정보", "내 정보와 설정"), ("오늘", "이번 달 정기지출"),
        ] {
            select(tab)
            expect(title)
        }
    }

    /// 정기지출을 하나씩 답해 저장하고, 고치다 버리고, 지운다.
    func testAddingAndDeletingAnExpense() {
        launch("-empty")
        tap("정기지출 추가")
        asks("무엇을 내고 있나요?")
        type("넷플", into: "service-search")
        tap("넷플릭스")
        asks("얼마를 내나요?")
        XCTAssertFalse(app.buttons["다음"].firstMatch.isEnabled)
        answer("17000", into: "expenseAmount")
        asks("얼마나 자주 내나요?")
        shot("flow-ask-cycle")
        // 앞 질문으로 가도 답은 남아 있다.
        tap("뒤로")
        asks("얼마를 내나요?")
        tap("다음")
        tap("매월")
        asks("매월 며칠에 나가나요?")
        tap("31일")
        asks("더 챙길 게 있나요?")
        tap("건너뛰기")
        asks("이대로 저장할까요?")
        expect("해당 날짜가 없는 달에는")
        shot("flow-review")
        tap("지출 저장")
        expect("넷플릭스 지출을 저장했어요.")
        shot("flow-saved")

        // 다른 달의 날을 고르고 추가하면 그날이 결제일로 채워진다. 채운 것은 버릴지 묻지 않는다.
        tap("다음 달 보기")
        tap("calendar-add")
        asks("무엇을 내고 있나요?")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH '결제일'")).firstMatch.exists)
        tap("취소")

        // 고친 내용은 확인한 뒤에만 버린다.
        select("공간")
        tap(row: "정기지출")
        tap(rowStarting: "이번 달 정기지출")
        tap(row: "넷플릭스")
        asks("무엇을 고칠까요?")
        fix("금액", "expenseAmount", "9900")
        tap("취소")
        tap("버리기")
        expect("17,000원")

        tap(row: "넷플릭스")
        asks("무엇을 고칠까요?")
        // 아래에 붙은 저장 단추에 가려져 있어도 누를 수 있다고 나온다.
        app.swipeUp()
        tap("지출 삭제")
        expect("실제 구독이나 자동이체는 유지돼요")
        app.alerts.buttons["삭제"].tap()
        expect("넷플릭스 지출을 삭제했어요.")
        expect("등록한 정기지출이 없어요")
    }

    func testAnAssetSurvivesAHurriedDoubleTap() {
        launch("-empty", "-screen", "add-asset")
        asks("무엇을 적을까요?")
        shot("flow-ask-kind")
        tap("투자")
        asks("지금 얼마가 됐나요?")
        type("3600000", into: "assetAmount")
        shot("flow-ask-amount")
        // 급하게 두 번 눌러도 다음 질문까지 건너뛰지 않는다.
        app.buttons["다음"].firstMatch.doubleTap()
        asks("어떤 이름으로 부를까요?")
        shot("flow-ask-name")
        // 왼쪽 끝을 밀면 앞 질문으로 가고, 답은 남아 있다.
        goBack()
        asks("지금 얼마가 됐나요?")
        shot("flow-ask-back")
        tap("바로 저장")
        expect("투자, 자산에 적었어요.")
        shot("flow-asset-saved")
        tap("되돌리기")

        // 만기가 있는 자산은 날짜까지 묻는다.
        launch("-sample", "-screen", "add-asset")
        tap("적금")
        answer("500000", into: "assetAmount")
        answer("청년 적금", into: "assetName")
        asks("만기가 언제인가요?")
        tap("다음 달")
        app.buttons.matching(NSPredicate(format: "label ENDSWITH '15일'")).firstMatch.tap()
        shot("flow-ask-date")
        tap("다음")
        asks("이대로 저장할까요?")
        shot("flow-review")
        tap("자산 저장")
        expect("청년 적금, 자산에 적었어요.")

        // 한 줄만 고치고, 고친 내용은 확인한 뒤에만 버린다.
        launch("-sample", "-screen", "edit-asset")
        asks("무엇을 고칠까요?")
        expect("잔액")
        shot("flow-edit")
        fix("잔액", "assetAmount", "12000000")
        expect("12,000,000원")
        fix("이름", "assetName", "생활비")
        XCTAssertTrue(app.textFields["assetName"].firstMatch.waitForNonExistence(timeout: 8))
        shot("flow-edited")
        tap("취소")
        tap("버리기")
        XCTAssertTrue(app.staticTexts["무엇을 고칠까요?"].waitForNonExistence(timeout: 8))
    }

    func testRecordingACancellationAndAnExtraCharge() {
        launch("-empty")
        tap("해지 방법 찾기")
        tap("넷플릭스")
        tap("서비스 직접 결제")
        tap("해지 신청 기록하기")
        asks("언제 해지를 신청했나요?")
        // 오늘이 이미 골라져 있다.
        tap("다음")
        asks("다음 결제 예정일이 언제인가요?")
        shot("flow-calendar")
        // 날짜를 누르면 바로 넘어간다.
        tap(today)
        asks("결제일에 알려드릴까요?")
        tap("건너뛰기")
        asks("이대로 저장할까요?")
        tap("기록 저장")

        // 저장하면 그 기록을 연다. 오늘이 예정일이라 바로 확인할 수 있다.
        expect("추가로 결제된 내역이 있나요?")
        // 급하게 두 번 눌러도 같은 자리에 놓인 다른 결과로 바뀌지 않는다.
        app.buttons["결제 내역이 없어요"].firstMatch.doubleTap()
        expect("명세서 확인을 마쳤어요")
        tap("추가 결제가 있었어요")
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

    /// 앱을 열자마자 LEAP AI가 보여도, 들어갈 자리가 있으면 캐릭터는 위 막대가 아니라 그 아래에 크게 있다.
    func testTheCharacterHangsBelowTheBar() {
        launch("-empty", "-guide", "-screen", "assistant")
        expect("말로 묻고 기록해요")
        // 처리하는 곳을 적은 글은 캐릭터 바로 아래에 붙어 다닌다.
        let places = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "기기에서만 처리"))
        XCTAssertTrue(places.firstMatch.waitForExistence(timeout: 8))
        shot("flow-character")
        XCTAssertGreaterThan(places.allElementsBoundByIndex.first(where: \.isHittable)?.frame.minY ?? 0, 150)
    }

    func testAskingAQuestion() {
        launch("-sample", "-screen", "assistant")
        // 첫 실행 때 원장과 접근성 트리가 준비되기 전에는 인사 검사부터 시작하지 않는다.
        let field = app.textFields["assistant-input"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 25), "첫 질문 입력란이 준비되지 않았어요")
        let greeting = app.staticTexts["greeting"].firstMatch
        XCTAssertTrue(greeting.waitForExistence(timeout: 8), "greeting이 없어요")
        for name in ["privacy-note", "openers"] { XCTAssertTrue(named(name).waitForExistence(timeout: 8), "\(name)이 없어요") }
        // 덜어 낸 것은 한 번만 누르면 나온다. 예를 고르면 입력란에 들어간다.
        tap("더 보기")
        expect("읽은 내용을 먼저 보여 드리고, 확인한 것만 기록해요.")
        shot("flow-more")
        tap("월급 300만원 25일")
        XCTAssertTrue(app.buttons["월급 300만원 25일"].firstMatch.waitForNonExistence(timeout: 8))
        XCTAssertEqual(field.value as? String, "월급 300만원 25일")
        // 적는 동안 처음 할 말은 사라지고, 쓰던 말은 다른 것을 골라 덮어쓸 수 없다.
        // 화면 읽기에서 뺀 것도 시험에는 있다고 나오므로 누를 수 있는지를 본다.
        XCTAssertTrue(app.buttons["더 보기"].firstMatch.wait(for: \.isHittable, toEqual: false, timeout: 8))
        tap(row: "기기에서만 처리")
        expect("쓰던 말을 보내거나 지운 뒤에 고를 수 있어요.")
        XCTAssertFalse(app.buttons["예금 500만원 있어"].firstMatch.isEnabled)
        // 처리하는 곳을 누른 사람에게는 대화를 어떻게 다루는지부터 보여 준다.
        let privacy = app.staticTexts["대화와 개인정보"].firstMatch
        XCTAssertLessThan(privacy.frame.minY, app.staticTexts["말로 기록하기"].firstMatch.frame.minY)
        shot("flow-more-held")
        app.swipeDown(velocity: .fast)
        XCTAssertTrue(element("쓰던 말을 보내거나 지운 뒤에 고를 수 있어요.").waitForNonExistence(timeout: 8))
        tap("대화 지우기")

        // 물어볼 말을 고르면 바로 묻고, 인사는 물러난다. 돌아온 단추는 자리로 누른다(`touch`).
        touch(app.buttons["더 보기"].firstMatch)
        tap("넷플릭스 해지 방법 알려줘")
        XCTAssertTrue(greeting.waitForNonExistence(timeout: 8))
        shot("flow-talk")
        // 대화에서는 머리글의 캐릭터와 글자를 눌러도 같은 창이 열린다.
        tap(row: "기기에서만 처리")
        XCTAssertTrue(privacy.waitForExistence(timeout: 8))
        app.swipeDown(velocity: .fast)
        XCTAssertTrue(privacy.waitForNonExistence(timeout: 8))
        tap("대화 지우기")
        XCTAssertTrue(greeting.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("넷플릭스 해지 방법 알려줘")
        shot("flow-typing")
        tap("보내기")
        // 예시의 해지 기록에 결제처가 있어 다시 고르지 않고 그 순서를 연다.
        tap("해지 방법 보기")
        expect("해지 신청 기록하기")
        tap("닫기")
        tap("대화 지우기")
        XCTAssertTrue(greeting.waitForExistence(timeout: 8))
    }

    /// 월말에 첫 세 질문이 달라져도 더 보기 안에서 자산 질문을 골라 자산 화면까지 간다.
    func testFindingTheAssetQuestionAtMonthEnd() {
        launch("-sample", "-today", "2026-12-31", "-screen", "assistant")
        tap("더 보기")
        let guide = named("chat-guide")
        XCTAssertTrue(guide.waitForExistence(timeout: 8))
        let question = guide.buttons["내 자산 얼마야?"].firstMatch
        XCTAssertTrue(question.waitForExistence(timeout: 8))
        for _ in 0..<4 where !question.isHittable { guide.swipeUp() }
        XCTAssertTrue(question.isHittable)
        question.tap()
        XCTAssertTrue(guide.waitForNonExistence(timeout: 8))
        expect("순자산 8,500,000원")
        tap("자산 보기")
        expect("월별 순자산")
    }

    /// 여행 적금의 예정 금액을 정정해도 함께 요청한 다음 납입일 점검이 최신 카드에 남아야 한다.
    func testReviewingACorrectedSavingsPlanAndItsCheck() {
        launch("-empty", "-example", "TRIP", "-screen", "assistant")
        let field = named("assistant-input")
        type("여행 적금을 70만 원으로 올리고 다음 납입일에 확인할 일도 챙겨 줘", into: field, "질문 입력란")
        tap("보내기")
        expect("2건을 이렇게 기록할까요?")
        expect("700,000원")
        type("아니 62만 원", into: field, "질문 입력란")
        tap("보내기")
        expect("620,000원")
        expect("아래에서 고친 내용을 확인해 주세요")
        tap("내용 보기")
        shot("flow-trip-review-corrected")

        // 대화에 남은 이전 카드의 점검을 잘못 세지 않는다.
        let cards = app.descendants(matching: .any).matching(identifier: "record-card").allElementsBoundByIndex
        guard let current = cards.last else { return XCTFail("정정한 확인 카드가 없어요") }
        for text in ["620,000원", "입출금 일정 확인"] {
            let row = current.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
            XCTAssertTrue(row.exists, text)
            XCTAssertGreaterThanOrEqual(row.frame.minY, chatTop - 1, text)
            XCTAssertLessThanOrEqual(row.frame.maxY, chatBottom + 1, text)
        }
        XCTAssertEqual(app.buttons.matching(identifier: "2건 기록하기").count, 1)
        XCTAssertFalse(app.buttons["되돌리기"].exists)
    }

    /// 합성 원장 basic의 적금과 생활비를 석 달 치 빼면 구매에 쓸 수 있는 돈은 456,789원이다.
    func testComparingPurchaseDatesWithoutSendingAQuestion() {
        launch("-empty", "-basic", "-today", "2027-01-01", "-screen", "assistant")
        func open() {
            let row = named("openers"), button = app.buttons["구매 시점 비교"].firstMatch
            XCTAssertTrue(row.waitForExistence(timeout: 8))
            for _ in 0..<4 where !button.isHittable { row.swipeLeft() }
            XCTAssertTrue(button.isHittable)
            button.tap()
            expect("‘현재 잔액’에 금액을 적어 주세요.")
        }
        open()
        let values = [("cash", "3,456,789"), ("living", "500,000"), ("price", "400,000")]
        for (name, amount) in values {
            type(amount.replacingOccurrences(of: ",", with: ""), into: "budget-" + name)
        }
        tap("입력 완료")
        for (name, amount) in values {
            XCTAssertEqual(app.textFields["budget-" + name].firstMatch.value as? String, amount)
        }
        expect("첫 구매 후보일 2027년 1월 1일")
        expect("오늘 구매에 쓸 수 있는 예상 금액은 456,789원")
        shot("flow-budget-direct")
        tap("닫기")
        XCTAssertTrue(app.buttons["닫기"].firstMatch.waitForNonExistence(timeout: 8))
        XCTAssertFalse(app.buttons["대화 지우기"].exists || app.buttons["되돌리기"].exists)
        open()
        XCTAssertFalse(element("456,789원").exists)
        tap("닫기")
    }

    /// 대화에서 조건을 보냈을 때는 아직 저장하지 않는다. 큰 글자에서도 확인과 삭제가 가능하다.
    func testRuleApprovalAndRemoval() {
        launch("-empty", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXL", "-screen", "assistant")
        type("구독 결제 3일 전에 알려줘", into: named("assistant-input"), "질문 입력란")
        tap("보내기")
        expect("어떤 때 알려드릴까요?")
        XCTAssertFalse(element("점검 중인 조건").exists)
        shot("flow-rule-preview")
        tap("rule.approve")
        expect("점검 중인 조건")
        tap(row: "규칙 지우기")
        let cancel = app.alerts.buttons["취소"].firstMatch
        let erase = app.alerts.buttons["함께 지우기"].firstMatch
        XCTAssertTrue(cancel.wait(for: \.isHittable, toEqual: true, timeout: 8))
        XCTAssertTrue(erase.wait(for: \.isHittable, toEqual: true, timeout: 8))
        shot("flow-rule-confirm")
        cancel.tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForNonExistence(timeout: 8))
        expect("점검 중인 조건")
        shot("flow-rule-kept")
        tap(row: "규칙 지우기")
        XCTAssertTrue(erase.wait(for: \.isHittable, toEqual: true, timeout: 8))
        erase.tap()
        XCTAssertTrue(element("점검 중인 조건").waitForNonExistence(timeout: 8))
    }

    /// 한 질문의 예측·구매·저축 조건이 각각 올바른 칸으로 전달되고, 시트에서만 바뀐다.
    func testReviewingThreeBudgetDraftsWithoutSaving() {
        launch("-empty", "-today", "2026-12-20", "-screen", "assistant")
        let request = "현재 잔액 240만 원, 월 입금 310만 원, 생활비 95만 원, 가전 구매 80만 원, 매월 추가 지출 7만 원, 남길 돈 35만 원, 저축 상한 20만 원으로 6개월 예측과 구매 점검, 저축 자동 점검 입력 화면을 세 개 모두 준비해 줘."
        type(request, into: named("assistant-input"), "질문 입력란")
        tap("보내기")

        func open(_ title: String, _ values: [(String, String)]) {
            let button = app.buttons[title].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 12), title)
            for _ in 0..<6 {
                if button.frame.maxY > chatBottom + 1 { app.swipeUp(velocity: .slow) }
                else if button.frame.minY < chatTop - 1 { app.swipeDown(velocity: .slow) }
                else { break }
            }
            XCTAssertTrue(button.isHittable && button.isEnabled, title)
            if title == "예측 조건 검토" { shot("flow-budget-review") }
            button.tap()
            XCTAssertTrue(app.navigationBars[title].firstMatch.waitForExistence(timeout: 8), title)
            for (name, amount) in values {
                let field = app.textFields["budget-\(name)"].firstMatch
                XCTAssertTrue(field.waitForExistence(timeout: 8), name)
                XCTAssertEqual(field.value as? String, amount, name)
            }
        }

        func close() {
            let button = app.buttons["닫기"].firstMatch
            XCTAssertTrue(button.isHittable)
            button.tap()
            XCTAssertTrue(button.waitForNonExistence(timeout: 8))
        }

        let living = ("living", "950,000"), price = ("price", "800,000")
        let extra = ("extra", "70,000"), reserve = ("reserve", "350,000")
        let savings = [("limit", "200,000"), living, reserve]
        open("예측 조건 검토", [("income", "3,100,000"), living, price, extra])
        expect("6개월 예상 순유입")
        shot("flow-budget-forecast")
        close()
        open("구매 조건 검토", [("cash", "2,400,000"), living, price, extra, reserve])
        shot("flow-budget-purchase")
        close()
        open("저축 조건 검토", savings)
        shot("flow-budget-savings")
        let limit = app.textFields["budget-limit"].firstMatch
        type("1", into: limit, "월 저축 상한")
        tap("입력 완료")
        let edited = (limit.value as? String)?.replacingOccurrences(of: ",", with: "")
        XCTAssertEqual(edited?.count, 7)
        XCTAssertEqual(edited?.replacingOccurrences(of: "1", with: ""), "200000")
        shot("flow-budget-edited")
        close()
        open("저축 조건 검토", savings)
        expect("월 저축 상한 200,000원")
        close()
        XCTAssertFalse(app.buttons["기록하기"].exists || app.buttons["되돌리기"].exists)
    }

    /// 여섯 금액을 바꾸고 다음 회차 점검을 각각 연결해도 승인 단추는 하나여야 한다.
    func testReviewingTwelveChangesWithOneApproval() {
        launch("-empty", "-bundle", "-today", "2026-12-20", "-screen", "assistant")
        let list = "여행 적금 70만 원, 비상금 25만 원, 주택 적금 35만 원, 월세 65만 원, 교육 적금 12만 원, 가족 용돈 18만 원"
        let request = "LEAP의 기존 일정 금액만 다음과 같이 바꿔 줘. \(list). 날짜는 유지하고 각 일정에 연결된 다음 예정일 입출금 확인 점검을 일정마다 한 번씩 추가해 줘. 금액 변경 6건과 연결 점검 6건, 모두 12건을 한 번에 검토할게."
        type(request, into: named("assistant-input"), "질문 입력란")
        tap("보내기")
        tap("내용 보기")
        let card = named("record-card")
        XCTAssertTrue(card.waitForExistence(timeout: 8))
        let rows = card.descendants(matching: .any)
        let names = ["여행 적금", "비상금", "주택 적금", "월세", "교육 적금", "가족 용돈"]
        let changes = names.map { rows.matching(NSPredicate(format: "label BEGINSWITH %@", $0)).firstMatch }
        let checks = names.map { rows.matching(NSPredicate(format: "label CONTAINS %@", "확인할 일정 \($0)")).firstMatch }
        let items = changes + checks
        XCTAssertTrue(items.allSatisfy(\.exists))
        for (first, next) in zip(items, items.dropFirst()) {
            XCTAssertLessThan(first.frame.minY, next.frame.minY)
        }
        XCTAssertGreaterThanOrEqual(items[0].frame.minY, chatTop - 1)
        XCTAssertLessThanOrEqual(items[0].frame.maxY, chatBottom + 1)
        shot("flow-bundle-start")
        let buttons = app.buttons.matching(identifier: "12건 기록하기")
        XCTAssertEqual(buttons.count, 1)
        let save = buttons.firstMatch
        for _ in 0..<10 {
            if save.frame.maxY <= chatBottom + 1 { break }
            app.swipeUp(velocity: .slow)
        }
        XCTAssertGreaterThanOrEqual(items[11].frame.minY, chatTop - 1)
        XCTAssertLessThan(items[11].frame.minY, save.frame.minY)
        XCTAssertLessThanOrEqual(save.frame.maxY, chatBottom + 1)
        XCTAssertTrue(save.isHittable && save.isEnabled)
        XCTAssertFalse(app.buttons["되돌리기"].exists)
        shot("flow-bundle-confirm")
        save.tap()
        expect("기록했어요")
        XCTAssertFalse(save.exists)
        tap("되돌리기")
        expect("되돌렸어요")
    }

    /// 확인 카드가 화면보다 길어도 두 항목을 차례로 확인하고, 따로 승인한 뒤에만 저장한다.
    func testReviewingTwoRecordsWithTheLargestText() {
        launch("-empty", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "assistant")
        type("넷플릭스 17000원 5일이랑 티빙 9500원 12일", into: named("assistant-input"), "질문 입력란")
        tap("보내기")
        reviewCard("저장 전이에요", "records")
        let first = element("17,000원"), second = element("9,500원")
        XCTAssertTrue(first.exists && second.exists)
        XCTAssertLessThan(first.frame.minY, second.frame.minY)
        XCTAssertLessThan(second.frame.minY, app.buttons["2건 기록하기"].firstMatch.frame.minY)
        tapCardAction("2건 기록하기", "records")
        expect("기록했어요")
        XCTAssertFalse(app.buttons["내용 보기"].exists)
        tap("되돌리기")
        expect("되돌렸어요")
    }

    func testDecliningARecordWithTheLargestText() {
        launch("-empty", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "record")
        reviewCard("저장 전이에요", "record")
        tapCardAction("안 할래요", "record")
        expect("기록하지 않았어요")
        XCTAssertFalse(app.buttons["내용 보기"].exists || app.buttons["되돌리기"].exists)
    }

    func testKeepingASubscriptionWithTheLargestText() {
        launch("-sample", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "cancel-way")
        reviewCard("Claude 해지할까요?", "cancel")
        tapCardAction("그대로 두기", "cancel")
        expect("그대로 두었어요")
        XCTAssertFalse(app.buttons["해지하기"].exists || app.buttons["내용 보기"].exists)
    }

    /// 결제처를 모르면 고르게 하고, 대화에서 말했으면 그 순서를 바로 연다. 거기서 해지 기록으로 이어진다.
    func testOpeningTheGuideOfAChannel() {
        launch("-empty", "-screen", "assistant")
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "묻거나")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        field.tap()
        field.typeText("챗GPT 해지 방법 알려줘")
        tap("보내기")
        tap("해지 방법 보기")
        expect("어디에서 결제했나요?")
        tap("닫기")
        // 고른 말은 보낸 말이 되고, 고를 말은 사라진다.
        tap("App Store에서 결제했어")
        XCTAssertTrue(app.buttons["App Store에서 결제했어"].firstMatch.waitForNonExistence(timeout: 8))
        // 앞의 답에도 같은 단추가 남아 있어 새 답의 것을 누른다.
        tapLast("해지 방법 보기")
        expect("해지 신청 기록하기")
        shot("flow-guide")
    }

    /// 해지 카드는 고르기 전에는 아무것도 열지 않는다. 다녀오면 마쳤는지 묻고, 마쳤다고 해야 적는다.
    func testCancellingInTheChat() {
        launch("-sample", "-screen", "cancel-ask")
        expect("Claude 해지할까요?")
        let start = app.buttons["해지하기"].firstMatch, keep = app.buttons["그대로 두기"].firstMatch
        XCTAssertFalse(start.isEnabled)
        tap("서비스 직접 결제")
        expect("마지막 버튼은 직접 눌러 주세요.")
        XCTAssertTrue(start.wait(for: \.isEnabled, toEqual: true, timeout: 8))
        // 두 단추는 크기가 같고 누르기에 낮지 않다. 화면의 점에 맞추며 생기는 차이는 넘긴다.
        XCTAssertEqual(start.frame.width, keep.frame.width, accuracy: 0.5)
        XCTAssertEqual(start.frame.height, keep.frame.height, accuracy: 0.5)
        XCTAssertGreaterThan(start.frame.height, 47.5)
        shot("flow-cancel-way")
        XCTAssertLessThanOrEqual(max(start.frame.maxY, keep.frame.maxY), chatBottom + 1,
                                 "해지하기와 그대로 두기가 이어서 물을 말 뒤에 가려져요")

        // 실제로 인터넷 앱이 앞에 온다. 다녀온 것만으로는 적지 않는다.
        let browser = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        tap("해지하기")
        XCTAssertTrue(browser.wait(for: .runningForeground, timeout: 30), "인터넷 앱이 열리지 않았어요")
        app.activate()
        expect("해지를 마쳤나요?")
        shot("flow-cancel-check")
        tap("아직이에요")
        // 고른 결제처는 남아 있어 바로 다시 열 수 있다.
        expect("Claude 해지할까요?")
        XCTAssertTrue(app.buttons["결제처 바꾸기"].firstMatch.exists)
        tap("해지하기")
        XCTAssertTrue(browser.wait(for: .runningForeground, timeout: 30), "인터넷 앱이 다시 열리지 않았어요")
        app.activate()
        expect("해지를 마쳤나요?")
        tap("마쳤어요")
        expect("해지 기록을 남겼어요")
        shot("flow-cancel-done")
        tap("되돌리기")
        expect("해지를 마쳤나요?")
        XCTAssertFalse(app.buttons["되돌리기"].exists)
    }

    /// 열 화면이 없는 구독에는 순서와 문구를 준다. 급하게 이어서 눌러도 같은 자리에 막 놓인 단추에 닿지 않는다.
    func testCancellingWithoutAPage() {
        launch("-sample", "-screen", "cancel-site")
        // 첫 답이 도착하기 전에도 대화창은 열려 있다. 사이트 칸이 있는 해지 카드까지 기다린다.
        XCTAssertTrue(named("cancel-site").waitForExistence(timeout: 20), "해지 카드의 사이트 주소 칸이 나타나지 않았어요")
        expect("새봄헬스를 해지할까요?")
        hurry("해지하기")
        expect("이 순서로 신청해 주세요")
        XCTAssertTrue(app.buttons["마쳤어요"].firstMatch.waitForExistence(timeout: 8))
        tap("문구 복사")
        expect("문구를 복사했어요")
        shot("flow-cancel-guide")
        XCUIDevice.shared.press(.home)
        app.activate()
        expect("해지를 마쳤나요?")
        // 막 바뀐 카드는 잠깐 누름을 받지 않는다. 그 사이에 화면을 찍는다.
        shot("flow-cancel-guide-back")
        hurry("아직이에요")
        expect("새봄헬스를 해지할까요?")
        XCTAssertTrue(app.buttons["해지하기"].firstMatch.waitForExistence(timeout: 8))
        XCTAssertFalse(element("그대로 두었어요").exists)
        shot("flow-cancel-guide-again")
        // 천천히 누르면 끝난다.
        tap("그대로 두기")
        expect("그대로 두었어요")
        XCTAssertFalse(app.buttons["해지하기"].exists)
    }

    /// 적기만 한 사이트로는 시작하지 않는다. 적는 동안 그 칸은 글자판 위에 다 보이고, 가로 화면에서는 입력란이 자리를 비킨다.
    func testNamingTheSiteOfACancellation() {
        launch("-sample", "-screen", "cancel-site")
        let field = named("cancel-site"), question = named("assistant-input")
        func isWhole(_ name: String) {
            shot(name)
            XCTAssertGreaterThanOrEqual(field.frame.minY, app.navigationBars.firstMatch.frame.maxY - 1, name)
            XCTAssertLessThanOrEqual(field.frame.maxY + 10, chatBottom + 1, name)
        }
        // 첫 질문에 대한 답으로 카드가 생겨야 주소 칸도 나타난다.
        XCTAssertTrue(field.waitForExistence(timeout: 20), "해지 카드의 사이트 주소 칸이 나타나지 않았어요")
        // 비운 채로 완료를 누르면 글자판만 내려간다.
        field.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 8))
        app.typeText("\n")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        XCTAssertFalse(element("사이트 주소로 읽을 수 없어요.").exists)
        type("example", into: field, "사이트 칸")
        XCTAssertTrue(question.exists)
        isWhole("flow-cancel-site")
        // 글자판의 완료를 눌러도, 해지하기를 눌러도 읽지 못하면 글자판을 그대로 두어 이어서 고친다.
        field.typeText("\n")
        expect("사이트 주소로 읽을 수 없어요.")
        tap("해지하기")
        XCTAssertTrue(app.keyboards.firstMatch.exists, "읽지 못한 사이트를 바로 고칠 수 없어요")
        field.typeText(".com")
        tap("해지하기")
        expect("example.com 화면을 열어요.")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        tap("사이트 바꾸기")

        XCUIDevice.shared.orientation = .landscapeLeft
        type("example.com", into: field, "사이트 칸")
        isWhole("flow-cancel-site-landscape")
        XCTAssertFalse(question.exists)
        field.typeText("\n")
        expect("example.com 화면을 열어요.")
        XCTAssertTrue(question.waitForExistence(timeout: 8))
    }

    /// 말한 내용은 확인을 눌러야 저장하고, 같은 자리에서 되돌린다.
    func testRecordingByChat() {
        launch("-empty", "-screen", "assistant")
        tap(row: "넷플릭스 17,000원 매달 5일")
        tap("보내기")
        expect("이렇게 기록할까요?")
        shot("flow-record")
        tap("기록하기")
        tap("되돌리기")
        // 카드는 그 자리에 남고, 무엇을 했는지는 새 말풍선으로 답한다.
        expect("되돌렸어요")
        expect("넷플릭스 기록을 뺐어요.")
        XCTAssertFalse(app.buttons["되돌리기"].exists)
        // 다른 탭을 다녀와도 대화는 남는다.
        select("오늘")
        select("LEAP AI")
        expect("되돌렸어요")

        // 말한 내용을 화면에서 고쳐 저장해도 그 카드가 남는다.
        type("넷플릭스 17,000원 매달 5일", into: named("assistant-input"), "질문 입력란")
        tap("보내기")
        tapLast("화면에서 고치기")
        asks("이대로 저장할까요?")
        fix("금액", "expenseAmount", "9900")
        tap("지출 저장")
        expect("화면에서 기록했어요")
        expect("9,900원")
        shot("flow-chat-entered")
        tapLast("되돌리기")
        XCTAssertTrue(app.buttons["되돌리기"].firstMatch.waitForNonExistence(timeout: 8))
    }

    func testMakingAGoalAndACheck() {
        launch("-empty", "-screen", "goals")
        tap("첫 목표 설정")
        asks("어떤 목표를 세울까요?")
        tap(rowStarting: "통합 저축")
        asks("얼마를 모을까요?")
        answer("1000000", into: "goalAmount")
        asks("언제까지 모을까요?")
        // 남은 달이 미리 적혀 있다. 이을 일정이 없으면 일정은 묻지 않는다.
        tap("다음")
        asks("목표에 이름을 붙여 주세요")
        answer("가족 여행", into: "goalTitle")
        tap("목표 저장")
        expect("목표를 만들었어요")
        // 방금 만든 목표를 되돌리면 처음 모습으로 돌아간다.
        tap("되돌리기")
        expect("어떤 목표를 세워 볼까요?")

        tap(row: "점검 일정")
        tap("점검 추가")
        asks("무엇을 점검할까요?")
        answer("명세서 확인", into: "taskTitle")
        asks("언제 확인할까요?")
        // 정해 둔 날이 골라져 있다.
        tap("다음")
        asks("매월 반복할까요?")
        tap("한 번만")
        asks("점검일에 알려드릴까요?")
        tap("건너뛰기")
        tap("점검 저장")
        expect("명세서 확인")
        shot("flow-task")
    }

    /// 다른 화면에서 누른 목표는 보던 화면 위에 펼쳐지고, 뒤로 가면 한 겹씩 보던 화면이다. 그동안 처음 안내가 목표를 가리지 않는다.
    func testOpeningAGoalFromAnotherScreen() {
        launch("-sample", "-guide", "-screen", "custom-space")
        // 기록을 채우는 동안에는 오늘 화면에도 이 목표가 있다.
        expect("공간 편집")
        // 맞춤 공간의 첫 행은 보이는 자리다. 화면 전환 중에 스크롤하면 위로 가려진다.
        let goal = app.buttons["가족 여행, 통합 저축"].firstMatch
        XCTAssertTrue(goal.wait(for: \.isHittable, toEqual: true, timeout: 20), "맞춤 공간의 가족 여행 목표를 누를 수 없어요")
        goal.tap()
        expect("나의 목표")
        XCTAssertTrue(app.buttons["가족 여행 내역 닫기"].firstMatch.waitForExistence(timeout: 8))
        for title in ["점검 일정", "이번 달 확인할 일"] { XCTAssertFalse(element(title).exists, "\(title)이(가) 목표를 밀어내요") }
        XCTAssertFalse(app.buttons["건너뛰기"].exists, "처음 안내가 목표를 가려요")
        shot("flow-goal-over")
        // 거기서 연 점검에서 목표를 다시 누른다.
        tap(row: "다음 점검")
        tap(row: "연결한 목표 보기")
        expect("나의 목표")
        goBack()
        expect("예정된 점검")
        goBack()
        expect("나의 목표")
        goBack()
        expect("공간 편집")

        // 목표 탭에서는 닫힌 목표보다 확인할 일이 먼저 나온다.
        select("목표")
        expect("목표와 확인할 날을 정해요")
        expect("예정 1건")
        expect("이번 달 확인할 일")
        XCTAssertTrue(app.buttons["가족 여행 진행 내역"].firstMatch.exists)
    }

    /// 결제 달력에서 날을 고르고 달을 넘긴다. 나머지 카드는 정해진 차례로 아래에 온다.
    func testTheCalendarOfAnExample() {
        launch("-empty", "-example", "TRIP")
        expect("이번 달 정기지출")
        XCTAssertFalse(app.buttons["이전 달 보기"].firstMatch.isEnabled)
        let days = app.buttons.matching(NSPredicate(format: "label MATCHES '(오늘 )?12월 [0-9]+일, .*'")).allElementsBoundByIndex
        XCTAssertEqual(days.count, 31)
        // 화면의 점에 맞추며 생기는 소수점 아래의 차이는 넘긴다.
        for day in days { XCTAssertTrue(day.frame.width > 43.9 && day.frame.height > 53.9, "\(day.label) \(day.frame.size)") }

        let titles = ["이번 달 정기지출", "오늘은 나갈 돈이 없어요", "LEAP의 제안", "월급과 정기이체", "앞으로 나갈 돈"]
        let tops = titles.map { title in
            expect(title)
            return element(title).frame.minY
        }
        XCTAssertEqual(tops, tops.sorted(), "\(titles) \(tops)")

        tap("12월 10일, 들어올 돈 1건, 3,000,000원")
        expect("12월 10일 일정이 1건 있었어요")
        // 화살표로도, 옆으로 밀어도 달을 넘긴다.
        tap("다음 달 보기")
        expect("2027년 1월")
        shot("flow-next-month")
        let start = app.buttons.matching(NSPredicate(format: "label BEGINSWITH '1월 5일, '")).firstMatch
            .coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0.05, thenDragTo: start.withOffset(CGVector(dx: 160, dy: 0)))
        expect("이번 달 정기지출")
        tap("다음 달 보기")
        tap("오늘로 돌아가기")
        XCTAssertTrue(app.buttons["오늘로 돌아가기"].waitForNonExistence(timeout: 8))
        expect("이번 달 정기지출")
    }

    /// 예시를 둘러보고 돌아와도 내 기록은 그대로다.
    func testVisitingAnExample() {
        launch("-empty", "-screen", "scenarios")
        expect("어떤 예시로 둘러볼까요?")
        // 고르기 전에는 시작할 수 없다.
        XCTAssertFalse(app.buttons["선택한 상황 체험하기"].firstMatch.isEnabled)
        tap(row: "일반 사용")
        shot("flow-scenario")
        tap("선택한 상황 체험하기")
        app.alerts.buttons["둘러보기"].tap()
        expect("이번 달 정기지출")
        select("내 정보")
        tap(row: "내 기록으로 돌아가기")
        expect("정기지출 추가")
        XCTAssertFalse(element("이번 달 정기지출").exists)
    }

    /// 예시에서 켠 아침 살펴보기는 내 정보의 줄에 보이고, 휴대폰의 알림 권한을 묻지 않는다.
    func testTurningOnTheMorningLookInAnExample() {
        // 요약이 있는 화면에서 직접 들어가, 같은 줄이 돌아왔을 때 바뀌는지 본다.
        launch("-empty", "-example", "TRIP")
        expect("이번 달 정기지출")
        select("내 정보")
        expect("내 기록으로 돌아가기")
        XCTAssertFalse(element("아침 살펴보기를 켰어요").exists)
        tap(row: "결제 알림")
        expect("언제 알려드릴까요?")
        let toggle = app.switches.matching(NSPredicate(format: "label BEGINSWITH '아침 살펴보기'")).firstMatch
        XCTAssertTrue(toggle.waitForExistence(timeout: 8))
        XCTAssertEqual(toggle.value as? String, "0")
        // 줄의 가운데는 글이라 눌러도 바뀌지 않는다. 오른쪽 끝의 스위치를 누른다.
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 1, dy: 0.5)).withOffset(CGVector(dx: -30, dy: 0)).tap()
        shot("flow-morning")
        XCTAssertEqual(toggle.value as? String, "1")
        // 권한을 묻는 창은 앱이 아니라 iOS가 띄운다.
        XCTAssertFalse(XCUIApplication(bundleIdentifier: "com.apple.springboard").alerts.firstMatch.waitForExistence(timeout: 2))
        // 여기서는 돌아온 뒤의 요약을 확인한다. 가장자리 밀기는 입력과 목표 화면에서 따로 시험한다.
        let back = app.navigationBars["결제 알림"].buttons["BackButton"].firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 8))
        back.tap()
        expect("내 정보와 설정")
        expect("아침 살펴보기를 켰어요")
        shot("flow-morning-enabled")
    }

    func testBackingUpAndErasing() {
        launch("-sample", "-screen", "data")
        tap(row: "백업 파일 만들기")
        asks("파일을 열 비밀번호를 정해 주세요")
        type("synthetic pass", into: app.secureTextFields["backupPassword"].firstMatch, "비밀번호")
        tap("다음")
        asks("한 번 더 적어 주세요")
        type("synthetic pasz", into: app.secureTextFields["backupAgain"].firstMatch, "비밀번호 한 번 더")
        XCTAssertFalse(app.buttons["다음"].firstMatch.isEnabled)
        expect("앞에 적은 비밀번호와 달라요.")
        app.typeText(XCUIKeyboardKey.delete.rawValue + "s")
        tap("다음")
        asks("이대로 백업할까요?")
        XCTAssertTrue(app.buttons["저장할 위치 고르기"].firstMatch.isEnabled)
        shot("flow-backup")
        // 잃을 기록이 없으므로 버릴지 묻지 않는다.
        tap("취소")

        tap("모든 기록 지우기")
        app.alerts.buttons["취소"].tap()
        expect("백업 파일 만들기")
        tap("모든 기록 지우기")
        XCTAssertTrue(app.alerts.buttons["모두 지우기"].firstMatch.wait(for: \.isHittable, toEqual: true, timeout: 8))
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
        // 처음 설치한 상태로 돌아가므로 안내도 처음부터 나온다.
        expect("구독과 고정비를 적어 보세요")
    }

    /// 입력란에 붙인 단추가 글자판이나 화면 아래로 밀리지 않아야 한다.
    private func visibleAction(_ label: String, above bottom: CGFloat) {
        let button = app.buttons[label].firstMatch
        XCTAssertTrue(button.wait(for: \.isHittable, toEqual: true, timeout: 8), label)
        XCTAssertTrue(button.isEnabled, label)
        XCTAssertGreaterThanOrEqual(button.frame.height, 47.5, label)
        XCTAssertLessThanOrEqual(button.frame.maxY, bottom + 1, label)
    }

    /// 가장 큰 글자에서도 답을 다 적고 저장할 수 있다.
    func testAddingAnAssetWithTheLargestText() {
        launch("-empty", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "ask-amount")
        type("500000", into: "assetAmount")
        shot("flow-largest-amount")
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 8))
        visibleAction("다음", above: app.keyboards.firstMatch.frame.minY)
        visibleAction("바로 저장", above: app.keyboards.firstMatch.frame.minY)
        for _ in 0..<4 where !app.buttons["자산 저장"].firstMatch.exists { tap(app.buttons["건너뛰기"].exists ? "건너뛰기" : "다음") }
        shot("flow-largest-review")
        visibleAction("자산 저장", above: app.frame.maxY)
        tap("자산 저장")
        expect("자산에 적었어요.")
    }

    /// 확인 화면의 잔액을 고친 뒤에 한 번 더 저장해야 원장에 반영된다.
    func testEditingAnAssetWithTheLargestText() {
        launch("-sample", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "edit-asset")
        asks("무엇을 고칠까요?")
        let save = app.buttons["오늘 금액으로 저장"].firstMatch
        let amount = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "잔액")).firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 8) && amount.waitForExistence(timeout: 8))
        for _ in 0..<5 {
            if amount.frame.maxY <= save.frame.minY { break }
            app.swipeUp(velocity: .slow)
        }
        XCTAssertTrue(amount.isHittable)
        amount.tap()
        XCTAssertTrue(app.textFields["assetAmount"].firstMatch.waitForExistence(timeout: 8))
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 8))
        app.typeText("12000000")
        shot("flow-largest-fix-asset")
        visibleAction("바꾸기", above: app.keyboards.firstMatch.frame.minY)
        tap("바꾸기")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8))
        expect("12,000,000원")
        visibleAction("오늘 금액으로 저장", above: app.frame.maxY)
        save.tap()
        expect("금액을 저장했어요.")
    }

    /// 가로 화면에서 적는 동안 입력란은 위 막대와 글자판 사이에 다 보인다. 적기 전에 돌려도, 적다가 돌려도 같다.
    func testWritingAQuestionInLandscape() {
        launch("-empty", "-screen", "assistant")
        let field = named("assistant-input"), send = app.buttons["보내기"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        func isWhole(_ name: String) {
            let bar = app.navigationBars.firstMatch.frame.maxY, keyboard = app.keyboards.firstMatch.frame.minY
            XCTAssertGreaterThanOrEqual(send.frame.minY, bar - 1, name)
            // 보내기 단추 아래로 입력란의 테두리까지 5pt가 더 있다.
            XCTAssertLessThanOrEqual(send.frame.maxY + 5, keyboard + 1, name)
            // 회전 직후에는 이전 방향의 글자판이 아직 내려가는 중이다.
            shot(name)
        }
        XCUIDevice.shared.orientation = .landscapeLeft
        type("넷플릭스 해지 방법 알려줘", into: field, "질문 입력란")
        isWhole("flow-landscape-typing")
        XCUIDevice.shared.orientation = .portrait
        isWhole("flow-portrait-typing")
        XCUIDevice.shared.orientation = .landscapeLeft
        isWhole("flow-landscape-turned")
    }

    /// 낮은 화면에서 가장 큰 글자로 길게 적어도 입력란이 위 막대 뒤로 올라가지 않는다.
    func testWritingALongQuestionInLandscapeWithTheLargestText() {
        launch("-empty", "-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL", "-screen", "assistant")
        let field = named("assistant-input")
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        XCUIDevice.shared.orientation = .landscapeLeft
        type(String(repeating: "이번 달 구독료를 줄이려면 무엇부터 볼까 ", count: 4), into: field, "질문 입력란")
        shot("flow-largest-landscape")
        XCTAssertGreaterThanOrEqual(field.frame.minY, app.navigationBars.firstMatch.frame.maxY - 1)
        XCTAssertLessThanOrEqual(app.buttons["보내기"].firstMatch.frame.maxY, app.keyboards.firstMatch.frame.minY + 1)
    }

    // MARK: 처음 안내

    /// 다섯 탭을 차례로 보고 시작하면 다시 나오지 않는다.
    func testTheFirstGuideWalksThroughEveryTab() {
        launch("-empty", "-guide")
        for (number, title) in [
            "구독과 고정비를 적어 보세요", "돈을 종류별로 모아 봐요", "말로 묻고 기록해요", "목표와 확인할 날을 정해요", "막히면 여기를 보세요",
        ].enumerated() {
            expect(title)
            shot("flow-first-\(number + 1)")
            XCTAssertEqual(app.buttons["건너뛰기"].exists, number < 4)
            // 카드가 누르라고 하는 예시는 카드에 가리지 않는다.
            if number == 2 {
                let example = app.buttons.matching(NSPredicate(format: "label CONTAINS '넷플릭스 17,000원 매달 5일'")).firstMatch
                XCTAssertTrue(example.waitForExistence(timeout: 8) && example.isHittable)
            }
            tap(number < 4 ? "다음" : "시작하기")
        }
        expect("구독 해지 안내")
        for tab in ["공간", "내 정보", "오늘"] {
            select(tab)
            XCTAssertFalse(app.buttons["다음"].waitForExistence(timeout: 1), "\(tab)에 끝난 안내가 남아 있어요")
        }
    }

    /// 건너뛰면 사라지고, 사용법에서 다시 볼 수 있다. 들어간 화면에는 카드가 없다.
    func testSkippingTheGuideAndSeeingItAgain() {
        launch("-empty", "-guide")
        select("내 정보")
        expect("막히면 여기를 보세요")
        tap(row: "사용법")
        expect("무엇을 하고 싶으세요?")
        XCTAssertTrue(app.buttons["건너뛰기"].waitForNonExistence(timeout: 4))
        // 입력란이 아래에 붙은 LEAP AI에서도 다시 볼 곳을 알려 준다.
        select("LEAP AI")
        tap("건너뛰기")
        expect("에서 다시 볼 수 있어요")
        XCTAssertTrue(app.buttons["다음"].waitForNonExistence(timeout: 4))
        select("내 정보")
        tap("처음 안내 다시 보기")
        expect("구독과 고정비를 적어 보세요")
        expect("탭 5개 가운데 1개를 봤어요")
        // 숨긴 공간은 누르라고 하지 않고, 순서를 바꾸는 동안에는 카드가 없다.
        select("공간")
        expect("돈을 종류별로 모아 봐요")
        tap("편집")
        XCTAssertTrue(app.buttons["건너뛰기"].waitForNonExistence(timeout: 4))
        tap("완료")
        expect("돈을 종류별로 모아 봐요")
        // 다시 시작한 단추가 있던 사용법은 닫혀 있어, 탭을 직접 눌러도 카드가 나온다.
        select("내 정보")
        expect("막히면 여기를 보세요")
    }

    /// 대화를 시작한 뒤에 다시 보면 카드가 없는 LEAP AI를 건너뛰고 끝까지 간다.
    func testTheGuideEndsAfterAConversation() {
        launch("-empty", "-screen", "assistant")
        tap(row: "넷플릭스 17,000원 매달 5일")
        tap("보내기")
        expect("이렇게 기록할까요?")
        select("내 정보")
        tap(row: "사용법")
        tap("처음 안내 다시 보기")
        for title in ["구독과 고정비를 적어 보세요", "돈을 종류별로 모아 봐요", "목표와 확인할 날을 정해요"] {
            expect(title)
            tap("다음")
        }
        expect("막히면 여기를 보세요")
        tap("시작하기")
        expect("구독 해지 안내")
        // 모두 지우면 대화도 비우고 처음부터 센다.
        select("내 정보")
        tap(row: "데이터 관리")
        tap("모든 기록 지우기")
        app.alerts.buttons["모두 지우기"].tap()
        expect("탭 5개 가운데 1개를 봤어요")
    }

    /// 사용법의 줄은 그 화면을 바로 연다.
    func testTheManualOpensScreens() {
        launch("-empty", "-screen", "manual")
        tap(rowStarting: "결제 문자로 적기")
        expect("붙여 넣어 주세요")
        tap("취소")
        tap(rowStarting: "통장과 대출 적기")
        XCTAssertTrue(app.navigationBars.firstMatch.waitForExistence(timeout: 8))
        XCTAssertTrue(element("무엇을 하고 싶으세요?").waitForNonExistence(timeout: 8))
        shot("flow-manual-asset")
    }

    /// 큰 글자로 대화 안내부터 열어도 로딩에 머물지 않고 안내를 닫고 적을 수 있다.
    func testLargeChatGuideIsReady() {
        launch("-empty", "-guide", "-screen", "assistant", "-UIPreferredContentSizeCategoryName",
               "UICTContentSizeCategoryAccessibilityXL")
        expect("말로 묻고 기록해요")
        let field = named("assistant-input")
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        XCTAssertTrue(named("openers").waitForExistence(timeout: 8))
        let skip = app.buttons["건너뛰기"].firstMatch
        XCTAssertTrue(skip.isHittable)
        XCTAssertLessThanOrEqual(field.frame.maxY, skip.frame.minY)
        shot("flow-large-chat-guide")
        skip.tap()
        XCTAssertTrue(skip.waitForNonExistence(timeout: 8))
        type("이번 달 정기지출 얼마야?", into: field, "질문 입력란")
        XCTAssertTrue(app.buttons["보내기"].firstMatch.isEnabled)
        shot("flow-large-chat-typing")
    }

    /// 가로로 돌리면 카드가 한 줄로 줄고 단추는 그대로 눌린다. 보이지 않는 설명은 제목에 이어 읽는다.
    func testTheGuideStaysUsableInLandscape() {
        launch("-empty", "-guide")
        expect("구독과 고정비를 적어 보세요")
        XCUIDevice.shared.orientation = .landscapeLeft
        expect("구독과 고정비를 적어 보세요. 정기지출 추가")
        let skip = app.buttons["건너뛰기"].firstMatch
        for title in ["정기지출 추가", "해지 방법 찾기"] {
            let action = app.buttons[title].firstMatch
            XCTAssertTrue(action.wait(for: \.isHittable, toEqual: true, timeout: 8))
            XCTAssertLessThanOrEqual(action.frame.maxY, skip.frame.minY, "가로 안내가 ‘\(title)’ 단추를 가려요")
        }
        shot("flow-first-landscape")
        tap("다음")
        expect("돈을 종류별로 모아 봐요")
        tap("다음")
        // 낮은 화면에서도 처음 할 말의 줄은 카드에 가리지 않고, 안내 창은 쓸어내려 닫는다.
        tap("더 보기")
        let title = app.staticTexts["말로 기록하기"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 8))
        shot("flow-more-landscape")
        pullDown(title)
        XCTAssertTrue(title.waitForNonExistence(timeout: 8))
        XCTAssertTrue(app.buttons["더 보기"].firstMatch.isHittable)
        shot("flow-assistant-landscape")

        // 하나만 고치는 창에는 닫는 단추가 없어 가로 화면에서도 쓸어내려 닫혀야 한다.
        XCUIDevice.shared.orientation = .portrait
        launch("-sample", "-screen", "edit-asset")
        asks("무엇을 고칠까요?")
        XCUIDevice.shared.orientation = .landscapeLeft
        tap(rowStarting: "종류")
        asks("무엇을 적을까요?")
        shot("flow-fix-landscape")
        let question = app.staticTexts["무엇을 적을까요?"].firstMatch
        pullDown(question)
        XCTAssertTrue(question.waitForNonExistence(timeout: 8))
        XCTAssertTrue(app.buttons["취소"].firstMatch.isHittable)
    }

    /// 안내대로 결제 문구를 붙여 넣어 첫 지출을 적는다. 적고 나도 안내는 이어진다.
    func testWritingTheFirstExpenseFromAMessage() {
        launch("-empty", "-guide")
        tap("정기지출 추가")
        tap(row: "결제 문구 붙여 넣기")
        let write = app.buttons["이 내용으로 적기"].firstMatch
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "예: 넷플릭스")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 8))
        // 읽은 결제가 없으면 아래 단추도 없다.
        XCTAssertFalse(write.exists)
        // 연도가 없는 날짜는 가까운 지난 날로 읽으므로 사흘 전으로 적는다.
        let day = DateFormatter()
        day.locale = Locale(identifier: "en_US_POSIX")
        day.dateFormat = "MM/dd"
        type("넷플릭스 17,000원 승인 \(day.string(from: Date.now.addingTimeInterval(-3 * 86_400))) 09:12", into: field, "결제 문구")
        expect("17,000원")
        shot("flow-paste")
        tap("이 내용으로 적기")
        expect("붙여 넣은 글에서 읽은 내용이에요")
        // 되돌아가면 붙여 넣은 글이 그대로 있다.
        goBack()
        expect("붙여 넣어 주세요")
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8), "돌아왔을 때 자판이 단추를 덮지 않아야 해요")
        shot("flow-paste-back")
        XCTAssertTrue(write.waitForExistence(timeout: 8) && write.isEnabled)
        tap("이 내용으로 적기")
        asks("이대로 저장할까요?")
        tap("지출 저장")
        // 저장하면 시작한 오늘 화면으로 돌아온다.
        expect("넷플릭스 지출을 저장했어요.")
        expect("이번 달 정기지출")
        expect("적은 내용을 여기에서 확인해요")
        shot("flow-paste-saved")
        tap("다음")
        expect("돈을 종류별로 모아 봐요")
    }

    /// 해지를 신청한 뒤의 결제면 그 기록부터 보여 준다. 보고 돌아와도 붙여 넣은 글은 남아 있다.
    func testAMessageAfterCancelling() {
        launch("-sample", "-screen", "paste-review")
        tap("해지 기록 확인")
        expect("해지 신청일")
        // 기록에서 더 들어가도 시트 안에서 한 단계씩 돌아온다.
        tap(row: "해지 방법 보기")
        tap("기록으로 돌아가기")
        tap("날짜 및 알림 수정")
        asks("무엇을 고칠까요?")
        tap("수정 저장")
        expect("확인 일정을 수정했어요")
        goBack()
        expect("해지 기록이 있어요")
        shot("flow-paste-review")
        tap("해지 기록 확인")
        tap("기록 삭제")
        app.alerts.buttons["삭제"].tap()
        expect("기록을 삭제했어요")
        expect("붙여 넣어 주세요")
        XCTAssertFalse(element("해지 기록이 있어요").exists)
    }

    /// 읽을 수 없는 글이면 까닭을 알려 주고, 직접 적을 화면으로 되돌아간다.
    func testAMessageThatCannotBeRead() {
        launch("-empty")
        tap("정기지출 추가")
        tap(row: "결제 문구 붙여 넣기")
        let field = app.descendants(matching: .any).matching(NSPredicate(format: "placeholderValue BEGINSWITH %@", "예: 넷플릭스")).firstMatch
        type("넷플릭스 17,000원 승인취소", into: field, "결제 문구")
        expect("취소된 결제예요")
        // 자판에 닫는 키가 없으므로 화면을 밀어 내린다. 적는 칸을 밀면 커서가 잡힐 수 있어 그 위의 안내를 민다.
        let note = element("단추가 흐리면").coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        note.press(forDuration: 0.05, thenDragTo: note.withOffset(CGVector(dx: 0, dy: -150)))
        XCTAssertTrue(app.keyboards.firstMatch.waitForNonExistence(timeout: 8), "화면을 밀어도 자판이 내려가지 않아요")
        shot("flow-paste-problem")
        tap("직접 입력하기")
        // 새로 연 화면이면 '취소' 대신 뒤로 가기가 있다.
        asks("무엇을 내고 있나요?")
        XCTAssertTrue(app.buttons["취소"].firstMatch.exists)
        tap(row: "결제 문구 붙여 넣기")
        expect("붙여 넣어 주세요")
    }

    /// 긴 화면을 끝까지 밀면 마지막 단추가 떠 있는 탭 막대 위로 올라와야 한다.
    func testLongScreensEndAboveTheTabBar() {
        for (screen, id, last) in [
            ("today", "today-find-cancel", "해지 방법 찾기"),
            ("expenses", "space-add-expense", "정기지출 추가"),
            ("assets", "space-add-asset", "자산 추가"),
        ] {
            launch("-sample", "-screen", screen)
            if screen == "today" { expect("가족 여행 점검") }
            // 예시를 채우는 동안 보이는 오늘 탭과 제목 옆에도 같은 이름의 단추가 있다.
            let button = app.buttons[id].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 8), "\(screen)에 ‘\(last)’ 단추가 없어요")
            XCTAssertEqual(button.label, last)
            for _ in 1...8 where button.frame.maxY >= app.tabBars.firstMatch.frame.minY { app.swipeUp() }
            shot("flow-\(screen)-end")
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
