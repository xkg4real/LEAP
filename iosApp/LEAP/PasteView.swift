import SwiftUI

/// 사용법에서 바로 여는 붙여 넣기 화면.
struct PasteSheet: View {
    var body: some View { PasteView(canCancel: true).environment(\.isInSheet, true).expenseSteps() }
}

/// 결제 문자 한 건을 읽어 정기지출의 입력란을 채운다. 저장은 다음 화면에서 사용자가 한다.
struct PasteView: View {
    /// 앞 화면에서 들어왔으면 취소 대신 뒤로 가기가 보인다.
    var canCancel = false

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dismiss) private var dismiss
    /// 붙여 넣은 글. 이 화면이 열려 있는 동안 메모리에만 둔다.
    @State private var text = ""
    @FocusState private var isWriting: Bool

    /// 공용 코어가 "너무 길어요"라고 답할 수 있을 만큼만 담는다.
    private static let limit = 5_000

    var body: some View {
        let read = model.read(pasted: text)
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("받은 결제 문자를\n붙여 넣어 주세요")
                Note("결제처와 금액, 날짜를 읽어 입력란을 채워요. 붙여 넣은 글은 저장하지 않고 기기 밖으로 보내지 않아요.")
            }
            .padding(.bottom, 8)
            VStack(alignment: .leading, spacing: 8) {
                // 시스템 단추라서 허용할지 묻지 않고, 누르기 전에는 앱이 클립보드를 읽지 못한다. 글자와 모양은 시스템이 정한다.
                // 받은 글을 어느 스레드에서 넘겨줄지 문서에 없어 화면의 스레드로 옮겨서 넣는다.
                PasteButton(payloadType: String.self) { @Sendable texts in Task { @MainActor in paste(texts) } }
                    .buttonBorderShape(.roundedRectangle(radius: 18))
                    .controlSize(.large)
                    .tint(Palette.blue)
                Note("단추가 흐리면 복사한 글이 없는 거예요. 문자를 길게 눌러 복사하거나 아래에 직접 적어 주세요.")
            }
            field
            switch read {
            case .payment(let charge): result(charge)
            case .problem(let problem):
                Panel(top: 18, bottom: 20) {
                    Note(problem, Palette.ink).padding(.bottom, 14)
                    // 정기지출 추가에서 왔으면 새로 열지 않고 그 화면으로 돌아간다.
                    if canCancel {
                        NavigationLink(value: ExpenseStep.form(ExpenseDraft())) { Text("직접 입력하기") }.buttonStyle(.secondary)
                    } else {
                        Button("직접 입력하기") { dismiss() }.buttonStyle(.secondary)
                    }
                }
            case nil: EmptyView()
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .bottomAction { actions(read) }
        // 자판을 띄운 채 넘어가면 돌아왔을 때 자판이 다시 올라와 아래 단추를 덮는다.
        .onChange(of: router.steps) { isWriting = false }
        .barTitle("결제 문구 붙여 넣기")
        .toolbar {
            if canCancel {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { router.sheet = nil } }
            }
        }
        #if DEBUG
        .onAppear {
            guard let example = DebugStart.firstPaste else { return }
            DebugStart.firstPaste = nil
            text = example
        }
        #endif
    }

    private var field: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("결제 문구")
                .textStyle(.caption, isWriting ? Palette.blue : Palette.muted)
                .accessibilityHidden(true)
            TextField("결제 문구", text: $text, prompt: Text("예: 넷플릭스 17,000원 승인 12/05 09:12").foregroundStyle(Palette.muted), axis: .vertical)
                .typeface(.body)
                .lineLimit(3...8)
                .autocorrectionDisabled()
                .focused($isWriting)
                .accessibilityLabel("결제 문구")
                .onChange(of: text) { if text.count > Self.limit { text = String(text.prefix(Self.limit)) } }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(Palette.paper, in: .rect(cornerRadius: 16))
        .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(isWriting ? Palette.blue : Palette.outline, lineWidth: isWriting ? 2 : 1) }
        .contentShape(.rect)
        .onTapGesture { isWriting = true }
    }

    /// 읽은 내용. 이미 적어 둔 항목이 있어도 미리 골라 두지 않는다.
    @ViewBuilder
    private func result(_ charge: PastedCharge) -> some View {
        Panel(top: 6, bottom: charge.notes.isEmpty ? 6 : 16) {
            LineItem(title: charge.title, note: charge.detail, value: charge.price, mark: charge.mark, ending: .none)
            VStack(alignment: .leading, spacing: 8) {
                ForEach(charge.notes, id: \.self) { Note($0) }
            }
        }
        if let review = charge.review {
            Panel(bottom: 20) {
                SectionTitle("해지 기록이 있어요").padding(.bottom, 6)
                Note(review.note, Palette.ink)
            }
        }
        if !charge.matches.isEmpty {
            Panel {
                SectionTitle("이미 적어 둔 항목").padding(.bottom, 6)
                ForEach(charge.matches) { match in
                    NavigationLink(value: ExpenseStep.form(match.draft)) {
                        LineItem(title: match.title, note: match.note, value: match.action, mark: match.mark, ending: .pill(Palette.blue))
                    }
                    .buttonStyle(.press)
                }
            }
        }
    }

    /// 읽은 결제가 없으면 눌리지 않는다. 해지를 신청한 뒤의 결제면 해지 기록을, 이미 적어 둔 항목이 있으면 그 항목을 먼저 권한다.
    @ViewBuilder
    private func actions(_ read: PastedRead?) -> some View {
        if case .payment(let charge) = read {
            if charge.review == nil, charge.matches.isEmpty {
                NavigationLink(value: charge.next) { Text(charge.action) }.buttonStyle(.primary)
            } else {
                VStack(spacing: 8) {
                    if let review = charge.review {
                        NavigationLink(value: ExpenseStep.record(review.id)) { Text("해지 기록 확인") }.buttonStyle(.primary)
                    }
                    if let note = charge.actionNote { Note(note).multilineTextAlignment(.center) }
                    NavigationLink(value: charge.next) { Text(charge.action) }.buttonStyle(.secondary)
                }
            }
        } else {
            Button("이 내용으로 적기") {}.buttonStyle(.primary).disabled(true)
        }
    }

    private func paste(_ texts: [String]) {
        let copied = texts.joined(separator: "\n")
        guard copied.contains(where: { !$0.isWhitespace }) else { return }
        isWriting = false
        text = String(copied.prefix(Self.limit))
        // 읽은 내용은 단추 아래에 나온다. 화면을 보지 않아도 바로 알 수 있게 한다.
        let spoken: String? = switch model.read(pasted: text) {
        case .payment(let charge): [charge.title, charge.price, charge.detail].filter { !$0.isEmpty }.joined(separator: ", ")
        case .problem(let problem): problem
        case nil: nil
        }
        if let spoken { AccessibilityNotification.Announcement(spoken).post() }
    }
}
