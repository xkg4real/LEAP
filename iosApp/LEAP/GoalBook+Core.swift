import Foundation
import Shared

extension GoalBook {
    init(_ ledger: Ledger, today: Int64) {
        let month = YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: today))
        let days = ledger.tasks.flatMap { task in task.completedDays.map { (task: task, day: $0.int64Value) } }
        let pending = LedgerPlanningKt.pendingTasks(ledger, today: today)
        let planNames = pending.contains { $0.ideaKey != nil }
            ? Dictionary(uniqueKeysWithValues: ledger.bankPlans.map { ($0.reviewKey, $0.label) }) : [:]
        self.init(
            goals: ledger.goals.map { GoalRow($0, in: ledger, month: month) },
            planGoals: LedgerPlanningKt.planGoals(ledger, month: month).map(\.id),
            planLabel: LedgerPlanningKt.planGoalLabel(ledger, month: month),
            tasks: pending.map { TaskRow($0, today: today, month: month, planNames: planNames) },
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
        // 진행률과 마찬가지로 이번 달은 현재 일정과 대조하고, 지난달까지는 저장한 내역을 쓴다.
        let confirmed = goal.reconcile(month: month, plans: ledger.bankPlans).confirmedTotals()
        let months = confirmed
            .filter { $0.key.monthsUntil(other: month) >= 0 }
            .sorted { $0.key.monthsUntil(other: $1.key) < 0 }
        self.init(
            id: goal.id, title: goal.title, kind: kind.label, mark: kind.icon, isCap: kind.cap,
            progress: min(max(Double(progress.value) / Double(goal.target), 0), 1),
            summary: "\(kind.format(value: progress.value)) / \(kind.format(value: goal.target))  ·  \(status)", isOver: isOver,
            caption: "\(kind.label) · " + (kind.cap ? "\(month.monthValue)월 등록 기준" : "\(goal.deadline.yearAndMonth)까지"),
            status: progress.status + note, countsSubscriptions: kind == .subscriptionCap,
            confirmed: Won(confirmed[month]?.int64Value ?? 0).text,
            hasAdditional: goal.additional.keys.contains { $0.monthsUntil(other: month) >= 0 },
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
        self.init(id: plan.id, title: plan.label, note: note, mark: plan.kind.icon, isChecked: plan.confirmed(month: month))
    }
}

extension TaskRow {
    fileprivate init(_ task: CheckTask, today: Int64, month: YearMonth, planNames: [String: String]) {
        let day = task.nextDue(today: today)
        // 같은 입출금 일정은 달이 바뀌어도 제안 키가 같다. 점검일이 속한 달로 구분한다.
        let due = YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: day))
        let note: String?
        if due != month, let key = task.ideaKey, let name = planNames[key] {
            note = "‘\(name)’의 \(due.yearAndMonth) 점검이에요. 이번 달 입출금을 확인해도 이 점검은 남아요."
        } else {
            note = nil
        }
        self.init(
            id: task.id, title: task.title, when: task.whenLabel(today: today), goalID: task.goalId, isDue: day <= today,
            day: DateTextKt.shortDate(day: day, today: today),
            next: task.monthly ? DateTextKt.shortDate(day: task.complete(today: today).dueDay, today: today) : nil,
            reminds: task.remind, ideaKey: task.ideaKey, otherMonthPlanNote: note
        )
    }
}

extension TaskSource {
    fileprivate init?(_ idea: Idea, in ledger: Ledger) {
        guard let place = Destination(idea) else { return nil }
        self.init(title: idea.title, reason: idea.reason, action: idea.action, mark: KindIconsKt.icon(ledger, idea: idea), place: place)
    }
}

extension YearMonth {
    /// "2026년 12월"
    fileprivate var yearAndMonth: String { "\(year)년 \(monthValue)월" }
}

extension LedgerModel {
    static let goalTiles = GoalKind.entries.map { StepChoice(value: $0.name, title: $0.label, mark: $0.icon) }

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

    /// 목표 하나를 적으며 차례로 물을 것. `forPlan`이면 미리 고른 일정이 무엇인지도 알려 준다.
    func questions(_ draft: GoalDraft, forPlan: Bool) -> [StepItem] {
        _ = book
        return input(draft).questions(plans: ledger.bankPlans, picked: draft.plans, fromPlan: forPlan).map { StepItem($0) }
    }

    func check(_ draft: GoalDraft) -> GoalCheck {
        _ = book
        let kind = kind(draft)
        let old = ledger.goals.first { $0.id == draft.id }
        let month = month
        return GoalCheck(
            mark: kind.icon, header: old?.title ?? "\(kind.label) 목표", subtitle: old?.kind.label, isCap: kind.cap,
            plans: ledger.bankPlans.filter { kind.accepts(plan: $0) }.map {
                GoalPlan($0, note: "\($0.kind.title) · 매월 \(Won($0.amount).text)", month: month)
            },
            isReady: input(draft).ready
        )
    }

    /// 종류를 바꾼다. 원과 개는 바꿔 쓸 수 없어 금액을 비우고, 일정은 새 종류가 받아들이는 것만 남긴다.
    func choose(_ name: String, for draft: inout GoalDraft) {
        let before = kind(draft)
        draft.kind = name
        let after = kind(draft)
        if !GoalQuestions.shared.keepsAmount(from: before, to: after) { draft.amount = "" }
        draft.plans = GoalQuestions.shared.keep(kind: after, picked: draft.plans, plans: ledger.bankPlans)
    }

    /// 목표 금액의 단위. 구독 수를 세는 상한만 "개"다.
    func unit(_ draft: GoalDraft) -> String { GoalQuestions.shared.unit(kind: kind(draft)) }

    /// 금액에 바로 더하는 단추. 개수에는 없다.
    func amountAdds(_ draft: GoalDraft, change: @escaping @MainActor (String) -> Void) -> [QuickAdd] {
        GoalQuestions.shared.chips(kind: kind(draft)).map { chip in
            QuickAdd(label: chip.label, spoken: chip.spoken) { change(Currency.krw.added(text: draft.amount, size: chip.size)) }
        }
    }

    /// 남은 기간을 몇 달씩 늘리는 단추.
    func monthAdds(_ draft: GoalDraft, change: @escaping @MainActor (String) -> Void) -> [QuickAdd] {
        GoalQuestions.shared.monthChips.map { chip in
            QuickAdd(label: chip.label, spoken: chip.spoken) { change(GoalQuestions.shared.monthsAdded(text: draft.months, size: chip.size)) }
        }
    }

    /// 이름 칸을 채우는 단추.
    func nameAdds(_ draft: GoalDraft, change: @escaping @MainActor (String) -> Void) -> [QuickAdd] {
        GoalQuestions.shared.names(kind: kind(draft)).map { name in QuickAdd(label: name, spoken: "\(name) 이름 쓰기") { change(name) } }
    }

    func save(_ draft: GoalDraft) async -> GoalChange {
        guard let goal = input(draft).goal(id: UUID().uuidString.lowercased(), planIds: draft.plans) else { return GoalChange(problem: Self.incomplete) }
        let month = month
        return await changeGoals("목표 저장", id: goal.id) { try $0.withGoal(goal: goal, month: month) }
    }

    func deleteGoal(_ id: String) async -> GoalChange {
        let month = month
        return await changeGoals("목표 삭제", id: id) { $0.withoutGoalForMonth(id: id, month: month) }
    }

    /// 그 뒤에 정기지출 같은 다른 기록을 고쳤어도 목표는 되돌린다.
    private func changeGoals(_ event: String, id: String, _ change: (Ledger) throws -> Ledger) async -> GoalChange {
        let done = await undoing("목표 변경 되돌리기", past: { $0.undoingGoals(before: $1.before, after: $1.after) }) { await save(event, change) }
        return done.problem == nil ? GoalChange(id: id, undo: done.undo) : GoalChange(problem: done.problem)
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
        let keys = Set(tasks.compactMap { $0.otherMonthPlanNote == nil ? $0.ideaKey : nil })
        guard !keys.isEmpty else { return [:] }
        let found = ideasForTasks.filter { keys.contains($0.key) }.compactMap { idea in TaskSource(idea, in: ledger).map { (idea.key, $0) } }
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

    /// 자금 계획을 함께 보관할 수 있으면 그 공간의 이름.
    private func space(for draft: TaskDraft) -> String? {
        guard draft.id == nil, let goal = draft.goalID, LedgerPlanningKt.planSnapshot(ledger, today: today) != nil else { return nil }
        return LedgerPlanningKt.targetSpaceTitle(ledger, goalId: goal)
    }

    /// 점검 하나를 적으며 차례로 물을 것. `reminders`는 전체 알림을 켰는지다.
    func questions(_ draft: TaskDraft, reminders: Bool) -> [StepItem] {
        _ = book
        return input(draft).questions(alarms: !isExample, remind: draft.reminds, reminders: reminders, space: space(for: draft)).map { StepItem($0) }
    }

    func check(_ draft: TaskDraft) -> TaskCheck {
        _ = book
        let keepsPlan = draft.keepsPlan && space(for: draft) != nil
        return TaskCheck(
            header: ledger.tasks.first { $0.id == draft.id }?.title ?? "점검 등록",
            subtitle: ledger.goals.first { $0.id == draft.goalID }.map { "연결한 목표 · \($0.title)" }, keepsPlan: keepsPlan,
            message: TaskQuestions.shared.saved(due: draft.due, today: today, withPlan: keepsPlan), isReady: input(draft).ready
        )
    }

    func save(_ draft: TaskDraft) async -> String? {
        let task = input(draft).task(id: UUID().uuidString.lowercased(), remind: draft.reminds, goalId: draft.goalID, ideaKey: draft.ideaKey)
        guard let task else { return Self.incomplete }
        return await store(task, keepsPlan: check(draft).keepsPlan)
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

/// 목표와 점검, 공간의 입력란이 받는 글자 수.
enum EntryLimit {
    static let name = Int(EntryLimits.shared.NAME)
    static let task = Int(EntryLimits.shared.TASK)
    static let amount = Int(EntryLimits.shared.AMOUNT)
    static let months = Int(EntryLimits.shared.MONTHS)
}

/// 목표 입력 화면이 질문 밖에서 쓰는 말.
enum GoalText {
    static let fromPlan = GoalQuestions.shared.FROM_PLAN
    static let removed = GoalQuestions.shared.REMOVED
    static func saved(isNew: Bool) -> String { GoalQuestions.shared.saved(fresh: isNew) }
}

/// 점검 입력 화면이 질문 밖에서 쓰는 말.
enum TaskText {
    static let note = TaskQuestions.shared.NOTE
    static func removed(isFinished: Bool) -> String { TaskQuestions.shared.removed(done: isFinished) }
}
