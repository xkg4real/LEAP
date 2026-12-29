import SwiftUI

/// 금액의 비율을 나눈 막대. 값은 아래의 범례가 말하므로 화면 읽기에서는 건너뛴다.
struct SplitBar: View {
    let parts: [(amount: Int64, color: Color)]
    var height: CGFloat = 12
    var radius: CGFloat = 6
    var gap: CGFloat = 3
    /// 아주 작은 몫도 보이게 하는 최소 비율.
    var minimum = 0.0

    var body: some View {
        let shown = parts.filter { $0.amount > 0 }
        let total = Double(shown.reduce(0) { $0 + $1.amount })
        let shares = shown.map { max(Double($0.amount) / total, minimum) }
        let sum = shares.reduce(0, +)
        GeometryReader { box in
            let width = max(0, box.size.width - gap * CGFloat(max(0, shown.count - 1)))
            HStack(spacing: gap) {
                ForEach(shown.indices, id: \.self) { index in
                    RoundedRectangle(cornerRadius: min(3, radius))
                        .fill(shown[index].color)
                        .frame(width: width * CGFloat(shares[index] / sum))
                }
            }
        }
        .frame(height: height)
        .background(shown.isEmpty ? Palette.wash : .clear)
        .clipShape(.rect(cornerRadius: radius))
        .accessibilityHidden(true)
    }
}

/// 이번 달 정기지출의 합계. 지난 일정과 남은 일정을 나눠 보여 준다.
struct SpendSummary: View {
    let title: String
    let month: RecordBook.Month

    @Environment(LedgerModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Panel(bottom: 20) {
            SectionTitle(title)
            HeroAmount(text: month.total.text).padding(.top, 4)
            ForeignTotal(text: month.foreign)
            SplitBar(parts: [(month.past.amount, Palette.chartBlue), (month.rest.amount, Palette.chartMint)])
                .padding(.top, 16)
                .padding(.bottom, 12)
            let layout = typeSize.isAccessibilitySize
                ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6)) : AnyLayout(HStackLayout(spacing: 12))
            layout {
                Legend(color: Palette.chartBlue, title: model.isExample ? "결제" : "지난 일정", value: month.past.text)
                if !typeSize.isAccessibilitySize { Spacer(minLength: 0) }
                Legend(color: Palette.chartMint, title: model.isExample ? "예정" : "오늘부터", value: month.rest.text)
            }
            if !model.isExample { Note(TodayBook.scheduleNote).padding(.top, 12) }
        }
    }
}

/// 가장 큰 금액. 좁으면 글자를 줄여 한 줄로 보여 준다.
struct HeroAmount: View {
    let text: String

    var body: some View {
        Text(text)
            .textStyle(.hero)
            .lineLimit(1)
            .minimumScaleFactor(0.5)
            .contentTransition(.numericText())
    }
}

/// 원화 합계 바로 아래에 둔다. 환율을 조회하지 않으므로 더하지 않았다는 사실을 함께 알린다.
struct ForeignTotal: View {
    let text: String?

    var body: some View {
        if let text {
            Text("+ \(text)").textStyle(.amount).padding(.top, 4)
            Text("외화는 환산하지 않고 따로 합산해요.").textStyle(.note, Palette.muted)
        }
    }
}

/// 몇 달에 한 번 내는 항목이 있어 이번 달 합계만으로는 오해하기 쉬울 때만 보인다.
struct AverageNote: View {
    let average: String?

    var body: some View {
        if let average {
            // "USD 20.00"이 두 줄로 갈라지지 않게 한다.
            let amount = average.replacing(" ", with: "\u{A0}").replacing("\u{A0}+\u{A0}", with: " + ")
            Note("연간·분기 결제까지 나누면 월평균 \(amount)이에요.").padding(.top, 8)
        }
    }
}

private struct Legend: View {
    let color: Color
    let title: String
    let value: String

    var body: some View {
        ViewThatFits(in: .horizontal) {
            row
            VStack(alignment: .leading, spacing: 0) {
                name
                Text(value).textStyle(.label)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var row: some View {
        HStack(spacing: 6) {
            name
            Text(value).textStyle(.label)
        }
    }

    private var name: some View {
        HStack(spacing: 6) {
            Circle().fill(color).frame(width: 10, height: 10)
            Text(title).textStyle(.note, Palette.muted)
        }
    }
}

/// 이번 달 정기지출을 구독료와 고정비로 나눈 고리.
struct SpendShare: View {
    let month: RecordBook.Month

    @Environment(LedgerModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Panel(bottom: 20) {
            SectionTitle("지출 구성").padding(.bottom, 16)
            if typeSize.isAccessibilitySize {
                SplitBar(parts: [(month.subscriptions.amount, Palette.chartBlue), (month.fixed.amount, Palette.chartOrange)])
                    .padding(.bottom, 12)
                values
            } else {
                HStack(spacing: 20) {
                    ring
                    values
                }
            }
            Note(model.isExample ? "추적 중인 구독과 고정비만 합산했어요. 수기 해지 기록은 빠져 있어요."
                : "구독료와 고정비를 합산했어요. 항목을 누르면 금액이나 결제일을 수정할 수 있어요."
                    + (month.foreign == nil ? "" : " 외화는 이 비율에서 빠져 있어요."))
                .padding(.top, 10)
            AverageNote(average: month.average)
        }
    }

    private var ring: some View {
        let total = Double(max(1, month.total.amount))
        let split = Double(month.subscriptions.amount) / total
        // 두 색 사이를 4도 띄운다. 한쪽이 아주 작으면 띄우는 폭도 줄인다.
        let gap = min(4.0 / 360, split / 2, (1 - split) / 2)
        return ZStack {
            Circle().stroke(Palette.wash, lineWidth: month.total.amount == 0 ? 13 : 0)
            if month.fixed.amount > 0 {
                Circle().trim(from: split, to: 1 - gap).stroke(Palette.chartOrange, lineWidth: 13)
            }
            if month.subscriptions.amount > 0 {
                Circle().trim(from: 0, to: split - gap).stroke(Palette.chartBlue, lineWidth: 13)
            }
        }
        .rotationEffect(.degrees(-90))
        .padding(7)
        .overlay { Text("\(month.count)건").textStyle(.item).lineLimit(1).minimumScaleFactor(0.6).padding(.horizontal, 18) }
        .frame(width: 92, height: 92)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("이번 달 \(month.count)건")
    }

    private var values: some View {
        VStack(spacing: 0) {
            value("구독료", Palette.chartBlue, month.subscriptions.text)
            value("고정비", Palette.chartOrange, month.fixed.text)
        }
    }

    private func value(_ title: String, _ color: Color, _ amount: String) -> some View {
        HStack(spacing: 8) {
            Circle().fill(color).frame(width: 10, height: 10)
            Text(title).textStyle(.body).frame(maxWidth: .infinity, alignment: .leading)
            Text(amount).textStyle(.item)
        }
        .lineLimit(1)
        .minimumScaleFactor(0.7)
        .frame(minHeight: 40)
        .accessibilityElement(children: .combine)
    }
}

/// 자산 종류마다의 몫. 막대 아래의 줄이 조각마다 이름을 적어 색만으로 구별하지 않게 한다.
struct AssetMix: View {
    let parts: [AssetPart]

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Panel(bottom: 14) {
            SectionTitle("자산 구성").padding(.bottom, 14)
            SplitBar(parts: parts.map { ($0.amount, color($0)) }, height: 20, radius: 4, gap: 2, minimum: 0.012)
                .padding(.bottom, 8)
            ForEach(parts) { part in
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: 12))
                layout {
                    HStack(spacing: 8) {
                        Circle().fill(color(part)).frame(width: 10, height: 10)
                        Text(part.title).textStyle(.label)
                        Text(part.share).textStyle(.note, Palette.muted)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    Text(part.price).textStyle(.label)
                }
                .padding(.vertical, 7)
                .accessibilityElement(children: .combine)
            }
        }
    }

    private func color(_ part: AssetPart) -> Color { Palette.assets[min(part.color, Palette.assets.count - 1)] }
}

/// 달마다의 합계. 막대는 모두 0에서 시작하고, 누른 달의 금액을 위에 적는다.
struct MonthBars: View {
    let title: String
    let months: [MonthTotal]

    @State private var picked: String?

    private static let height: CGFloat = 104

    var body: some View {
        if let selected = months.first(where: { $0.id == picked }) ?? months.last {
            Panel(bottom: 18) {
                SectionTitle(title).padding(.bottom, 12)
                let price = Text(selected.price).textStyle(.amount)
                let note = Note(selected.note)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 8) {
                        price
                        note
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        price
                        note
                    }
                }
                .padding(.bottom, 12)
                .accessibilityElement(children: .combine)
                HStack(alignment: .top, spacing: 0) {
                    ForEach(months) { month in bar(month, isSelected: month.id == selected.id) }
                }
                Text("그달에 마지막으로 적은 금액이에요. 확인하지 않은 달은 앞서 적은 금액으로 이어서 계산해요.")
                    .textStyle(.note, Palette.muted)
                    .padding(.top, 8)
            }
            .sensoryFeedback(.selection, trigger: picked)
        }
    }

    private func bar(_ month: MonthTotal, isSelected: Bool) -> some View {
        let high = Double(max(0, months.map(\.amount).max() ?? 0))
        let low = Double(max(0, -(months.map(\.amount).min() ?? 0)))
        let scale = Double(Self.height) / max(1, high + low)
        let size = CGFloat(max(2, abs(Double(month.amount)) * scale))
        let color = isSelected ? Palette.blue : Palette.lastMonth
        return Button { picked = month.id } label: {
            VStack(spacing: 0) {
                VStack {
                    Spacer(minLength: 0)
                    if month.amount > 0 {
                        UnevenRoundedRectangle(topLeadingRadius: 4, topTrailingRadius: 4).fill(color).frame(width: 22, height: size)
                    }
                }
                .frame(height: CGFloat(high * scale))
                Palette.line.frame(height: 1)
                VStack {
                    if month.amount < 0 {
                        UnevenRoundedRectangle(bottomLeadingRadius: 4, bottomTrailingRadius: 4).fill(color).frame(width: 22, height: size)
                    }
                    Spacer(minLength: 0)
                }
                .frame(height: CGFloat(low * scale))
                Text(month.title)
                    .textStyle(.note, isSelected ? Palette.ink : Palette.muted)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .padding(.top, 6)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
        }
        .buttonStyle(.press)
        .accessibilityLabel("\(month.fullTitle), \(month.price)")
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

/// 고정비가 날짜마다 쌓이는 모양을 지난달과 견준다. 결제일 사이의 지출은 짐작하지 않으므로 계단으로 그린다.
struct BillTrendChart: View {
    let trend: BillTrend

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Canvas { [trend, blue = Palette.blue, muted = Palette.muted, line = Palette.line] context, size in
                trend.draw(&context, CGRect(origin: .zero, size: size).insetBy(dx: 3, dy: 10), blue, muted, line)
            }
            .frame(height: 112)
            .accessibilityElement()
            .accessibilityLabel(
                "누적 고정비. \(trend.lastMonth)월 \(trend.before.text), \(trend.month)월 \(trend.day)일까지 \(trend.paid.text) 납부, 남은 예정액 \(trend.left.text)"
            )
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) {
                    before
                    Spacer(minLength: 0)
                    paid
                }
                VStack(alignment: .leading, spacing: 4) {
                    before
                    paid
                }
            }
            Note("점선은 남은 납부 예정액 \(trend.left.text)을 포함해요.")
        }
    }

    private var before: some View { Note("\(trend.lastMonth)월 전체  \(trend.before.text)") }
    private var paid: some View { Note("\(trend.month)월 \(trend.day)일까지  \(trend.paid.text)", Palette.blue) }
}

extension BillTrend {
    fileprivate nonisolated func draw(_ context: inout GraphicsContext, _ box: CGRect, _ blue: Color, _ muted: Color, _ line: Color) {
        let scale = CGFloat(max(before.amount, paid.amount + left.amount, 1))
        func point(_ day: Int, _ amount: Int64) -> CGPoint {
            CGPoint(x: box.minX + box.width * CGFloat(day - 1) / CGFloat(days - 1), y: box.maxY - box.height * CGFloat(amount) / scale)
        }
        /// `start`일에 쌓인 금액에서 `end`일까지의 결제를 더해 간다.
        func stairs(_ start: Int, _ end: Int, from base: Int64, _ steps: [(day: Int, amount: Int64)]) -> Path {
            var amount = base
            var path = Path()
            path.move(to: point(start, amount))
            for step in steps {
                path.addLine(to: point(step.day, amount))
                amount += step.amount
                path.addLine(to: point(step.day, amount))
            }
            path.addLine(to: point(end, amount))
            return path
        }
        let bills = steps.map { (day: $0.day, amount: $0.amount) }
        let now = point(day, paid.amount)

        var guides = Path()
        guides.addLines([point(1, 0), point(days, 0)])
        guides.addLines([CGPoint(x: now.x, y: box.minY), CGPoint(x: now.x, y: box.maxY)])
        context.stroke(guides, with: .color(line), lineWidth: 1)

        let past = stairs(1, days, from: 0, steps.map { (day: $0.day, amount: $0.before) })
        context.stroke(past, with: .color(muted.opacity(0.65)), style: StrokeStyle(lineWidth: 2, lineJoin: .round))

        let actual = stairs(1, day, from: 0, bills.filter { $0.day <= day })
        var area = actual
        area.addLine(to: point(day, 0))
        area.addLine(to: point(1, 0))
        area.closeSubpath()
        context.fill(area, with: .color(blue.opacity(0.09)))
        context.stroke(actual, with: .color(blue), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round))

        let planned = stairs(day, days, from: paid.amount, bills.filter { $0.day > day })
        context.stroke(planned, with: .color(blue), style: StrokeStyle(lineWidth: 2.5, lineJoin: .round, dash: [5, 4]))

        for (radius, opacity) in [(CGFloat(10), 0.19), (5, 1)] {
            let dot = Path(ellipseIn: CGRect(x: now.x - radius, y: now.y - radius, width: radius * 2, height: radius * 2))
            context.fill(dot, with: .color(blue.opacity(opacity)))
        }
    }
}

struct SectionTitle: View {
    let title: String

    init(_ title: String) { self.title = title }

    var body: some View {
        Text(title)
            .textStyle(.section)
            .accessibilityAddTraits(.isHeader)
    }
}

/// 제목과 같은 줄의 끝에 누를 말을 둔다. 누르는 자리는 44pt를 지키되 줄 높이를 늘리지 않아서 제목의 자리가 다른 카드와 같다.
struct SectionBar<Title: View, Action: View>: View {
    @ViewBuilder let title: Title
    @ViewBuilder let action: Action

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        SplitRow { title } trailing: {
            // 아주 큰 글자에서는 제목 아래로 내려간다.
            action.padding(.vertical, typeSize.isAccessibilitySize ? 0 : -8)
        }
    }
}

/// 날짜 순서로 놓은 정기지출. 왼쪽의 날짜를 세로선으로 잇는다.
struct Schedule: View {
    let title: String
    let rows: [ExpenseRow]

    var body: some View {
        Panel {
            SectionTitle(title).padding(.bottom, 8)
            ForEach(rows) { row in
                ExpenseButton(row: row, stop: LineItem.Stop(
                    day: row.day ?? "", isPast: row.isPast, isFirst: row.id == rows.first?.id, isLast: row.id == rows.last?.id
                ))
            }
        }
    }
}

/// 정기지출 한 줄. 누르면 고치는 화면을, 예시에서는 상세를 연다.
struct ExpenseButton: View {
    let row: ExpenseRow
    var stop: LineItem.Stop?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Button {
            if model.isExample { router.open(row.isFixed ? .bill(row.id) : .subscription(row.id)) } else { router.sheet = .expense(row.id) }
        } label: {
            // 날짜가 붙은 줄은 좁아서 이름만 두고 계정은 설명에 적는다.
            LineItem(title: stop == nil ? row.title : row.name, note: row.note, value: row.price, mark: row.mark, stop: stop)
        }
        .buttonStyle(.press)
    }
}
