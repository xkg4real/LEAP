import SwiftUI

/// 요일 이름 한 줄. 결제 달력과 날짜를 고르는 달력이 함께 쓴다.
struct WeekdayRow: View {
    var body: some View {
        HStack(spacing: 0) {
            ForEach(["일", "월", "화", "수", "목", "금", "토"], id: \.self) { day in
                Text(day)
                    .textStyle(.mini, Palette.muted)
                    .frame(maxWidth: .infinity)
                    .accessibilityLabel("\(day)요일")
            }
        }
    }
}

/// 앞이나 뒤로 넘기는 화살표. 결제 달력과 날짜를 고르는 달력이 함께 쓴다.
struct TurnButton: View {
    let label: String
    let isBack: Bool
    let action: @MainActor () -> Void

    @Environment(\.isEnabled) private var isEnabled

    var body: some View {
        Button(action: action) {
            Symbol(.next, 22, isEnabled ? Palette.ink : Palette.muted.opacity(0.4))
                .rotationEffect(.degrees(isBack ? 180 : 0))
                .frame(width: 48, height: 48)
        }
        .buttonStyle(.press)
        .accessibilityLabel(label)
    }
}

// MARK: 달력의 움직임

// 값은 안드로이드의 `Swap.kt`, `Feel.kt`와 같다.
extension Animation {
    /// 내용의 높이. 아래의 카드들이 함께 움직이므로 튕기지 않는다.
    static let sizing = Animation.spring(response: 0.31, dampingFraction: 1)
    /// 빠르게 시작해 천천히 멈춘다.
    static func settling(_ time: Double) -> Animation { .timingCurve(0.2, 0.7, 0.2, 1, duration: time) }
    fileprivate static func turning(_ time: Double) -> Animation { .timingCurve(0.4, 0, 0.2, 1, duration: time) }
    /// 고른 표시는 빠르게 짙어지고 먼저 고른 것은 조금 천천히 옅어진다.
    fileprivate static func picking(_ isPicked: Bool) -> Animation { .turning(isPicked ? 0.06 : 0.1) }
}

extension View {
    /// 달을 넘길 때 글은 바로 바꾸고, 카드의 높이를 따라 자리만 함께 움직인다.
    func swapsAtOnce() -> some View { transaction { $0.animation = nil }.geometryGroup() }

    /// 떠나는 내용은 보이기만 한다. 옛 내용과 새 내용이 함께 읽히거나, 사라지는 것이 눌리지 않게 한다.
    func leaving(_ phase: TransitionPhase) -> some View {
        allowsHitTesting(phase != .didDisappear).accessibilityHidden(phase == .didDisappear)
    }
}

/// 달을 넘긴 쪽. 다음 달로 갔으면 1, 이전 달로 갔으면 -1이다.
///
/// 떠나는 달은 새 값을 받지 못해서, 값으로 넘기면 방향을 바꿀 때 앞에 넘긴 쪽으로 비킨다. 떠나는 순간에 여기서 읽게 한다.
@MainActor
final class Course { var side: CGFloat = 1 }

/// 달을 넘기는 자리. 새 달은 넘긴 쪽에서 밀려 들어오고 있던 달은 반대쪽으로 비킨다. 결제 달력과 날짜를 고르는 달력이 함께 쓴다.
struct MonthSlides<ID: Hashable, Content: View>: View {
    let id: ID
    let course: Course
    @ViewBuilder let content: Content

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var width: CGFloat = 0

    var body: some View {
        // 겹쳐 놓지 않으면 두 달이 잠깐 위아래로 쌓여 아래 글이 튄다.
        ZStack(alignment: .top) {
            content.id(id).transition(reduceMotion ? .identity : AnyTransition(Turning(course: course, width: width)))
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .clipped()
        .geometryGroup()
    }
}

private struct Turning: Transition {
    let course: Course
    let width: CGFloat

    func body(content: Content, phase: TransitionPhase) -> some View {
        content
            .animation(.settling(0.28)) { $0.offset(x: -phase.value * course.side * width / 3) }
            .animation(.turning(phase.isIdentity ? 0.18 : 0.09)) { $0.opacity(phase.isIdentity ? 1 : 0) }
            .leaving(phase)
    }
}

/// 고른 날의 표시. 손으로 고른 자리에서 작게 나타나 제 크기가 되고, 먼저 고른 자리에서는 그대로 옅어진다.
struct PickMark: ViewModifier {
    let isPicked: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        // 옅어지는 동안 줄어들지 않게 크기는 다 사라진 뒤에 되돌린다.
        let size = isPicked ? Animation.spring(response: 0.38, dampingFraction: 0.76) : .linear(duration: 0.01).delay(0.1)
        content
            .scaleEffect(isPicked ? 1 : 0.8)
            .animation(reduceMotion ? nil : size, value: isPicked)
            .opacity(isPicked ? 1 : 0)
            .animation(reduceMotion ? nil : .picking(isPicked), value: isPicked)
    }
}

// MARK: 날짜를 고르는 달력

/// 날짜 하나를 고르는 달력. 위의 "2027년 3월"을 누르면 해와 달을 먼저 고른다.
struct MonthGrid: View {
    private let selected: Int64?
    private let today: Int64
    private let id: String
    private let pick: @MainActor (Int64) -> Void

    @Environment(\.asking) private var asking
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var page: MonthPage
    @State private var isPickingMonth = false
    @State private var course = Course()

    init(selected: Int64?, today: Int64, id: String, pick: @escaping @MainActor (Int64) -> Void) {
        self.selected = selected
        self.today = today
        self.id = id
        self.pick = pick
        _page = State(initialValue: .holding(selected ?? today))
    }

    var body: some View {
        let title = isPickingMonth ? "\(page.year)년" : "\(page.year)년 \(page.month)월"
        let step = isPickingMonth ? 12 : 1
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Button { isPickingMonth.toggle() } label: {
                    HStack(spacing: 4) {
                        Text(title).textStyle(.item)
                        Symbol(.down, 18, Palette.muted).rotationEffect(.degrees(isPickingMonth ? 180 : 0))
                    }
                    .padding(.trailing, 8)
                    .frame(minHeight: 48)
                }
                .buttonStyle(.press)
                .accessibilityHint(isPickingMonth ? "날짜를 골라요" : "해와 달을 골라요")
                .frame(maxWidth: .infinity, alignment: .leading)
                TurnButton(label: isPickingMonth ? "이전 해" : "이전 달", isBack: true) { turn(to: page.moved(by: -step)) }
                    .disabled(page.year <= 1970)
                TurnButton(label: isPickingMonth ? "다음 해" : "다음 달", isBack: false) { turn(to: page.moved(by: step)) }
                    .disabled(page.year >= 2100)
            }
            .padding(.leading, 12)
            .swapsAtOnce()
            if isPickingMonth { months } else { MonthSlides(id: page, course: course) { days } }
        }
        // 더하기 단추로 날짜를 옮기면 달력도 그 달로 간다.
        .onChange(of: selected) { if let selected { turn(to: .holding(selected)) } }
        .onChange(of: title) { AccessibilityNotification.Announcement(title).post() }
        .stepCalendar(id)
    }

    private func turn(to next: MonthPage) {
        guard next != page else { return }
        course.side = next.first > page.first ? 1 : -1
        withAnimation(reduceMotion || isPickingMonth ? nil : .sizing) { page = next }
    }

    private var days: some View {
        let weeks = Array(stride(from: 1 - page.lead, through: page.count, by: 7))
        return VStack(spacing: 0) {
            WeekdayRow()
            ForEach(weeks, id: \.self) { start in
                HStack(spacing: 0) {
                    ForEach(start..<start + 7, id: \.self) { day in
                        if (1...page.count).contains(day) {
                            let date = page.first + Int64(day - 1)
                            DayCell(day: day, spoken: MonthPage.spoken(date), isSelected: date == selected, isToday: date == today) { pick(date) }
                        } else {
                            Color.clear.frame(maxWidth: .infinity, maxHeight: 0)
                        }
                    }
                }
            }
        }
        // 고치는 창은 아래에 붙어 있어 높이가 달라지면 화살표가 올라가고, 이어 누른 손가락이 날짜에 닿는다. 늘 여섯 주만큼 둔다.
        .padding(.bottom, asking.isEditing ? CGFloat(6 - weeks.count) * 48 : 0)
    }

    private var months: some View {
        VStack(spacing: 8) {
            ForEach([1, 4, 7, 10], id: \.self) { start in
                HStack(spacing: 8) {
                    ForEach(start..<start + 3, id: \.self) { month in
                        let isSelected = month == page.month
                        Button {
                            isPickingMonth = false
                            page = page.moved(by: month - page.month)
                        } label: {
                            Text("\(month)월")
                                .textStyle(.label)
                                .frame(maxWidth: .infinity, minHeight: 56)
                                .background { StepSurface(radius: 16) }
                                .overlay { if isSelected { RoundedRectangle(cornerRadius: 16).strokeBorder(Palette.blue, lineWidth: 2) } }
                        }
                        .buttonStyle(.press)
                        .accessibilityAddTraits(isSelected ? .isSelected : [])
                    }
                }
            }
        }
        .padding(.horizontal, 12)
    }
}

/// 매월 며칠인지 고르는 1–31 칸.
struct DayGrid: View {
    let selected: Int?
    let id: String
    let pick: @MainActor (Int) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            VStack(spacing: 0) {
                ForEach([1, 8, 15, 22, 29], id: \.self) { start in
                    HStack(spacing: 0) {
                        ForEach(start..<start + 7, id: \.self) { day in
                            if day <= 31 {
                                DayCell(day: day, spoken: "\(day)일", isSelected: day == selected) { pick(day) }
                            } else {
                                Color.clear.frame(maxWidth: .infinity, maxHeight: 0)
                            }
                        }
                    }
                }
            }
            .stepCalendar(id)
            Note(StepText.monthEnd)
        }
    }
}

private extension View {
    /// 한 칸의 폭이 48이 넘게 화면 옆 여백으로 조금 넓힌다. 아주 큰 글자에서는 날짜가 서로 겹치므로 어느 크기에서 멈춘다.
    func stepCalendar(_ id: String) -> some View {
        accessibilityElement(children: .contain)
            .accessibilityIdentifier(id)
            .padding(.horizontal, -8)
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }
}

/// 고른 날은 파란 원, 오늘은 파란 글자로 구별한다.
private struct DayCell: View {
    let day: Int
    let spoken: String
    let isSelected: Bool
    var isToday = false
    let pick: @MainActor () -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 글자를 키우면 원도 함께 커진다.
    @ScaledMetric(relativeTo: .body) private var digit: CGFloat = 16

    var body: some View {
        let circle = max(40, digit * 1.7)
        Button(action: pick) {
            Text("\(day)")
                .typeface(isSelected || isToday ? .today : .day, isSelected ? Palette.onBlue : isToday ? Palette.blue : Palette.ink)
                // 원이 짙어지는 만큼만 바꾼다. 먼저 바뀌면 흰 바탕의 흰 글자가 된다.
                .animation(reduceMotion ? nil : .picking(isSelected), value: isSelected)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .frame(maxWidth: .infinity, minHeight: max(48, circle))
                .background { Circle().fill(Palette.blue).frame(maxWidth: circle, maxHeight: circle).modifier(PickMark(isPicked: isSelected)) }
        }
        .buttonStyle(.press)
        .accessibilityLabel(isToday ? "\(spoken), 오늘" : spoken)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityShowsLargeContentViewer { Text(spoken) }
    }
}
