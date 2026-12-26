import SwiftUI

/// 새로 추가할 때는 항목부터 고르고, 고칠 때는 바로 입력 화면을 연다.
struct ExpenseSheet: View {
    let id: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let id {
            if let draft = model.expenseDraft(id) { ExpenseForm(draft) } else { MissingRecord() }
        } else {
            ExpensePicker()
        }
    }
}

private struct ExpensePicker: View {
    @Environment(Router.self) private var router
    @State private var query = ""

    var body: some View {
        let options = LedgerModel.expenseOptions(matching: query)
        let name = query.trimmingCharacters(in: .whitespaces)
        Page(isQuiet: true) {
            VStack(spacing: 0) {
                NavigationLink(value: LedgerModel.customExpense(named: query)) {
                    LineItem(title: name.isEmpty ? "직접 입력" : "‘\(name)’ 직접 입력", note: "목록에 없는 구독이나 고정비", mark: Icon.receipt.rawValue)
                }
                .buttonStyle(.press)
            }
            section("구독", options.subscriptions)
            section("고정비", options.fixed)
        }
        .barTitle("정기지출 추가")
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "서비스 이름 검색")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("취소") { router.sheet = nil }
            }
        }
        .navigationDestination(for: ExpenseDraft.self) { ExpenseForm($0, canCancel: false) }
    }

    @ViewBuilder
    private func section(_ title: String, _ choices: [Choice]) -> some View {
        if !choices.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                SectionTitle(title).padding(.bottom, 6)
                ForEach(choices) { choice in
                    NavigationLink(value: ExpenseDraft(service: choice.id)) { LineItem(title: choice.title, mark: choice.id) }
                        .buttonStyle(.press)
                }
            }
        }
    }
}

private struct ExpenseForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: ExpenseDraft
    private let original: ExpenseDraft
    private let canCancel: Bool

    init(_ draft: ExpenseDraft, canCancel: Bool = true) {
        _draft = State(initialValue: draft)
        original = draft
        self.canCancel = canCancel
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        FormPage(
            bar: isNew ? "정기지출 추가" : "정기지출 수정",
            title: isNew ? "매달 나가는 돈을\n기록해요" : "금액과 결제일을\n수정해요",
            note: "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요.",
            action: isNew ? "지출 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, canCancel: canCancel, save: { await model.save(draft) }
        ) {
            item(check)
            payment(check)
            if !check.isIncluded { date(check) }
            if let summary = check.summary { Text(summary).textStyle(.label, Palette.blue) }
            if let exclusion = original.exclusion {
                SwitchRow(title: "일정 다시 포함", note: "\(exclusion) 켜고 저장하면 합계에 다시 넣어요.", isOn: $draft.resumes)
            }
            if let id = original.id {
                DeleteButton(
                    title: "지출 삭제", question: "지출을 삭제할까요?",
                    message: "\(check.title) 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.",
                    delete: { await model.deleteExpense(id) }, done: { router.sheet = nil }
                )
            }
        }
        // 고정비에는 '따로 내지 않음'이 없다.
        .onChange(of: draft.isFixed) { if draft.isFixed, draft.cycle == 0 { draft.cycle = 1 } }
    }

    @ViewBuilder
    private func item(_ check: ExpenseCheck) -> some View {
        Panel(top: 4, bottom: 4) {
            LineItem(
                title: check.title.isEmpty ? "직접 입력" : check.title,
                note: check.isCustom ? "목록에 없는 항목" : check.isFixed ? "고정비" : "구독",
                mark: draft.service, ending: .none
            )
        }
        if check.isCustom {
            EntryField(title: "이름", text: $draft.name, problem: check.nameProblem)
            SwitchRow(title: "고정비로 분류", note: "월세나 관리비처럼 구독이 아닌 지출이면 켜세요.", isOn: $draft.isFixed)
        } else if check.needsLabel || !original.label.isEmpty {
            EntryField(title: "구분 이름", prompt: "예: 부모님 계정", text: $draft.label, problem: check.labelProblem)
        }
    }

    @ViewBuilder
    private func payment(_ check: ExpenseCheck) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            MenuRow(
                title: "결제 주기", current: LedgerModel.cycles.first { $0.id == draft.cycle }?.title ?? "따로 내지 않음",
                selection: $draft.cycle
            ) {
                ForEach(LedgerModel.cycles) { Text($0.title).tag($0.id) }
                if !check.isFixed { Text("따로 내지 않음").tag(0) }
            }
            if check.isIncluded {
                Text("통신 요금이나 멤버십에 포함된 구독이에요. 합계에는 넣지 않아요.").textStyle(.note, Palette.muted)
            } else {
                MenuRow(title: "통화", current: LedgerModel.currencies.first { $0.id == draft.currency }?.title ?? "", selection: $draft.currency) {
                    ForEach(LedgerModel.currencies) { Text($0.title).tag($0.id) }
                }
            }
        }
        if !check.isIncluded {
            EntryField(
                title: draft.cycle == 1 ? "월 금액" : "한 번에 내는 금액", unit: check.unit,
                keyboard: check.usesDecimals ? .decimalPad : .numberPad, text: $draft.amount, problem: check.amountProblem,
                hint: draft.currency == "KRW" ? nil : "환율을 조회하지 않아요. 원화 합계와 나란히 표시해요."
            )
        }
    }

    @ViewBuilder
    private func date(_ check: ExpenseCheck) -> some View {
        if !check.isFixed {
            SwitchRow(title: "무료 체험 중", note: "체험이 끝날 때까지 합계에 넣지 않아요.", isOn: $draft.isTrial)
        }
        if check.needsDate {
            VStack(alignment: .leading, spacing: 0) {
                DateRow(title: check.isOnTrial ? "첫 결제일" : "결제일", day: $draft.next, start: model.today + (check.isOnTrial ? 1 : 0))
                FieldNote(problem: check.dayProblem, hint: dateHint(check))
            }
        } else {
            EntryField(title: "매월 결제일", unit: "일", keyboard: .numberPad, text: $draft.day, problem: check.dayProblem, hint: dateHint(check))
        }
    }

    private func dateHint(_ check: ExpenseCheck) -> String? {
        if check.isMonthEnd { return "해당 날짜가 없는 달에는 그달 마지막 날로 표시해요." }
        if check.isOnTrial { return "체험이 끝나고 처음 결제되는 날을 고르세요. 가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요." }
        return check.needsDate ? "지난 결제일이나 다음 결제일을 고르세요." : nil
    }
}
