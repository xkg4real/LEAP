import Foundation
import Testing
@testable import LEAP

/// 정기지출, 구독, 고정비, 입출금, 자산 화면에 적을 값이 기록에서 그대로 나오는지 본다. 계산 규칙은 `shared`의 시험이 확인한다.
@MainActor
struct MoneyTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open(example: String? = nil) async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        if let example { model.startExample(example) }
        return model
    }

    @Test func splitsExpensesIntoSubscriptionsAndBills() async {
        let model = await open()
        for draft in [
            ExpenseDraft(service: "netflix", amount: "17000", day: "31"),
            ExpenseDraft(service: "claude", currency: "USD", amount: "20.00", day: "1"),
            ExpenseDraft(service: "youtube", cycle: 0),
            ExpenseDraft(service: "mobile", amount: "55000", day: "1"),
            ExpenseDraft(service: "custom", name: "자동차세", isFixed: true, amount: "120000", cycle: 6, next: model.today + 80),
            ExpenseDraft(service: "custom", name: "도메인", amount: "33000", cycle: 12, next: model.today + 50),
        ] { #expect(await model.save(draft) == nil) }

        let book = model.book
        let isFirstDay = book.month.day == 1
        #expect(book.subscriptions.rows.map(\.id) == ["claude", "netflix"])
        #expect(book.subscriptions.rows.first?.note == "\(book.month.number)월 1일 · \(isFirstDay ? "예정" : "일정 지남")")
        #expect(book.subscriptions.rows.last?.note.hasSuffix("일 · 예정") == true)
        #expect(book.subscriptions.foreign == "USD 20.00" && book.subscriptions.average == "19,750원 + USD 20.00")
        #expect(book.bills.rows.map(\.note) == ["1일 · \(isFirstDay ? "오늘" : "일정 지남")"])
        #expect(book.bills.rest == (isFirstDay ? "55,000원" : "0원") && book.bills.foreign == nil && book.bills.average == "75,000원")
        // 다음 결제일이 가까운 것부터이고, 따로 내지 않는 구독은 마지막이다.
        #expect(book.absent.map(\.title).prefix(2) == ["도메인", "자동차세"] && book.absent.last?.id == "youtube")
        #expect(book.absent.map(\.isFixed) == [false, true, false])
        // 지난달 금액은 예시에만 있다.
        #expect(book.billTrend == nil)
    }

    /// 날짜가 붙은 줄은 좁아서 계정을 설명에 적는다. 오늘 것도 며칠인지 적고, 몇 달마다 내는지와 빼는 달은 적지 않는다.
    @Test func datedRowsKeepTheAccountInTheNote() async {
        let model = await open()
        let day = model.book.month.day
        #expect(await model.save(ExpenseDraft(service: "netflix", label: "가족", amount: "17000", day: "\(day)")) == nil)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "자동차세", isFixed: true, amount: "120000", cycle: 6, next: model.today)) == nil)
        #expect(await model.exclude("netflix", true) == nil)
        let rows = model.book.upcoming
        #expect(rows.map(\.name) == ["넷플릭스", "자동차세"] && rows.map(\.title) == ["넷플릭스 · 가족", "자동차세"])
        #expect(rows.map(\.note) == ["구독료 · 가족", "고정비"] && rows.map(\.day) == ["\(day)일", "\(day)일"])
    }

    @Test func editingAConfirmedPlanRequiresCheckingTheNewTerms() async throws {
        let model = await open()
        #expect(await model.save(PlanDraft(kind: "SAVINGS", amount: "400000", day: "2", isChecked: true)) == nil)
        let id = try #require(model.book.plans.first?.id)
        var draft = try #require(model.planDraft(id))
        draft.label = "여행 적금"
        draft.reminds.toggle()
        draft.amount = "400,000"
        #expect(draft.isChecked)
        #expect(!model.check(draft).hasReservation && !model.check(draft).clearsReservation)
        draft.amount = "300000"
        #expect(!draft.isChecked)
        draft.isChecked = true
        draft.day = "3"
        #expect(!draft.isChecked)
        draft.isChecked = true
        draft.kind = "TRANSFER"
        #expect(!draft.isChecked)
        #expect(await model.save(draft) == nil)
        #expect(await open().planDraft(id)?.isChecked == false)
        draft.isChecked = true
        #expect(await model.save(draft) == nil)
        #expect(await open().planDraft(id)?.isChecked == true)
    }

    /// 이번 달 스위치가 꺼져 있어도 이전 달에 확인한 표시가 원장에 남아 있다.
    @Test(arguments: ["kind", "amount", "day", "checked"])
    func keepsAnEarlierConfirmationOnlyForTheSamePlan(_ edit: String) async throws {
        let last = MonthPage.holding(LocalDay.today).moved(by: -1)
        let previous = String(format: "%04d-%02d", last.year, last.month)
        let data = """
        {"version":3,"records":[],"expenses":[],
         "bankPlans":[{"id":"s","kind":"SAVINGS","label":"여행 적금","amount":500000,"day":14,
                       "remind":false,"checkedMonth":"\(previous)"}]}
        """
        let file = LedgerFile(folder: folder)
        try await file.overwrite(Data(data.utf8))
        func checkedMonth() async throws -> String? {
            let raw = try await file.read()
            let object = try JSONSerialization.jsonObject(with: #require(raw)) as? [String: Any]
            let plans = try #require(object?["bankPlans"] as? [[String: Any]])
            let plan = try #require(plans.first)
            return plan["checkedMonth"] as? String
        }

        let model = await open()
        var draft = try #require(model.planDraft("s"))
        #expect(!draft.isChecked)
        draft.reminds = true
        try #require(await model.save(draft) == nil)
        #expect(try await checkedMonth() == previous)
        let reopened = await open()
        draft = try #require(reopened.planDraft("s"))
        #expect(!draft.isChecked && draft.reminds)
        draft.label = "휴가 적금"
        draft.amount = "500,000"
        try #require(await reopened.save(draft) == nil)
        #expect(try await checkedMonth() == previous)

        switch edit {
        case "kind": draft.kind = "TRANSFER"
        case "amount": draft.amount = "600000"
        case "day": draft.day = "17"
        default: draft.isChecked = true
        }
        try #require(await reopened.save(draft) == nil)
        if draft.isChecked {
            #expect(try await checkedMonth() == reopened.monthKey)
            draft.isChecked = false
            try #require(await reopened.save(draft) == nil)
        }
        #expect(try await checkedMonth() == nil)
    }

    @Test(arguments: ["여행 적금 70만 원으로 바꿔줘", "여행 적금 날짜를 19일로 바꿔줘"])
    func changingACheckedPlanInChatAndInItsFormRequiresTheSameRecheck(_ question: String) async throws {
        let model = await open()
        let plan = PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "500000", day: "14", isChecked: true, reminds: true)
        try #require(await model.save(plan) == nil)
        let chat = Conversation(pause: .zero)
        await chat.ask(question, model)
        let turn = try #require(chat.turns.last)
        guard case .plan(let draft) = turn.record?.form else {
            Issue.record("대화에서 기존 입출금 일정을 고칠 수 있어야 해요.")
            return
        }
        let id = try #require(draft.id)
        #expect(!draft.isChecked && draft.reminds && model.planDraft(id)?.isChecked == true)
        await chat.record(turn.id, model)
        #expect(model.planDraft(id) == draft)
        await chat.undo(turn.id, model)
        #expect(model.planDraft(id)?.isChecked == true)
        try #require(await model.save(draft) == nil)
        #expect(await open().planDraft(id) == draft)
    }

    @Test func planCardsSayWhetherThisMonthWasChecked() async throws {
        let model = await open()
        let day = model.book.month.day
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "1", isChecked: true)) == nil)
        #expect(await model.save(PlanDraft(kind: "TRANSFER", label: "월세 이체", amount: "500000", day: "1")) == nil)
        #expect(await model.save(PlanDraft(kind: "CMA", amount: "100000", day: "\(day)")) == nil)
        var cards: [BankPlanRow] { model.book.plans }
        #expect(cards.map(\.note) == ["1일 · 월급 · 확인 완료", "1일 · 정기이체 · \(day == 1 ? "오늘" : "미확인")", "\(day)일 · CMA · 오늘"])
        #expect(cards.map(\.price) == ["3,000,000원", "500,000원", "100,000원"])
        #expect(cards.map(\.isChecked) == [true, false, false] && model.book.planTotal.left == 2)

        var draft = try #require(model.planDraft(cards[2].id))
        draft.isChecked = true
        #expect(await model.save(draft) == nil)
        #expect(cards[2].note == "\(day)일 · CMA · 확인 완료" && model.book.planTotal.left == 1)
    }

    /// 처음 고르는 갈래도 함께 본다. 볼 것이 있는 쪽을 먼저 보여 준다.
    @Test func recordsMoveToCompleteAfterTheReview() async throws {
        let model = await open()
        func filter(_ showsRecords: Bool?) -> SubscriptionFilter { SubscriptionFilter(model.book, showsRecords: showsRecords) }
        #expect(filter(nil) == .using && filter(true) == .reviewing)
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        #expect(model.book.reviewing.map(\.caption) == ["오늘 · 직접 결제"] && model.book.reviewed.isEmpty)
        #expect(filter(nil) == .reviewing && filter(true) == .reviewing)
        // 답에서 구독을 보러 왔으면 해지 기록만 있어도 이용 중을 보여 준다.
        #expect(filter(false) == .using)

        let id = try #require(model.book.records.first?.id)
        #expect(await model.review(id, .charged) == nil)
        #expect(model.book.reviewing.map(\.chip) == ["문의 초안"])
        #expect(await model.review(id, .resolved) == nil)
        #expect(model.book.reviewing.isEmpty && model.book.reviewed.map(\.id) == [id])
        #expect(filter(nil) == .using && filter(true) == .complete)
    }

    @Test func assetsCompareWithLastMonthAndKeepClosedItemsApart() async throws {
        let model = await open()
        let start = model.today - 62
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "통장", amount: "3000"), on: start) == nil)
        #expect(await model.save(AssetDraft(kind: "CASH", name: "지갑", amount: "500"), on: start) == nil)
        #expect(model.book.assetTotal.stale == 2 && !model.book.assets.contains(where: \.isClosed))
        for (name, amount) in [("통장", "2000"), ("지갑", "0")] {
            let id = try #require(model.book.assets.first { $0.name == name }?.id)
            var draft = try #require(model.assetDraft(id))
            draft.amount = amount
            #expect(await model.save(draft) == nil)
        }
        let total = model.book.assetTotal
        let month = model.book.month.number
        #expect(total.change == "\((month + 10) % 12 + 1)월 말보다 −1,500원" && total.added == 0 && total.stale == 0)
        #expect(total.months.last?.note == "\(month)월 현재 · 전달보다 −1,500원")
        #expect(total.months.last?.fullTitle.hasSuffix("년 \(month)월") == true)
        #expect(model.book.assets.filter(\.isClosed).map(\.name) == ["지갑"])
    }

    @Test func aLongAssetNoteBreaksBeforeTheCheckedDay() async throws {
        let model = await open()
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "통장", amount: "3000")) == nil)
        #expect(await model.save(AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "5000", hasMaturity: true, maturity: model.today + 6)) == nil)
        let notes = model.book.assets.map { $0.note.components(separatedBy: "\n") }
        try #require(notes.map(\.count) == [1, 2])
        #expect(notes[0][0] == "예금 · \(notes[1][1])" && notes[1][0].hasPrefix("적금 · 만기 "))
    }

    /// 예시의 오늘은 2026년 12월 20일이고, 그날 것까지 결제가 끝난 것으로 본다.
    @Test func theExampleComparesBillsWithLastMonth() async throws {
        let model = await open(example: "NORMAL")
        let book = model.book
        #expect(book.month.past.text == "57,000원" && book.month.rest.text == "39,000원")
        #expect(book.passed.map(\.id) == ["insurance", "youtube", "mobile"] && book.upcoming.map(\.id) == ["power", "claude"])
        #expect(book.upcoming.first?.note == "하나은행 자동이체" && book.upcoming.first?.mark == "pay-utility")
        #expect(book.subscriptions.rows.map(\.note) == ["12월 8일 · 결제", "12월 25일 · 예정"])
        #expect(book.bills.rows.map(\.note) == ["5일 납부 완료 · 2,000원 감소", "14일 납부 완료 · 변동 없음", "22일 납부 예정 · 6,000원 증가"])
        #expect(book.subscriptions.rows.map(\.mark) == ["pay-video", "pay-ai"] && book.bills.rows.map(\.mark) == ["pay-telecom", "pay-insurance", "pay-utility"])
        #expect(book.bills.rest == "30,000원")
        #expect(book.reviewing.map(\.caption) == ["12월 27일 · Google Play"])

        let trend = try #require(book.billTrend)
        #expect(trend.change == "지난달보다 4,000원 늘었어요" && trend.growth == 4_000)
        #expect(trend.before.text == "65,000원" && trend.paid.text == "39,000원" && trend.left.text == "30,000원")
        #expect(trend.steps.map(\.day) == [5, 14, 22] && trend.day == 20 && trend.days == 31 && trend.lastMonth == 11)

        await model.resumeLive()
        #expect(model.book.isEmpty && model.book.billTrend == nil)
    }

    /// 입출금 화면의 "예시 입출금 보기"가 여는 예시다.
    @Test func theTripExampleFillsTheBankAndAssetScreens() async {
        let book = await open(example: "TRIP").book
        #expect(book.plans.map(\.note) == ["10일 · 월급 · 확인 완료", "14일 · 적금 · 확인 완료", "16일 · CMA · 확인 완료"])
        #expect(book.assetTotal.title == "순자산" && book.assetTotal.amount == "8,200,000원")
        #expect(book.assetTotal.change == "11월 말보다 +1,000,000원" && book.assetTotal.months.count == 6)
        #expect(book.assetTotal.months.last?.fullTitle == "2026년 12월" && book.assetTotal.parts.count == 3)
    }
}
