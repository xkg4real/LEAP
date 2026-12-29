import SwiftUI

/// 말풍선의 움직임. 안드로이드의 `Motion.kt`와 같은 값이다.
///
/// 시계는 0에서 끝까지 같은 빠르기로 흐르고, 움직임마다 제 구간과 곡선으로 정도(0~1)를 셈한다. 시간은 밀리초다.
enum ChatMotion {
    static let send = 230.0
    /// 보낸 말이 떠난 다음에 점이 나온다.
    static let dotsAfter = 80.0
    static let dots = 170.0
    static let answer = 240.0
    static let step = 40.0
    static let pop = 170.0
    /// 이보다 뒤에 나올 것은 함께 나온다. 오래 기다리게 하지 않는다.
    static let last = 7
    /// 단추로 되돌린 답은 앞의 카드가 밀리고 취소선이 보인 뒤에 나온다.
    static let afterUndo = 160.0
    static let sentEnd = dotsAfter + dots
    static let answerEnd = answer + step * Double(last) + pop

    static let leap = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.4, y: 0), endControlPoint: UnitPoint(x: 0.1, y: 1))
    static let unfold = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.25, y: 0.8), endControlPoint: UnitPoint(x: 0.3, y: 1))

    /// 첫 화면의 인사, 묻는 말, 처음 할 말이 차례로 나오는 간격.
    static let lag = 0.2

    static func part(_ time: Double, from start: Double = 0, length: Double, _ curve: UnitCurve = unfold) -> Double {
        curve.value(at: min(max((time - start) / length, 0), 1))
    }

    /// 답이 자리 잡은 뒤 `order`번째로 튀어나온 정도.
    static func pop(_ time: Double, order: Int) -> Double {
        part(time, from: answer + step * Double(min(order, last)), length: pop)
    }

    /// 모두 `greeted`만큼 나왔을 때 `start`부터 나오는 것이 나타난 정도.
    static func coming(_ greeted: Double, from start: Double) -> Double {
        min(max((greeted - start) / (1 - lag * 2), 0), 1)
    }

    /// `start`에서 `end`까지 `part`만큼 온 값.
    static func mix(_ start: CGFloat, _ end: CGFloat, _ part: Double) -> CGFloat { start + (end - start) * part }
}

extension Animation {
    static let chatLeap = Animation.timingCurve(0.4, 0, 0.1, 1, duration: 0.23)
    static let chatUnfold = Animation.timingCurve(0.25, 0.8, 0.3, 1, duration: 0.24)
    static let chatStrike = Animation.timingCurve(0.25, 0.8, 0.3, 1, duration: 0.26)
    static let chatBand = Animation.timingCurve(0.4, 0, 0.2, 1, duration: 0.26)
    static let chatGreet = Animation.timingCurve(0.25, 0.8, 0.3, 1, duration: 0.56)
}

// MARK: 시계를 따라가는 모양

/// 보낸 말풍선은 오른쪽 아래 모서리에서 커진다. 고른 말에서 왔으면 그 자리와 크기에서 출발한다.
struct Sending: ViewModifier, Animatable {
    var time: Double
    /// 고른 말이 화면에 있던 자리.
    let origin: CGRect?

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .body) private var line: CGFloat = 25

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View {
        let grown = reduceMotion ? 1 : ChatMotion.part(time, length: ChatMotion.send, ChatMotion.leap)
        // 점 세 개가 들어올 자리만큼 아래에서 올라와, 먼저 있던 말과 겹치지 않는다.
        let drop = line + 30
        return content
            .visualEffect { [origin] bubble, place in
                let here = place.frame(in: .global)
                return bubble
                    .scaleEffect(
                        ChatMotion.mix(origin.map { $0.height / max(here.height, 1) } ?? 0, 1, grown),
                        anchor: origin == nil ? .bottomTrailing : .topLeading
                    )
                    .offset(
                        x: origin.map { ($0.minX - here.minX) * (1 - grown) } ?? 0,
                        y: (origin.map { $0.minY - here.minY } ?? drop) * (1 - grown)
                    )
            }
            .opacity(reduceMotion ? time / ChatMotion.sentEnd : 1)
    }
}

/// 점 세 개의 말풍선이 왼쪽 아래에서 나타난다.
struct Typing: ViewModifier, Animatable {
    var time: Double
    /// 보낸 말이 떠난 뒤에 나온다.
    let isBehind: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View {
        let shown = reduceMotion
            ? time / ChatMotion.sentEnd : ChatMotion.part(time, from: isBehind ? ChatMotion.dotsAfter : 0, length: ChatMotion.dots)
        content
            .scaleEffect(reduceMotion ? 1 : ChatMotion.mix(0.5, 1, shown), anchor: .bottomLeading)
            .opacity(shown)
    }
}

/// 답의 글이 왼쪽부터 또렷해진다.
struct Revealing: ViewModifier, Animatable {
    var time: Double

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View {
        // 또렷한 데와 보이지 않는 데의 경계는 폭의 55%에 걸쳐 옅어진다.
        let edge = reduceMotion ? 1 : ChatMotion.mix(-0.55, 1, ChatMotion.part(time, length: ChatMotion.answer, .linear))
        let blur = reduceMotion ? 0 : 7 * (1 - ChatMotion.part(time, length: ChatMotion.answer))
        content
            // 화면의 한 점보다 덜 흐린 것은 보이지 않는다.
            .blur(radius: blur > 0.3 ? blur : 0)
            .mask {
                LinearGradient(
                    colors: [.black, .clear], startPoint: UnitPoint(x: edge, y: 0.5), endPoint: UnitPoint(x: edge + 0.55, y: 0.5)
                )
            }
            .opacity(reduceMotion ? time / ChatMotion.answerEnd : 1)
    }
}

/// 답 위의 설명이 답과 함께 또렷해진다.
struct Fading: ViewModifier, Animatable {
    var time: Double

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View { content.opacity(ChatMotion.part(time, length: ChatMotion.answer)) }
}

/// 답 아래의 것들이 답이 자리 잡은 뒤 `order`번째로 튀어나온다. 자리는 처음부터 차지한다.
struct Popping: ViewModifier, Animatable {
    var time: Double
    let order: Int

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View {
        let shown = reduceMotion ? time / ChatMotion.answerEnd : ChatMotion.pop(time, order: order)
        content
            .scaleEffect(reduceMotion ? 1 : ChatMotion.mix(0.88, 1, shown), anchor: .leading)
            .opacity(shown)
    }
}

/// 옅어졌다가 돌아온다. `opacity`를 바로 움직이면 다시 나타난 단추를 화면 읽기가 짚지 못할 때가 있어, 매 순간의 값을 직접 그린다.
struct Returning: ViewModifier, Animatable {
    var shown: Double

    nonisolated var animatableData: Double {
        get { shown }
        set { shown = newValue }
    }

    func body(content: Content) -> some View { content.opacity(shown) }
}

/// 첫 화면의 글이 아래에서 떠오르며 나타난다.
struct Coming: ViewModifier, Animatable {
    var greeted: Double
    let start: Double

    nonisolated var animatableData: Double {
        get { greeted }
        set { greeted = newValue }
    }

    func body(content: Content) -> some View {
        let shown = ChatMotion.coming(greeted, from: start)
        content.opacity(shown).offset(y: 14 * (1 - shown))
    }
}

extension View {
    func coming(_ greeted: Double, from start: Double) -> some View { modifier(Coming(greeted: greeted, start: start)) }
    func popping(_ time: Double, _ order: Int = 0) -> some View { modifier(Popping(time: time, order: order)) }
}
