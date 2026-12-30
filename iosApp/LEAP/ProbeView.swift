#if DEBUG
import SwiftUI

/// 잠깐 두는 실험. `더 보기`가 다시 나타난 뒤 화면 읽기에서 짚이지 않는 까닭을 구조마다 견준다. 답을 찾으면 지운다.
struct ProbeView: View {
    struct Way {
        enum Side { case beside, over, inset }
        var contains = true, masks = true, hints = true, side = Side.beside
        var z = 0.0, sort = 0.0, hidesReading = true, stopsTouch = true, fades = true, wraps = false, removes = false
    }

    static let ways: [Way] = [
        Way(), Way(contains: false), Way(masks: false), Way(hints: false), Way(z: 1), Way(sort: 1), Way(side: .over), Way(side: .inset),
        Way(hidesReading: false), Way(stopsTouch: false), Way(wraps: true),
        Way(hidesReading: false, stopsTouch: false, fades: false), Way(hidesReading: false, stopsTouch: false, fades: false, removes: true),
    ]

    @State private var isHidden = false
    @State private var greeted = 0.0

    var body: some View {
        NavigationStack {
            ScrollView { Text("실험").frame(maxWidth: .infinity) }
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    VStack(spacing: 0) {
                        ForEach(Self.ways.indices, id: \.self) { ProbeRow(number: $0 + 1, way: Self.ways[$0], isHidden: isHidden, greeted: greeted) }
                        Button(isHidden ? "보이기" : "숨기기") { isHidden.toggle() }.frame(height: 48)
                    }
                }
                .navigationTitle("실험")
        }
        .task {
            try? await Task.sleep(for: .milliseconds(280))
            withAnimation(.chatGreet) { greeted = 1 }
        }
    }
}

private struct ProbeRow: View {
    let number: Int
    let way: ProbeView.Way
    let isHidden: Bool
    let greeted: Double

    var body: some View {
        if way.removes {
            ZStack {
                Color.clear.frame(height: 48)
                if !isHidden {
                    row.coming(greeted, from: ChatMotion.lag * 2)
                        .transition(.asymmetric(insertion: .opacity.animation(.easeOut(duration: 0.16)), removal: .opacity.animation(.easeOut(duration: 0.09))))
                }
            }
        } else {
            faded
                .allowsHitTesting(!(isHidden && way.stopsTouch))
                .modifier(Reading(isOff: way.hidesReading ? isHidden : nil))
                .coming(greeted, from: ChatMotion.lag * 2)
        }
    }

    @ViewBuilder
    private var faded: some View {
        if way.fades {
            row.modifier(Returning(shown: isHidden ? 0 : 1)).animation(.easeOut(duration: isHidden ? 0.09 : 0.16), value: isHidden)
        } else {
            row
        }
    }

    private struct Reading: ViewModifier {
        let isOff: Bool?
        func body(content: Content) -> some View {
            if let isOff { content.accessibilityHidden(isOff) } else { content }
        }
    }

    @ViewBuilder
    private var row: some View {
        if way.wraps { shape.accessibilityElement(children: .contain) } else { shape }
    }

    @ViewBuilder
    private var shape: some View {
        switch way.side {
        case .beside: HStack(spacing: 0) { strip; end }
        case .over: strip.overlay(alignment: .trailing) { end }
        case .inset: strip.safeAreaInset(edge: .trailing, spacing: 0) { end }
        }
    }

    @ViewBuilder
    private var end: some View {
        let pill = ChatPill(text: "끝\(number)") { _ in }.fixedSize()
        Group { if way.hints { pill.accessibilityHint("창을 열어요") } else { pill } }
            .padding(.trailing, 14)
            .zIndex(way.z)
            .accessibilitySortPriority(way.sort)
    }

    @ViewBuilder
    private var strip: some View {
        let pills = ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(["재결제 문의 문구 써줘", "지금 뭐부터 챙겨야 해?", "이번 달 정기지출 얼마야?"], id: \.self) { ChatPill(text: $0, look: .plain) { _ in } }
            }
            .padding(.leading, 14)
            .padding(.vertical, 4)
        }
        .scrollIndicators(.hidden)
        let masked = Group {
            if way.masks { pills.mask { LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing) } } else { pills }
        }
        if way.contains {
            masked.accessibilityElement(children: .contain).accessibilityIdentifier("줄\(number)")
        } else {
            masked.accessibilityIdentifier("줄\(number)")
        }
    }
}
#endif
