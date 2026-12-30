import SwiftUI

/// 무엇을 내는지 고르는 자리. 목록에 없으면 찾던 이름을 그대로 적는다.
struct ExpensePicker: View {
    @Binding var query: String
    let selected: ServicePick?
    /// 결제 문구로 적는 길을 함께 보일지.
    let offersPaste: Bool
    let pick: @MainActor (ServicePick) -> Void
    /// 합계에서 뺀 일정을 연다.
    let open: @MainActor (String) -> Void

    @Environment(LedgerModel.self) private var model
    @Environment(\.asking) private var asking
    @Environment(\.dismiss) private var dismiss

    private static let limit = 40

    var body: some View {
        let list = model.services(matching: query)
        VStack(alignment: .leading, spacing: 0) {
            SearchField(text: $query, prompt: "이름으로 찾기", spoken: "서비스 이름 검색", id: "service-search")
                .onChange(of: query) { if query.count > Self.limit { query = String(query.prefix(Self.limit)) } }
                .padding(.bottom, 12)
            if list.isMissing { Note("일치하는 항목이 없어요.").padding(.bottom, 8) }
            VStack(spacing: 0) {
                // 예시를 보는 동안에는 실제로 받은 문자를 넣지 않게 한다. 이름을 찾는 동안에는 찾은 것이 먼저다.
                if offersPaste, list.typed.isEmpty, !model.isExample {
                    OnlyWhileAsking {
                        NavigationLink(value: ExpenseStep.paste) {
                            LineItem(title: "결제 문구 붙여 넣기", note: "카드 문자나 결제 알림을 복사해서", mark: KindMark.paste.rawValue)
                        }
                        .buttonStyle(.press)
                        Rule()
                    }
                }
                Button { pick(.custom(list.typed)) } label: {
                    LineItem(title: list.custom, note: "목록에 없는 항목", mark: KindMark.receipt.rawValue)
                }
                .buttonStyle(.press)
            }
            .padding(.horizontal, 14)
            .background { StepSurface() }
            ForEach(list.sections) { section in
                SectionTitle(section.title).padding(.top, 24).padding(.bottom, 12)
                ForEach(section.excluded) { old in
                    Button {
                        if asking.isEditing { dismiss() }
                        open(old.id)
                    } label: {
                        LineItem(title: old.title, note: "제외한 일정 · 복원 또는 삭제", mark: old.mark)
                    }
                    .buttonStyle(.press)
                    .padding(.horizontal, 14)
                    .background { StepSurface() }
                    .padding(.bottom, 10)
                }
                ChoiceTiles(title: section.title, section.tiles, selected: selected, columns: 3, pick: pick)
            }
        }
    }
}

/// 금액 아래의 통화. 누르면 그 자리에서 펼쳐지고, 고르면 접힌다.
struct CurrencyPicker: View {
    @Binding var selection: String

    @State private var isOpen = false

    var body: some View {
        Swap(id: isOpen) {
            if isOpen {
                FlowLayout {
                    ForEach(LedgerModel.currencies) { currency in
                        let isSelected = currency.id == selection
                        Button {
                            selection = currency.id
                            isOpen = false
                        } label: {
                            Text(currency.title)
                                .textStyle(.label, isSelected ? Palette.onBlue : Palette.ink)
                                .padding(.horizontal, 16)
                                .frame(minHeight: 48)
                                .background {
                                    if isSelected { RoundedRectangle(cornerRadius: 16).fill(Palette.blue) } else { StepSurface(radius: 16) }
                                }
                        }
                        .buttonStyle(.press(.row))
                        .accessibilityAddTraits(isSelected ? .isSelected : [])
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.vertical, 8)
                .accessibilityElement(children: .contain)
                .accessibilityLabel("통화")
            } else {
                Button { isOpen = true } label: {
                    HStack(spacing: 8) {
                        Note("통화")
                        HStack(spacing: 4) {
                            Text(LedgerModel.currencies.first { $0.id == selection }?.title ?? "").textStyle(.label).lineLimit(1).fixedSize()
                            Symbol(.down, 16, Palette.muted)
                        }
                    }
                    .padding(.trailing, 8)
                    .frame(minHeight: 48)
                }
                .buttonStyle(.press(.row))
                .accessibilityHint("통화를 바꿔요")
            }
        }
    }
}

/// 카드와 같은 면에 놓는 스위치 줄.
struct SwitchCard<Content: View>: View {
    @ViewBuilder let content: Content

    @Environment(\.isCompact) private var isCompact

    var body: some View {
        VStack(spacing: 0) { content }
            .padding(.horizontal, isCompact ? 16 : 20)
            .padding(.vertical, 6)
            .background { StepSurface(radius: 24) }
    }
}

/// 이 지출로 보는 결제처의 이름. 안드로이드에서 옮겨 온 기록에 들어 있고, 아이폰에서는 붙여 넣은 글을 읽을 때 쓴다.
struct PayeeLinks: View {
    @Binding var names: Set<String>
    /// 지출의 이름.
    let title: String

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle("연결한 결제처").padding(.bottom, 6)
            Note("붙여 넣은 결제 문구에 이 이름이 있으면 \(title) 결제로 봐요. 안드로이드의 LEAP은 결제 알림에서도 찾아요.")
            ForEach(names.sorted(), id: \.self) { name in
                HStack(spacing: 12) {
                    Text(name).textStyle(.body).frame(maxWidth: .infinity, alignment: .leading)
                    Button("연결 해제") { names.remove(name) }
                        .buttonStyle(.textAction)
                        .accessibilityLabel("\(name) 연결 해제")
                }
            }
        }
    }
}
