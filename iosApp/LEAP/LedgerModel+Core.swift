import Foundation
import Shared

/// 입력 화면과 공용 코어를 잇는다. 입력값이 맞는지와 문제 문구, 요약은 안드로이드와 같은 코드가 정한다.
extension LedgerModel {
    static let incomplete = "적은 내용을 다시 확인해 주세요."
    var month: YearMonth { YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: today)) }
    /// 달이 바뀐 것을 화면이 알아차리는 데 쓴다.
    var monthKey: String { String(describing: month) }

    static let currencies = Currency.entries.map { Choice(id: $0.name, title: $0.label) }
    static let planKinds = BankKind.entries.map { Choice(id: $0.name, title: $0.title) }
    static let assetKinds = AssetKind.entries.map { Choice(id: $0.name, title: $0.label) }
    /// 몇 달에 한 번 내는지와 그 이름.
    static let cycles = ExpenseKt.CYCLES.map { Cycle(id: $0.intValue, title: ExpenseKt.cycleName(every: $0.int32Value)) }

    // MARK: 정기지출

    /// 고를 수 있는 구독과 고정비. 합계에서 빼 둔 일정은 새로 추가하지 않고 그 일정을 되살리거나 지우게 한다.
    func expenseChoices(matching query: String) -> (subscriptions: [ExpensePick], fixed: [ExpensePick]) {
        // 원장은 화면이 관찰하지 못하므로 함께 바뀌는 값을 읽어 둔다. 지운 일정이 목록에 남지 않게 한다.
        _ = book
        let found = ExpenseInputKt.searchExpenseOptions(query: query)
        func choices(_ fixed: Bool) -> [ExpensePick] { found.filter { $0.fixed == fixed }.flatMap(choices(for:)) }
        return (choices(false), choices(true))
    }

    private func choices(for option: ExpenseOption) -> [ExpensePick] {
        let same = ledger.expenses.filter { $0.service == option.service }
        let active = same.count { $0.activeIn(month: month) }
        let excluded = same.filter { !$0.activeIn(month: month) }.compactMap { item in
            expenseDraft(item.id).map { ExpensePick(title: item.title, note: "제외한 일정 · 복원 또는 삭제", mark: item.mark, draft: $0) }
        }
        if active == 0, !excluded.isEmpty { return excluded }
        let note = active == 0 ? nil : "\(active)건 등록됨 · 다른 계정 추가"
        return excluded + [ExpensePick(title: option.name, note: note, mark: option.mark, draft: ExpenseDraft(service: option.service))]
    }

    /// 해지 방법을 볼 수 있는 구독. 영문 이름 같은 다른 이름으로도 찾는다.
    static func cancelServices(matching query: String) -> [CancelService] {
        let found = Set(ExpenseInputKt.searchExpenseOptions(query: query).map(\.service))
        return CancelService.all.filter { found.contains($0.id) }
    }

    static func customExpense(named name: String) -> ExpenseDraft {
        ExpenseDraft(service: AssistantKt.CUSTOM_SERVICE, name: name.trimmingCharacters(in: .whitespaces))
    }

    func expenseDraft(_ id: String) -> ExpenseDraft? {
        guard let item = ledger.expenses.first(where: { $0.id == id }) else { return nil }
        let next = ExpenseInput.companion.shownDate(item: item, today: today)?.int64Value
        return ExpenseDraft(
            id: item.id, service: item.service, name: item.name, label: item.label, isFixed: item.fixed,
            currency: item.currency.name, amount: item.included ? "" : item.currency.plain(amount: item.amount),
            day: item.included ? "" : "\(item.day)", cycle: item.included ? 0 : Int(item.every),
            isTrial: item.inTrial(today: today), next: next, shown: next,
            exclusion: item.excludedFrom.map { "\($0.year)년 \($0.monthValue)월부터 제외돼요." },
            reminds: item.remind, aliases: item.aliases
        )
    }

    private func currency(_ draft: ExpenseDraft) -> Currency { Currency.entries.first { $0.name == draft.currency } ?? .krw }
    private func input(_ draft: ExpenseDraft) -> ExpenseInput {
        let currency = currency(draft)
        return ExpenseInput(
            service: draft.service, name: draft.name, label: draft.label, fixed: draft.isFixed,
            currency: currency,
            amountText: number(draft.amount, in: currency), dayText: draft.day, every: Int32(max(draft.cycle, 1)), included: draft.cycle == 0,
            trial: draft.isTrial, next: boxed(draft.next), shown: boxed(draft.shown),
            existing: ledger.expenses.first { $0.id == draft.id }, expenses: ledger.expenses, today: today
        )
    }

    func check(_ draft: ExpenseDraft) -> ExpenseCheck {
        let input = input(draft)
        let currency = currency(draft)
        // 이미 제외한 일정은 다시 포함해야 저장할 수 있다. 저장해도 보이지 않는 항목이 되지 않게 한다.
        let isExcluded = !draft.resumes && ledger.expenses.contains { $0.id == draft.id && !$0.activeIn(month: month) }
        return ExpenseCheck(
            title: input.title, fullTitle: input.fullTitle, mark: input.mark,
            isCustom: input.custom, isFixed: input.bill, isIncluded: input.bundled, isOnTrial: input.onTrial,
            needsDate: input.dated, needsLabel: input.sameService,
            unit: currency == .krw ? "원" : currency.name, usesDecimals: currency.digits > 0,
            nameProblem: input.nameProblem, labelProblem: input.labelProblem, amountProblem: input.amountProblem,
            dayProblem: input.dateProblem ?? input.dayProblem, summary: input.summary,
            isMonthEnd: !input.bundled && (input.day?.int32Value ?? 0) >= 29,
            reminder: input.bundled || isExcluded ? nil : ExpenseCheck.Reminder(
                title: input.dated ? "결제 전 알림" : "매월 결제일 알림", note: input.reminderNote
            ),
            isReady: input.ready && !isExcluded
        )
    }

    func save(_ draft: ExpenseDraft) async -> String? {
        let existing = ledger.expenses.first { $0.id == draft.id }
        let expense = input(draft).expense(
            unique: UUID().uuidString.lowercased(), remind: draft.reminds,
            excludedFrom: draft.resumes ? nil : existing?.excludedFrom,
            merchant: existing?.merchant ?? "", aliases: draft.aliases
        )
        guard let expense else { return Self.incomplete }
        return await save("\(expense.title) 정기지출 저장") { try $0.withExpense(expense: expense) }
    }

    func deleteExpense(_ id: String) async -> String? {
        await save("\(ledger.expenses.first { $0.id == id }?.title ?? "") 정기지출 삭제") { $0.withoutExpense(id: id) }
    }

    /// 다음 달부터 합계에서 빼거나 다시 넣는다. 실제 구독에는 영향이 없다.
    func exclude(_ id: String, _ excludes: Bool) async -> String? {
        let from = excludes ? month.plusMonths(count: 1) : nil
        return await save("\(ledger.expenses.first { $0.id == id }?.title ?? "") 정기지출 저장") { $0.excludingExpense(id: id, from: from) }
    }

    // MARK: 입출금 일정

    /// `kind`는 새 일정의 종류를 미리 고를 때만 넘긴다.
    func planDraft(_ id: String?, kind: String? = nil) -> PlanDraft? {
        guard let id else { return PlanDraft(kind: kind ?? BankKind.salary.name) }
        guard let plan = ledger.bankPlans.first(where: { $0.id == id }) else { return nil }
        return PlanDraft(
            id: plan.id, kind: plan.kind.name, label: plan.label == plan.kind.title ? "" : plan.label,
            amount: "\(plan.amount)", day: "\(plan.day)", isChecked: plan.confirmed(month: month),
            reminds: plan.remind
        )
    }

    private func kind(_ draft: PlanDraft) -> BankKind { BankKind.entries.first { $0.name == draft.kind } ?? .salary }
    private func input(_ draft: PlanDraft) -> BankPlanInput {
        BankPlanInput(kind: kind(draft), label: draft.label, amountText: number(draft.amount), dayText: draft.day)
    }

    func check(_ draft: PlanDraft) -> PlanCheck {
        let input = input(draft)
        return PlanCheck(
            title: kind(draft).title, labelProblem: input.labelProblem, amountProblem: input.amountProblem,
            dayProblem: input.dayProblem, summary: input.summary,
            isMonthEnd: (input.day?.int32Value ?? 0) >= 29,
            isLinked: ledger.goals.contains { goal in
                draft.id.map(goal.planIds.contains) == true
                    && goal.start.monthsUntil(other: month) >= 0 && month.monthsUntil(other: goal.deadline) >= 0
            },
            isReady: input.ready
        )
    }

    func save(_ draft: PlanDraft) async -> String? {
        let existing = ledger.bankPlans.first { $0.id == draft.id }
        let plan = input(draft).plan(
            id: existing?.id ?? UUID().uuidString.lowercased(), remind: draft.reminds,
            eventId: existing?.eventId, checkedMonth: draft.isChecked ? monthKey : nil
        )
        guard let plan else { return Self.incomplete }
        let month = month
        return await save("입출금 일정 저장") { $0.withBankPlan(plan: plan, month: month) }
    }

    func deletePlan(_ id: String) async -> String? {
        let month = month
        return await save("입출금 일정 삭제") { $0.withoutBankPlan(id: id, month: month) }
    }

    // MARK: 자산

    func assetDraft(_ id: String?) -> AssetDraft? {
        guard let id else { return AssetDraft() }
        guard let item = ledger.holdings.first(where: { $0.id == id }) else { return nil }
        return AssetDraft(
            id: item.id, kind: item.kind.name, name: item.name == item.kind.label ? "" : item.name, amount: "\(item.amount)",
            hasMaturity: item.maturity != nil, maturity: item.maturity?.int64Value, reminds: item.remind
        )
    }

    /// 지난달까지 적은 금액. 최근 달부터 보여 준다.
    func assetHistory(_ id: String) -> [NamedAmount] {
        guard let item = ledger.holdings.first(where: { $0.id == id }) else { return [] }
        return (Int64(1)...11).compactMap { count in
            let month = month.minusMonths(count: count)
            return item.at(month: month).map {
                NamedAmount(
                    id: String(describing: month), title: "\(month.year)년 \(month.monthValue)월",
                    price: Currency.krw.format(amount: $0.int64Value)
                )
            }
        }
    }

    private func kind(_ draft: AssetDraft) -> AssetKind { AssetKind.entries.first { $0.name == draft.kind } ?? .deposit }
    private func input(_ draft: AssetDraft) -> HoldingInput {
        HoldingInput(
            kind: kind(draft), name: draft.name, amountText: number(draft.amount), dated: draft.hasMaturity,
            maturity: boxed(draft.maturity), existing: ledger.holdings.first { $0.id == draft.id }, holdings: ledger.holdings
        )
    }

    func check(_ draft: AssetDraft) -> AssetCheck {
        let kind = kind(draft)
        let input = input(draft)
        let amountTitle: String = if kind.debt { "남은 대출금" } else if kind == .invest { "평가액" } else { "잔액" }
        let amount = input.amount?.int64Value ?? 0
        let change = ledger.holdings.first { $0.id == draft.id }.map { amount - $0.amount } ?? 0
        let reading = [
            RecordInputsKt.koreanAmount(amount: amount),
            change == 0 ? nil : "적어 둔 금액보다 \(Won.signed(change))",
        ]
        return AssetCheck(
            title: kind.label, amountTitle: amountTitle, canMature: kind.matures,
            maturityNote: kind.debt ? "연장이나 상환을 준비할 수 있게 알려드려요." : "만기 뒤에는 이자가 줄 수 있어 미리 알려요.",
            nameProblem: input.nameProblem, amountProblem: input.amountProblem,
            reading: amount == 0 ? nil : reading.compactMap(\.self).joined(separator: " · "),
            hint: input.amount == nil ? "외화 자산은 원화로 바꿔 적어 주세요." : "정리한 항목으로 옮기고 지난 기록은 남겨요.",
            isReady: input.ready
        )
    }

    /// `day`는 시험과 예시에서 지난달 금액을 적을 때만 넘긴다.
    func save(_ draft: AssetDraft, on day: Int64? = nil) async -> String? {
        let item = input(draft).holding(id: UUID().uuidString.lowercased(), remind: draft.reminds, today: day ?? today)
        guard let item else { return Self.incomplete }
        return await save("자산 저장") { try $0.withHolding(item: item) }
    }

    func deleteAsset(_ id: String) async -> String? {
        await save("자산 삭제") { $0.withoutHolding(id: id) }
    }

    // MARK: 해지 기록

    func followUpDraft(_ id: String) -> FollowUpDraft? {
        guard let record = ledger.records.first(where: { $0.id == id }) else { return nil }
        return FollowUpDraft(
            id: record.id, service: record.serviceId, channel: record.channel.name,
            requested: record.requestedDay, due: record.dueDay, reminds: record.remind
        )
    }

    private func input(_ draft: FollowUpDraft) -> FollowUpInput {
        FollowUpInput(
            serviceId: draft.service, channel: BillingChannel.entries.first { $0.name == draft.channel } ?? .unknown,
            requested: draft.requested, due: boxed(draft.due), today: today
        )
    }

    func check(_ draft: FollowUpDraft) -> FollowUpCheck {
        let input = input(draft)
        return FollowUpCheck(problem: input.problem, isReady: input.ready)
    }

    func save(_ draft: FollowUpDraft) async -> String? {
        let existing = ledger.records.first { $0.id == draft.id }
        let record = input(draft).record(id: existing?.id ?? UUID().uuidString.lowercased(), remind: draft.reminds)
        guard let record else { return Self.incomplete }
        return await save(RecordTextKt.recordEvent(before: existing, after: record)) { try $0.withRecord(record: record) }
    }

    /// 사용자가 명세서를 보고 고른 결과를 적는다.
    func review(_ id: String, _ result: ReviewResult) async -> String? {
        let outcome: Outcome = switch result {
        case .noCharge: .noCharge
        case .charged: .charged
        case .resolved: .resolved
        case .undo: .waiting
        }
        // 예시의 시각은 그날 정오로 고정한다.
        let now = isExample ? Int64(LocalDay.date(of: today).timeIntervalSince1970 * 1000) : Int64(Date.now.timeIntervalSince1970 * 1000)
        let existing = ledger.records.first { $0.id == id }
        let record = existing?.reviewed(result: outcome, today: isExample ? today : LocalDay.today, atMillis: now)
        guard let record else { return "휴대폰 날짜와 해지 신청일, 결제 예정일을 확인해 주세요." }
        return await save(RecordTextKt.recordEvent(before: existing, after: record)) { try $0.withRecord(record: record) }
    }

    func deleteRecord(_ id: String) async -> String? {
        await save("\(ledger.records.first { $0.id == id }?.service.name ?? "") 기록 삭제") { $0.withoutRecord(id: id) }
    }

    // MARK: 답변

    /// 지금 기록으로 답하는 창구.
    func assistant() -> LedgerAssistant {
        LedgerAssistant(ledger: ledger, today: LocalDate.companion.ofEpochDay(epochDay: today), demo: isExample)
    }

    /// 대화에서 확인받은 기록을 한 번에 저장한다. 하나라도 저장할 수 없으면 아무것도 바꾸지 않는다.
    func record(_ entries: [any Entry], reminds: Bool) async -> Undoable {
        let before = ledger
        let today = today
        let problem = await save("대화로 기록") {
            try $0.recording(entries: entries, today: today, remind: reminds, unique: { UUID().uuidString.lowercased() })
        }
        return undoable(problem, to: before, "대화 기록 되돌리기", tooLate: SuggestionsKt.UNDO_TOO_LATE)
    }

    /// 읽은 값을 채운 입력 화면. 말하지 않은 값은 적어 둔 그대로 보여 준다.
    func form(for entry: any Entry) -> SpokenDraft? {
        switch entry {
        case let entry as EntryCharge: expenseDraft(entry).map { .expense($0) }
        case let entry as EntryPlan: planDraft(entry).map { .plan($0) }
        case let entry as EntryAsset: assetDraft(entry).map { .asset($0) }
        case let entry as EntryStop:
            .followUp(FollowUpDraft(service: entry.service, channel: entry.channel.name, requested: entry.requested, due: entry.due))
        default: nil
        }
    }

    private func expenseDraft(_ entry: EntryCharge) -> ExpenseDraft? {
        var draft = ExpenseDraft(service: entry.service, name: entry.name, label: entry.label, isFixed: entry.fixed)
        if let id = entry.id {
            guard let old = expenseDraft(id) else { return nil }
            draft = old
        }
        if let amount = entry.amount?.int64Value {
            let currency = entry.currency ?? .krw
            draft.currency = currency.name
            draft.amount = amount == 0 ? "" : currency.plain(amount: amount)
            // 따로 내지 않던 구독에 금액이 생기면 매월 내는 것으로 시작한다.
            draft.cycle = amount == 0 ? 0 : max(draft.cycle, 1)
        }
        if draft.cycle > 0, let every = entry.every { draft.cycle = Int(every.int32Value) }
        if let day = entry.day { draft.day = "\(day.int32Value)" }
        if let first = entry.first { draft.next = first.int64Value }
        if entry.trial { draft.isTrial = true }
        return draft
    }

    private func planDraft(_ entry: EntryPlan) -> PlanDraft? {
        guard var draft = planDraft(entry.id, kind: entry.kind.name) else { return nil }
        if entry.id == nil { draft.label = entry.label == entry.kind.title ? "" : entry.label }
        if let amount = entry.amount { draft.amount = "\(amount.int64Value)" }
        if let day = entry.day { draft.day = "\(day.int32Value)" }
        return draft
    }

    private func assetDraft(_ entry: EntryAsset) -> AssetDraft? {
        var draft = AssetDraft()
        if let before = entry.before {
            guard let old = ledger.holdings.first(where: { $0.name == before }), let known = assetDraft(old.id) else { return nil }
            draft = known
        }
        draft.kind = entry.kind.name
        draft.name = entry.name == entry.kind.label ? "" : entry.name
        if let amount = entry.amount { draft.amount = "\(amount.int64Value)" }
        if let maturity = entry.maturity {
            draft.hasMaturity = true
            draft.maturity = maturity.int64Value
        }
        return draft
    }

    /// 붙여 넣은 "1,200,000"의 쉼표를 뺀다. 소수점을 쉼표로 적는 지역에서는 숫자판의 쉼표가 소수점이다.
    /// 다른 글자는 그대로 두어 문제로 알려 준다.
    func number(_ text: String, in currency: Currency = .krw) -> String {
        let isPoint = currency.digits > 0 && Locale.current.decimalSeparator == ","
        return text.replacing(",", with: isPoint ? "." : "")
    }

    func boxed(_ day: Int64?) -> KotlinLong? { day.map { KotlinLong(value: $0) } }
}

extension ExpenseDraft {
    /// 결제 주기를 바꾼다. 날짜를 고르던 항목을 매월로 바꾸면 고른 날짜의 일을 이어서 쓴다.
    /// 글의 주기를 잘못 읽어서 적어 둔 주기로 되돌리면 결제일도 적어 둔 날로 돌아온다. 직접 고친 날짜는 그대로 둔다.
    mutating func pay(every cycle: Int) {
        self.cycle = cycle
        if let moved, cycle > 0 {
            let isBack = cycle == moved.cycle
            if day == moved.writtenDay || day == moved.readDay { day = isBack ? moved.writtenDay : moved.readDay }
            if next == moved.writtenNext || next == moved.readNext { next = isBack ? moved.writtenNext : moved.readNext }
        }
        if cycle == 1, day.isEmpty, let next { day = "\(LocalDate.companion.ofEpochDay(epochDay: next).dayOfMonth)" }
    }
}
