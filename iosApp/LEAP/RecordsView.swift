import SwiftUI

/// 적은 기록을 종류별로 찾아가는 탭.
struct RecordsView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        @Bindable var router = router
        NavigationStack(path: $router.path) {
            Page {
                Text("나의 공간")
                    .textStyle(.title)
                    .accessibilityAddTraits(.isHeader)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 4)
                tiles(model.book)
                Text(Notice.storage)
                    .textStyle(.caption, Palette.muted)
                    .padding(.horizontal, 12)
                    .padding(.top, 4)
                NavigationLink("오픈소스 라이선스", value: Screen.licenses)
                    .buttonStyle(.textAction)
                    .padding(.horizontal, 12)
            }
            .brandBar()
            .toolbar {
                ToolbarItem(placement: .primaryAction) { AddMenu() }
            }
            .navigationDestination(for: Screen.self) { screen in
                switch screen {
                case .expenses: ExpenseList()
                case .cancellations: CancellationList()
                case .plans: PlanList()
                case .assets: AssetList()
                case .record(let id): ReviewView(id: id)
                case .guide(let service, let route): GuideView(service: service, route: route)
                case .licenses: LicenseList()
                case .license(let name): LicenseText(name: name)
                }
            }
        }
    }

    @ViewBuilder
    private func tiles(_ book: RecordBook) -> some View {
        let expenses = Tile(
            screen: .expenses, title: "정기지출", icon: .receipt, color: 0x3978DE, value: book.month.total.text,
            note: book.expenses.isEmpty ? "등록한 지출이 없어요" : "구독·고정비 \(book.expenses.count)건"
        )
        let plans = Tile(
            screen: .plans, title: "입출금", icon: .salary, color: 0x16866B, value: "\(book.plans.count)건",
            note: book.plans.isEmpty ? "등록한 일정이 없어요" : book.planTotal.left == 0 ? "이번 달 모두 확인" : "이번 달 미확인 \(book.planTotal.left)건"
        )
        let due = book.records.count { $0.stage == .due || $0.stage == .charged }
        let cancellations = Tile(
            screen: .cancellations, title: "해지 기록", icon: .subs, color: 0x168A92, value: "\(book.records.count)건",
            note: book.records.isEmpty ? "적은 기록이 없어요" : due == 0 ? "확인할 기록 없음" : "확인할 기록 \(due)건"
        )
        let assets = Tile(
            screen: .assets, title: "자산", icon: .savings, color: 0x425B86, value: book.assetTotal.amount,
            note: book.assets.isEmpty ? "적은 자산이 없어요" : "직접 적은 \(book.assetTotal.title)"
        )
        if typeSize.isAccessibilitySize {
            expenses
            plans
            cancellations
            assets
        } else {
            Grid(horizontalSpacing: 10, verticalSpacing: 10) {
                GridRow {
                    expenses
                    plans
                }
                GridRow {
                    cancellations
                    assets
                }
            }
            .fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct Tile: View {
    let screen: Screen
    let title: String
    let icon: Icon
    let color: UInt32
    let value: String
    let note: String

    var body: some View {
        // 어두운 화면에서는 종류마다의 색이 묻히므로 파란색 하나로 통일한다.
        let tint = Palette.color(color, 0x75AEFF)
        NavigationLink(value: screen) {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 8) {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(tint.opacity(0.12))
                        .frame(width: 34, height: 34)
                        .overlay { Image(icon.name).resizable().frame(width: 20, height: 20).foregroundStyle(tint) }
                        .accessibilityHidden(true)
                    Text(title).textStyle(.label).frame(maxWidth: .infinity, alignment: .leading)
                    Symbol(.next, 16, Palette.muted)
                }
                .padding(.bottom, 14)
                Text(value)
                    .textStyle(.amount)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                Text(note)
                    .textStyle(.note, Palette.muted)
                    .multilineTextAlignment(.leading)
                    .padding(.top, 4)
                Spacer(minLength: 0)
            }
            .padding(16)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background { CardSurface() }
            .accessibilityElement(children: .combine)
        }
        .buttonStyle(.press)
    }
}

struct ExpenseList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        Page {
            if book.expenses.isEmpty {
                EmptyPanel(title: "등록한 정기지출이 없어요", note: "구독료와 통신비, 월세처럼 되풀이해 나가는 돈을 적어 두세요.") { add }
            } else {
                SpendSummary(title: "\(book.month.number)월 정기지출", month: book.month)
                if book.month.count > 0 { SpendShare(month: book.month) }
                if !book.upcoming.isEmpty { Schedule(title: "결제 예정", rows: book.upcoming) }
                if !book.passed.isEmpty { Schedule(title: "지난 결제 일정", rows: book.passed) }
                group(.notThisMonth, book.expenses)
                group(.excluded, book.expenses)
                add.padding(.top, 4)
            }
        }
        .barTitle("정기지출")
    }

    private var add: some View {
        Button("정기지출 추가") { router.sheet = .expense(nil) }
            .buttonStyle(.primary)
    }

    @ViewBuilder
    private func group(_ group: ExpenseRow.Group, _ rows: [ExpenseRow]) -> some View {
        let rows = rows.filter { $0.group == group }
        if !rows.isEmpty {
            Panel {
                SectionTitle(group.title).padding(.bottom, 8)
                ForEach(rows) { row in
                    Button { router.sheet = .expense(row.id) } label: {
                        LineItem(title: row.title, note: row.note, value: row.price, mark: row.mark)
                    }
                    .buttonStyle(.press)
                }
            }
        }
    }
}

struct PlanList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        Page {
            if book.plans.isEmpty {
                EmptyPanel(title: "등록한 입출금 일정이 없어요", note: "월급날과 적금 납입일을 적으면 이번 달에 남는 돈을 계산할 수 있어요.") { add }
            } else {
                Panel(bottom: 18) {
                    SectionTitle("\(book.month.number)월 확인 \(book.plans.count - book.planTotal.left) / \(book.plans.count)건")
                    SplitBar(parts: [(Int64(book.plans.count - book.planTotal.left), Palette.mint), (Int64(book.planTotal.left), Palette.wash)], height: 8, radius: 4)
                        .padding(.vertical, 12)
                    ForEach(book.planTotal.sums) { ValueRow(title: "\($0.title) 예정", value: $0.price) }
                    Text("직접 적은 예정일과 금액이에요. 정기지출 합계에는 넣지 않고, 실제 거래는 은행 앱에서 확인하세요.")
                        .textStyle(.note, Palette.muted)
                        .padding(.top, 8)
                }
                Panel(top: 8, bottom: 8) {
                    ForEach(book.plans) { plan in
                        if plan.id != book.plans.first?.id { Rule() }
                        PlanButton(plan: plan)
                    }
                }
                add.padding(.top, 4)
            }
        }
        .barTitle("입출금 일정")
    }

    private var add: some View {
        Button("입출금 일정 추가") { router.sheet = .plan(nil) }
            .buttonStyle(.primary)
    }
}

struct AssetList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        Page {
            if book.assets.isEmpty {
                EmptyPanel(title: "적은 자산이 없어요", note: "금융사 앱에서 본 금액을 적으면 합계와 달마다 달라진 금액을 보여 드려요. 계좌를 연결하지 않아요.") { add }
            } else {
                summary(book.assetTotal)
                if book.assetTotal.parts.count > 1 { AssetMix(parts: book.assetTotal.parts) }
                if book.assetTotal.months.count > 1 { MonthBars(title: "월별 \(book.assetTotal.title)", months: book.assetTotal.months) }
                Panel(top: 8, bottom: 8) {
                    ForEach(book.assets) { row in
                        Button { router.sheet = .asset(row.id) } label: {
                            LineItem(title: row.name, note: row.note, value: row.price, mark: row.mark)
                        }
                        .buttonStyle(.press)
                    }
                }
                add.padding(.top, 4)
            }
        }
        .barTitle("자산")
    }

    private var add: some View {
        Button("자산 추가") { router.sheet = .asset(nil) }
            .buttonStyle(.primary)
    }

    private func summary(_ total: AssetTotal) -> some View {
        Panel {
            Text(total.title).textStyle(.note, Palette.muted)
            HeroAmount(text: total.amount)
            if let change = total.change { Text(change).textStyle(.label) }
            if total.added > 0 { Text("이번 달에 처음 적은 \(total.added)개는 비교에서 뺐어요.").textStyle(.note, Palette.muted) }
            if !total.sides.isEmpty {
                VStack(spacing: 0) { ForEach(total.sides) { ValueRow(title: $0.title, value: $0.price, isStrong: true) } }
                    .padding(.top, 6)
            }
            Text(total.stale == 0 ? "직접 적은 금액이에요. 실제 잔액과 평가액은 금융사 앱에서 확인하세요."
                : "한 달 넘게 확인하지 않은 금액이 \(total.stale)개 있어요. 금융사 앱에서 확인하고 고쳐 주세요.")
                .textStyle(.note, total.stale == 0 ? Palette.muted : Palette.amber)
                .padding(.vertical, 8)
            Button { router.tab = .assistant } label: {
                LineItem(title: "AI에게 묻기", note: "적어 둔 기록으로 답변", mark: Icon.chat.rawValue)
            }
            .buttonStyle(.press)
        }
    }
}

// MARK: 라이선스

/// 앱에 넣은 글꼴, 아이콘, 라이브러리의 라이선스. 전문은 안드로이드와 같은 파일을 쓴다.
private struct LicenseList: View {
    var body: some View {
        Page(isQuiet: true) {
            Text("LEAP에 포함한 서체, 아이콘과 라이브러리예요. 앱에 나오는 서비스 이름과 상표는 각 회사의 것이고, LEAP과 제휴했다는 뜻이 아니에요.")
                .textStyle(.note, Palette.muted)
            VStack(spacing: 0) {
                link("Pretendard", "서체 · SIL Open Font License 1.1")
                link("Lucide", "아이콘 · ISC License")
                link("Apache", "Kotlin · Apache License 2.0")
            }
        }
        .barTitle("오픈소스 라이선스")
    }

    private func link(_ name: String, _ note: String) -> some View {
        NavigationLink(value: Screen.license(name)) { LineItem(title: name == "Apache" ? "Kotlin" : name, note: note) }
            .buttonStyle(.press)
    }
}

private struct LicenseText: View {
    let name: String

    var body: some View {
        Page(isQuiet: true) {
            Text(text)
                .textStyle(.caption)
                .textSelection(.enabled)
        }
        .barTitle(name == "Apache" ? "Kotlin" : name)
    }

    private var text: String {
        Bundle.main.url(forResource: "\(name)-LICENSE", withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
    }
}
