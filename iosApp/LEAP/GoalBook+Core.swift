import Shared

extension GoalBook {
    init(_ ledger: Ledger, today: Int64) {
        let month = YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: today))
        self.init(
            goals: ledger.goals.map { GoalRow($0, in: ledger, month: month) },
            planGoals: LedgerPlanningKt.planGoals(ledger, month: month).map(\.id),
            planLabel: LedgerPlanningKt.planGoalLabel(ledger, month: month),
            tasks: LedgerPlanningKt.pendingTasks(ledger, today: today).map { TaskRow($0, today: today) }
        )
    }
}

extension GoalRow {
    fileprivate init(_ goal: Goal, in ledger: Ledger, month: YearMonth) {
        let progress = goal.progress(month: month, plans: ledger.bankPlans, expenses: ledger.expenses)
        let percent = progress.percent(goal: goal)
        let isOver = goal.kind.cap && progress.value > goal.target
        let status = isOver ? "상한 초과" : goal.kind.cap ? "\(percent)% 사용" : "\(percent)% 달성"
        self.init(
            id: goal.id, title: goal.title, kind: goal.kind.label, isCap: goal.kind.cap,
            progress: min(max(Double(progress.value) / Double(goal.target), 0), 1),
            summary: "\(goal.kind.format(value: progress.value)) / \(goal.kind.format(value: goal.target))  ·  \(status)", isOver: isOver
        )
    }
}

extension TaskRow {
    fileprivate init(_ task: CheckTask, today: Int64) {
        self.init(
            id: task.id, title: task.title, when: task.whenLabel(today: today), goalID: task.goalId,
            isDue: task.nextDue(today: today) <= today
        )
    }
}
