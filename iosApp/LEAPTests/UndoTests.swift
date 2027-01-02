import Foundation
import Testing
@testable import LEAP

/// 되돌리기는 제 일만 되돌리고, 그 뒤에 적은 기록은 덮지 않는다.
@MainActor
struct UndoTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private var path: URL { folder.appending(path: "ledger.json") }
    private let expense = "정기지출 변경 되돌리기"
    private let tooLate = "그 뒤에 기록이 또 바뀌어 되돌리지 못했어요. 해당 화면에서 고쳐 주세요."

    private let netflix = ExpenseDraft(service: "netflix", amount: "17000", day: "31")
    private let salary = PlanDraft(kind: "SALARY", amount: "3000000", day: "25")

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    /// 한 가지 일을 하고 되돌리면 화면과 파일이 모두 앞의 기록이어야 한다.
    private func takesBack(_ model: LedgerModel, _ event: String, _ act: @MainActor () async -> Undoable) async throws {
        let before = model.ledger
        let done = await act()
        #expect(done.problem == nil && model.ledger != before, "\(event)")
        let undo = try #require(done.undo)
        #expect(await undo() == nil)
        #expect(model.ledger == before && model.events.first == event)
        #expect(await open().ledger == before)
    }

    private func takesBack(_ model: LedgerModel, _ event: String, saving save: @MainActor () async -> String?) async throws {
        try await takesBack(model, event) { await model.undoing(event, save) }
    }

    private func takesBack(_ model: LedgerModel, goal act: @MainActor () async -> GoalChange) async throws {
        try await takesBack(model, "목표 변경 되돌리기") {
            let change = await act()
            return Undoable(problem: change.problem, undo: change.undo)
        }
    }

    @Test func tellsWhatWasSavedOrDeleted() async throws {
        let model = await open()
        #expect(LedgerModel.expenseUndone == expense && LedgerModel.planUndone == "입출금 변경 되돌리기")
        #expect(model.check(netflix).message == "넷플릭스 지출을 저장했어요." && model.check(salary).message == "월급 일정을 저장했어요.")
        #expect(await model.save(netflix) == nil)
        #expect(await model.save(salary) == nil)
        let saved = try #require(model.expenseDraft("netflix")), plan = try #require(model.planDraft(model.book.plans.first?.id))
        #expect(model.check(saved).message == "넷플릭스 지출을 수정했어요." && model.check(plan).message == "월급 일정을 수정했어요.")
        let removal = model.removal(ofExpense: "netflix")
        #expect(removal.name == "넷플릭스" && removal.message == "넷플릭스 지출을 삭제했어요.")
        #expect(plan.id.map(model.removal(ofPlan:)) == "월급 일정을 삭제했어요.")
    }

    @Test func everySaveAndDeleteCanBeTakenBack() async throws {
        let model = await open()
        try await takesBack(model, expense, saving: { await model.save(netflix) })
        #expect(await model.save(netflix) == nil)
        try await takesBack(model, expense, saving: { await model.deleteExpense("netflix") })

        let plan = "입출금 변경 되돌리기"
        try await takesBack(model, plan, saving: { await model.save(salary) })
        #expect(await model.save(salary) == nil)
        let planID = try #require(model.book.plans.first?.id)
        try await takesBack(model, plan, saving: { await model.deletePlan(planID) })

        let asset = "자산 변경 되돌리기", savings = AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "1000000")
        try await takesBack(model, asset, saving: { await model.save(savings) })
        #expect(await model.save(savings) == nil)
        let assetID = try #require(model.book.assets.first?.id)
        try await takesBack(model, asset, saving: { await model.deleteAsset(assetID) })

        let travel = GoalDraft(title: "여행", amount: "1000000")
        try await takesBack(model, goal: { await model.save(travel) })
        let goalID = try #require(await model.save(travel).id)
        try await takesBack(model, goal: { await model.deleteGoal(goalID) })

        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        let id = try #require(model.newestRecord)
        for result in [ReviewResult.noCharge, .charged] {
            try await takesBack(model, "넷플릭스 · 확인 전으로 복원") { await model.recordResult(id, result) }
        }
        #expect(await model.review(id, .charged) == nil)
        for result in [ReviewResult.resolved, .undo] {
            try await takesBack(model, "넷플릭스 · 추가 결제 확인") { await model.recordResult(id, result) }
        }
    }

    @Test func nothingWrittenLaterIsLost() async throws {
        let model = await open()
        let saved = await model.undoing(expense) { await model.save(netflix) }
        #expect(await model.save(salary) == nil)
        let later = model.ledger
        var undo = try #require(saved.undo)
        #expect(await undo() == tooLate && model.ledger == later)

        // 목표와 해지 결과는 뒤에 다른 기록을 적었어도 그것만 되돌린다.
        let goal = await model.save(GoalDraft(title: "여행", amount: "1000000"))
        #expect(await model.save(ExpenseDraft(service: "mobile", amount: "55000", day: "1")) == nil)
        undo = try #require(goal.undo)
        #expect(await undo() == nil)
        #expect(model.book.goals.goals.isEmpty && model.book.expenses.count == 2)

        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        let id = try #require(model.newestRecord)
        let charged = await model.recordResult(id, .charged)
        #expect(await model.deleteExpense("mobile") == nil)
        undo = try #require(charged.undo)
        #expect(await undo() == nil)
        #expect(model.book.records.first?.stage == .due && model.book.expenses.count == 1)

        // 같은 해지 기록을 또 고쳤으면 덮지 않는다.
        let first = await model.recordResult(id, .charged)
        #expect(await model.review(id, .resolved) == nil)
        undo = try #require(first.undo)
        #expect(await undo() == tooLate && model.book.records.first?.stage == .resolved)
    }

    @Test func aSaveThatSlippedInIsNotTakenBack() async {
        let model = await open()
        let done = await model.undoing(expense) {
            _ = await model.save(netflix)
            return await model.save(salary)
        }
        #expect(done.problem == nil && done.undo == nil)
        #expect(model.book.expenses.count == 1 && model.book.plans.count == 1)
    }

    /// 파일에 쓰는 동안 누른 되돌리기는 하던 저장을 덮지 않는다.
    @Test func anUndoDuringASaveIsRefused() async throws {
        let model = await open()
        let undo = try #require(await model.undoing(expense) { await model.save(netflix) }.undo)
        let other = Task { await model.save(salary) }, undone = Task { await undo() }
        #expect(await other.value == nil)
        #expect(await undone.value != nil)
        #expect(model.book.expenses.count == 1 && model.book.plans.count == 1)
        #expect(await open().ledger == model.ledger)
    }

    @Test func aReloadOrAnExampleStopsTheUndo() async throws {
        let model = await open()
        var done = await model.undoing(expense) { await model.save(netflix) }
        #expect(await open().save(salary) == nil)
        await model.reload()
        var undo = try #require(done.undo)
        #expect(await undo() == tooLate && model.book.expenses.count == 1 && model.book.plans.count == 1)

        done = await model.undoing(expense) { await model.deleteExpense("netflix") }
        model.startExample("NORMAL")
        let example = model.ledger
        undo = try #require(done.undo)
        #expect(await undo() == tooLate && model.ledger == example)

        done = await model.undoing(expense) { await model.deleteExpense("claude") }
        await model.resumeLive()
        let mine = model.ledger
        undo = try #require(done.undo)
        #expect(await undo() == tooLate && model.ledger == mine && model.book.expenses.isEmpty)
    }

    @Test func aFileChangedElsewhereIsNotOverwritten() async throws {
        let model = await open()
        let done = await model.undoing(expense) { await model.save(netflix) }
        #expect(await open().save(salary) == nil)
        let file = try Data(contentsOf: path)
        let undo = try #require(done.undo)
        #expect(await undo() == "다른 곳에서 기록이 바뀌어 최신 내역을 불러왔어요. 확인하고 다시 시도해 주세요.")
        #expect(try Data(contentsOf: path) == file)
    }

    @Test func savingTheSameThingOffersNoUndo() async throws {
        let model = await open()
        #expect(await model.save(netflix) == nil)
        let events = model.events
        let draft = try #require(model.expenseDraft("netflix"))
        let done = await model.undoing(expense) { await model.save(draft) }
        #expect(done.problem == nil && done.undo == nil && model.events == events)
    }

    @Test func undoingTwiceDoesNothing() async throws {
        let model = await open()
        #expect(await model.save(netflix) == nil)
        let undo = try #require(await model.undoing(expense) { await model.deleteExpense("netflix") }.undo)
        #expect(await undo() == nil)
        let events = model.events
        #expect(await undo() == tooLate && model.events == events && model.book.expenses.count == 1)
    }

    @Test func anUndoInTheExampleStaysThere() async throws {
        let model = await open()
        #expect(await model.save(netflix) == nil)
        let file = try Data(contentsOf: path)
        model.startExample("NORMAL")
        let example = model.ledger
        let done = await model.undoing(expense) { await model.deleteExpense("claude") }
        #expect(model.ledger != example)
        let undo = try #require(done.undo)
        #expect(await undo() == nil)
        let kept = try Data(contentsOf: path)
        #expect(model.ledger == example && kept == file)
    }

    /// 대화의 카드에서 연 입력 화면이면 말한 값이 아니라 저장한 값과 되돌리기를 카드가 이어받는다.
    @Test func aCardKeepsWhatItsScreenSaved() async throws {
        let model = await open(), conversation = Conversation(pause: .zero)
        await conversation.ask("티빙 9,500원 매달 3일", model)
        let turn = try #require(conversation.turns.last)
        guard case .expense(var draft) = turn.record?.form else {
            Issue.record("정기지출 입력 화면을 열 수 있어야 한다")
            return
        }
        var card: Conversation.RecordCard? { conversation.turns.first?.record }
        #expect(await conversation.keeping(turn.id, model) { "저장하지 못했어요." } == "저장하지 못했어요." && card == turn.record)

        // 입력 화면은 되돌리기를 따로 만들며 저장한다. 그래도 카드가 제 되돌리기를 갖는다.
        draft.amount = "13900"
        #expect(await conversation.keeping(turn.id, model) { await model.undoing(LedgerModel.expenseUndone) { await model.save(draft) }.problem } == nil)
        #expect(card?.state == .saved && card?.isEntered == true && card?.canUndo == true)
        #expect(card?.items.first?.rows.contains { $0.value == "13,900원" } == true)
        // 이미 저장한 카드는 다른 저장을 이어받지 않는다.
        #expect(await conversation.keeping(turn.id, model) { await model.save(salary) } == nil && card?.items.count == 1)
        let plan = try #require(model.book.plans.first?.id)
        #expect(await model.deletePlan(plan) == nil)
        await conversation.ask("되돌려줘", model)
        #expect(card?.state == .undone && model.book.expenses.isEmpty && model.events.first == expense)
    }

    @Test func aCardKeepsWhatItsScreenDeleted() async throws {
        let model = await open(), conversation = Conversation(pause: .zero)
        #expect(await model.save(netflix) == nil)
        await conversation.ask("넷플릭스 18,900원으로 바꿔줘", model)
        let id = try #require(conversation.turns.last?.id)
        let before = model.ledger
        #expect(await conversation.keeping(id, model) { await model.deleteExpense("netflix") } == nil)
        let card = conversation.turns.last?.record
        #expect(card?.state == .saved && card?.items.first?.title == "넷플릭스" && model.book.expenses.isEmpty)
        await conversation.undo(id, model)
        #expect(model.ledger == before)
    }

    @Test func anOpenPlanFormCannotApplyAnEarlierAmountAfterACorrection() async throws {
        let model = await open(), conversation = Conversation(pause: .zero)
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "500000", day: "27")) == nil)
        let plan = try #require(model.book.plans.first?.id)
        let before = model.ledger
        await conversation.ask("여행 적금 70만 원으로 바꿔줘", model)
        let old = try #require(conversation.turns.last)
        guard case .plan(let original) = old.record?.form else {
            Issue.record("여행 적금 변경 화면이 필요해요.")
            return
        }
        await conversation.ask("아니 62만 원", model)
        let current = try #require(conversation.turns.last)
        guard case .plan(let corrected) = current.record?.form else {
            Issue.record("정정한 여행 적금 변경 화면이 필요해요.")
            return
        }
        #expect(original.id == plan && original.amount == "700000")
        #expect(corrected.id == plan && corrected.amount == "620000")
        #expect(await conversation.keeping(old.id, model) { await model.save(original) } == ChatText.cardMoved)
        #expect(model.ledger == before)
        #expect(await conversation.keeping(current.id, model) { await model.save(corrected) } == nil)
        #expect(await open().planDraft(plan)?.amount == "620000")
        await conversation.undo(current.id, model)
        #expect(model.ledger == before)
    }

    @Test func anOpenCardCannotRecreateADeletedRecord() async throws {
        let model = await open(), conversation = Conversation(pause: .zero)
        #expect(await model.save(netflix) == nil)
        await conversation.ask("넷플릭스 18,900원으로 바꿔줘", model)
        let turn = try #require(conversation.turns.last)
        guard case .expense(let draft) = turn.record?.form else {
            Issue.record("넷플릭스 지출 변경 화면이 필요해요.")
            return
        }
        #expect(await model.deleteExpense("netflix") == nil)
        #expect(await conversation.keeping(turn.id, model) { await model.save(draft) } == ChatText.cardMoved)
        #expect(conversation.turns.last?.isStale == true)
        #expect(await open().book.expenses.isEmpty)
    }

    @Test func editingATrialUsesTheSameFirstChargeDateAsRecordingItsCard() async throws {
        let model = await open(), conversation = Conversation(pause: .zero)
        model.startExample("FIRST") // 12월 20일
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", isTrial: true, next: model.today + 5)) == nil)
        let before = model.ledger
        await conversation.ask("넷플릭스 18,900원 28일로 바꿔줘", model)
        let turn = try #require(conversation.turns.last)
        guard case .expense(let draft) = turn.record?.form else {
            Issue.record("체험 중인 구독을 고칠 수 있어야 해요.")
            return
        }
        #expect(draft.amount == "18900" && model.check(draft).date == model.today + 8)
        #expect(await conversation.keeping(turn.id, model) { await model.save(draft) } == nil)
        let edited = model.ledger
        await conversation.undo(turn.id, model)
        #expect(model.ledger == before)
        await conversation.askAgain(turn, model)
        let retry = try #require(conversation.turns.last)
        await conversation.record(retry.id, model)
        #expect(model.ledger == edited && model.expenseDraft("netflix")?.next == model.today + 8)
    }
}
