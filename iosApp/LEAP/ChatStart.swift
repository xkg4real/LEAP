import SwiftUI

/// 대화의 첫 부분. 첫 말풍선은 대화를 시작한 뒤에도 맨 위에 남고, 처음 고르는 말은 아직 아무 말도 하지 않았을 때만 있다.
struct ChatStart: View {
    let welcome: Conversation.Welcome
    let isBlank: Bool
    /// 앱이 스스로 해 본 계산이 맞지 않았다.
    let isBroken: Bool
    let send: (String, CGRect) -> Void
    /// 예시 금액을 그대로 기록하지 않게 보내지 않고 입력란에만 넣는다.
    let fill: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            AnswerBubble(title: welcome.headline, detail: ChatText.note)
            if isBlank {
                Group {
                    Starters(welcome: welcome, send: send, fill: fill)
                    if isBroken { Note(ChatText.checkFailed, Palette.danger).padding(.horizontal, 6).bubbleWidth() }
                }
                .transition(.identity)
            }
        }
    }
}

/// 처음 말을 고르게 돕는다.
private struct Starters: View {
    let welcome: Conversation.Welcome
    let send: (String, CGRect) -> Void
    let fill: (String) -> Void

    @State private var showsAll = false

    var body: some View {
        if !welcome.examples.isEmpty {
            AnswerBubble(title: ChatText.examples)
            ChatPills {
                ForEach(welcome.examples, id: \.self) { example in
                    ChatPill(text: example, look: .plain) { _ in fill(example) }
                        .accessibilityHint("입력란에 넣기")
                        .guided(example, radius: 20, across: 3, along: 3)
                }
            }
        }
        if !welcome.asks.isEmpty {
            let shown = showsAll ? welcome.asks : Array(welcome.asks.prefix(Conversation.shownAsks))
            AnswerBubble(title: ChatText.asks)
            ChatPills {
                ForEach(shown, id: \.self) { ask in ChatPill(text: ask) { send(ask, $0) } }
                if shown.count < welcome.asks.count {
                    ChatPill(text: ChatText.moreAsks(welcome.asks.count - shown.count), look: .plain) { _ in showsAll = true }
                }
            }
        }
    }
}
