import SwiftUI

/// 첫 화면에서 바로 금액을 넣어 본다. 질문이나 답을 대화에 남기지 않는다.
struct PurchaseReviewPill: View {
    @State private var isOpen = false

    var body: some View {
        ChatPill(text: "구매 시점 비교", look: .open) { _ in isOpen = true }
            .accessibilityLabel("구매 시점 비교")
            .accessibilityHint("잔액과 생활비, 구매 금액을 적어 구매할 수 있는 날을 확인해요.")
            .sheet(isPresented: $isOpen) {
                BudgetReviewSheet(page: .purchase, draft: ChatBudget(blank: .purchase))
            }
    }
}

/// 입력 조건은 실행할 수 있는 기록 카드와 분리한다. 시트를 닫으면 고쳐 본 조건은 버린다.
struct BudgetReviewCard: View {
    let draft: ChatBudget
    @State private var selected: ChatBudget.Page?

    var body: some View {
        ChatCard {
            VStack(alignment: .leading, spacing: 8) {
                ForEach(draft.pages) { page in
                    Button {
                        selected = page
                    } label: {
                        HStack {
                            Text(page.title)
                            Spacer(minLength: 4)
                            Image(systemName: "chevron.right").accessibilityHidden(true)
                        }
                    }
                    .buttonStyle(ChatButtonStyle(look: .tonal, side: 16))
                }
                Note("여기서 바꾼 금액은 저장하지 않아요.")
            }
            .padding(16)
        }
        .sheet(item: $selected) { page in
            BudgetReviewSheet(page: page, draft: draft)
        }
    }
}

private struct BudgetReviewSheet: View {
    let page: ChatBudget.Page
    @State var draft: ChatBudget
    @Environment(LedgerModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.dynamicTypeSize) private var typeSize
    @FocusState private var focused: ChatBudget.Field?

    var body: some View {
        NavigationStack {
            Page(top: 12, rises: false) {
                Panel(top: 12, rises: false) {
                    if page == .forecast {
                        SplitRow {
                            Text("예측 기간").textStyle(.body)
                        } trailing: {
                            Picker("예측 기간", selection: $draft.months) {
                                if draft.months == 0 { Text("선택").tag(0) }
                                ForEach([3, 6, 12], id: \.self) { Text("\($0)개월").tag($0) }
                            }
                            .labelsHidden()
                            .frame(minHeight: 48)
                            .tint(Palette.blue)
                        }
                        Rule()
                    }
                    ForEach(page.fields, id: \.self) { field in
                        if field != page.fields.first { Rule() }
                        amount(field)
                    }
                }

                let lines = draft.preview(page, in: model).split(separator: "\n", maxSplits: 1)
                Panel(bottom: 20, rises: false) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("미리보기").textStyle(.label, Palette.blue, .semibold)
                        if let title = lines.first { Text(String(title)).textStyle(.heading) }
                        if lines.count == 2 { Note(String(lines[1])) }
                    }
                }
                Note("입력한 값은 이 화면에서만 계산에 써요. 닫으면 변경한 값은 사라져요.")
                    .padding(.horizontal, 12)
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle(page.title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) { Button("닫기") { dismiss() } }
                if focused != nil {
                    ToolbarItem(placement: .topBarLeading) {
                        Button("입력 완료", systemImage: "keyboard.chevron.compact.down") { focused = nil }
                            .labelStyle(.iconOnly)
                    }
                }
            }
        }
    }

    private func amount(_ field: ChatBudget.Field) -> some View {
        let optional = field == .extra || field == .reserve || (page == .forecast && field == .price)
        return SplitRow {
            Text(field.title).textStyle(.body)
        } trailing: {
            HStack(spacing: 4) {
                TextField(optional ? "0" : "금액", text: Binding(
                    get: {
                        let raw = draft.amounts[field] ?? ""
                        return focused == field ? raw : AmountText.grouped(raw)
                    },
                    set: { draft.amounts[field] = AmountText.typed($0) }
                ))
                    .typeface(.item, Palette.blue)
                    .keyboardType(.numberPad)
                    .multilineTextAlignment(typeSize.isAccessibilitySize ? .leading : .trailing)
                    .frame(minWidth: 110, minHeight: 48)
                    .focused($focused, equals: field)
                    .accessibilityLabel(field.title + " 원")
                    .accessibilityIdentifier("budget-" + field.rawValue)
                Text("원").textStyle(.label, Palette.muted).accessibilityHidden(true)
            }
        }
        .padding(.vertical, 4)
    }
}
