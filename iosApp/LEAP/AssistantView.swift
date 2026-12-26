import SwiftUI

struct AssistantView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Conversation.self) private var conversation
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var question = ""
    @FocusState private var isAsking: Bool

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 28) {
                        Label { Text("내 기록 · 이 아이폰 안에서 답해요") } icon: { Symbol(.lock, 16, Palette.muted) }
                            .textStyle(.note, Palette.muted)
                        if conversation.turns.isEmpty { Welcome(ask: ask) }
                        ForEach(conversation.turns) { turn in
                            TurnView(turn: turn, isLast: turn.id == conversation.turns.last?.id, ask: ask)
                                .id(turn.id)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .frame(maxWidth: 600)
                    .frame(maxWidth: .infinity)
                }
                .scrollDismissesKeyboard(.interactively)
                // 처음 화면은 가운데에 놓고, 넘치면 맨 위부터 보여 준다.
                .defaultScrollAnchor(conversation.turns.isEmpty ? UnitPoint.center : UnitPoint.top, for: .alignment)
                // 답이 길어도 질문부터 읽을 수 있게 질문을 맨 위에 맞춘다.
                .onChange(of: conversation.turns.count) { _, count in
                    withAnimation(reduceMotion ? nil : .default) { proxy.scrollTo(count - 1, anchor: .top) }
                }
            }
            .background { Backdrop() }
            .safeAreaInset(edge: .bottom, spacing: 0) { field }
            .barTitle("LEAP AI")
            .toolbar {
                if !conversation.turns.isEmpty {
                    ToolbarItem(placement: .primaryAction) {
                        Button("지우기") { conversation.clear() }
                            .accessibilityLabel("대화 지우기")
                    }
                }
            }
        }
    }

    private var field: some View {
        HStack(alignment: .bottom, spacing: 8) {
            // 아주 큰 글자에서는 짧게 적어 잘리지 않게 한다.
            TextField(
                "질문", text: $question,
                prompt: Text(typeSize.isAccessibilitySize ? "질문 입력" : "질문을 입력하세요").foregroundStyle(Palette.muted), axis: .vertical
            )
            .typeface(.body)
            .lineLimit(1...4)
            .focused($isAsking)
            .submitLabel(.send)
            .onChange(of: question) { _, text in
                // 여러 줄 입력란은 보내기 키를 줄바꿈으로 넣는다.
                if text.contains("\n") {
                    question = text.replacing("\n", with: " ")
                    send()
                }
            }
            .padding(.vertical, 16)
            Button(action: send) {
                Symbol(.send, 21, typed.isEmpty ? Palette.muted : Palette.onSky)
                    .frame(minWidth: 44, minHeight: 44)
                    .background(typed.isEmpty ? Palette.wash : Palette.sky, in: .circle)
            }
            .buttonStyle(.press)
            .accessibilityLabel("보내기")
            .disabled(typed.isEmpty)
            .padding(6)
        }
        .padding(.leading, 20)
        .background(Palette.paper, in: .rect(cornerRadius: 28))
        .overlay { RoundedRectangle(cornerRadius: 28).strokeBorder(isAsking ? Palette.blue : Palette.line, lineWidth: isAsking ? 2 : 1) }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .frame(maxWidth: 600)
        .frame(maxWidth: .infinity)
        .background { BottomFade() }
    }

    private var typed: String { question.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func send() {
        guard !typed.isEmpty else { return }
        ask(typed)
        question = ""
    }

    private func ask(_ text: String) {
        isAsking = false
        conversation.ask(text, model)
        if let answer = conversation.turns.last { AccessibilityNotification.Announcement("\(answer.title). \(answer.detail)").post() }
    }
}

private struct Welcome: View {
    let ask: (String) -> Void

    @Environment(LedgerModel.self) private var model

    var body: some View {
        VStack(spacing: 20) {
            VStack(spacing: 0) {
                Text(model.book.isEmpty ? "구독 해지부터 지출까지," : "이번 달 지출과 구독,").textStyle(.title, Palette.blue)
                Text("무엇이 궁금하세요?").textStyle(.title)
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                let questions = model.book.suggestions
                ForEach(Array(questions.enumerated()), id: \.element) { index, question in
                    if index > 0 { Rule().padding(.leading, 52).padding(.trailing, 18) }
                    Button { ask(question) } label: {
                        HStack(spacing: 12) {
                            Symbol(.chat, 21, Palette.blue)
                            Text(question)
                                .textStyle(.body)
                                .multilineTextAlignment(.leading)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            Symbol(.next, 17, Palette.muted)
                        }
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .frame(minHeight: 56)
                    }
                    .buttonStyle(.press)
                }
            }
            .background { CardSurface() }
            Text("질문과 답은 밖으로 보내거나 저장하지 않아요. 계좌번호나 카드번호는 입력하지 마세요.")
                .textStyle(.caption, Palette.muted)
        }
        .multilineTextAlignment(.center)
    }
}

private struct TurnView: View {
    let turn: Conversation.Turn
    let isLast: Bool
    let ask: (String) -> Void

    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isShown = false

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text(turn.question)
                .textStyle(.body, Palette.onSky)
                .padding(.horizontal, 16)
                .padding(.vertical, 9)
                .background(Palette.sky, in: .rect(topLeadingRadius: 22, bottomLeadingRadius: 22, bottomTrailingRadius: 6, topTrailingRadius: 22))
                .padding(.leading, 24)
                .frame(maxWidth: .infinity, alignment: .trailing)
                .accessibilityLabel("질문: \(turn.question)")
            answer
                .opacity(isShown ? 1 : 0)
                .offset(y: isShown || reduceMotion ? 0 : 6)
                .onAppear { withAnimation(.easeOut(duration: 0.18)) { isShown = true } }
            if isLast { related }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var answer: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(turn.title)
                .textStyle(.heading)
                .accessibilityAddTraits(.isHeader)
                .textSelection(.enabled)
            Text(turn.detail)
                .textStyle(.body, Palette.muted)
                .textSelection(.enabled)
            if let draft = turn.draft { Panel(bottom: 20) { InquiryDraft(text: draft) } }
            if let action = turn.action {
                Button { router.open(action) } label: {
                    HStack {
                        Text(action.title).textStyle(.item, Palette.blue).frame(maxWidth: .infinity, alignment: .leading)
                        Symbol(.next, 18, Palette.blue)
                    }
                    .multilineTextAlignment(.leading)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .frame(minHeight: 52)
                    .background(Palette.paper.opacity(0.84), in: .rect(cornerRadius: 16))
                    .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(Palette.line) }
                }
                .buttonStyle(.press)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private var related: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("관련 질문")
                .textStyle(.label, Palette.muted)
                .accessibilityAddTraits(.isHeader)
            ForEach(turn.related, id: \.self) { question in
                Button { ask(question) } label: {
                    Text(question)
                        .textStyle(.label)
                        .multilineTextAlignment(.leading)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .frame(minHeight: 44)
                        .background(Palette.wash, in: .rect(cornerRadius: 22))
                }
                .buttonStyle(.press)
            }
        }
        .padding(.top, 8)
    }
}

extension Conversation.Action {
    fileprivate var title: String {
        switch self {
        case .guide: "해지 방법 보기"
        case .record: "기록 보기"
        case .cancellations: "해지 기록 보기"
        case .services: "해지할 구독 찾기"
        case .month: "오늘 화면 보기"
        case .addExpense: "정기지출 추가"
        case .expenses: "정기지출 보기"
        case .plans: "입출금 일정 보기"
        case .assets: "자산 보기"
        }
    }
}
