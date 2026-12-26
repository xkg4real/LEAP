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
        List {
            Section {
                NavigationLink(value: LedgerModel.customExpense(named: query)) {
                    let name = query.trimmingCharacters(in: .whitespaces)
                    ValueRow(title: name.isEmpty ? "직접 입력" : "‘\(name)’ 직접 입력", note: "목록에 없는 구독이나 고정비")
                }
            }
            section("고정비", options.fixed)
            section("구독", options.subscriptions)
        }
        .navigationTitle("정기지출 추가")
        .navigationBarTitleDisplayMode(.inline)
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
            Section(title) {
                ForEach(choices) { choice in
                    NavigationLink(choice.title, value: ExpenseDraft(service: choice.id))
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
        Form {
            item(check)
            payment(check)
            if !check.isIncluded { date(check) }
            if let exclusion = original.exclusion {
                Section {
                    Toggle("일정 다시 포함", isOn: $draft.resumes)
                } footer: {
                    Text("\(exclusion) 켜고 저장하면 합계에 다시 넣어요.")
                }
            }
            if let summary = check.summary {
                Section("저장할 내용") {
                    Text(summary)
                        .monospacedDigit()
                }
            }
            if let id = original.id {
                Section {
                    DeleteButton(
                        title: "지출 삭제", question: "지출을 삭제할까요?",
                        message: "\(check.title) 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.",
                        delete: { await model.deleteExpense(id) }, done: { router.sheet = nil }
                    )
                }
            }
        }
        .navigationTitle(original.id == nil ? "정기지출 추가" : "정기지출 수정")
        .modifier(FormActions(isReady: check.isReady, isChanged: draft != original, canCancel: canCancel) { await model.save(draft) })
        // 고정비에는 '따로 내지 않음'이 없다.
        .onChange(of: draft.isFixed) { if draft.isFixed, draft.cycle == 0 { draft.cycle = 1 } }
    }

    private func item(_ check: ExpenseCheck) -> some View {
        Section {
            if check.isCustom {
                TextField("이름", text: $draft.name)
                Toggle("고정비로 분류", isOn: $draft.isFixed)
            } else {
                LabeledContent(check.isFixed ? "고정비" : "구독", value: check.title)
                if check.needsLabel || !original.label.isEmpty {
                    TextField("구분 이름", text: $draft.label, prompt: Text("구분 이름 (예: 부모님 계정)"))
                }
            }
        } footer: {
            FieldNote(
                problem: check.nameProblem ?? check.labelProblem,
                hint: check.isCustom ? "월세나 관리비처럼 구독이 아닌 지출이면 고정비로 분류하세요."
                    : "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요."
            )
        }
    }

    private func payment(_ check: ExpenseCheck) -> some View {
        Section {
            Picker("결제 주기", selection: $draft.cycle) {
                ForEach(LedgerModel.cycles) { Text($0.title).tag($0.id) }
                if !check.isFixed { Text("따로 내지 않음").tag(0) }
            }
            if !check.isIncluded {
                Picker("통화", selection: $draft.currency) {
                    ForEach(LedgerModel.currencies) { Text($0.title).tag($0.id) }
                }
                NumberField(
                    title: draft.cycle == 1 ? "월 금액" : "한 번에 내는 금액", unit: check.unit,
                    text: $draft.amount, usesDecimals: check.usesDecimals
                )
            }
        } footer: {
            FieldNote(problem: check.amountProblem, hint: hint(check))
        }
    }

    private func hint(_ check: ExpenseCheck) -> String? {
        if check.isIncluded { return "통신 요금이나 멤버십에 포함된 구독이에요. 합계에는 넣지 않아요." }
        return draft.currency == "KRW" ? nil : "환율을 조회하지 않아요. 원화 합계와 나란히 표시해요."
    }

    private func date(_ check: ExpenseCheck) -> some View {
        Section {
            if !check.isFixed { Toggle("무료 체험 중", isOn: $draft.isTrial) }
            if check.needsDate {
                DateRow(title: check.isOnTrial ? "첫 결제일" : "결제일", day: $draft.next, start: model.today + (check.isOnTrial ? 1 : 0))
            } else {
                NumberField(title: "매월 결제일", unit: "일", text: $draft.day)
            }
        } footer: {
            FieldNote(problem: check.dayProblem, hint: dateHint(check))
        }
    }

    private func dateHint(_ check: ExpenseCheck) -> String? {
        if check.isMonthEnd { return "해당 날짜가 없는 달에는 그달 마지막 날로 표시해요." }
        if check.isOnTrial { return "체험이 끝나고 처음 결제되는 날을 고르세요. 가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요." }
        return check.needsDate ? "지난 결제일이나 다음 결제일을 고르세요." : nil
    }
}
