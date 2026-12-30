import SwiftUI

struct ExpenseSheet: View {
    let id: String?
    /// 달력에서 고른 날. 결제일로 채우고 며칠인지 묻지 않는다.
    var day: Int64?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let id {
            if let draft = model.expenseDraft(id) {
                ExpenseForm(draft)
            } else {
                MissingRecord(title: "등록된 지출을 찾을 수 없어요", action: "돌아가기")
            }
        } else {
            ExpenseForm(fresh, answered: day == nil ? [] : ["day"]).expenseSteps()
        }
    }

    private var fresh: ExpenseDraft {
        var draft = ExpenseDraft()
        if let day { draft.fill(on: day) }
        return draft
    }
}

extension View {
    /// 정기지출 추가 시트의 첫 화면에 한 번만 붙인다. 어느 화면에서 밀어 넣어도 같은 곳으로 간다.
    func expenseSteps() -> some View {
        navigationDestination(for: ExpenseStep.self) { step in
            switch step {
            // 대화에서 말한 항목이 아니라 적어 둔 항목을 고치므로 카드가 이어받지 않는다.
            case .form(let draft): ExpenseForm(draft, canCancel: false).environment(\.chatTurn, nil)
            case .paste: PasteView().environment(\.isInSheet, true)
            case .record(let id): ReviewView(id: id).environment(\.isInSheet, true)
            case .guide(let service, let route): GuideView(service: service, route: route).environment(\.isInSheet, true)
            case .followUp(let id): FollowUpSheet(id: id, canCancel: false).environment(\.isInSheet, true)
            }
        }
    }
}

struct ExpenseForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.chatTurn) private var chatTurn
    @State private var draft: ExpenseDraft
    @State private var trail: StepTrail
    /// 항목을 찾는 이름. 뒤로 돌아와도 남아 있다.
    @State private var query = ""
    /// 저장하거나 지우고 닫히는 동안 보일, 그 전의 모습.
    @State private var kept: Shown?
    /// 방금 저장하거나 지운 일과 되돌릴 길.
    @State private var done: Undoable?
    /// 열 때의 값. 화면을 연 채 날짜가 바뀌면 시트가 다음 결제일로 새 초안을 넘기므로, 처음 받은 것을 지킨다.
    @State private var original: ExpenseDraft
    private let canCancel: Bool

    private struct Shown {
        let items: [StepItem]
        let check: ExpenseCheck
    }

    /// `isHanded`는 대화에서 값이 넘어왔다는 뜻이고, `answered`는 묻지 않아도 되게 채워 온 질문이다.
    init(_ draft: ExpenseDraft, isHanded: Bool = false, answered: Set<String> = [], canCancel: Bool = true) {
        _draft = State(initialValue: draft)
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil, isHanded: isHanded || draft.isPasted, passed: answered))
        _original = State(initialValue: draft)
        self.canCancel = canCancel
    }

    var body: some View {
        let shown = kept ?? Shown(items: items(draft), check: model.check(draft))
        let check = shown.check
        StepFlow(
            bar: "정기지출", trail: $trail, draft: $draft, original: original, mark: check.mark, title: check.header, subtitle: check.subtitle,
            saving: Saving(
                label: original.id == nil ? "지출 저장" : "수정 저장", isReady: check.isReady,
                save: { await change(from: shown) { await model.save(draft) } },
                saved: { say(check.message, isDone: true) }
            ),
            canCancel: canCancel, items: { kept?.items ?? items($0) }, answer: answer
        ) { item in
            row(item, $draft)
        } top: {
            Note(
                model.isExample ? "예시 내역에만 반영돼요. 실제 알림은 보내지 않아요."
                    : original.isPasted ? "붙여 넣은 글에서 읽은 내용이에요. 정기적으로 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
                    : "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요."
            )
            .padding(.top, 8)
            // 제외한 일정은 이것을 켜야 저장된다. 까닭을 단추보다 먼저 보게 한다.
            if let exclusion = original.exclusion {
                SwitchCard {
                    SwitchRow(title: "일정 다시 포함", note: "\(exclusion) 켜고 저장하면 합계와 알림에 다시 반영돼요.", isOn: $draft.resumes)
                }
                .padding(.top, 16)
            }
        } more: {
            outlook(check).padding(.top, 14)
            if draft.reminds, shown.items.contains(where: { $0.key == "alarm" }), reminders.isOn(model) { ReminderNotice() }
            if !draft.aliases.isEmpty { PayeeLinks(names: $draft.aliases, title: check.fullTitle).padding(.top, 20) }
            if let id = original.id { removal(id, shown).padding(.top, 18) }
        }
    }

    private func items(_ draft: ExpenseDraft) -> [StepItem] { model.questions(draft, reminders: reminders.isOn(model)) }

    // MARK: 답하는 칸

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<ExpenseDraft>) -> some View {
        let check = model.check(reply.draft)
        switch item.key {
        case "service":
            ExpensePicker(query: $query, selected: reply.draft.picked, offersPaste: trail.counts, pick: { choose($0, reply) }, open: open)
        case "name":
            NameField(item, text: reply.$draft.name, id: "expenseName", limit: 40)
        case "sort":
            ChoiceTiles(title: item.name, [
                StepChoice(value: false, title: "구독", mark: KindMark.subs.rawValue, note: "필요 없으면 해지하는 것"),
                StepChoice(value: true, title: "고정비", mark: KindMark.fixed.rawValue, note: "월세나 보험료처럼 꼭 내는 것"),
            ], selected: reply.draft.isFixed, guess: check.seemsBill ? true : nil) { isFixed in reply.pick { $0.isFixed = isFixed } }
        case "amount":
            amount(item, reply, check)
        case "cycle":
            let included = StepChoice(value: 0, title: "따로 내지 않음", note: "다른 요금에 포함")
            ChoiceTiles(title: item.name, LedgerModel.cycleTiles + (check.isBill ? [] : [included]), selected: check.cycle) { cycle in
                reply.pick { $0.pay(every: cycle) }
            }
            if let hint = item.hint { Note(hint).padding(.top, 14) }
        case "date":
            MonthGrid(selected: check.date, today: model.today, id: "expenseDate") { day in
                reply.pick { if check.isOnTrial { $0.trialDate = day } else { $0.next = day } }
            }
            AnswerNote(problem: item.problem, reading: item.reading, hint: item.hint).padding(.top, 10)
        case "day":
            DayGrid(selected: Int(reply.draft.day), id: "expenseDay") { day in reply.pick { $0.day = "\(day)" } }
        case "label":
            NameField(item, text: reply.$draft.label, id: "expenseLabel", limit: 40)
        default:
            let rows = items(reply.draft).filter { $0.row != nil }
            SwitchCard {
                ForEach(rows) { item in
                    if item != rows.first { Rule() }
                    row(item, reply.$draft)
                }
            }
        }
    }

    @ViewBuilder
    private func amount(_ item: StepItem, _ reply: Reply<ExpenseDraft>, _ check: ExpenseCheck) -> some View {
        AmountField(item, title: "금액", text: reply.$draft.amount, unit: check.unit, id: "expenseAmount", decimals: check.usesDecimals)
        QuickAdds(model.amountAdds(reply.draft) { reply.draft.amount = $0 }).padding(.top, 16)
        CurrencyPicker(selection: reply.$draft.currency).padding(.top, 8)
        if !check.isBill {
            OnlyWhileAsking {
                Button("따로 내지 않아요") { reply.pick(passing: ["cycle"]) { $0.pay(every: 0) } }.buttonStyle(.textAction)
            }
        }
    }

    private func choose(_ pick: ServicePick, _ reply: Reply<ExpenseDraft>) {
        var next = reply.draft
        let (passing, asking) = next.choose(pick)
        reply.pick(passing: passing, asking: asking) { $0 = next }
    }

    /// 합계에서 뺀 일정은 새로 적지 않고 적어 둔 그대로 연다.
    private func open(excluded id: String) {
        if let draft = model.expenseDraft(id) { router.steps.append(.form(draft)) }
    }

    // MARK: 확인 화면

    @ViewBuilder
    private func row(_ item: StepItem, _ draft: Binding<ExpenseDraft>) -> some View {
        if let row = item.row {
            if item.key == "trial" {
                SwitchRow(title: row.title, note: row.note, isOn: draft.isTrial)
            } else {
                ReminderSwitch(title: row.title, note: row.note, showsNotice: false, isOn: draft.reminds)
            }
        }
    }

    /// 저장하면 언제 얼마가 되는지.
    private func outlook(_ check: ExpenseCheck) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            if check.cycle == 0 { Note("통신 요금이나 멤버십에 포함된 구독이에요. 합계와 알림에는 넣지 않아요.") }
            if let summary = check.summary { Note(summary, Palette.blue) }
            if check.isMonthEnd { Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.") }
        }
    }

    private func removal(_ id: String, _ shown: Shown) -> some View {
        let removal = model.removal(ofExpense: id)
        return DeleteButton(
            title: "지출 삭제", question: "지출을 삭제할까요?",
            message: "\(removal.name) 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.",
            delete: { await change(from: shown) { await model.deleteExpense(id) } },
            done: {
                // 붙여 넣은 글에서 왔으면 글이 남아 있는 그 화면까지 돌아간다. 사이에 있는 입력 화면에는 알리는 말이 보이지 않는다.
                if router.sheet == .paste || router.steps.contains(.paste) {
                    while case .form = router.steps.last { router.back() }
                } else {
                    router.sheet = nil
                }
                say(removal.message)
            }
        )
    }

    /// 닫히는 동안 바뀐 기록으로 다시 그리지 않게 지금 모습을 남기고 저장하거나 지운다.
    private func change(from shown: Shown, _ save: @MainActor () async -> String?) async -> String? {
        kept = shown
        done = await model.undoing(LedgerModel.expenseUndone, save)
        if done?.problem != nil { kept = nil }
        return done?.problem
    }

    /// 대화의 카드에서 열었으면 그 카드가 결과와 되돌리기를 보여 준다.
    private func say(_ message: String, isDone: Bool = false) {
        if chatTurn == nil { router.say(message, isDone: isDone, undo: done?.undo) }
    }
}
