import Foundation
import Shared

extension SpaceBook {
    init(_ ledger: Ledger, today: Int64) {
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        let billed = MonthSchedule(expenses: ledger.expenses, today: date).billed
        let current = LedgerPlanningKt.planSnapshot(ledger, today: today)
        self.init(
            presets: Space.entries.map { SpaceRow($0, in: ledger, date: date) },
            custom: ledger.spaces.map { CustomSpaceRow($0, in: ledger, date: date, current: current) },
            subscriptions: CurrencyKt.text(ExpenseKt.sums(billed.filter { !$0.fixed })),
            fixed: CurrencyKt.text(ExpenseKt.sums(billed.filter(\.fixed))),
            plan: current.map { PlanValues($0) }
        )
    }
}

extension SpaceRow {
    fileprivate init(_ space: Space, in ledger: Ledger, date: LocalDate) {
        let today = date.toEpochDay()
        let month = YearMonth.companion.from(date: date)
        let metric = space.metric(book: ledger, today: today)
        let amounts = metric.value.split(separator: " + ").map(String.init)
        self.init(
            id: space.key, title: space.title, mark: space.picture, amount: amounts[0], foreign: Array(amounts.dropFirst()), hint: metric.hint,
            basis: space.basis(book: ledger, today: today), prompt: space.prompt,
            plans: space.plans(book: ledger).inOrder(month).map { plan in
                SpacePlanRow(plan, note: "\(plan.on(month: month))일 · \(plan.kind.title) · \(plan.status(today: date))")
            },
            planKind: space.preset?.name
        )
    }
}

extension [BankPlan] {
    /// 이번 달 날짜 순서. 날짜가 같으면 등록한 순서를 지킨다.
    fileprivate func inOrder(_ month: YearMonth) -> [BankPlan] { sorted { $0.on(month: month) < $1.on(month: month) } }
}

extension SpacePlanRow {
    fileprivate init(_ plan: BankPlan, note: String) {
        self.init(id: plan.id, title: plan.label, note: note, price: Won(plan.amount).text, mark: plan.kind.icon)
    }
}

extension CustomSpaceRow {
    fileprivate init(_ space: CustomSpace, in ledger: Ledger, date: LocalDate, current: PlanSnapshot?) {
        let today = date.toEpochDay()
        let month = YearMonth.companion.from(date: date)
        func isLinked(_ task: CheckTask) -> Bool { task.goalId.map(space.goalIds.contains) ?? false }
        let finished = ledger.tasks.filter(isLinked).compactMap { task in task.completedDays.first.map { (task: task, day: $0.int64Value) } }
        self.init(
            id: space.id, title: space.title,
            note: "목표 \(space.goalIds.count)개 · 일정 \(space.planIds.count)건 · 계획 \(space.snapshots.count)개",
            goals: space.goalIds,
            plans: ledger.bankPlans.filter { space.planIds.contains($0.id) }.inOrder(month).map {
                SpacePlanRow($0, note: "\($0.kind.title) · \($0.on(month: month))일")
            },
            checks: LedgerPlanningKt.pendingTasks(ledger, today: today).filter(isLinked).map { task in
                let due = task.nextDue(today: today)
                return SpaceCheckRow(
                    id: task.id, title: task.title,
                    note: DateTextKt.shortDate(day: due, today: today) + (task.monthly ? " · 매월" : " · 한 번"), isDue: due <= today
                )
            },
            lastCheck: finished.max { $0.day < $1.day }.map {
                SpaceCheckRow(id: $0.task.id, title: $0.task.title, note: "\(DateTextKt.shortDate(day: $0.day, today: today)) · 최근 점검 완료", isDue: false)
            },
            saved: space.snapshots.map {
                SavedPlan(id: $0.day, date: $0.date, status: $0.status(current: current, thisMonth: month), values: PlanValues($0))
            }
        )
    }
}

extension PlanSnapshot {
    /// "2026.12.20"
    fileprivate var date: String {
        String(describing: LocalDate.companion.ofEpochDay(epochDay: day)).replacing("-", with: ".")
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

extension SpaceOrder {
    /// 비었거나 알아볼 수 없는 글이면 처음 순서로 읽는다.
    init(_ text: String) { self.init(SpaceLayout.companion.decode(value: text)) }

    private init(_ layout: SpaceLayout) {
        let shown = layout.visible
        self.init(
            text: layout.encode(),
            items: (shown + layout.order.filter { !shown.contains($0) }).map { space in
                Item(
                    id: space.key, title: space.title, isShown: shown.contains(space), isPinned: layout.pinned == space,
                    canMoveUp: layout.moveUp(item: space).encode() != layout.encode()
                )
            }
        )
    }

    /// 숨기거나 다시 보여 준다. 하나 남은 공간은 숨기지 않고 그대로 돌려준다.
    func toggling(_ id: String) -> SpaceOrder { changed(id) { $0.toggle(item: $1) } }
    func pinning(_ id: String, _ isPinned: Bool) -> SpaceOrder { changed(id) { $0.pin(item: isPinned ? $1 : nil) } }
    func movingUp(_ id: String) -> SpaceOrder { changed(id) { $0.moveUp(item: $1) } }

    private func changed(_ id: String, _ change: (SpaceLayout, Space) -> SpaceLayout) -> SpaceOrder {
        guard let space = Space.entries.first(where: { $0.key == id }) else { return self }
        return SpaceOrder(change(SpaceLayout.companion.decode(value: text), space))
    }
}

// MARK: 맞춤 공간

extension LedgerModel {
    /// 공간에 연결할 수 있는 입출금 일정. 등록한 순서다.
    func linkablePlans() -> [SpacePlanRow] {
        _ = book
        return ledger.bankPlans.map { SpacePlanRow($0, note: "\($0.kind.title) · 매월 \($0.day)일 · \(Won($0.amount).text)") }
    }

    func spaceDraft(_ id: String?) -> SpaceDraft? {
        guard let id else { return SpaceDraft() }
        return ledger.spaces.first { $0.id == id }.map { SpaceDraft(id: id, title: $0.title, goals: $0.goalIds, plans: $0.planIds) }
    }

    private func input(_ draft: SpaceDraft) -> SpaceInput { SpaceInput(title: draft.title, exclude: draft.id, book: ledger) }

    /// 공간 하나를 만들거나 고치며 차례로 물을 것.
    func questions(_ draft: SpaceDraft) -> [StepItem] {
        _ = book
        return input(draft).questions(goalIds: draft.goals, planIds: draft.plans).map { StepItem($0) }
    }

    func check(_ draft: SpaceDraft) -> SpaceCheck {
        _ = book
        return SpaceCheck(header: ledger.spaces.first { $0.id == draft.id }?.title ?? "새로운 공간", isReady: input(draft).ready)
    }

    /// `newID`는 새로 만드는 공간의 식별자다. 저장한 뒤에 그 공간을 열 수 있게 화면이 정한다.
    func save(_ draft: SpaceDraft, newID: String) async -> String? {
        let space = input(draft).space(
            id: newID, existing: ledger.spaces.first { $0.id == draft.id },
            goalIds: draft.goals.intersection(ledger.goals.map(\.id)), planIds: draft.plans.intersection(ledger.bankPlans.map(\.id))
        )
        guard let space else { return Self.incomplete }
        return await save(space)
    }

    /// 공간과 그 안에 저장한 계산만 지운다. 연결한 목표와 일정은 그대로다.
    func deleteSpace(_ id: String) async -> String? {
        await save("맞춤 공간 삭제") { $0.withoutSpace(id: id) }
    }

    func deleteSavedPlan(_ day: Int64, in id: String) async -> String? {
        guard let space = ledger.spaces.first(where: { $0.id == id }) else { return nil }
        return await save(space.doCopy(
            id: space.id, title: space.title, goalIds: space.goalIds, planIds: space.planIds, snapshots: space.snapshots.filter { $0.day != day }
        ))
    }

    private func save(_ space: CustomSpace) async -> String? {
        await save("맞춤 공간 저장") { try $0.withSpace(space: space) }
    }

    // MARK: 자금 계획 보관

    /// 저장할 계산이 없거나 `target`이 가리키는 목표나 공간이 사라졌으면 `nil`이다.
    func savePlanDraft(_ target: PlanTarget) -> SavePlanDraft? {
        guard LedgerPlanningKt.planSnapshot(ledger, today: today) != nil else { return nil }
        switch target {
        case .space(let id):
            guard ledger.spaces.contains(where: { $0.id == id }) else { return nil }
            return SavePlanDraft(goal: nil, isFixed: true, space: id)
        case .goal(let id):
            guard let goal = ledger.goals.first(where: { $0.id == id }) else { return nil }
            return SavePlanDraft(goal: id, isFixed: false, space: only(ledger.spaces.filter { $0.goalIds.contains(id) }), title: goal.title)
        case .any:
            return SavePlanDraft(goal: nil, isFixed: false, space: only(ledger.spaces))
        }
    }

    /// 하나뿐이면 미리 골라 둔다. 여럿이면 말없이 고르지 않는다.
    private func only(_ spaces: [CustomSpace]) -> String? { spaces.count == 1 ? spaces[0].id : nil }

    /// 새로 만들 공간의 이름을 본다.
    private func input(_ draft: SavePlanDraft) -> SpaceInput { SpaceInput(title: draft.title, exclude: nil, book: ledger) }

    /// 자금 계획을 담을 곳을 물을 것.
    func questions(_ draft: SavePlanDraft) -> [StepItem] {
        _ = book
        return input(draft).planQuestions(into: ledger.spaces.first { $0.id == draft.space }, fixed: draft.isFixed).map { StepItem($0) }
    }

    func check(_ draft: SavePlanDraft) -> SavePlanCheck {
        _ = book
        let space = ledger.spaces.first { $0.id == draft.space }
        let plan = LedgerPlanningKt.planSnapshot(ledger, today: today)
        return SavePlanCheck(
            date: plan?.date ?? "", header: space?.title ?? "새 공간", isReady: plan != nil && (space != nil || input(draft).ready),
            replaces: space?.snapshots.contains { $0.day == today } ?? false,
            newGoal: ledger.goals.first { $0.id == draft.goal && !(space?.goalIds.contains($0.id) ?? false) }?.title
        )
    }

    /// 새 공간에 저장하면 `newID`로 만든다.
    func save(_ draft: SavePlanDraft, newID: String) async -> String? {
        let existing = ledger.spaces.first { $0.id == draft.space }
        // 고른 공간이 사라졌다면 새로 만들지 않고 다시 고르게 한다.
        guard draft.space == nil || existing != nil, let plan = LedgerPlanningKt.planSnapshot(ledger, today: today) else { return Self.incomplete }
        let space = existing ?? input(draft).space(id: newID, existing: nil, goalIds: [], planIds: [])
        guard let space else { return Self.incomplete }
        let goals = space.goalIds.union(ledger.goals.map(\.id).filter { $0 == draft.goal })
        return await save(
            space.doCopy(id: space.id, title: space.title, goalIds: goals, planIds: space.planIds, snapshots: space.snapshots).withSnapshot(result: plan)
        )
    }
}

/// 공간과 자금 계획을 저장한 뒤의 말.
enum SpaceText {
    static let planSaved = SpaceQuestions.shared.PLAN_SAVED
    static func saved(isNew: Bool) -> String { SpaceQuestions.shared.saved(fresh: isNew) }
}
