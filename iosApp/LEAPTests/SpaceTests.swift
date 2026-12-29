import Foundation
import Testing
@testable import LEAP

/// 공간의 규칙은 `shared`의 시험이 확인한다. 여기서는 화면까지 넘어오는 값과 저장, 지우기를 본다.
@MainActor
struct SpaceTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    private func tripExample() async -> LedgerModel {
        let model = await open()
        model.startExample("TRIP")
        return model
    }

    @Test func arrangesTheFourSpaces() {
        func shown(_ order: SpaceOrder) -> [String] { order.items.filter(\.isShown).map(\.id) }
        let start = SpaceOrder("")
        #expect(start.text == "expense,bank,savings,asset")
        #expect(start.items.map(\.title) == ["정기지출", "수입·이체", "예·적금", "자산"])
        #expect(start.items.map(\.canMoveUp) == [false, true, true, true])
        #expect(SpaceOrder("가계부") == start)

        let moved = start.toggling("asset").movingUp("savings")
        #expect(moved.text == "expense,savings,bank,-asset")
        #expect(moved.items.last?.id == "asset" && moved.items.last?.isShown == false)
        let pinned = moved.pinning("savings", true)
        #expect(shown(pinned) == ["savings", "expense", "bank"])
        #expect(pinned.items.first?.isPinned == true)
        // 맨 앞에 고정한 공간 바로 다음은 더 올라갈 수 없다.
        #expect(pinned.items.prefix(3).map(\.canMoveUp) == [false, false, true])
        #expect(SpaceOrder(pinned.text) == pinned)
        #expect(shown(pinned.pinning("savings", false).toggling("asset")) == ["expense", "savings", "bank", "asset"])

        let single = start.toggling("expense").toggling("bank").toggling("savings")
        #expect(shown(single) == ["asset"])
        #expect(single.toggling("asset") == single)
    }

    @Test func fillsTheCardsAndDetails() async throws {
        let model = await tripExample()
        let book = model.book.spaces
        #expect(book.presets.map(\.id) == ["expense", "bank", "savings", "asset"])
        #expect(book.presets.map(\.amount) == ["96,000원", "3,000,000원", "8,000,000원", "8,200,000원"])
        #expect(book.presets.map(\.hint) == ["이번 달 일정 5건", "입금 예정액 · 전체 1건", "직접 적은 금액 · 납입 확인 1/1건", "직접 적은 순자산"])
        // 반쪽 너비 카드의 한 줄보다 긴 설명만 줄을 나눈다.
        #expect(book.presets.map { $0.caption(isPinned: false) } == ["이번 달 일정 5건", "입금 예정액 · 전체 1건", "직접 적은 금액\n납입 확인 1/1건", "직접 적은 순자산"])
        #expect(book.presets.map { $0.caption(isPinned: true) }.prefix(2) == ["고정 · 이번 달 일정 5건", "고정\n입금 예정액\n전체 1건"])
        #expect(book.presets.map(\.mark) == ["receipt", "income", "savings", "cash"])
        #expect(book.presets.map(\.planKind) == [nil, "SALARY", "SAVINGS", "CMA"])
        #expect(book.subscriptions == "27,000원" && book.fixed == "69,000원")
        let savings = try #require(book.presets.first { $0.id == "savings" }?.plans.first)
        #expect(savings.title == "여행 적금" && savings.note == "14일 · 적금 · 확인 완료" && savings.price == "500,000원")

        let plan = try #require(book.plan)
        #expect(plan.rows.map(\.price) == ["3,000,000원", "96,000원", "500,000원", "300,000원"])
        #expect(plan.reserved == "800,000원" && plan.left == "2,104,000원" && !plan.isShort)
    }

    @Test func putsOtherCurrenciesOnTheNextLine() async {
        let model = await open()
        for draft in [
            ExpenseDraft(service: "netflix", amount: "17000", day: "1"), ExpenseDraft(service: "claude", currency: "USD", amount: "20.00", day: "1"),
            ExpenseDraft(service: "chatgpt", currency: "EUR", amount: "5.00", day: "1"),
        ] { #expect(await model.save(draft) == nil) }
        var expense: SpaceRow? { model.book.spaces.presets.first { $0.id == "expense" } }
        #expect(expense?.amount == "17,000원" && expense?.foreign == ["USD 20.00", "EUR 5.00"])
        #expect(await model.deleteExpense("netflix") == nil)
        #expect(expense?.amount == "USD 20.00" && expense?.foreign == ["EUR 5.00"])
        #expect(await model.deleteExpense("chatgpt") == nil)
        #expect(expense?.amount == "USD 20.00" && expense?.foreign == [])
    }

    /// 입금과 출금이 한 공간에 섞이므로 공간의 그림을 되풀이하지 않는다.
    @Test func everyPlanShowsItsOwnKind() async {
        let model = await open()
        for (day, kind) in ["SALARY", "TRANSFER", "DEPOSIT", "WITHDRAWAL"].enumerated() {
            #expect(await model.save(PlanDraft(kind: kind, label: "일정 \(day + 1)", amount: "10000", day: "\(day + 1)")) == nil)
        }
        let bank = model.book.spaces.presets.first { $0.id == "bank" }
        #expect(bank?.mark == "income" && Set(bank?.plans.map(\.mark) ?? []) == ["income", "transfer", "incoming", "outgoing"])
    }

    @Test func keepsWhatTheSpaceLinksTo() async throws {
        let model = await open()
        #expect(model.book.spaces.custom.isEmpty && model.book.spaces.plan == nil)
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "14")) == nil)
        let plan = try #require(model.linkablePlans().first)
        #expect(plan.note == "적금 · 매월 14일 · 300,000원")

        var draft = try #require(model.spaceDraft(nil))
        /// 이름 칸 아래의 문제.
        func problem() -> String? { model.questions(draft).first?.problem }
        #expect(problem() == nil && model.check(draft) == SpaceCheck(header: "새로운 공간", isReady: false))
        draft.title = String(repeating: "가", count: 25)
        #expect(problem() == "24자 이내로 입력하세요." && !model.check(draft).isReady)
        draft.title = " 가족 여행 "
        // 그사이 지운 일정이 남아 있으면 기록 전체를 읽지 못하게 된다.
        draft.plans = [plan.id, "지운 일정"]
        #expect(await model.save(draft, newID: "trip") == nil)
        #expect(model.book.spaces.custom.map(\.title) == ["가족 여행"])
        #expect(model.book.spaces.custom.first?.note == "목표 0개 · 일정 1건 · 계획 0개")
        #expect(problem() == "이미 사용 중인 공간 이름이에요.")
        #expect(model.spaceDraft("trip") == SpaceDraft(id: "trip", title: "가족 여행", plans: [plan.id]))
        #expect(model.spaceDraft("없는 공간") == nil)
        #expect(await open().book.spaces == model.book.spaces)

        var edited = try #require(model.spaceDraft("trip"))
        edited.title = "제주 여행"
        #expect(await model.save(edited, newID: "other") == nil)
        #expect(model.book.spaces.custom.map(\.id) == ["trip"] && model.book.spaces.custom.first?.title == "제주 여행")
        #expect(await model.deletePlan(plan.id) == nil)
        #expect(model.book.spaces.custom.first?.plans.isEmpty == true)
        #expect(await model.deleteSpace("trip") == nil)
        #expect(await open().book.spaces.custom.isEmpty)
        #expect(model.events.first == "맞춤 공간 삭제" && model.events.last == "입출금 일정 저장")
    }

    @Test func savesTheMonthlyPlanIntoASpace() async throws {
        let model = await tripExample()
        let blank = try #require(model.savePlanDraft(.any))
        #expect(blank.space == nil && !model.check(blank).isReady && model.check(blank).date == "2026.12.20")
        let draft = try #require(model.savePlanDraft(.goal("trip")))
        #expect(draft.title == "가족 여행" && model.check(draft).newGoal == "가족 여행" && model.check(draft).isReady)
        #expect(await model.save(draft, newID: "space") == nil)

        var space: CustomSpaceRow? { model.book.spaces.custom.first }
        #expect(space?.id == "space" && space?.goals == ["trip"])
        #expect(space?.saved.map(\.date) == ["2026.12.20"] && space?.saved.first?.values == model.book.spaces.plan)
        #expect(space?.saved.first?.status == "현재 등록액과 같아요")

        // 하나뿐인 공간을 미리 고르고, 같은 날에 다시 저장하면 바꾼다고 알린다.
        #expect(model.savePlanDraft(.any)?.space == "space")
        let again = try #require(model.savePlanDraft(.goal("trip")))
        #expect(again.space == "space" && model.check(again).replaces && model.check(again).newGoal == nil)
        #expect(await model.deleteExpense("claude") == nil)
        #expect(space?.saved.first?.status == "현재 등록액과 달라요")
        #expect(await model.save(again, newID: "unused") == nil)
        #expect(space?.saved.count == 1 && space?.saved.first?.values.left == "2,113,000원")
        #expect(model.savePlanDraft(.space("space"))?.isFixed == true)
        #expect(model.savePlanDraft(.space("없는 공간")) == nil && model.savePlanDraft(.goal("없는 목표")) == nil)

        #expect(await model.deletePlan("salary") == nil)
        #expect(model.book.spaces.plan == nil && model.savePlanDraft(.any) == nil)
        #expect(space?.saved.first?.status == "월급과 정기지출이 있어야 비교할 수 있어요")
        let day = try #require(space?.saved.first?.id)
        #expect(await model.deleteSavedPlan(day, in: "space") == nil)
        #expect(space?.saved.isEmpty == true && space?.goals == ["trip"])
        #expect(await open().book.spaces.custom.isEmpty)
    }

    /// 다른 목표의 점검은 섞지 않고, 마친 점검은 가장 최근 것만 보여 준다.
    @Test func showsTheChecksOfLinkedGoals() async throws {
        let today = LocalDay.today
        func task(_ id: String, _ goal: String, due: Int64, done: String = "") -> String {
            """
            {"id":"\(id)","title":"\(id)","dueDay":\(due),"monthly":false,"remind":false,"goalId":"\(goal)","anchorDay":1,"completedDays":[\(done)]}
            """
        }
        func goal(_ id: String) -> String {
            """
            {"id":"\(id)","title":"\(id)","kind":"COMBINED","target":1000000,"start":"2026-01","deadline":"2035-01","planIds":[],"history":{}}
            """
        }
        let tasks = [
            task("later", "trip", due: today + 10), task("now", "trip", due: today), task("other", "car", due: today),
            task("old", "trip", due: today - 9, done: "\(today - 9)"), task("recent", "trip", due: today - 5, done: "\(today - 4)"),
        ]
        let text = """
        {"version":5,"records":[],"expenses":[],"bankPlans":[],"goals":[\(goal("trip")),\(goal("car"))],"tasks":[\(tasks.joined(separator: ","))],
        "spaces":[{"id":"space","title":"가족 여행","goalIds":["trip"],"planIds":[],"snapshots":[]}],"ideaPauses":{}}
        """
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data(text.utf8).write(to: folder.appending(path: "ledger.json"))

        let model = await open()
        let space = try #require(model.book.spaces.custom.first)
        #expect(space.checks.map(\.id) == ["now", "later"] && space.checks.map(\.isDue) == [true, false])
        #expect(space.checks.allSatisfy { $0.note.hasSuffix(" · 한 번") })
        #expect(space.lastCheck?.id == "recent" && space.lastCheck?.note.hasSuffix(" · 최근 점검 완료") == true)
        // 공간을 지워도 목표와 점검은 남는다.
        #expect(await model.deleteSpace("space") == nil)
        #expect(model.book.goals.goals.count == 2 && model.book.goals.tasks.count == 3)
    }
}
