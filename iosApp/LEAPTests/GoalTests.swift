import Foundation
import Testing
@testable import LEAP

/// 목표의 계산과 점검 날짜의 규칙은 `shared`의 시험이 확인한다. 여기서는 화면까지 넘어온 값과 저장, 되돌리기, 이동을 본다.
@MainActor
struct GoalTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open(example: String? = nil) async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        if let example { model.startExample(example) }
        return model
    }

    @Test func showsTheGoalOfTheTripExample() async throws {
        let model = await open(example: "TRIP")
        let book = model.book.goals
        let trip = try #require(book.goals.first)
        #expect(book.goals.count == 1 && book.planGoals == ["trip"] && book.planLabel == "가족 여행 목표 검토")
        #expect(trip.summary == "800,000원 / 1,250,000원  ·  64% 달성" && trip.progress == 0.64 && !trip.isOver && !trip.isCap)
        #expect(trip.caption == "통합 저축 · 2027년 3월까지")
        #expect(trip.status == "남은 450,000원 · 이번 달 포함 4개월\n월초 기준 월 목표 312,500원")
        #expect(trip.confirmed == "800,000원" && !trip.hasAdditional && trip.missingPlan == nil)
        #expect(trip.plans.map(\.note) == ["적금 · 500,000원", "CMA · 300,000원"] && trip.plans.allSatisfy(\.isChecked))
        #expect(trip.mark == "together" && trip.plans.map(\.mark) == ["savings", "cma"])
        #expect(trip.months.map(\.title) == ["2026년 12월"] && trip.months.map(\.price) == ["800,000원"])
        #expect(book.openPlans.isEmpty && book.tasks.isEmpty && book.checked.isEmpty)
    }

    @Test func countsOnlyThePlansTheUserChecked() async throws {
        let model = await open()
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "휴가 적금", amount: "500000", day: "1")) == nil)
        let plan = try #require(model.book.plans.first?.id)
        #expect(await model.save(GoalDraft(title: " 가족 여행 ", amount: "1,000,000", plans: [plan])).problem == nil)
        var goal: GoalRow? { model.book.goals.goals.first }
        #expect(goal?.title == "가족 여행" && goal?.summary == "0원 / 1,000,000원  ·  0% 달성" && goal?.confirmed == "0원")
        #expect(goal?.months.isEmpty == true && goal?.plans.first?.isChecked == false)
        #expect(model.book.goals.openPlans.map(\.note) == ["1일 · 500,000원"] && goal?.plans.first?.mark == "savings")

        var draft = try #require(model.planDraft(plan))
        draft.isChecked = true
        #expect(await model.save(draft) == nil)
        #expect(goal?.summary == "500,000원 / 1,000,000원  ·  50% 달성" && goal?.confirmed == "500,000원" && goal?.months.count == 1)
        #expect(goal?.plans.first?.isChecked == true && goal?.plans.first?.mark == "savings" && model.book.goals.openPlans.isEmpty)
        #expect(await open().book == model.book)
    }

    /// 다른 기기에서 확인한 추가 납입과 은행 예약 대조 기록이 함께 있는 원장.
    private func openWithAdditionalSaving(history: Int = 500_000) async throws -> LedgerModel {
        let file = LedgerFile(folder: folder)
        let model = LedgerModel(file: file)
        let month = model.monthKey
        let data = """
        {
          "version":9,"records":[],"expenses":[],"tasks":[],"spaces":[],"ideaPauses":{},
          "bankPlans":[{"id":"plan","kind":"SAVINGS","label":"여행 적금","amount":500000,"day":1,
            "remind":false,"checkedMonth":"\(month)",
            "reservation":{"amount":500000,"first":20454,"started":20454,"status":"UNKNOWN"}}],
          "goals":[{"id":"trip","title":"여행","kind":"SAVINGS","target":1000000,
            "start":"\(month)","deadline":"\(month)","planIds":["plan"],
            "history":{"\(month)":\(history)},"additional":{"\(month)":50000}}]
        }
        """
        try await file.overwrite(Data(data.utf8))
        await model.reload()
        return model
    }

    @Test func currentConfirmationAndHistoryUseTheSameAmountsAsProgress() async throws {
        let model = try await openWithAdditionalSaving(history: 400_000)
        let trip = try #require(model.book.goals.goals.first)
        #expect(trip.summary == "550,000원 / 1,000,000원  ·  55% 달성")
        #expect(trip.hasAdditional && trip.confirmed == "550,000원" && trip.months.map(\.price) == ["550,000원"])
    }

    @Test func checkingAPlanPreservesAdditionalSavingsAndTheReservation() async throws {
        let model = try await openWithAdditionalSaving()
        let before = model.ledger
        var plan = try #require(model.planDraft("plan"))
        plan.isChecked = false
        #expect(await model.save(plan) == nil)
        let trip = try #require(model.book.goals.goals.first)
        #expect(trip.confirmed == "50,000원" && trip.months.map(\.price) == ["50,000원"])
        plan.isChecked = true
        #expect(await model.save(plan) == nil)
        #expect(await open().ledger == before)
    }

    @Test func undoingAPaidGoalRestoresItsBalanceCheckUnlessAssetsChanged() async throws {
        let model = try await openWithAdditionalSaving()
        let before = model.ledger
        let removed = await model.deleteGoal("trip")
        let undo = try #require(removed.undo)
        #expect(await undo() == nil)
        #expect(await open().ledger == before)

        let again = await model.deleteGoal("trip")
        let late = try #require(again.undo)
        #expect(await model.save(AssetDraft(kind: "CASH", name: "생활비", amount: "590000")) == nil)
        let latest = model.ledger
        #expect(await late() != nil)
        #expect(model.book.goals.goals.isEmpty && model.ledger == latest)
        #expect(await open().ledger == latest)
    }

    @Test func checksTheGoalFormWithTheSharedRules() async throws {
        let model = await open(example: "TRIP")
        var draft = try #require(model.goalDraft(nil, forPlan: true))
        func item(_ key: String) -> StepItem? { model.questions(draft, forPlan: true).first { $0.key == key } }
        #expect(draft.plans == ["savings", "cma"] && draft.months == "12")
        #expect(model.check(draft).plans.map(\.note) == ["적금 · 매월 500,000원", "CMA · 매월 300,000원"])
        #expect(item("months")?.answer == "2027년 11월 말까지" && item("plans")?.answer == "여행 적금 외 1건" && !model.check(draft).isReady)
        draft.title = "교육비"
        draft.amount = "1000000"
        #expect(model.check(draft).isReady && item("amount")?.answer == "1,000,000원")

        // 고른 일정은 새 종류가 받아들이는 것만 남고, 원과 개를 오갈 때는 금액을 비워 다시 묻는다.
        model.choose("CMA", for: &draft)
        #expect(draft.amount == "1000000" && draft.plans == ["cma"] && model.check(draft).plans.map(\.id) == ["cma"])
        model.choose("SUBSCRIPTION_CAP", for: &draft)
        #expect(draft.amount.isEmpty && draft.plans.isEmpty && model.check(draft).isCap && model.check(draft).plans.isEmpty)
        #expect(model.questions(draft, forPlan: true).filter(\.isMissing).map(\.key) == ["amount"] && item("months") == nil && model.unit(draft) == "개")
        draft.amount = "100"
        #expect(item("amount")?.problem == "1~99개로 입력하세요." && !model.check(draft).isReady)
        draft.amount = "2"
        draft.title = "010-1234-5678"
        #expect(item("title")?.problem == "번호와 이메일을 빼고 입력하세요.")
        #expect(await model.save(draft).problem != nil)
        draft.title = "구독 줄이기"
        #expect(await model.save(draft).problem == nil)
        // 예시의 구독은 YouTube Premium과 Claude다.
        #expect(model.book.goals.goals.map(\.summary).first == "2개 / 2개  ·  100% 사용" && model.book.goals.goals.first?.countsSubscriptions == true)
        #expect(model.goalDraft("없는 목표") == nil)
    }

    /// 구독 수 상한에는 따로 내는 구독만 센다. 뺀 것이 있으면 몇 개인지 알린다.
    @Test func saysHowManySubscriptionsAreNotCounted() async throws {
        let model = await open()
        #expect(await model.save(GoalDraft(kind: "SUBSCRIPTION_CAP", title: "구독 줄이기", amount: "2")).problem == nil)
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "1")) == nil)
        var goal: GoalRow? { model.book.goals.goals.first }
        #expect(goal?.summary == "1개 / 2개  ·  50% 사용" && goal?.status.contains("뺐어요") == false)
        #expect(await model.save(ExpenseDraft(service: "tving", cycle: 0)) == nil)
        #expect(goal?.summary == "1개 / 2개  ·  50% 사용" && goal?.status.hasSuffix("\n다른 요금에 포함된 1개는 뺐어요.") == true)
    }

    @Test func undoesAGoalOnlyWhenNothingElseChanged() async throws {
        let model = await open()
        let made = await model.save(GoalDraft(title: "여행", amount: "1000"))
        let id = try #require(made.id)
        #expect(await model.save(TaskDraft(title: "여행 점검", due: model.today + 3, goalID: id)) == nil)
        let before = model.book
        let removed = await model.deleteGoal(id)
        #expect(removed.problem == nil && model.book.goals.goals.isEmpty)
        // 예약한 점검은 남기고 연결만 푼다.
        #expect(model.book.goals.tasks.map(\.title) == ["여행 점검"] && model.book.goals.tasks.first?.goalID == nil)
        var undo = try #require(removed.undo)
        #expect(await undo() == nil)
        #expect(model.book == before && model.events.first == "목표 변경 되돌리기")
        // 목표를 만든 뒤에 점검을 예약했으므로 만들기는 되돌리지 않는다.
        undo = try #require(made.undo)
        #expect(await undo() != nil)
        #expect(model.book == before)
    }

    @Test func openingAFormAndSavingChangesNothing() async throws {
        let model = await open(example: "TRIP")
        #expect(await model.save(TaskDraft(title: "월말 확인", due: model.today + 11, isMonthly: true)) == nil)
        let before = model.book
        let goal = try #require(model.goalDraft("trip"))
        #expect(goal.months == "4" && goal.amount == "1250000")
        #expect(await model.save(goal).problem == nil)
        let task = try #require(model.taskDraft(.edit(before.goals.tasks[0].id)))
        let row = model.questions(task, reminders: true).first { $0.key == "repeat" }?.row
        #expect(row?.note == "매월 31일에 확인해요. 해당 날짜가 없으면 말일로 조정해요.")
        #expect(await model.save(task) == nil)
        #expect(model.book == before && model.events == ["점검 저장"])
    }

    @Test func recordsAReviewOnlyWhenTheDayHasCome() async throws {
        let model = await open()
        #expect(!model.check(TaskDraft(title: "정산", due: model.today - 1)).isReady)
        #expect(await model.save(TaskDraft(title: "월말 정산", due: model.today)) == nil)
        let once = try #require(model.book.goals.tasks.first)
        #expect(once.isDue && once.when == "오늘 · 한 번" && once.next == nil && !once.reminds)
        #expect(await model.completeTask(once.id) == nil)
        #expect(model.book.goals.tasks.isEmpty && model.book.goals.checked.map(\.taskID) == [once.id])
        #expect(model.finishedTask(once.id)?.title == "월말 정산" && model.finishedTask(once.id)?.days.count == 1)
        #expect(await model.deleteTask(once.id) == nil)
        #expect(model.book.goals == GoalBook())

        #expect(await model.save(TaskDraft(title: "명세서 확인", due: model.today, isMonthly: true)) == nil)
        let monthly = try #require(model.book.goals.tasks.first)
        #expect(await model.completeTask(monthly.id) == nil)
        let next = try #require(model.book.goals.tasks.first)
        #expect(!next.isDue && next.day == monthly.next && next.id == monthly.id)
        #expect(model.book.goals.checked.count == 1 && model.finishedTask(monthly.id) == nil)
        #expect(await open().book == model.book)
    }

    @Test func keepsThePlanWithTheCheckOfAGoal() async throws {
        let model = await open(example: "TRIP")
        let router = Router()
        router.openPlanGoal(model.book)
        #expect(router[path: .today] == [.goal("trip")])
        router.openGoalCheck("trip", model.book)
        #expect(router.sheet == .task(.goal("trip")))

        var draft = try #require(model.taskDraft(.goal("trip")))
        func item(_ key: String) -> StepItem? { model.questions(draft, reminders: true).first { $0.key == key } }
        #expect(draft.title == "가족 여행 점검" && draft.due == model.today + 16 && item("due")?.answer == "2027년 1월 5일")
        #expect(model.check(draft).subtitle == "연결한 목표 · 가족 여행" && model.check(draft).isReady && !model.check(draft).keepsPlan)
        #expect(item("plan")?.row?.note == "보관할 공간 · 가족 여행" && model.check(draft).message == "2027년 1월 5일 점검을 저장했어요.")
        draft.keepsPlan = true
        #expect(model.check(draft).keepsPlan && model.check(draft).message == "점검 일정을 저장하고 계획을 보관했어요.")
        #expect(await model.save(draft) == nil)
        #expect(model.book.spaces.custom.map(\.title) == ["가족 여행"] && model.events.first == "점검과 자금 계획 저장")
        let task = try #require(model.book.goals.tasks.first)
        #expect(task.when == "2027년 1월 5일 · 한 번" && task.goalID == "trip")
        #expect(await model.save(draft) == "이미 같은 점검이 있어요. 점검 일정에서 수정해 주세요.")
        router.openGoalCheck("trip", model.book)
        #expect(router[path: .today] == [.goal("trip"), .tasks(task.id)])
    }

    /// 다른 화면에서 누른 목표는 보던 화면 위에 쌓인다. 거기서 연 점검에서 다시 눌러도 한 겹씩 돌아간다.
    @Test func opensAGoalOverTheScreen() {
        let router = Router()
        router.select(.spaces)
        router.open(.customSpace("trip"))
        router.open(.goals("trip"))
        #expect(router.tab == .spaces && router[path: .spaces] == [.customSpace("trip"), .goals("trip")])
        router.open(.tasks("check"))
        router.open(.goals("car"))
        router.back()
        router.back()
        #expect(router[path: .spaces] == [.customSpace("trip"), .goals("trip")])
        // 마친 점검의 입력 화면에서 누르면 그 화면을 닫고 쌓는다.
        router.sheet = .task(.edit("check"))
        router.open(.goals("car"))
        #expect(router.sheet == nil && router[path: .spaces].last == .goals("car"))
        // 목표를 지우면 검토 화면은 닫고, 남은 목표를 볼 수 있는 목록은 그대로 둔다.
        router.open(.goal("car"))
        router.close(.goal("car"))
        #expect(router[path: .spaces] == [.customSpace("trip"), .goals("trip"), .goals("car")])
    }

    /// 같은 입출금 일정이라도 다른 달의 점검에서 이번 달 납입을 확인하도록 안내하지 않는다.
    @Test(arguments: [-12, -1, 0, 1])
    func showsThePaymentActionOnlyForTheReviewMonth(_ offset: Int) async throws {
        let due = MonthPage.holding(LocalDay.today).moved(by: offset)
        // BANK_FORM:DUE:plan:s에서 만든 키는 매달 같다.
        let key = "c745f087-cf22-35f0-be7c-195df02bc7c7"
        let data = """
        {"version":7,"records":[],"expenses":[],"spaces":[],"ideaPauses":{},"goals":[],
         "bankPlans":[{"id":"s","kind":"SAVINGS","label":"여행 적금","amount":500000,"day":1,"remind":false}],
         "tasks":[{"id":"t","title":"입출금 일정 확인","dueDay":\(due.first),"monthly":false,"remind":false,
                   "anchorDay":1,"completedDays":[],"ideaKey":"\(key)"}]}
        """
        try await LedgerFile(folder: folder).overwrite(Data(data.utf8))
        let model = await open()
        let task = try #require(model.book.goals.tasks.first)
        #expect(task.isDue == (offset <= 0))
        #expect(model.book.board.ideas.contains { $0.id == key && $0.taskID == task.id })
        let source = model.sources(of: [task])[key]
        if offset == 0 {
            #expect(source?.place == .sheet(.plan("s")) && task.otherMonthPlanNote == nil)
        } else {
            let month = "\(due.year)년 \(due.month)월"
            #expect(source == nil)
            #expect(task.otherMonthPlanNote?.contains("‘여행 적금’의 \(month) 점검") == true)
        }

        var plan = try #require(model.planDraft("s"))
        plan.isChecked = true
        try #require(await model.save(plan) == nil)
        let saved = await open()
        #expect(saved.book.goals.tasks == [task] && saved.book.goals.checked.isEmpty)
        #expect(saved.sources(of: [task])[key] == nil)
        if offset < 0 {
            #expect(await saved.completeTask(task.id) == nil)
            #expect(saved.book.goals.tasks.isEmpty && saved.book.goals.checked.map(\.taskID) == ["t"])
            #expect(saved.planDraft("s")?.isChecked == true)
        }
    }

    /// 저장한 제안의 이름은 안드로이드와 같아야 한다. `ASSISTANT:PLAN:open-plan`에서 만든 값이다.
    @Test func findsTheSuggestionThatMadeACheck() async throws {
        let model = await open(example: "TRIP")
        let key = "dbb3b94a-cbc7-31b8-966f-30f910d81084"
        let draft = try #require(model.taskDraft(.idea(key)))
        #expect(draft.title == "자금 계획 확인" && draft.due == model.today + 1 && draft.goalID == nil)
        #expect(!model.questions(draft, reminders: true).contains { $0.key == "plan" })
        #expect(await model.save(draft) == nil)
        var source: TaskSource? { model.sources(of: model.book.goals.tasks)[key] }
        #expect(source?.title == "이번 달 자금 계획" && source?.action == "계획 보기" && source?.place == .screen(.openPlan))

        // 계획을 보관하면 그 제안은 사라진다.
        var check = try #require(model.taskDraft(.goal("trip")))
        check.keepsPlan = true
        #expect(await model.save(check) == nil)
        #expect(source == nil && model.book.goals.tasks.count == 2)
        #expect(model.taskDraft(.idea("없는 제안"))?.title == "제안 다시 확인")
        #expect(model.taskDraft(.goal("없는 목표")) == nil && model.taskDraft(.edit("없는 점검")) == nil)
    }
}
