import Foundation
import Shared

extension GoalBook {
    init(_ ledger: Ledger, today: Int64) {
        let month = YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: today))
        let days = ledger.tasks.flatMap { task in task.completedDays.map { (task: task, day: $0.int64Value) } }
        self.init(
            goals: ledger.goals.map { GoalRow($0, in: ledger, month: month) },
            planGoals: LedgerPlanningKt.planGoals(ledger, month: month).map(\.id),
            planLabel: LedgerPlanningKt.planGoalLabel(ledger, month: month),
            tasks: LedgerPlanningKt.pendingTasks(ledger, today: today).map { TaskRow($0, today: today) },
            checked: days.sorted { $0.day > $1.day }.map {
                CheckedTask(id: "\($0.task.id):\($0.day)", taskID: $0.task.id, title: $0.task.title, day: DateTextKt.shortDate(day: $0.day, today: today))
            },
            openPlans: ledger.bankPlans.filter { !$0.confirmed(month: month) }.map {
                GoalPlan($0, note: "\($0.on(month: month))일 · \(Won($0.amount).text)", month: month)
            }
        )
    }
}

extension GoalRow {
    fileprivate init(_ goal: Goal, in ledger: Ledger, month: YearMonth) {
        let kind = goal.kind
        let progress = goal.progress(month: month, plans: ledger.bankPlans, expenses: ledger.expenses)
        let percent = progress.percent(goal: goal)
        let isOver = kind.cap && progress.value > goal.target
        let status = isOver ? "상한 초과" : kind.cap ? "\(percent)% 사용" : "\(percent)% 달성"
        // 따로 내지 않는 구독은 개수에서 뺐다고 알려 준다. 안드로이드와 같은 말이다.
        let leftOut = goal.leftOut(month: month, expenses: ledger.expenses)
        let note = leftOut > 0 ? "\n다른 요금에 포함된 \(leftOut)개는 뺐어요." : ""
        let months = goal.history
            .filter { $0.key.monthsUntil(other: month) >= 0 }
            .sorted { $0.key.monthsUntil(other: $1.key) < 0 }
        self.init(
            id: goal.id, title: goal.title, kind: kind.label, isCap: kind.cap,
            progress: min(max(Double(progress.value) / Double(goal.target), 0), 1),
            summary: "\(kind.format(value: progress.value)) / \(kind.format(value: goal.target))  ·  \(status)", isOver: isOver,
            caption: "\(kind.label) · " + (kind.cap ? "\(month.monthValue)월 등록 기준" : "\(goal.deadline.yearAndMonth)까지"),
            status: progress.status + note, countsSubscriptions: kind == .subscriptionCap,
            confirmed: Won(goal.history[month]?.int64Value ?? 0).text,
            plans: ledger.bankPlans.filter { goal.planIds.contains($0.id) }.map {
                GoalPlan($0, note: "\($0.kind.title) · \(Won($0.amount).text)", month: month)
            },
            missingPlan: kind.cap || !goal.planIds.isEmpty ? nil : (kind == .cma ? BankKind.cma : .savings).name,
            months: months.map { NamedAmount(id: String(describing: $0.key), title: $0.key.yearAndMonth, price: Won($0.value.int64Value).text) }
        )
    }
}

extension GoalPlan {
    fileprivate init(_ plan: BankPlan, note: String, month: YearMonth) {
        self.init(id: plan.id, title: plan.label, note: note, isChecked: plan.confirmed(month: month))
    }
}

extension TaskRow {
    fileprivate init(_ task: CheckTask, today: Int64) {
        let day = task.nextDue(today: today)
        self.init(
            id: task.id, title: task.title, when: task.whenLabel(today: today), goalID: task.goalId, isDue: day <= today,
            day: DateTextKt.shortDate(day: day, today: today),
            next: task.monthly ? DateTextKt.shortDate(day: task.complete(today: today).dueDay, today: today) : nil,
            reminds: task.remind, ideaKey: task.ideaKey
        )
    }
}

extension TaskSource {
    fileprivate init?(_ idea: Idea) {
        guard let place = Destination(idea) else { return nil }
        self.init(title: idea.title, reason: idea.reason, action: idea.action, mark: idea.icon, place: place)
    }
}

extension YearMonth {
    /// "2026년 12월"
    fileprivate var yearAndMonth: String { "\(year)년 \(monthValue)월" }
}

extension LedgerModel {
    static let goalKinds = GoalKind.entries.map { Choice(id: $0.name, title: $0.label) }

    // MARK: 목표

    /// `forPlan`이면 자금 계획에 넣은 적금과 CMA 일정을 미리 고른다.
    func goalDraft(_ id: String?, forPlan: Bool = false) -> GoalDraft? {
        guard let id else {
            let plans = forPlan ? ledger.bankPlans.filter { GoalKind.combined.accepts(plan: $0) }.map(\.id) : []
            return GoalDraft(months: GoalInput.companion.shownMonths(deadline: nil, month: month), plans: Set(plans))
        }
        guard let goal = ledger.goals.first(where: { $0.id == id }) else { return nil }
        return GoalDraft(
            id: goal.id, kind: goal.kind.name, title: goal.title, amount: "\(goal.target)",
            months: GoalInput.companion.shownMonths(deadline: goal.deadline, month: month), plans: goal.planIds
        )
    }

    private func kind(_ draft: GoalDraft) -> GoalKind { GoalKind.entries.first { $0.name == draft.kind } ?? .combined }
    private func input(_ draft: GoalDraft) -> GoalInput {
        GoalInput(
            kind: kind(draft), title: draft.title, amountText: number(draft.amount), monthsText: draft.months,
            existing: ledger.goals.first { $0.id == draft.id }, month: month
        )
    }

    func check(_ draft: GoalDraft) -> GoalCheck {
        let kind = kind(draft)
        let input = input(draft)
        let month = month
        return GoalCheck(
            kind: kind.label, isCap: kind.cap, titleProblem: input.titleProblem, amountProblem: input.amountProblem,
            monthsProblem: input.monthsProblem, until: input.until,
            plans: ledger.bankPlans.filter { kind.accepts(plan: $0) }.map {
                GoalPlan($0, note: "\($0.kind.title) · 매월 \(Won($0.amount).text)", month: month)
            },
            isReady: input.ready
        )
    }

    func save(_ draft: GoalDraft) async -> GoalChange {
        guard let goal = input(draft).goal(id: UUID().uuidString.lowercased(), planIds: draft.plans) else { return GoalChange(problem: Self.incomplete) }
        let month = month
        return await changeGoals("목표 저장", id: goal.id) { try $0.withGoal(goal: goal, month: month) }
    }

    func deleteGoal(_ id: String) async -> GoalChange {
        await changeGoals("목표 삭제", id: id) { $0.withoutGoal(id: id) }
    }

    private func changeGoals(_ event: String, id: String, _ change: (Ledger) throws -> Ledger) async -> GoalChange {
        let before = ledger
        if let problem = await save(event, change) { return GoalChange(problem: problem) }
        let (after, scenario, month) = (ledger, scenario, month)
        return GoalChange(id: id) { [weak self] in
            // 그 뒤에 다른 기록을 고쳤거나 예시를 오갔으면 그 내용을 덮지 않는다.
            guard let self, self.scenario == scenario, self.month == month, let old = ledger.undoingGoals(before: before, after: after) else {
                return "그사이 기록이 바뀌어 되돌리지 않았어요."
            }
            return await save("목표 변경 되돌리기") { _ in old }
        }
    }

    // MARK: 점검 일정

    /// 점검이나 목표가 없어졌으면 `nil`이다.
    func taskDraft(_ start: TaskStart) -> TaskDraft? {
        func fresh(_ title: String, goal: String? = nil, idea: String? = nil) -> TaskDraft {
            TaskDraft(title: title, due: TaskInput.companion.firstDay(forGoal: goal != nil, forIdea: idea != nil, today: today), goalID: goal, ideaKey: idea)
        }
        switch start {
        case .new:
            return fresh("")
        case .edit(let id):
            guard let task = ledger.tasks.first(where: { $0.id == id }) else { return nil }
            return TaskDraft(
                id: task.id, title: task.title, due: task.nextDue(today: today), isMonthly: task.monthly, reminds: task.remind,
                goalID: task.goalId, ideaKey: task.ideaKey
            )
        case .goal(let id):
            return ledger.goals.first { $0.id == id }.map { fresh("\($0.title) 점검", goal: id) }
        case .idea(let key):
            let idea = ideasForTasks.first { $0.key == key }
            // 목표에 관한 제안은 그 목표의 점검으로 예약한다.
            if let goal = idea?.goalId { return taskDraft(.goal(goal)) }
            return fresh(idea?.taskTitle ?? "제안 다시 확인", idea: key)
        }
    }

    /// 오늘 숨긴 제안도 들어 있다.
    private var ideasForTasks: [Idea] {
        LedgerIdeasKt.ideas(ledger, today: today, signals: [], rows: [], demo: isExample, includePaused: true, payments: [])
    }

    /// 점검을 만든 제안. 기록이 바뀌어 더는 하지 않는 제안은 없다.
    func sources(of tasks: [TaskRow]) -> [String: TaskSource] {
        let keys = Set(tasks.compactMap(\.ideaKey))
        guard !keys.isEmpty else { return [:] }
        let found = ideasForTasks.filter { keys.contains($0.key) }.compactMap { idea in TaskSource(idea).map { (idea.key, $0) } }
        return Dictionary(found) { first, _ in first }
    }

    func finishedTask(_ id: String) -> FinishedTask? {
        guard let task = ledger.tasks.first(where: { $0.id == id }), task.done else { return nil }
        return FinishedTask(
            title: task.title, days: task.completedDays.map { DateTextKt.shortDate(day: $0.int64Value, today: today) }, goalID: task.goalId
        )
    }

    private func input(_ draft: TaskDraft) -> TaskInput {
        TaskInput(title: draft.title, due: draft.due, monthly: draft.isMonthly, existing: ledger.tasks.first { $0.id == draft.id }, today: today)
    }

    func check(_ draft: TaskDraft) -> TaskCheck {
        let input = input(draft)
        let canKeepPlan = draft.id == nil && LedgerPlanningKt.planSnapshot(ledger, today: today) != nil
        return TaskCheck(
            titleProblem: input.titleProblem, dateProblem: input.dateProblem, frequency: input.frequency,
            goal: ledger.goals.first { $0.id == draft.goalID }?.title,
            space: canKeepPlan ? draft.goalID.map { LedgerPlanningKt.targetSpaceTitle(ledger, goalId: $0) } : nil,
            day: DateTextKt.shortDate(day: draft.due, today: today), isReady: input.ready
        )
    }

    func save(_ draft: TaskDraft) async -> String? {
        let task = input(draft).task(id: UUID().uuidString.lowercased(), remind: draft.reminds, goalId: draft.goalID, ideaKey: draft.ideaKey)
        guard let task else { return Self.incomplete }
        return await store(task, keepsPlan: draft.keepsPlan && check(draft).space != nil)
    }

    /// 오늘 검토했다고 적는다. 납입 확인과 목표의 금액은 바꾸지 않는다.
    func completeTask(_ id: String) async -> String? {
        guard let task = ledger.tasks.first(where: { $0.id == id }) else { return "점검 일정이 변경됐어요. 목록을 다시 확인해 주세요." }
        return await store(task.complete(today: today), keepsPlan: false)
    }

    private func store(_ task: CheckTask, keepsPlan: Bool) async -> String? {
        let today = today
        return await save(keepsPlan ? "점검과 자금 계획 저장" : "점검 저장") {
            try $0.withTask(task: task, savePlan: keepsPlan, today: today, spaceId: UUID().uuidString.lowercased())
        }
    }

    func deleteTask(_ id: String) async -> String? {
        await save("점검 취소") { $0.withoutTask(id: id) }
    }
}
