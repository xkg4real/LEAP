import SwiftUI

/// 첫 화면에서 덜어 낸 것을 한곳에 모은 창. 말로 기록하는 예와 물어볼 말, 대화를 다루는 방법이다.
struct ChatGuide: View {
    /// 창을 연 곳. 처리하는 곳을 적은 글자로 열었으면 대화와 개인정보부터 보여 준다.
    enum Start: Identifiable {
        case talk, privacy

        var id: Self { self }
    }

    enum Choice { case ask(String), fill(String) }

    let start: Start
    let choose: (Choice) -> Void

    @Environment(Conversation.self) private var conversation

    var body: some View {
        // 쓰던 글을 덮어쓰거나 고른 말이 사라지지 않게 한다.
        let hold = ChatText.hold(isWaiting: conversation.isWaiting || conversation.isSaving, isWritten: !conversation.question.isEmpty)
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                if start == .privacy { privacy }
                if let hold { Text(hold).textStyle(.label, Palette.ink, .regular).padding(.top, 20) }
                if let welcome = conversation.welcome {
                    Group {
                        if !welcome.examples.isEmpty {
                            heading(ChatText.writeTitle)
                            FlowLayout {
                                ForEach(welcome.examples, id: \.self) { example in
                                    ChatPill(text: example, look: .plain) { _ in choose(.fill(example)) }
                                        .accessibilityHint(ChatText.fill(example))
                                }
                            }
                            words(ChatText.write).padding(.top, 8)
                        }
                        heading(ChatText.askTitle)
                        FlowLayout {
                            ForEach(welcome.asks, id: \.self) { ask in ChatPill(text: ask) { _ in choose(.ask(ask)) } }
                        }
                    }
                    .disabled(hold != nil)
                }
                if start == .talk { privacy }
            }
            .frame(maxWidth: 600, alignment: .leading)
            .padding(.horizontal, 24)
            .padding(.top, 12)
            .padding(.bottom, 24)
            .frame(maxWidth: .infinity)
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(start == .privacy ? ChatText.privacyTitle : ChatText.moreTitle)
        .accessibilityIdentifier("chat-guide")
        .presentationDragIndicator(.visible)
        // 가로 화면에서 기본대로 화면을 다 덮으면 쓸어내려 닫을 수 없다.
        .presentationCompactAdaptation(.none)
        .presentationBackground(Palette.paper)
    }

    @ViewBuilder
    private var privacy: some View {
        heading(ChatText.privacyTitle)
        words(ChatText.privacy)
    }

    private func heading(_ text: String) -> some View {
        Text(text)
            .textStyle(.item, Palette.ink, .bold)
            .accessibilityAddTraits(.isHeader)
            .padding(.top, 20)
            .padding(.bottom, 10)
    }

    private func words(_ text: String) -> some View { Text(text).textStyle(.label, Palette.muted, .regular) }
}
