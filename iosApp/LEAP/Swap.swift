import SwiftUI

// MARK: 갈아 끼우기

/// 고른 날이나 달에 따라 바뀌는 자리. 새 내용은 `from`만큼 떨어진 데서 들어오고 있던 내용은 제자리에서 먼저 옅어진다.
struct Swap<ID: Hashable, Content: View>: View {
    let id: ID
    var from = CGSize(width: 0, height: 8)
    var spacing: CGFloat = 0
    /// 카드 바깥의 안내선과 그림자를 남겨 둘 여백. 내용의 배치와 높이는 바꾸지 않는다.
    var verticalMargin: CGFloat = 0
    @ViewBuilder let content: Content

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        ZStack(alignment: .topLeading) {
            VStack(alignment: .leading, spacing: spacing) { content }
                .fixedSize(horizontal: false, vertical: true)
                .id(id)
                .transition(reduceMotion ? .identity : AnyTransition(Arriving(from: from)))
        }
        .frame(maxWidth: .infinity, alignment: .topLeading)
        // 줄어든 높이 밖의 줄만 자르고, 옆에서 들어오는 말은 자르지 않는다.
        .padding(.horizontal, 24)
        .padding(.vertical, verticalMargin)
        .clipped()
        .padding(.vertical, -verticalMargin)
        .padding(.horizontal, -24)
        // `swapsAtOnce` 안에 있어도 움직이게 한다.
        .animation(reduceMotion ? nil : Feel.height, value: id)
        .geometryGroup()
    }
}

struct Arriving: Transition {
    let from: CGSize

    func body(content: Content, phase: TransitionPhase) -> some View {
        content
            .animation(Feel.settle(0.24)) { $0.offset(phase == .willAppear ? from : .zero) }
            // 두 말이 고르게 바뀌어야 잠깐 비어 보이지 않는다.
            .animation(.linear(duration: phase.isIdentity ? 0.16 : 0.08)) { $0.opacity(phase.isIdentity ? 1 : 0) }
            .leaving(phase)
    }
}

/// 이미 보이는 줄은 그대로 두고 추가되는 부분만 펼친다.
struct Unfold<Content: View>: View {
    let isOpen: Bool
    @ViewBuilder let content: () -> Content

    var body: some View {
        Swap(id: isOpen) {
            if isOpen { content() }
        }
    }
}
