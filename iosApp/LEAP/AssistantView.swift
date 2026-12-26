import SwiftUI

struct AssistantView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Conversation.self) private var conversation
    @State private var question = ""
    @FocusState private var isAsking: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 28) {
                        if conversation.turns.isEmpty { Welcome(ask: ask) }
                        ForEach(conversation.turns) { turn in
                            TurnView(turn: turn, isLast: turn.id == conversation.turns.last?.id, ask: ask)
                                .id(turn.id)
                        }
                    }
                    .padding()
                }
                .scrollDismissesKeyboard(.interactively)
                // 답이 길어도 질문부터 읽을 수 있게 질문을 맨 위에 맞춘다.
                .onChange(of: conversation.turns.count) { _, count in
                    withAnimation(reduceMotion ? nil : .default) { proxy.scrollTo(count - 1, anchor: .top) }
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) { field }
            .navigationTitle("LEAP AI")
            .toolbar {
                if !conversation.turns.isEmpty {
                    ToolbarItem(placement: .primaryAction) {
                        Button("대화 지우기", systemImage: "trash") { conversation.clear() }
                    }
                }
            }
        }
    }

    private var field: some View {
        HStack(alignment: .bottom, spacing: 8) {
            TextField("질문 입력", text: $question, axis: .vertical)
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
                .padding(.vertical, 11)
            Button("보내기", systemImage: "arrow.up.circle.fill", action: send)
                .labelStyle(.iconOnly)
                .font(.title)
                .frame(minWidth: 44, minHeight: 44)
                .disabled(typed.isEmpty)
        }
        .padding(.leading, 16)
        .padding(.trailing, 4)
        .background(Color(uiColor: .secondarySystemBackground), in: .rect(cornerRadius: 22))
        .padding(.horizontal)
        .padding(.vertical, 8)
        // 탭 막대 밑까지 칠해, 큰 글자에서도 답이 입력란 뒤로 비치지 않게 한다.
        .background(Color(uiColor: .systemBackground))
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
        VStack(alignment: .leading, spacing: 20) {
            Text("적어 둔 기록만 보고 이 아이폰 안에서 답해요. 질문과 답은 밖으로 보내거나 저장하지 않아요.")
                .foregroundStyle(.secondary)
            Suggestions(questions: model.book.suggestions, ask: ask)
        }
    }
}

private struct TurnView: View {
    let turn: Conversation.Turn
    let isLast: Bool
    let ask: (String) -> Void

    @Environment(Router.self) private var router

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text(turn.question)
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(Color(uiColor: .secondarySystemBackground), in: .rect(cornerRadius: 18))
                .frame(maxWidth: .infinity, alignment: .trailing)
                .accessibilityLabel("질문: \(turn.question)")
            VStack(alignment: .leading, spacing: 6) {
                Text(turn.title)
                    .font(.headline)
                    .accessibilityAddTraits(.isHeader)
                Text(turn.detail)
            }
            .textSelection(.enabled)
            if let draft = turn.draft {
                VStack(alignment: .leading, spacing: 12) {
                    Text(draft)
                        .textSelection(.enabled)
                    CopyButton(text: draft)
                        .buttonStyle(.bordered)
                    Text(CopyButton.note)
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            if let action = turn.action {
                Button(action.title) { router.open(action) }
                    .buttonStyle(.bordered)
                    .controlSize(.large)
            }
            if isLast { Suggestions(questions: turn.related, ask: ask) }
        }
    }
}

private struct Suggestions: View {
    let questions: [String]
    let ask: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(questions, id: \.self) { question in
                Button { ask(question) } label: {
                    Label(question, systemImage: "arrow.turn.down.right")
                        .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        .contentShape(.rect)
                }
            }
        }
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
