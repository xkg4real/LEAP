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

/// 날짜 하나를 고르는 달력. 위의 "2027년 3월"을 누르면 해와 달을 먼저 고른다.
struct MonthGrid: View {
    private let selected: Int64?
    private let today: Int64
    private let id: String
    private let pick: @MainActor (Int64) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var page: MonthPage
    @State private var isPickingMonth = false
    @State private var isForward = true
    @State private var width: CGFloat = 0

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
            if isPickingMonth {
                months
            } else {
                WeekdayRow()
                // 겹쳐 놓지 않으면 두 달이 잠깐 위아래로 쌓여 아래 글이 튄다.
                ZStack(alignment: .top) { days.id(page).transition(reduceMotion ? .identity : .asymmetric(insertion: arriving, removal: leaving)) }
                    .clipped()
            }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        // 더하기 단추로 날짜를 옮기면 달력도 그 달로 간다.
        .onChange(of: selected) { if let selected { turn(to: .holding(selected)) } }
        .onChange(of: title) { AccessibilityNotification.Announcement(title).post() }
        .stepCalendar(id)
    }

    /// 가는 쪽에서 조금 밀려 들어온다.
    private var arriving: AnyTransition {
        .offset(x: (isForward ? 1 : -1) * width / 8).animation(Self.curve(0.22)).combined(with: .opacity.animation(Self.curve(0.18)))
    }
    private var leaving: AnyTransition { .opacity.animation(Self.curve(0.09)) }
    private static func curve(_ time: Double) -> Animation { .timingCurve(0.4, 0, 0.2, 1, duration: time) }

    private func turn(to next: MonthPage) {
        guard next != page else { return }
        isForward = next.first > page.first
        withAnimation(reduceMotion || isPickingMonth ? nil : Self.curve(0.22)) { page = next }
    }

    private var days: some View {
        VStack(spacing: 0) {
            ForEach(Array(stride(from: 1 - page.lead, through: page.count, by: 7)), id: \.self) { start in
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

    /// 글자를 키우면 원도 함께 커진다.
    @ScaledMetric(relativeTo: .body) private var digit: CGFloat = 16

    var body: some View {
        let circle = max(40, digit * 1.7)
        Button(action: pick) {
            Text("\(day)")
                .typeface(isSelected || isToday ? .today : .day, isSelected ? Palette.onBlue : isToday ? Palette.blue : Palette.ink)
                .lineLimit(1)
                .minimumScaleFactor(0.5)
                .frame(maxWidth: .infinity, minHeight: max(48, circle))
                .background { if isSelected { Circle().fill(Palette.blue).frame(maxWidth: circle, maxHeight: circle) } }
        }
        .buttonStyle(.press)
        .accessibilityLabel(isToday ? "\(spoken), 오늘" : spoken)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityShowsLargeContentViewer { Text(spoken) }
    }
}
