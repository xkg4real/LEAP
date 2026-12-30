import SwiftUI

/// 예시, 복원, 전체 삭제 때는 run이 달라진다. 같은 장부여도 자정이 지나면 새 합계를 바로 보여 준다.
struct ValueBook: Hashable {
    let run: Int
    let day: Int64
}

/// 금액이 같아도 달력과 정기지출은 서로 다른 자리다.
enum ValuePlace: Hashable {
    case calendar, expenses, fixed, subscriptions, assets
    case subscription(String), bill(String)
    case space(String, detail: Bool)
    indirect case foreign(ValuePlace, Int)
    case schedule, composition, bank
    case goal(String, GoalLocation)

    enum GoalLocation { case today, goals, review, picker, space }
}

/// 탭과 화면이 사라져도 마지막으로 보여 준 값만 메모리에 둔다. 화면 복원이나 백업에는 넣지 않는다.
@MainActor
final class ValueHistory<Value> {
    private var book: ValueBook?
    private var values: [ValuePlace: Value] = [:]

    func last(at place: ValuePlace, in book: ValueBook) -> Value? {
        self.book == book ? values[place] : nil
    }

    func switchTo(_ book: ValueBook) {
        guard self.book != book else { return }
        values.removeAll()
        self.book = book
    }

    func keep(_ value: Value, at place: ValuePlace, in book: ValueBook) {
        switchTo(book)
        values[place] = value
    }
}

extension EnvironmentValues {
    @Entry var valueBook = ValueBook(run: 0, day: 0)
    @Entry fileprivate var valuesCovered = false
    @Entry var prices: ValueHistory<String>?
    @Entry fileprivate var lengths: ValueHistory<Double>?
}

struct ValueMotionHost: ViewModifier {
    let covered: Bool
    @Environment(LedgerModel.self) private var model
    @State private var prices = ValueHistory<String>()
    @State private var lengths = ValueHistory<Double>()

    func body(content: Content) -> some View {
        let book = ValueBook(run: model.run, day: model.today)
        content
            .environment(\.valueBook, book)
            .environment(\.valuesCovered, covered)
            .environment(\.prices, prices)
            .environment(\.lengths, lengths)
            // 모두 지워 새 값이 한 개도 없을 때도 마지막으로 본 금액을 비운다.
            .onChange(of: book) { _, next in
                prices.switchTo(next)
                lengths.switchTo(next)
            }
    }
}

/// 입력 시트가 닫히거나 다른 화면에서 돌아오기 전에는 뒤의 값이 바뀌지 않는다.
/// 달 넘기기처럼 보고 있는 화면에서 바뀌면 기다리지 않는다.
enum ValueArrival: Equatable {
    case hidden, immediate, afterReturn

    init(visible: Bool, alreadyHere: Bool, changes: Bool, still: Bool) {
        if !visible { self = .hidden }
        else if alreadyHere || still || !changes { self = .immediate }
        else { self = .afterReturn }
    }
}

private struct LastSeen<Value: Equatable & Sendable, Label: View>: View {
    let target: Value
    let place: ValuePlace
    let history: ValueHistory<Value>?
    @ViewBuilder let label: (Value, Value) -> Label

    @Environment(\.valueBook) private var book
    @Environment(\.isFrontPage) private var isFront
    @Environment(\.valuesCovered) private var covered
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.tabVisit) private var visit
    @State private var isHere = false
    @State private var arrived: Int?
    @State private var last: Pair?

    private struct Pair {
        let before: Value
        let now: Value
    }

    private struct Update: Equatable {
        let value: Value
        let visible: Bool
    }

    var body: some View {
        let previous = history?.last(at: place, in: book) ?? target
        let pair = still ? Pair(before: target, now: target) : last ?? Pair(before: previous, now: previous)
        let update = Update(value: target, visible: isFront && !covered)
        label(pair.before, pair.now)
            .task(id: update) {
                switch ValueArrival(visible: update.visible, alreadyHere: isHere, changes: pair.now != target, still: still) {
                case .hidden:
                    isHere = false
                    return
                case .afterReturn:
                    // 아래 메뉴로 돌아올 때만 가로로 밀려 들어오는 시간까지 기다린다.
                    let slide = arrived != visit.number && visit.direction != 0 && !visit.coveredByDetail ? TabVisit.slideDuration : 0
                    guard (try? await Task.sleep(for: .milliseconds(slide + 80))) != nil else { return }
                case .immediate: break
                }
                guard !Task.isCancelled else { return }
                isHere = true
                arrived = visit.number
                last = Pair(before: pair.now, now: target)
                history?.keep(target, at: place, in: book)
            }
            .onDisappear { isHere = false }
    }
}

/// 마지막으로 보던 길이에서 출발한다. 처음 나타난 목표와 입출금 막대는 바로 다 찬 길이다.
struct ChangingLength<Label: View>: View {
    let value: Double
    let place: ValuePlace
    @ViewBuilder let label: (Double) -> Label

    @Environment(\.valueBook) private var book
    @Environment(\.lengths) private var lengths
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        LastSeen(target: value, place: place, history: lengths) { _, shown in
            label(shown).animation(still ? nil : Feel.settle(0.4), value: shown)
        }
        .id(book).id(place).id(still)
    }
}

/// 한 금액 안의 자릿수는 오른쪽에서, 앞뒤의 글자는 왼쪽에서 센다.
/// 999원 → 1,099원이면 오른쪽의 99와 원은 제자리에 남는다.
struct AmountRoll {
    struct Slot: Hashable {
        let group: Int
        let position: Int
    }

    struct Letter: Identifiable {
        let id: Slot
        let text: String
        var delay = 0
    }

    let rises: Bool
    let letters: [Letter]

    init(from before: String, to after: String) {
        let old = Self.split(before)
        let new = Self.split(after)
        let first = zip(old.amounts, new.amounts).first { $0 != $1 }
        let up = first.map { $0.0 < $0.1 } ?? (new.amounts.count >= old.amounts.count)
        let previous = Dictionary(uniqueKeysWithValues: old.letters.map { ($0.id, $0.text) })
        var next = new.letters
        let turns = next.indices.filter { previous[next[$0].id] != next[$0].text }
        let step = min(28, 180 / max(1, turns.count - 1))
        for (index, slot) in turns.enumerated() {
            next[slot].delay = (up ? index : turns.count - 1 - index) * step
        }
        rises = up
        letters = next
    }

    private static func split(_ text: String) -> (letters: [Letter], amounts: [Int64]) {
        var letters = [Letter]()
        var amounts = [Int64]()
        var start = text.startIndex
        func append(_ part: Substring, isNumber: Bool) {
            let count = isNumber ? part.count : 0
            for (index, char) in part.enumerated() {
                letters.append(Letter(id: Slot(group: amounts.count, position: index - count), text: String(char)))
            }
        }
        for match in text.matches(of: /[0-9](?:[0-9,.]*[0-9])?/) {
            let prefix = text[start..<match.range.lowerBound]
            let number = text[match.range]
            append(prefix, isNumber: false)
            append(number, isNumber: true)
            let signed = (prefix.last == "-" ? "-" : "") + number.filter(\.isNumber)
            amounts.append(Int64(signed) ?? 0)
            start = match.range.upperBound
        }
        append(text[start...], isNumber: false)
        return (letters, amounts)
    }
}

/// 칸마다 같은 스프링으로 한 번만 넘긴다. 한 줄에 다 들어가지 않으면 글자 크기와 줄바꿈을 Text에 맡긴다.
/// 화면 읽기는 옛 금액이나 숫자 조각을 읽지 않고 첫 장면부터 새 금액을 한 번에 읽는다.
struct RollingAmount: View {
    let text: String
    let place: ValuePlace
    @Environment(\.valueBook) private var book
    @Environment(\.prices) private var prices
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        LastSeen(target: text, place: place, history: prices) { before, shown in
            if still {
                Text(shown)
            } else {
                let roll = AmountRoll(from: before, to: shown)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 0) {
                        ForEach(roll.letters) { letter in
                            Text(letter.text)
                                .contentTransition(.numericText(countsDown: !roll.rises))
                                .animation(Feel.basic.delay(Double(letter.delay) / 1000), value: letter.text)
                                .clipped()
                        }
                    }
                    .fixedSize()
                    Text(shown).contentTransition(.numericText(countsDown: !roll.rises))
                }
                .animation(Feel.basic, value: shown)
            }
        }
        .id(book).id(place).id(still)
        .tracking(0)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(text)
        .accessibilityAddTraits(.isStaticText)
    }
}

// MARK: 보이기 시작하는 그래프

struct GrowthTiming {
    let delay: Double
    let duration: Double

    /// 마지막 막대는 전체 시간의 35%만큼 늦게 출발한다. 모두 520ms 안에 끝난다.
    init(index: Int = 0, count: Int = 1) {
        let lag = count > 1 ? 0.35 : 0
        delay = 0.52 * lag * Double(index) / Double(max(count - 1, 1))
        duration = 0.52 * (1 - lag)
    }

    var animation: Animation { Feel.settle(duration).delay(delay) }
}

extension EnvironmentValues {
    @Entry var chartHasGrown = true
}

/// 각 그래프가 처음 보일 때만 움직인다. 축, 제목과 누르는 자리는 계속 제자리에 둔다.
private struct ChartGrowth: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.launchPhase) private var launch
    @Environment(\.isFrontPage) private var isFront
    @Environment(\.valuesCovered) private var covered
    @State private var visible = false
    @State private var grown = false

    func body(content: Content) -> some View {
        let ready = still || (visible && isFront && !covered && launch != .waiting)
        content
            .environment(\.chartHasGrown, grown || still)
            .onScrollVisibilityChange(threshold: 0.4) { [shown = $visible] in shown.wrappedValue = $0 }
            .onChange(of: ready, initial: true) { _, ready in
                if ready { grown = true }
            }
    }
}

private struct GrowingBar: ViewModifier {
    let edge: Edge
    let timing: GrowthTiming
    @Environment(\.chartHasGrown) private var grown
    @Environment(\.accessibilityReduceMotion) private var still

    func body(content: Content) -> some View {
        let hidden: CGFloat = grown ? 0 : 1
        content
            .visualEffect { [edge] bar, place in
                bar.offset(
                    x: edge == .leading ? -place.size.width * hidden : 0,
                    y: edge == .leading ? 0 : place.size.height * hidden * (edge == .bottom ? 1 : -1)
                )
            }
            .clipped()
            .animation(still ? nil : timing.animation, value: grown)
    }
}

extension View {
    func watchChart() -> some View { modifier(ChartGrowth()) }

    /// 막대를 늘이면 둥근 모서리도 눌린다. 다 그린 막대를 바닥에서 밀어 내고 넘치는 부분을 자른다.
    func growingBar(from edge: Edge = .leading, index: Int = 0, count: Int = 1) -> some View {
        modifier(GrowingBar(edge: edge, timing: GrowthTiming(index: index, count: count)))
    }
}
