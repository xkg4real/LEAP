import Foundation
import Testing
@testable import LEAP

/// 차례를 정하는 규칙과 묻는 말은 `shared`의 시험이 확인한다. 여기서는 초안과 공용 코어를 잇는 다리와, 아이폰에만 있는 계산을 본다.
@MainActor
struct StepTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    // MARK: 차례

    @Test func asksForANewAssetInOrder() async {
        let model = await open()
        var draft = AssetDraft(kind: "SAVINGS")
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        #expect(items().filter(\.isAsked).map(\.key) == ["kind", "amount", "name", "maturity"])

        var trail = StepTrail().begun(items())
        #expect(trail.counts && trail.current(items()) == "kind" && !trail.canGoBack(items()))
        trail = trail.passing("kind", items())
        draft.amount = "1000000"
        trail = trail.passing("amount", items()).passing("name", items())
        #expect(trail.current(items()) == "maturity")
        draft.mature(on: model.today + 90)
        trail = trail.passing("maturity", items())
        #expect(trail.current(items()).isEmpty && trail.goingBack(items()).current(items()) == "maturity")

        // 답한 줄을 눌러 돌아가 종류를 바꾸면 만기는 묻지 않고, 지나온 자리에서도 빠진다.
        trail = trail.going(to: "kind")
        draft.choose("INVEST")
        #expect(draft.maturity == nil && !draft.hasMaturity && !items().contains { $0.key == "maturity" })
        #expect(trail.passing("kind", items()).current(items()).isEmpty)
    }

    @Test func showsWhatIsAlreadyWrittenFirst() async throws {
        let model = await open()
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "비상금", amount: "1000000")) == nil)
        let saved = try #require(model.assetDraft(model.book.assets.first?.id))
        var items = model.questions(saved, reminders: true)
        let review = StepTrail(isSaved: true).begun(items)
        #expect(!review.counts && review.current(items).isEmpty && !review.canGoBack(items))
        #expect(model.check(saved).header == "비상금" && model.check(saved).subtitle?.hasSuffix("에 확인한 금액 1,000,000원") == true)

        // 대화에서 온 초안은 빠진 금액만 묻는다.
        var spoken = AssetDraft(kind: "SAVINGS", name: "여행 적금")
        items = model.questions(spoken, reminders: true)
        let trail = StepTrail(isHanded: true).begun(items)
        #expect(!trail.counts && trail.current(items) == "amount")
        spoken.amount = "500000"
        items = model.questions(spoken, reminders: true)
        #expect(trail.passing("amount", items).current(items).isEmpty)
    }

    @Test func offersToSaveEarlyOnlyAfterTheAmount() async {
        let model = await open()
        let draft = AssetDraft(kind: "SAVINGS", amount: "1000000")
        let items = model.questions(draft, reminders: true)
        let trail = StepTrail().begun(items)
        #expect(items.filter { trail.savesEarly($0, items, canSave: model.check(draft).isReady) }.map(\.key) == ["amount"])
        #expect(!items.contains { trail.savesEarly($0, items, canSave: false) })
    }

    @Test func clearsOnlyTheSkippedAnswer() {
        var draft = AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "500000", hasMaturity: true, maturity: 20_500, reminds: true)
        draft.skip("maturity")
        #expect(draft == AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "500000"))
        draft.skip("name")
        #expect(draft == AssetDraft(kind: "SAVINGS", amount: "500000"))
    }

    // MARK: 정기지출

    @Test func asksForANewExpenseInOrder() async {
        let model = await open()
        var draft = ExpenseDraft()
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        #expect(items().filter(\.isAsked).map(\.key) == ["service", "amount", "cycle", "day", "extras"])
        var trail = StepTrail().begun(items())
        #expect(trail.counts && trail.current(items()) == "service")
        draft.choose(.listed("netflix"))
        trail = trail.passing("service", items())
        draft.amount = "17000"
        trail = trail.passing("amount", items())
        draft.pay(every: 1)
        trail = trail.passing("cycle", items())
        #expect(trail.current(items()) == "day")
        draft.day = "31"
        trail = trail.passing("day", items())
        #expect(trail.current(items()) == "extras")
        var check: ExpenseCheck { model.check(draft) }
        #expect(check.isReady && check.header == "구독 등록" && check.subtitle == nil)
        #expect(check.summary == "매월 31일 · 17,000원" && check.isMonthEnd)

        // 체험을 켜면 첫 결제일이 새로 비어 그것을 묻고, 끄면 적어 둔 날로 돌아온다.
        draft.isTrial = true
        trail = trail.passing("extras", items())
        #expect(trail.current(items()) == "date" && !check.isReady)
        draft.trialDate = model.today + 14
        #expect(trail.passing("date", items()).current(items()).isEmpty && check.date == model.today + 14)
        draft.isTrial = false
        #expect(items().first { $0.key == "day" }?.answer == "31일")
    }

    /// 고른 것에 따라 이미 답한 질문과 다시 물을 질문이 달라진다.
    @Test func asksOnlyWhatTheChosenItemNeeds() async {
        let model = await open()
        var draft = ExpenseDraft()
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        func adds() -> [String] { model.amountAdds(draft) { _ in }.map(\.label) }
        func next(_ pick: ServicePick, _ trail: StepTrail) -> StepTrail {
            let (passing, asking) = draft.choose(pick)
            return trail.answering(passing).asking(asking).passing("service", items())
        }
        // 월세는 이름과 구분을 고른 셈이다.
        var trail = next(.housing("월세"), StepTrail().begun(items()))
        #expect(items().filter(\.isAsked).map(\.key) == ["service", "name", "sort", "amount", "cycle", "day", "extras"])
        #expect(trail.current(items()) == "amount" && draft.picked == .housing("월세") && adds() == ["+1만", "+5만", "+10만"])
        #expect(model.check(draft).isBill && !items().contains { $0.key == "trial" })
        // 직접 입력으로 바꾸면 월세의 이름과 구분을 남기지 않는다.
        trail = next(.custom(""), trail.going(to: "service"))
        #expect(trail.current(items()) == "name" && draft == ExpenseDraft(service: "custom") && draft.picked == nil)
        // 찾던 이름은 이름 칸에 들어간다.
        draft = ExpenseDraft()
        trail = next(.custom("새봄헬스"), StepTrail().begun(items()))
        #expect(trail.current(items()) == "name" && draft.name == "새봄헬스" && adds() == ["+1천", "+5천", "+1만"])
        // 보험료처럼 읽히는 이름이면 고정비를 미리 골라 두기만 한다.
        #expect(!model.check(draft).seemsBill)
        draft.name = "새봄 보험"
        #expect(model.check(draft).seemsBill && !model.check(draft).isBill)
        draft.currency = "USD"
        #expect(adds() == ["+1", "+5", "+10"] && model.check(draft).unit == " USD" && model.check(draft).usesDecimals)
    }

    @Test func asksNothingMoreAboutAnIncludedSubscription() async {
        let model = await open()
        var draft = ExpenseDraft(service: "netflix")
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        let trail = StepTrail().begun(items()).passing("service", items())
        draft.pay(every: 0)
        #expect(items().filter(\.isAsked).map(\.key) == ["service", "cycle"])
        #expect(trail.answering(["cycle"]).passing("amount", items()).current(items()).isEmpty)
        #expect(model.check(draft).isReady && model.check(draft).cycle == 0 && model.check(draft).summary == nil)

        // 고정비에는 '따로 내지 않음'이 없어 그 전에 고른 주기로 돌아간다. 구독으로 되돌리면 다시 포함된 것이다.
        let yearly = ExpenseDraft(service: "custom", name: "새봄헬스", cycle: 12)
        draft = yearly
        draft.pay(every: 0)
        draft.isFixed = true
        #expect(model.check(draft).cycle == 12 && items().contains { $0.key == "date" })
        draft.isFixed = false
        #expect(model.check(draft).cycle == 0)
        draft.pay(every: 12)
        #expect(draft == yearly)
    }

    @Test func payingSeparatelyRequiresChoosingADay() async throws {
        let model = await open()
        let conversation = Conversation(pause: .zero)
        conversation.refresh(model)
        await conversation.ask("티빙 포함 등록해줘", model)
        guard case .expense(let card) = conversation.turns.last?.record?.form else {
            Issue.record("포함된 구독의 입력 화면을 열 수 있어야 한다")
            return
        }
        // 대화 카드와 저장한 항목 모두 따로 내기로 바꾸면 결제일을 새로 묻는다.
        func checkDay(_ included: ExpenseDraft) throws {
            #expect(included.cycle == 0 && model.check(included).isReady)
            var draft = included
            draft.pay(every: 1)
            draft.amount = "9500"
            let day = try #require(model.questions(draft, reminders: true).first { $0.key == "day" })
            #expect(day.isMissing && day.answer == nil && !model.check(draft).isReady)
            draft.day = "1"
            #expect(model.check(draft).isReady)
        }
        try checkDay(card)
        #expect(await model.save(card) == nil)
        let id = try #require(model.book.expenses.first?.id)
        let saved = try #require(model.expenseDraft(id))
        try checkDay(saved)
    }

    @Test func asksWhichAccountOnlyForTheSecondOne() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "31")) == nil)
        var draft = ExpenseDraft(service: "netflix", amount: "9500", day: "3")
        func label() -> StepItem? { model.questions(draft, reminders: true).first { $0.key == "label" } }
        #expect(label()?.isAsked == true && label()?.isMissing == true && label()?.problem == nil && !model.check(draft).isReady)
        draft.label = "부모님"
        #expect(label()?.isMissing == false && model.check(draft).message == "넷플릭스 · 부모님 지출을 저장했어요.")
        #expect(await model.save(draft) == nil)

        // 적어 둔 지출은 무엇인지 묻지 않고 한 장부터 보여 준다. 다른 서비스에는 계정 이름을 묻지 않는다.
        let saved = try #require(model.expenseDraft("netflix")), items = model.questions(saved, reminders: true)
        #expect(!items.contains { $0.key == "service" } && StepTrail(isSaved: true).begun(items).current(items).isEmpty)
        #expect(model.check(saved).header == "넷플릭스" && model.check(saved).subtitle == "구독")
        draft = ExpenseDraft(service: "tving")
        #expect(label()?.isAsked == false && label()?.isListed == true)
    }

    /// 달력에서 고른 날은 다시 묻지 않는다. 매월이 아니면 날짜를 고른다.
    @Test func keepsTheDayPickedOnTheCalendar() async {
        let model = await open()
        var draft = ExpenseDraft()
        draft.fill(on: 20_818)
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        var trail = StepTrail(passed: ["day"]).begun(items())
        #expect(trail.current(items()) == "service" && items().first { $0.key == "day" }?.answer == "31일")
        draft.choose(.listed("tving"))
        trail = trail.passing("service", items())
        draft.amount = "9500"
        trail = trail.passing("amount", items())
        #expect(trail.passing("cycle", items()).current(items()) == "extras")
        draft.pay(every: 12)
        #expect(trail.passing("cycle", items()).current(items()) == "date")
    }

    @Test func offersNoRemindersInTheExample() async {
        let model = await open()
        model.startExample("NORMAL")
        let expense = model.questions(ExpenseDraft(), reminders: true), plan = model.questions(PlanDraft(), reminders: true)
        #expect(!expense.contains { $0.key == "alarm" } && expense.first { $0.key == "extras" }?.ask == "무료 체험 중인가요?")
        #expect(plan.map(\.key) == ["kind", "amount", "day", "label", "checked"])
    }

    // MARK: 입출금 일정

    @Test func asksForANewPlanInOrder() async throws {
        let model = await open()
        var draft = try #require(model.planDraft(nil, kind: "SAVINGS"))
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        #expect(items().filter(\.isAsked).map(\.key) == ["kind", "amount", "day", "label", "askAlarm"])
        // 종류를 정하고 열었으면 금액부터 묻는다.
        var trail = StepTrail(passed: ["kind"]).begun(items())
        #expect(trail.current(items()) == "amount" && items().first { $0.key == "amount" }?.ask == "얼마를 넣나요?")
        #expect(model.amountAdds(draft) { _ in }.map(\.label) == ["+1만", "+10만", "+100만"])
        draft.amount = "300000"
        trail = trail.passing("amount", items())
        draft.day = "31"
        trail = trail.passing("day", items())
        #expect(trail.current(items()) == "label")
        draft.skip("label")
        trail = trail.passing("label", items())
        #expect(trail.current(items()) == StepItem.alarm)
        draft.acceptAlarm()
        #expect(draft.reminds && trail.passing(StepItem.alarm, items()).current(items()).isEmpty)
        let check = model.check(draft)
        #expect(check.isReady && check.isMonthEnd && check.mark == "savings" && check.header == "적금 등록")
        #expect(check.message == "적금 일정을 저장했어요.")
    }

    /// 이름을 짓지 않은 일정은 종류를 바꾸면 이름도 바뀐다.
    @Test func namesAPlanAfterItsKind() async throws {
        let model = await open()
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25")) == nil)
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "27")) == nil)
        var salary = try #require(model.planDraft(model.book.plans.first { $0.title == "월급" }?.id))
        var travel = try #require(model.planDraft(model.book.plans.first { $0.title == "여행 적금" }?.id))
        (salary.kind, travel.kind) = ("DEPOSIT", "CMA")
        #expect(model.check(salary).header == "기타 입금" && model.check(salary).message == "기타 입금 일정을 수정했어요.")
        #expect(model.check(travel).header == "여행 적금" && model.check(travel).mark == "cma")
    }

    @Test func clearsOnlyTheSkippedAnswerOfOtherForms() {
        var expense = ExpenseDraft(service: "netflix", label: "부모님", amount: "17000", day: "5", reminds: true)
        expense.skip("extras")
        expense.skip("label")
        #expect(expense == ExpenseDraft(service: "netflix", amount: "17000", day: "5", reminds: true))
        var plan = PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "27", reminds: true)
        plan.skip(StepItem.alarm)
        #expect(plan == PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "27"))
        plan.skip("label")
        #expect(plan == PlanDraft(kind: "SAVINGS", amount: "300000", day: "27"))
    }

    // MARK: 금액 칸

    @Test func keepsTheCaretAroundTheCommas() {
        func change(_ shown: String, _ at: Int, _ length: Int, _ typed: String) -> String {
            let (raw, caret) = AmountTyping.change(shown: shown, range: NSRange(location: at, length: length), with: typed, decimals: false)
            return "\(raw) \(caret)"
        }
        // 끝에 이어 적으면 "12,345"의 끝, "1,2|34"의 가운데에 넣으면 "12,9|34"에 선다.
        #expect(change("1,234", 5, 0, "5") == "12345 6" && change("1,234", 3, 0, "9") == "12934 4")
        // "1,|234"에서 지우면 쉼표 앞의 1이 지워지고, "12,3|45"에서 지우면 "1,2|45"가 된다.
        #expect(change("1,234", 1, 1, "") == "234 0" && change("12,345", 3, 1, "") == "1245 3")
        // 모두 고른 채 새로 적거나 문구에서 복사한 금액을 붙여 넣는다.
        #expect(change("17,000", 0, 6, "9") == "9 1" && change("", 0, 0, "₩1,200,000원") == "1200000 9")
    }

    @Test func readsTheDecimalPointOfTheRegion() {
        func type(_ typed: String, after shown: String, decimals: Bool = true, point: String) -> String {
            AmountTyping.change(shown: shown, range: NSRange(location: shown.utf16.count, length: 0), with: typed, decimals: decimals, point: point).raw
        }
        #expect(type(",", after: "1,234", point: ",") == "1234.")
        #expect(type(".", after: "20", point: ".") == "20.")
        // 붙여 넣은 쉼표와 원화의 쉼표는 자릿수를 나눈 것이다.
        #expect(type("1,234.50", after: "", point: ",") == "1234.50")
        #expect(type(",", after: "1,234", decimals: false, point: ",") == "1234")
    }

    // MARK: 달력

    @Test func laysOutTheMonth() {
        // 2027년 3월 3일
        let march = MonthPage.holding(20_880)
        #expect(march.year == 2027 && march.month == 3)
        let page = march.moved(by: -1)
        // 2027년 2월 1일은 월요일이다.
        #expect(page.year == 2027 && page.month == 2 && page.lead == 1 && page.count == 28)
        #expect(page.first + Int64(page.count) == march.first)
        let next = page.moved(by: 10).moved(by: 1)
        #expect(next.year == 2028 && next.month == 1 && next.moved(by: 1).count == 29)
        #expect(MonthPage.spoken(page.first) == "2027년 2월 1일")
    }
}
