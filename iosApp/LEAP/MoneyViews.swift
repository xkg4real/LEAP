import SwiftUI

/// 이번 달 정기지출의 합계와 날짜 순서의 일정.
struct MonthView: View {
    @Environment(LedgerModel.self) private var model

    var body: some View {
        let book = model.book
        Page {
            if !model.isExample, book.expenses.allSatisfy({ $0.group == .excluded }) {
                Panel(bottom: 20) {
                    SectionTitle(book.expenses.isEmpty ? "등록한 정기지출이 없어요" : "이번 달에 예정된 정기지출이 없어요").padding(.bottom, 16)
                    AddExpense()
                }
            } else {
                SpendSummary(title: "\(book.month.number)월 정기지출", month: book.month)
                if book.month.count > 0 { SpendShare(month: book.month) }
                if !book.upcoming.isEmpty { Schedule(title: "결제 예정", rows: book.upcoming) }
                if !book.passed.isEmpty { Schedule(title: model.isExample ? "결제한 내역" : "지난 결제 일정", rows: book.passed) }
                OtherPanel(rows: book.absent)
                if !model.isExample { AddExpense().padding(.top, 4) }
            }
        }
        .barTitle("정기지출")
    }
}

/// 내 구독과 해지 기록.
struct SubscriptionsView: View {
    /// `Screen.subscriptions`의 값.
    let showsRecords: Bool?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var picked: SubscriptionFilter?

    var body: some View {
        let book = model.book
        let filter = picked ?? SubscriptionFilter(book, showsRecords: showsRecords)
        let find = Button("해지 방법 찾기") { router.sheet = .cancel(nil) }
        Page {
            PageTitle("내 구독").titleLine()
            FilterBar(selection: filter) { picked = $0 }
            Swap(id: filter, spacing: 12) {
                switch filter {
                case .using: using(book)
                case .reviewing: records(book.reviewing, empty: "지금 확인할 해지 기록이 없어요.")
                case .complete: records(book.reviewed, empty: "아직 확인을 마친 기록이 없어요.")
                }
            }
            if !model.isExample { find.buttonStyle(.secondary).padding(.top, 4) }
        }
        // 기록을 확인하고 돌아왔을 때 다른 갈래로 옮겨 가지 않게 처음 고른 것을 붙잡아 둔다.
        .onAppear { if picked == nil { picked = filter } }
        .onChange(of: router.subscriptionVisit) { picked = SubscriptionFilter(book, showsRecords: showsRecords) }
        .onChange(of: showsRecords) { picked = SubscriptionFilter(book, showsRecords: showsRecords) }
        // 이 화면에서 해지 신청을 기록하면 방금 적은 기록을 보여 준다.
        .onChange(of: book.records.map(\.id)) { old, new in
            if !Set(new).isSubset(of: old) { picked = .reviewing }
        }
        .bottomAction {
            // 큰 파란 단추는 한 화면에 하나만 두고, 가장 자주 하는 등록에 준다. 예시에는 등록이 없다.
            if model.isExample {
                find.buttonStyle(.primary)
            } else {
                AddExpense(emptyTotal: filter == .using && book.subscriptions.rows.isEmpty ? book.month.subscriptions.text : nil)
            }
        }
        .spaceBar("구독", asks: true)
    }

    @ViewBuilder
    private func using(_ book: RecordBook) -> some View {
        let active = book.subscriptions
        let others = book.absent.filter { !$0.isFixed }
        Panel(bottom: active.rows.isEmpty ? 20 : 8) {
            if active.rows.isEmpty {
                Note(model.isExample ? "아직 추적 중인 구독이 없어요."
                    : others.isEmpty ? "등록한 구독료가 없어요." : "이번 달에 결제되는 구독이 없어요.")
            } else {
                Note("이번 달 구독료").padding(.bottom, 4)
                HeroAmount(text: book.month.subscriptions.text, place: .subscriptions)
                ForeignTotal(text: active.foreign, place: .subscriptions)
                AverageNote(average: active.average)
                VStack(spacing: 0) { ForEach(active.rows) { ExpenseButton(row: $0) } }.padding(.top, 10)
            }
        }
        OtherPanel(rows: others)
        BankStart()
    }

    private func records(_ rows: [RecordRow], empty: String) -> some View {
        Panel(top: 8, bottom: 8) {
            if rows.isEmpty { Note(empty).padding(.vertical, 12) }
            ForEach(rows) { RecordButton(record: $0) }
        }
    }
}

/// 구독 화면의 세 갈래.
enum SubscriptionFilter: CaseIterable {
    case using, reviewing, complete

    /// 화면을 열 때 먼저 보여 줄 갈래. 그냥 들어왔는데 구독이 없고 볼 일이 남은 해지 기록만 있으면 그것부터 보여 준다.
    init(_ book: RecordBook, showsRecords: Bool?) {
        if showsRecords == false {
            self = .using
        } else if showsRecords == true {
            self = book.reviewing.isEmpty && !book.reviewed.isEmpty ? .complete : .reviewing
        } else {
            let isEmpty = book.subscriptions.rows.isEmpty && book.absent.allSatisfy(\.isFixed)
            self = isEmpty && !book.reviewing.isEmpty ? .reviewing : .using
        }
    }

    var title: String {
        switch self {
        case .using: "이용 중"
        case .reviewing: "해지 진행"
        case .complete: "확인 완료"
        }
    }
}

private struct FilterBar: View {
    let selection: SubscriptionFilter
    let select: @MainActor (SubscriptionFilter) -> Void

    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var still
    @Namespace private var pill

    var body: some View {
        let isGlass = Theme.shared.look(scheme) == .glass
        // 글자가 커서 한 줄에 놓지 못하면 위아래로 놓는다.
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 4) { choices(isGlass, slides: !still) }
                .animation(still ? nil : Feel.quick, value: selection)
            VStack(spacing: 4) { choices(isGlass, slides: false) }
        }
        .padding(4)
        .background { if isGlass { CardSurface(radius: 26) } else { RoundedRectangle(cornerRadius: 26).fill(Palette.line) } }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("구독 갈래")
    }

    private func choices(_ isGlass: Bool, slides: Bool) -> some View {
        ForEach(SubscriptionFilter.allCases, id: \.self) { filter in
            let isSelected = filter == selection
            Button { select(filter) } label: {
                Text(filter.title)
                    .textStyle(.label, isSelected ? Palette.blue : Palette.muted)
                    .animation(still ? nil : .linear(duration: 0.16), value: isSelected)
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 6)
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background {
                        if isSelected {
                            let marker = Group {
                                if isGlass { TintSurface(radius: 24) } else { RoundedRectangle(cornerRadius: 24).fill(Palette.paper) }
                            }
                            if slides {
                                marker.matchedGeometryEffect(id: "selection", in: pill).transition(.identity)
                            } else {
                                marker
                            }
                        }
                    }
            }
            .buttonStyle(.press(.row))
            .accessibilityAddTraits(isSelected ? .isSelected : [])
        }
    }
}

/// 통신비와 보험료처럼 되풀이해 나가는 돈.
struct FixedView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        Page {
            if model.isExample { example(book) } else { mine(book) }
        }
        .spaceBar("고정비", asks: true)
    }

    @ViewBuilder
    private func mine(_ book: RecordBook) -> some View {
        let others = book.expenses.filter { $0.isFixed && $0.group == .notThisMonth }
        Panel(bottom: 20) {
            SectionTitle("\(book.month.number)월 고정비").padding(.bottom, 8)
            if book.bills.rows.isEmpty {
                Note(others.isEmpty ? "통신비, 전기요금, 보험료를 등록하면 매월 결제 일정을 볼 수 있어요." : "이번 달에 나가는 고정비가 없어요.")
            } else {
                HeroAmount(text: book.month.fixed.text, place: .fixed)
                ForeignTotal(text: book.bills.foreign, place: .fixed)
                Note("직접 등록한 일정이에요. 실제 납부 여부는 명세서에서 확인하세요.").padding(.top, 12).padding(.bottom, 8)
                ForEach(book.bills.rows) { ExpenseButton(row: $0) }
                Rule()
                LineItem(title: "오늘부터 남은 금액", value: book.bills.rest, ending: .none, tint: Palette.blue)
                AverageNote(average: book.bills.average)
            }
            if !others.isEmpty {
                Rule().padding(.vertical, 12)
                Note("이번 달에 나가지 않는 고정비")
                ForEach(others) { ExpenseButton(row: $0) }
            }
        }
        AddExpense().padding(.top, 4)
    }

    /// 예시에는 지난달 금액이 있어 이번 달과 견준다.
    @ViewBuilder
    private func example(_ book: RecordBook) -> some View {
        Panel(bottom: 20) {
            SectionTitle("\(book.month.number)월 고정비").padding(.bottom, 6)
            if let trend = book.billTrend {
                HeroAmount(text: book.month.fixed.text, place: .fixed)
                Note(trend.change, trend.growth > 0 ? Palette.danger : trend.growth < 0 ? Palette.mint : nil)
                    .padding(.top, 6)
                    .padding(.bottom, 18)
                BillTrendChart(trend: trend)
            } else {
                Note("아직 등록된 고정비가 없어요. 일반 사용 시나리오에서 예시를 볼 수 있어요.").padding(.bottom, 24)
                Button("체험 시나리오 보기") { router.open(.scenarios) }.buttonStyle(.secondary)
            }
        }
        if !book.bills.rows.isEmpty {
            Panel(bottom: 4) {
                SectionTitle("납부 내역").padding(.bottom, 8)
                ForEach(book.bills.rows) { ExpenseButton(row: $0) }
                Rule().padding(.top, 6)
                LineItem(title: "남은 고정비", value: book.bills.rest, ending: .none, tint: Palette.blue)
            }
        }
    }
}

/// 월급과 적금처럼 매월 되풀이하는 입출금 일정.
struct BankView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let book = model.book
        Page {
            SplitRow { PageTitle("입출금") } trailing: {
                if model.isExample {
                    Button("내 기록으로 돌아가기") {
                        router.reset()
                        Task { await model.resumeLive() }
                    }
                    .buttonStyle(.editAction)
                    // 한 줄에 다 적고, 아주 큰 글자에서만 줄을 바꾼다.
                    .layoutPriority(1)
                }
            }
            .titleLine()
            if book.plans.isEmpty {
                start(day: book.month.day)
            } else {
                overview(book)
                Panel(top: 8, bottom: 8) {
                    ForEach(book.plans) { plan in
                        Button { router.sheet = .plan(plan.id) } label: {
                            LineItem(title: plan.title, note: plan.note, value: plan.price, mark: plan.mark, tint: plan.isChecked ? Palette.mint : nil)
                        }
                        .buttonStyle(.press)
                    }
                }
            }
            if model.isExample, !book.plans.isEmpty {
                Button("AI에게 묻기") { router.open(.assistant) }.buttonStyle(.secondary)
            }
            if !model.isExample, book.plans.isEmpty {
                Button("예시 입출금 보기", action: openExample).buttonStyle(.secondary)
            }
        }
        .spaceBar("입출금", asks: true)
    }

    private func start(day: Int) -> some View {
        Panel(bottom: 20) {
            HStack(spacing: 12) {
                PageTitle("월급부터 적금까지\n한눈에 관리해요")
                if typeSize < .xxLarge { CalendarMark(day: day) }
            }
            Note("월급일과 적금 납입일, CMA 이체일을 기록하세요.").padding(.top, 10).padding(.bottom, 16)
            Button("일정 추가") { router.sheet = .plan(nil) }.buttonStyle(.primary)
        }
    }

    private func overview(_ book: RecordBook) -> some View {
        let count = book.plans.count
        let checked = count - book.planTotal.left
        return Panel(bottom: 20) {
            SectionBar { SectionTitle("\(book.month.number)월 확인  \(checked) / \(count)건") } action: {
                Button("일정 추가") { router.sheet = .plan(nil) }.buttonStyle(.editAction)
            }
            SplitBar(
                first: (Int64(checked), Palette.mint), second: (Int64(count - checked), Palette.wash), place: .bank,
                height: 8, radius: 4, gap: 0
            )
            .padding(.vertical, 12)
            ForEach(book.planTotal.sums) { sum in
                SplitRow { Note("\(sum.title) 예정") } trailing: { Text(sum.price).textStyle(.item).layoutPriority(1) }
                    .padding(.vertical, 5)
                    .accessibilityElement(children: .combine)
            }
            Note("예정 금액은 정기지출 합계에서 제외해요.").padding(.top, 8)
        }
    }

    /// 입출금 일정이 들어 있는 예시로 바꾸고 이 화면을 다시 연다.
    private func openExample() {
        model.startExample("TRIP")
        guard model.isExample else { return }
        router.reset()
        router.select(.spaces)
        router.open(.bank)
    }
}

/// 입출금 일정을 아직 적지 않은 사람에게 적을 곳을 알린다. 적었거나 예시를 보는 중이면 보이지 않는다.
struct BankStart: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if model.book.plans.isEmpty, !model.isExample {
            Panel(top: 8, bottom: 8) {
                Button { router.open(.bank) } label: {
                    LineItem(title: "월급과 정기이체", note: "월급일, 적금 납입일, CMA 이체일 관리", mark: KindMark.bank.rawValue)
                }
                .buttonStyle(.press)
            }
        }
    }
}

/// 자산 공간의 내용. 바깥의 `Page`는 공간 상세가 만든다.
struct AssetSpace: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        if book.assets.isEmpty {
            EmptyPanel(
                title: "내 자산을 한곳에 적어 보세요",
                note: "예금, 적금, CMA, 투자, 대출 금액을 적으면 순자산과 달마다 달라진 금액을 보여드려요. 계좌를 연결하거나 잔액을 읽지 않아요."
            ) {
                Button("첫 자산 적기") { router.sheet = .asset(nil) }.buttonStyle(.primary)
            }
        } else {
            summary(book.assetTotal)
            if book.assetTotal.parts.count > 1 { AssetMix(parts: book.assetTotal.parts) }
            if book.assetTotal.months.count > 1 {
                MonthBars(title: book.assetTotal.sides.isEmpty ? "월별 자산" : "월별 순자산", months: book.assetTotal.months)
            }
            list(held: book.assets.filter { !$0.isClosed }, closed: book.assets.filter(\.isClosed))
        }
    }

    private func summary(_ total: AssetTotal) -> some View {
        Panel {
            Note(total.title).padding(.bottom, 4)
            HeroAmount(text: total.amount, place: .assets)
            if let change = total.change {
                Note(change, Palette.ink).padding(.top, 4)
                if total.added > 0 { Note("이번 달에 처음 적은 \(total.added)개는 비교에서 뺐어요.") }
            }
            if !total.sides.isEmpty {
                VStack(spacing: 0) { ForEach(total.sides) { ValueRow(title: $0.title, value: $0.price, isStrong: true) } }
                    .padding(.top, 6)
            }
            Group {
                if total.stale > 0 {
                    Note("한 달 넘게 확인하지 않은 금액이 \(total.stale)개 있어요. 금융사 앱에서 확인하고 고쳐 주세요.", Palette.amber)
                } else {
                    Note("직접 적은 금액이에요. 실제 잔액과 평가액은 금융사 앱에서 확인하세요.")
                }
            }
            .padding(.top, 8)
            .padding(.bottom, 6)
            Button { router.open(.assistant) } label: {
                LineItem(title: "AI에게 묻기", note: "예금 500만원으로 바꿔줘", mark: KindMark.chat.rawValue)
            }
            .buttonStyle(.press)
        }
    }

    private func list(held: [AssetRow], closed: [AssetRow]) -> some View {
        Panel(bottom: 8) {
            SectionBar { SectionTitle("적어 둔 자산") } action: {
                Button { router.sheet = .asset(nil) } label: { Text("추가").frame(minWidth: 44, alignment: .trailing) }
                    .buttonStyle(.editAction)
                    .accessibilityLabel("자산 추가")
            }
            .padding(.bottom, 6)
            ForEach(held) { row($0) }
            if !closed.isEmpty {
                Note("정리한 항목").padding(.top, 10)
                ForEach(closed) { row($0) }
            }
        }
    }

    private func row(_ asset: AssetRow) -> some View {
        Button { router.sheet = .asset(asset.id) } label: {
            LineItem(title: asset.name, note: asset.note, value: asset.price, mark: asset.mark)
        }
        .buttonStyle(.press)
    }
}

private struct AddExpense: View {
    /// 아직 합계가 없는 구독 화면에서 첫 구독을 적을 때만 추가하기 전의 금액을 기억한다.
    var emptyTotal: String?
    @Environment(Router.self) private var router
    @Environment(\.valueBook) private var book
    @Environment(\.prices) private var prices

    var body: some View {
        Button("정기지출 추가") {
            if let emptyTotal { prices?.keep(emptyTotal, at: .subscriptions, in: book) }
            router.sheet = .expense(nil)
        }
        .buttonStyle(.primary)
    }
}

/// 이번 달 합계에 없는 정기지출. 항목이 없으면 아무것도 보이지 않는다.
private struct OtherPanel: View {
    let rows: [ExpenseRow]

    var body: some View {
        if !rows.isEmpty {
            Panel {
                SectionTitle("이번 달에 나가지 않는 항목").padding(.bottom, 8)
                ForEach(rows) { ExpenseButton(row: $0) }
            }
        }
    }
}
