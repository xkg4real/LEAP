import Shared

extension SpaceBook {
    init(_ ledger: Ledger, today: Int64) {
        self.init(
            custom: ledger.spaces.map { CustomSpaceRow(id: $0.id, title: $0.title) },
            plan: LedgerPlanningKt.planSnapshot(ledger, today: today).map { PlanValues($0) }
        )
    }
}

extension PlanValues {
    init(_ plan: PlanSnapshot) {
        self.init(salary: plan.salary, expenses: plan.expenses, savings: plan.savings?.int64Value, cma: plan.cma?.int64Value, left: plan.unallocated)
    }

    init(_ plan: MonthlyPlan) {
        self.init(salary: plan.salary, expenses: plan.expenses, savings: plan.savings?.int64Value, cma: plan.cma?.int64Value, left: plan.unallocated)
    }

    private init(salary: Int64, expenses: Int64, savings: Int64?, cma: Int64?, left: Int64) {
        func row(_ id: String, _ title: String, _ amount: Int64?) -> NamedAmount {
            NamedAmount(id: id, title: title, price: amount.map { Won($0).text } ?? "미등록")
        }
        self.init(
            rows: [row("salary", "월급", salary), row("expenses", "정기지출", expenses), row("savings", "적금 납입", savings), row("cma", "CMA 이체", cma)],
            reserved: savings == nil && cma == nil ? nil : Won((savings ?? 0) + (cma ?? 0)).text,
            left: Won(abs(left)).text, isShort: left < 0
        )
    }
}
