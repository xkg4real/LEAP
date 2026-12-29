import SwiftUI

/// 새로 추가할 때는 항목부터 고르고, 고칠 때는 바로 입력 화면을 연다.
struct ExpenseSheet: View {
    let id: String?
    /// 달력에서 고른 날.
    var day: Int64?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let id {
            if let draft = model.expenseDraft(id) { ExpenseForm(draft) } else { MissingRecord() }
        } else {
            ExpensePicker(isRoot: true, day: day).expenseSteps()
        }
    }
}

extension View {
    /// 정기지출 추가 시트의 첫 화면에 한 번만 붙인다. 어느 화면에서 밀어 넣어도 같은 곳으로 간다.
    func expenseSteps() -> some View {
        navigationDestination(for: ExpenseStep.self) { step in
            switch step {
            case .form(let draft): ExpenseForm(draft, canCancel: false)
            case .paste: PasteView().environment(\.isInSheet, true)
            case .pick(let charge): ExpensePicker(charge: charge)
            case .record(let id): ReviewView(id: id).environment(\.isInSheet, true)
            case .guide(let service, let route): GuideView(service: service, route: route).environment(\.isInSheet, true)
            case .followUp(let id): FollowUpSheet(id: id, canCancel: false).environment(\.isInSheet, true)
            }
        }
    }
}

private struct ExpensePicker: View {
    /// 시트의 첫 화면인지. 붙여 넣기에서 넘어왔으면 취소와 붙여 넣기 줄을 되풀이하지 않는다.
    var isRoot = false
    /// 붙여 넣은 글에서 읽은 값. 서비스 이름을 몰라 고르러 왔을 때 있다.
    var charge: PaidCharge?
    var day: Int64?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var query = ""

    var body: some View {
        let choices = model.expenseChoices(matching: query)
        let isMissing = choices.subscriptions.isEmpty && choices.fixed.isEmpty
        let name = query.trimmingCharacters(in: .whitespaces)
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 0) {
                Note(isMissing ? "일치하는 항목이 없어요." : "목록에 없으면 직접 입력하고, 같은 서비스를 여러 계정으로 쓰면 따로 등록하세요.")
                    .padding(.bottom, 6)
                // 예시를 보는 동안에는 실제로 받은 문자를 넣지 않게 한다.
                if isRoot, name.isEmpty, !model.isExample {
                    NavigationLink(value: ExpenseStep.paste) {
                        LineItem(title: "결제 문구 붙여 넣기", note: "카드 문자나 결제 알림을 복사해서", mark: KindMark.paste.rawValue)
                    }
                    .buttonStyle(.press)
                }
                NavigationLink(value: filled(LedgerModel.customExpense(named: query))) {
                    LineItem(title: isMissing ? "‘\(name)’ 직접 입력" : "직접 입력", note: "목록에 없는 구독이나 고정비", mark: KindMark.receipt.rawValue)
                }
                .buttonStyle(.press)
            }
            section("구독", choices.subscriptions)
            section("고정비", choices.fixed)
        }
        .barTitle("정기지출 추가")
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "서비스 이름 검색")
        .onChange(of: query) { if query.count > 40 { query = String(query.prefix(40)) } }
        .toolbar {
            if isRoot {
                ToolbarItem(placement: .cancellationAction) {
                    Button("취소") { router.sheet = nil }
                }
            }
        }
    }

    /// 읽은 값이 있으면 채운다. 제외해 둔 일정은 되살릴지 먼저 정해야 하므로 적어 둔 그대로 연다.
    private func filled(_ draft: ExpenseDraft) -> ExpenseStep {
        var draft = draft
        if draft.id == nil {
            if let charge { draft.fill(charge) } else if let day { draft.fill(on: day) }
        }
        return .form(draft)
    }

    @ViewBuilder
    private func section(_ title: String, _ choices: [ExpensePick]) -> some View {
        if !choices.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                SectionTitle(title).padding(.bottom, 6)
                ForEach(choices) { choice in
                    NavigationLink(value: filled(choice.draft)) { LineItem(title: choice.title, note: choice.note, mark: choice.mark) }
                        .buttonStyle(.press)
                }
            }
        }
    }
}

struct ExpenseForm: View {
    private enum Pick: Identifiable {
        case cycle, currency
        var id: Self { self }
    }

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.chatTurn) private var chatTurn
    @State private var draft: ExpenseDraft
    @State private var picking: Pick?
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
            note: model.isExample ? "예시 내역에만 반영돼요. 실제 알림은 보내지 않아요."
                : original.isPasted ? "붙여 넣은 글에서 읽은 내용이에요. 정기적으로 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
                : "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요.",
            action: isNew ? "지출 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, canCancel: canCancel, save: { await model.save(draft) },
            saved: { if draft.resumes, chatTurn == nil { router.say("\(check.fullTitle) 일정을 다시 포함했어요.") } }
        ) {
            item(check)
            payment(check)
            if !check.isIncluded { date(check) }
            if let exclusion = original.exclusion {
                SwitchRow(title: "일정 다시 포함", note: "\(exclusion) 켜고 저장하면 합계와 알림에 다시 반영돼요.", isOn: $draft.resumes)
            }
            if let reminder = check.reminder, !model.isExample {
                ReminderSwitch(title: reminder.title, note: reminder.note, isOn: $draft.reminds)
            }
            if !draft.aliases.isEmpty { merchants(check) }
            if let id = original.id {
                DeleteButton(
                    title: "지출 삭제", question: "지출을 삭제할까요?",
                    message: "\(model.check(original).fullTitle) 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.",
                    delete: { await model.deleteExpense(id) },
                    // 붙여 넣은 글에서 왔으면 글이 남아 있는 그 화면으로 돌아간다.
                    done: { if router.sheet == .paste || router.steps.contains(.paste) { router.back() } else { router.sheet = nil } }
                )
            }
        }
        // 고정비에는 '따로 내지 않음'이 없다.
        .onChange(of: draft.isFixed) { if draft.isFixed, draft.cycle == 0 { draft.pay(every: 1) } }
        .sheet(item: $picking) { page(for: $0, check) }
    }

    @ViewBuilder
    private func item(_ check: ExpenseCheck) -> some View {
        let isNew = original.id == nil
        Panel(top: 4, bottom: 4) {
            LineItem(
                title: check.isCustom && isNew || check.title.isEmpty ? "직접 입력" : check.title,
                note: check.isCustom ? (isNew ? "목록에 없는 항목" : "직접 입력") : check.isFixed ? "고정비" : "구독",
                mark: check.mark, ending: .none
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
            pick("결제 주기", LedgerModel.cycles.first { $0.id == draft.cycle }?.title ?? "따로 내지 않음", .cycle)
            if check.isIncluded {
                Note("통신 요금이나 멤버십에 포함된 구독이에요. 합계와 알림에는 넣지 않아요.")
            } else {
                pick("통화", LedgerModel.currencies.first { $0.id == draft.currency }?.title ?? "", .currency)
            }
        }
        if !check.isIncluded {
            EntryField(
                title: draft.cycle == 1 ? "월 금액" : "한 번에 내는 금액", unit: check.unit,
                keyboard: check.usesDecimals ? .decimalPad : .numberPad, text: $draft.amount, problem: check.amountProblem
            )
        }
    }

    private func pick(_ title: String, _ current: String, _ next: Pick) -> some View {
        Button { picking = next } label: { LineItem(title: title, note: current, value: "변경", ending: .pill(Palette.blue)) }
            .buttonStyle(.press)
    }

    @ViewBuilder
    private func page(for pick: Pick, _ check: ExpenseCheck) -> some View {
        switch pick {
        case .cycle:
            ChoicePage(bar: "결제 주기", title: "얼마나 자주 결제하나요?", note: "결제되는 달에만 합계에 넣어요.") {
                ForEach(LedgerModel.cycles) { cycle($0.title, $0.id) }
                if !check.isFixed { cycle("따로 내지 않음", 0, note: "통신 요금이나 멤버십에 포함된 구독") }
            }
        case .currency:
            ChoicePage(bar: "통화", title: "어떤 통화로 결제하나요?", note: "카드 알림이나 영수증에 표시된 통화를 고르세요.") {
                ForEach(LedgerModel.currencies) { currency in
                    RadioRow(title: currency.title, note: currency.id, isSelected: currency.id == draft.currency) {
                        draft.currency = currency.id
                        picking = nil
                    }
                }
            }
        }
    }

    private func cycle(_ title: String, _ cycle: Int, note: String? = nil) -> some View {
        RadioRow(title: title, note: note, isSelected: cycle == draft.cycle) {
            draft.pay(every: cycle)
            picking = nil
        }
    }

    @ViewBuilder
    private func date(_ check: ExpenseCheck) -> some View {
        let day = Binding { check.date } set: { if check.isOnTrial { draft.trialDate = $0 } else { draft.next = $0 } }
        if !check.isFixed {
            SwitchRow(title: "무료 체험 중", note: "체험이 끝날 때까지 합계에 넣지 않고, 결제되기 전에 알려드려요.", isOn: $draft.isTrial)
        }
        if check.needsDate {
            VStack(alignment: .leading, spacing: 0) {
                DateRow(title: check.isOnTrial ? "첫 결제일" : "결제일", day: day, start: model.today + (check.isOnTrial ? 1 : 0))
                FieldNote(
                    problem: check.dayProblem,
                    hint: check.isOnTrial ? "체험이 끝나고 처음 결제되는 날을 고르세요. 가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요."
                        : "지난 결제일이나 다음 결제일을 고르세요."
                )
            }
        } else {
            EntryField(title: "결제일", unit: "일", keyboard: .numberPad, text: $draft.day, problem: check.dayProblem)
        }
        if check.summary != nil || check.isMonthEnd {
            VStack(alignment: .leading, spacing: 6) {
                if let summary = check.summary {
                    Text(summary).textStyle(.label, Palette.blue)
                    if draft.currency != "KRW" { Note("환율을 조회하지 않아요. 원화 합계와 나란히 표시해요.") }
                }
                if check.isMonthEnd { Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.") }
            }
        }
    }

    /// 안드로이드에서 옮겨 온 기록에는 연결한 이름이 들어 있다. 아이폰에서는 붙여 넣은 글을 읽을 때 쓴다.
    private func merchants(_ check: ExpenseCheck) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle("연결한 결제처").padding(.bottom, 6)
            Note("붙여 넣은 결제 문구에 이 이름이 있으면 \(check.fullTitle) 결제로 봐요. 안드로이드의 LEAP은 결제 알림에서도 찾아요.")
            ForEach(draft.aliases.sorted(), id: \.self) { alias in
                HStack(spacing: 12) {
                    Text(alias).textStyle(.body).frame(maxWidth: .infinity, alignment: .leading)
                    Button("연결 해제") { draft.aliases.remove(alias) }
                        .buttonStyle(.textAction)
                        .accessibilityLabel("\(alias) 연결 해제")
                }
            }
        }
    }
}

/// 입력 화면 위에 띄워 하나를 고르는 화면. 고르면 닫힌다.
private struct ChoicePage<Options: View>: View {
    let bar: String
    let title: String
    let note: String
    @ViewBuilder let options: Options

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Page(isQuiet: true) {
                VStack(alignment: .leading, spacing: 8) {
                    PageTitle(title)
                    Note(note)
                }
                VStack(spacing: 0) { options }
            }
            .barTitle(bar)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { dismiss() } }
            }
        }
        .presentationDetents([.medium, .large])
    }
}
