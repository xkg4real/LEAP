#if DEBUG
import SwiftUI

/// 잠깐 두는 실험. `더 보기`가 글자판과 함께 옮겨 간 뒤 화면 읽기에서 짚이지 않는 까닭을 방법마다 견준다. 답을 찾으면 지운다.
struct ProbeView: View {
    static let ways = 14
    static var page: Int { UserDefaults.standard.integer(forKey: "probe") }

    @State private var text = ""
    @State private var greeted = 0.0
    @FocusState private var isAsking: Bool

    var body: some View {
        NavigationStack {
            ScrollView { Text("실험").frame(maxWidth: .infinity) }
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    VStack(spacing: 0) {
                        ForEach(0..<7, id: \.self) { ProbeRow(way: Self.page * 7 + $0 + 1, isHidden: !text.isEmpty, greeted: greeted) }
                        TextField("적기", text: $text).focused($isAsking).accessibilityIdentifier("적기").frame(height: 40).padding(.horizontal, 14)
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { Button("비우기") { text = "" } }
                    ToolbarItem(placement: .topBarTrailing) { Button("내리기") { isAsking = false } }
                }
        }
        .task {
            try? await Task.sleep(for: .milliseconds(280))
            withAnimation(.chatGreet) { greeted = 1 }
        }
    }
}

private struct ProbeRow: View {
    let way: Int
    let isHidden: Bool
    let greeted: Double

    private var fade: Animation { .easeOut(duration: isHidden ? 0.09 : 0.16) }

    var body: some View { tried.coming(greeted, from: ChatMotion.lag * 2) }

    @ViewBuilder
    private var tried: some View {
        switch way {
        case 1: reading(touch(row.modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden)))
        case 2: touch(row.modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden))
        case 3: reading(row.modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden))
        case 4: row.modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden)
        case 5: reading(touch(row))
        case 6: reading(touch(row.modifier(Returning(shown: isHidden ? 0.02 : 1)).animation(fade, value: isHidden)))
        case 7: reading(touch(row.opacity(isHidden ? 0 : 1)))
        case 8:
            ZStack {
                Color.clear.frame(height: 48)
                if !isHidden { row.transition(.opacity.animation(fade)) }
            }
        case 9:
            ZStack {
                Color.clear.frame(height: 48)
                if !isHidden { row.transition(.identity) }
            }
        case 10: reading(touch(row.id(isHidden).transition(.identity).modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden)))
        case 11: reading(touch(row.compositingGroup().modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden)))
        case 12: reading(touch(row.mask { Color.black.modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden) }))
        case 13: reading(touch(row.geometryGroup().modifier(Returning(shown: isHidden ? 0 : 1)).animation(fade, value: isHidden)))
        default: row
        }
    }

    private func touch(_ content: some View) -> some View { content.allowsHitTesting(!isHidden) }
    private func reading(_ content: some View) -> some View { content.accessibilityHidden(isHidden) }

    private var row: some View {
        HStack(spacing: 0) {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(["재결제 문의 문구 써줘", "지금 뭐부터 챙겨야 해?", "이번 달 정기지출 얼마야?"], id: \.self) { ChatPill(text: $0, look: .plain) { _ in } }
                }
                .padding(.leading, 14)
                .padding(.vertical, 4)
            }
            .scrollIndicators(.hidden)
            .accessibilityElement(children: .contain)
            ChatPill(text: "끝\(way)") { _ in }.fixedSize().accessibilityHint("창을 열어요").padding(.trailing, 14)
        }
    }
}
#endif
