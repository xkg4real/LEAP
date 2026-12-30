import SwiftUI

/// 안드로이드 Feel.kt의 (감쇠비, 강성). 질량 1일 때 주기는 2π / √강성이다.
enum Feel {
    static let rapid = spring(0.87, 1000)
    static let quick = spring(0.97, 800)
    static let basic = spring(1, 220)
    static let medium = spring(0.76, 270)
    static let bounce = spring(0.5, 380)
    static let height = spring(1, 400)

    private static func spring(_ ratio: Double, _ stiffness: Double) -> Animation {
        .spring(response: 2 * .pi / stiffness.squareRoot(), dampingFraction: ratio)
    }

    static func settle(_ seconds: Double) -> Animation { .timingCurve(0.2, 0.7, 0.2, 1, duration: seconds) }
}

/// 탭을 바꿔 들어온 경우에만 가로로 움직인다. 첫 화면과 하위 화면은 방향이 없다.
struct TabVisit: Equatable {
    static let slideDuration = 280.0
    var number = 0
    var direction = 0
    var again = false
    var coveredByDetail = false

    init() {}

    init(from: AppTab, to: AppTab, previous: TabVisit?) {
        number = (previous?.number ?? 0) + 1
        direction = to.rawValue > from.rawValue ? 1 : -1
        again = previous != nil
    }

    var duration: Double { again ? 295 : 555 }

    func start(_ order: Int) -> Double { Double(min(order, 3)) * (again ? 25 : 45) }

    func opacity(at time: Double, order: Int) -> Double {
        again ? 1 : min(1, max(0, time - start(order)) / 100)
    }

    func lift(at time: Double, order: Int) -> Double {
        (again ? 12 : 24) * remaining(time - start(order), over: again ? 220 : 420)
    }

    func slide(at time: Double) -> Double { 28 * Double(direction) * remaining(time, over: Self.slideDuration) }

    private func remaining(_ time: Double, over duration: Double) -> Double {
        if time <= 0 { return 1 }
        if time >= duration { return 0 }
        let curve = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0, y: 0), endControlPoint: UnitPoint(x: 0.2, y: 1))
        return 1 - curve.value(at: time / duration)
    }
}

extension EnvironmentValues {
    @Entry var tabVisit = TabVisit()
    @Entry var isFrontPage = true
    @Entry fileprivate var entrance: Entrance?
}

/// 화면에 처음 놓인 카드의 차례. onAppear가 불리는 순서는 보이는 순서와 다를 수 있다.
/// Grid 안의 타일과 단추 안의 카드도 화면을 만든 순서대로 모은다.
private struct CardOrder: PreferenceKey {
    static let defaultValue: [UUID]? = nil

    static func reduce(value: inout [UUID]?, nextValue: () -> [UUID]?) {
        guard let next = nextValue() else { return }
        if value == nil { value = [] }
        value?.append(contentsOf: next)
    }
}

private struct Entrance {
    let visit: TabVisit
    let time: Double
    let cards: [UUID]?
}

/// 카드가 하나도 없는 화면은 내용 전체를 한 번 띄운다. 머리글과 바탕은 스크롤 영역 밖에 둔다.
struct PageMotion: ViewModifier {
    var enabled = true
    var slidesOnly = false

    @Environment(\.tabVisit) private var visit
    @Environment(\.isFrontPage) private var isFront
    @Environment(\.launchPhase) private var launch
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var cards: [UUID]?
    @State private var started: Int?

    func body(content: Content) -> some View {
        let immediate = !enabled || still || launch == .skipped || visit.coveredByDetail
        let ready = isFront && (immediate || (launch != .waiting && cards != nil))
        let time = immediate || started == visit.number ? visit.duration : 0
        let entrance = Entrance(visit: visit, time: time, cards: cards)
        content
            .environment(\.entrance, enabled && !slidesOnly ? entrance : nil)
            // []는 카드가 없는 화면, nil은 아직 첫 배치 전이다.
            .background { Color.clear.preference(key: CardOrder.self, value: []) }
            .onPreferenceChange(CardOrder.self) { [order = $cards] next in order.wrappedValue = next }
            .modifier(Rise(time: time, visit: visit, order: !slidesOnly && cards?.isEmpty != false ? 0 : nil, slides: true))
            .onChange(of: ready ? visit.number : nil, initial: true) { _, number in
                guard let number, started != number else { return }
                withAnimation(immediate ? nil : .linear(duration: visit.duration / 1000)) { started = number }
            }
    }
}

struct RisingCard: ViewModifier {
    var enabled = true
    @Environment(\.entrance) private var entrance
    @State private var id = UUID()

    func body(content: Content) -> some View {
        let entrance = enabled ? self.entrance : nil
        content
            .preference(key: CardOrder.self, value: entrance == nil ? nil : [id])
            .modifier(Rise(
                time: entrance?.time ?? 0, visit: entrance?.visit ?? TabVisit(),
                order: entrance?.cards?.firstIndex(of: id), slides: false
            ))
    }
}

/// 시계만 보간한다. 한 장면마다 카드의 내용을 다시 만들거나 높이를 재지 않는다.
private struct Rise: ViewModifier, Animatable {
    var time: Double
    let visit: TabVisit
    let order: Int?
    let slides: Bool
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.launchPhase) private var launch

    nonisolated var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func body(content: Content) -> some View {
        let time = still || launch == .skipped || visit.coveredByDetail ? visit.duration : self.time
        let shown = order.map { visit.opacity(at: time, order: $0) } ?? 1
        content
            .offset(x: slides ? visit.slide(at: time) : 0, y: order.map { visit.lift(at: time, order: $0) } ?? 0)
            .opacity(shown)
            .allowsHitTesting(shown > 0)
    }
}
