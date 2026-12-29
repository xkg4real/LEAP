import SwiftUI
import UIKit

/// 오늘 화면 맨 위의 카드. 합계, 달 이동, 달력, 고른 날의 일정 순서다.
struct CalendarPanel: View {
    /// 이번 달부터의 달력. 하나 이상 있다.
    let months: [CalendarMonth]

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var picked: PickedDay?
    @State private var isForward = true
    @State private var width: CGFloat = 0
    @AccessibilityFocusState private var isTitleFocused: Bool

    private var shown: Int64 { PickedDay.day(picked, run: model.run, today: model.today) }
    private var month: CalendarMonth { months.first { $0.day(shown) != nil } ?? months[0] }

    var body: some View {
        let month = month
        let day = month.day(shown) ?? month.days[0]
        let hasExpenses = model.book.expenses.contains { $0.group != .excluded }
        Panel(top: hasExpenses ? 12 : 8, bottom: 18) {
            if hasExpenses { total(month) }
            bar(month)
            // 겹쳐 놓지 않으면 두 달이 잠깐 위아래로 쌓여 아래 글이 튄다.
            ZStack(alignment: .top) {
                Weeks(month: month, picked: day.id) {
                    pick($0.id)
                    AccessibilityNotification.Announcement($0.title).post()
                }
                .id(month.id)
                .transition(reduceMotion ? .identity : .asymmetric(insertion: arriving, removal: .opacity.animation(.turning(0.09))))
            }
            .modifier(Flipping(canGoBack: month.id > 0, canGoOn: month.id < months.count - 1, turn: turn))
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            .accessibilityElement(children: .contain)
            // 카드의 옆 여백까지 넓혀야 한 칸이 44pt를 넘는다.
            .padding(.horizontal, -20)
            .gridTypeSize()
            VStack(alignment: .leading, spacing: 0) {
                if !month.kinds.isEmpty { KindNames(kinds: month.kinds).padding(.top, 8) }
                Rule().padding(.top, 12).padding(.bottom, 14)
                plans(day)
                if hasExpenses, !model.isExample { Note(TodayBook.scheduleNote).padding(.top, 10) }
            }
            .swapsAtOnce()
        }
        .sensoryFeedback(.selection, trigger: picked)
        #if DEBUG
        // 지어낸 기록을 다 적은 뒤에 고를 날이 정해지므로 기록이 바뀔 때마다 본다.
        .onChange(of: model.revision, initial: true) {
            guard let first = DebugStart.firstDay, months.indices.contains(first.month) else { return }
            DebugStart.firstDay = nil
            let month = months[first.month]
            picked = PickedDay(run: model.run, today: model.today, day: month.days.first { $0.number == first.day }?.id ?? month.opening)
        }
        #endif
    }

    /// 가는 쪽에서 조금 밀려 들어온다.
    private var arriving: AnyTransition {
        .offset(x: (isForward ? 1 : -1) * width / 8).animation(.turning(0.22)).combined(with: .opacity.animation(.turning(0.18)))
    }

    // MARK: 날 고르기

    /// 같은 달의 날짜는 움직임 없이 바꾼다.
    private func pick(_ day: Int64) {
        let from = month.id
        let to = months.first { $0.day(day) != nil }?.id ?? from
        isForward = to > from
        withAnimation(to == from || reduceMotion ? nil : .turning(0.22)) {
            picked = PickedDay(run: model.run, today: model.today, day: day)
        }
    }

    private func turn(by step: Int) {
        guard let next = months.first(where: { $0.id == month.id + step }) else { return }
        pick(next.opening)
        // 나눠서 알리면 뒤의 말이 앞의 말을 끊는다.
        AccessibilityNotification.Announcement([next.name, next.day(next.opening)?.title].compactMap(\.self).joined(separator: ", ")).post()
    }

    /// 누른 단추가 사라지므로 화면 읽기의 초점을 그날의 제목으로 옮긴다.
    private func go(to day: Int64) {
        pick(day)
        Task {
            // 바로 옮기면 놓친다.
            try? await Task.sleep(for: .milliseconds(100))
            isTitleFocused = true
        }
    }

    // MARK: 카드의 부분

    /// 이번 달 합계를 누르면 정기지출 화면이 열린다. 그 화면은 이번 달만 보여 주므로 다른 달의 합계는 누를 수 없다.
    private func total(_ month: CalendarMonth) -> some View {
        let isCurrent = month.id == 0
        // 다른 달에서도 단추를 그대로 두어야 앞 달의 금액에서 이어 구른다.
        return Button { if isCurrent { router.open(.month) } } label: {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 0) {
                    Text(month.heading).textStyle(.item).frame(maxWidth: .infinity, alignment: .leading)
                    if isCurrent { Symbol(.next, 17, Palette.muted) }
                }
                .swapsAtOnce()
                HeroAmount(text: month.total).padding(.top, 2)
                ForeignTotal(text: month.foreign)
                ViewThatFits(in: .horizontal) {
                    Note(month.summary.joined(separator: " · "))
                    VStack(alignment: .leading, spacing: 0) { ForEach(month.summary, id: \.self) { Note($0) } }
                }
                .padding(.top, 4)
                .swapsAtOnce()
            }
            .multilineTextAlignment(.leading)
            .padding(.vertical, 8)
        }
        .buttonStyle(.press)
        .allowsHitTesting(isCurrent)
        .accessibilityRemoveTraits(isCurrent ? [] : .isButton)
    }

    private func bar(_ month: CalendarMonth) -> some View {
        HStack(spacing: 0) {
            Text(month.name)
                .textStyle(.item)
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: .infinity, alignment: .leading)
            if shown != model.today {
                Button { go(to: model.today) } label: { Text("오늘").padding(.horizontal, 12) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("오늘로 돌아가기")
            }
            HStack(spacing: 0) {
                TurnButton(label: "이전 달 보기", isBack: true) { turn(by: -1) }.disabled(month.id == 0)
                TurnButton(label: "다음 달 보기", isBack: false) { turn(by: 1) }.disabled(month.id == months.count - 1)
            }
            .gridTypeSize()
        }
        // 오른쪽 화살표를 토요일 줄에 맞춘다.
        .padding(.trailing, -20)
        .swapsAtOnce()
    }

    @ViewBuilder
    private func plans(_ day: CalendarMonth.Day) -> some View {
        SectionBar { SectionTitle(day.title).accessibilityFocused($isTitleFocused) } action: {
            if !model.isExample {
                // 오늘이면 결제일을 채우지 않고 묻는다.
                Button { router.sheet = .expense(nil, on: day.isToday ? nil : day.id) } label: {
                    Text("추가").frame(minWidth: 44, alignment: .trailing)
                }
                .buttonStyle(.textAction)
                .accessibilityLabel("정기지출 추가")
                .accessibilityIdentifier("calendar-add")
            }
        }
        if let sum = day.sum { Note(sum) }
        if !day.lines.isEmpty {
            VStack(spacing: 0) { ForEach(day.lines) { LineButton(line: $0) } }.padding(.top, 4)
        }
        if let next = day.next { NextLine(next: next, go: go).padding(.top, 4) }
    }
}

extension Animation {
    fileprivate static func turning(_ time: Double) -> Animation { .timingCurve(0.4, 0, 0.2, 1, duration: time) }
}

extension View {
    /// 달을 넘길 때 글은 바로 바꾸고, 카드의 높이를 따라 자리만 함께 움직인다.
    fileprivate func swapsAtOnce() -> some View { transaction { $0.animation = nil }.geometryGroup() }

    /// 더 커지면 두 자리 날짜가 옆 칸과 겹친다. 고른 날의 내용은 아래에 제한 없이 커지는 글로 다시 나온다.
    fileprivate func gridTypeSize() -> some View { dynamicTypeSize(...DynamicTypeSize.accessibility2) }
}

// MARK: 날짜

private struct Weeks: View {
    let month: CalendarMonth
    let picked: Int64
    let pick: @MainActor (CalendarMonth.Day) -> Void

    var body: some View {
        let weeks = month.weeks
        VStack(spacing: 0) {
            WeekdayRow().padding(.bottom, 4)
            ForEach(weeks.indices, id: \.self) { week in
                HStack(alignment: .top, spacing: 0) {
                    ForEach(weeks[week].indices, id: \.self) { column in
                        if let day = weeks[week][column] {
                            DayCell(day: day, isPicked: day.id == picked) { pick(day) }
                        } else {
                            Color.clear.frame(maxWidth: .infinity, maxHeight: 0)
                        }
                    }
                }
            }
        }
    }
}

/// 오늘은 짙은 원으로, 고른 날은 파란 테두리로 구별한다. 오늘을 골랐으면 둘 다 보인다.
private struct DayCell: View {
    let day: CalendarMonth.Day
    let isPicked: Bool
    let pick: @MainActor () -> Void

    @Environment(\.dynamicTypeSize) private var typeSize
    /// 글자를 키우면 원과 점의 자리도 함께 커진다.
    @ScaledMetric(relativeTo: .body) private var digit: CGFloat = 16
    @ScaledMetric(relativeTo: .caption2) private var dots: CGFloat = 14

    var body: some View {
        Button(action: pick) {
            VStack(spacing: 0) {
                Text("\(day.number)")
                    .typeface(day.isToday ? .today : .day, day.isToday ? Palette.paper : day.isPast ? Palette.muted : Palette.ink)
                    .lineLimit(1)
                    .minimumScaleFactor(0.5)
                    .frame(maxWidth: .infinity)
                    .frame(height: max(32, digit * 1.45))
                    .background { if day.isToday { Circle().fill(Palette.ink) } }
                marks.padding(.horizontal, 2).frame(minHeight: dots)
            }
            .padding(.vertical, 3)
            .frame(maxWidth: .infinity, minHeight: 52, alignment: .top)
            .overlay { if isPicked { RoundedRectangle(cornerRadius: 14).strokeBorder(Palette.blue, lineWidth: 1.5) } }
            .padding(.horizontal, typeSize.isAccessibilitySize ? 1 : 2)
            .padding(.vertical, 1)
        }
        .buttonStyle(.press)
        .accessibilityLabel(day.spoken)
        .accessibilityAddTraits(isPicked ? .isSelected : [])
        .accessibilityShowsLargeContentViewer { Text(day.spoken) }
    }

    @ViewBuilder
    private var marks: some View {
        let row = HStack(spacing: 2) { ForEach(day.marks.indices, id: \.self) { Dot(kind: day.marks[$0], isPast: day.isPast) } }
        if day.more > 0 {
            let rest = Text("+\(day.more)").typeface(.count, Palette.muted).lineLimit(1)
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 2) {
                    row
                    rest
                }
                VStack(spacing: 0) {
                    row
                    rest
                }
            }
        } else {
            row
        }
    }
}

/// 색을 구별하기 어려워도 알아보도록 모양도 다르게 그린다. 결제는 채운 원, 들어올 돈은 빈 원, 저축·이체·만기는 네모다.
private struct Dot: View {
    let kind: CalendarMonth.Kind
    var isPast = false

    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        Group {
            switch kind {
            case .payment: Circle().fill(Palette.blue)
            case .income: Circle().strokeBorder(Palette.mint, lineWidth: 1.5)
            case .saving: RoundedRectangle(cornerRadius: 1).fill(Palette.amber)
            }
        }
        .frame(width: 5.5, height: 5.5)
        .opacity(isPast && contrast != .increased ? 0.7 : 1)
    }
}

/// 점의 색이 무엇을 뜻하는지. 그달에 있는 종류만 적는다.
private struct KindNames: View {
    let kinds: [CalendarMonth.Named]

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 14) { names }
            VStack(alignment: .leading, spacing: 4) { names }
        }
    }

    private var names: some View {
        ForEach(kinds) { kind in
            HStack(spacing: 5) {
                Dot(kind: kind.id)
                Text(kind.title).textStyle(.mini, Palette.muted)
            }
        }
    }
}

// MARK: 고른 날

/// 오늘 나갈 돈이 없을 때 적는 다음 결제. 누르면 달력이 그날로 간다.
private struct NextLine: View {
    let next: CalendarMonth.Next
    let go: @MainActor (Int64) -> Void

    var body: some View {
        if let day = next.day {
            Button { go(day) } label: {
                HStack(spacing: 6) {
                    text
                    Symbol(.next, 17, Palette.muted)
                }
            }
            .buttonStyle(.press)
            .accessibilityHint("달력에서 보기")
        } else {
            text
        }
    }

    private var text: some View {
        let name = Text("다음 결제  ").font(.custom(Pretendard.medium.face, size: 15, relativeTo: .subheadline)).foregroundStyle(Palette.muted)
        return Text("\(name)\(next.text)")
            .textStyle(.label)
            .multilineTextAlignment(.leading)
            .padding(.vertical, 6)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
    }
}

// MARK: 옆으로 밀기

/// 달력을 옆으로 밀어도 화살표처럼 달이 넘어간다. 손을 반쯤 따라오고, 넘길 달이 없는 쪽으로는 거의 끌려오지 않는다.
private struct Flipping: ViewModifier {
    let canGoBack: Bool
    let canGoOn: Bool
    let turn: @MainActor (Int) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pull: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .offset(x: pull)
            .clipped()
            .contentShape(.rect)
            .gesture(SidePan { moved in
                if !reduceMotion { pull = moved * ((moved < 0 ? canGoOn : canGoBack) ? 0.5 : 0.1) }
            } ended: { moved, speed in
                let step = CalendarMonth.turn(moved, speed: speed)
                if step != 0 { turn(step) }
                withAnimation(.turning(0.22)) { pull = 0 }
            })
    }
}

/// 옆으로 미는 손짓. 위아래로 움직이거나 왼쪽 끝에서 시작하면 나서지 않아서 화면을 미는 것과 뒤로 가는 것을 막지 않는다.
private struct SidePan: UIGestureRecognizerRepresentable {
    let moved: @MainActor (CGFloat) -> Void
    let ended: @MainActor (CGSize, CGFloat) -> Void

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
            guard let pan = recognizer as? UIPanGestureRecognizer else { return true }
            let speed = pan.velocity(in: pan.view)
            let start = pan.location(in: nil).x - pan.translation(in: pan.view).x
            return start > 24 && abs(speed.x) > abs(speed.y) * 1.5
        }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator() }

    func makeUIGestureRecognizer(context: Context) -> UIPanGestureRecognizer {
        let pan = UIPanGestureRecognizer(target: nil, action: nil)
        pan.delegate = context.coordinator
        return pan
    }

    func handleUIGestureRecognizerAction(_ pan: UIPanGestureRecognizer, context: Context) {
        let distance = pan.translation(in: pan.view)
        switch pan.state {
        case .began, .changed: moved(distance.x)
        case .ended: ended(CGSize(width: distance.x, height: distance.y), pan.velocity(in: pan.view).x)
        // 전화가 오는 것처럼 끊기면 제자리로 돌린다.
        default: ended(.zero, 0)
        }
    }
}
