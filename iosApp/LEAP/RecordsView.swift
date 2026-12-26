import SwiftUI

/// 적은 기록을 종류별로 찾아가는 탭.
struct RecordsView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        @Bindable var router = router
        let book = model.book
        NavigationStack(path: $router.path) {
            List {
                Section {
                    IndexRow(.expenses, "정기지출", "creditcard", book.expenses.isEmpty ? nil : "\(book.expenses.count)건 · 이번 달 \(book.month.total)")
                    IndexRow(.cancellations, "해지 기록", "xmark.circle", book.records.isEmpty ? nil : "\(book.records.count)건")
                    IndexRow(.plans, "입출금 일정", "arrow.left.arrow.right", book.plans.isEmpty ? nil : "\(book.plans.count)건")
                    IndexRow(.assets, "자산", "banknote", book.assets.isEmpty ? nil : "\(book.assetTotal.title) \(book.assetTotal.amount)")
                } footer: {
                    Text(Notice.storage)
                }
            }
            .navigationTitle("기록")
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
                }
            }
        }
    }
}

private struct IndexRow: View {
    let screen: Screen
    let title: String
    let symbol: String
    let note: String?

    init(_ screen: Screen, _ title: String, _ symbol: String, _ note: String?) {
        self.screen = screen
        self.title = title
        self.symbol = symbol
        self.note = note
    }

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        NavigationLink(value: screen) {
            // 아주 큰 글자에서는 긴 설명이 아이콘 밑으로 흘러 글자만 보여 준다.
            if typeSize.isAccessibilitySize {
                ValueRow(title: title, note: note ?? "아직 없음")
            } else {
                Label {
                    ValueRow(title: title, note: note ?? "아직 없음")
                } icon: {
                    Image(systemName: symbol)
                }
            }
        }
    }
}

struct ExpenseList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let rows = model.book.expenses
        List {
            ForEach(ExpenseRow.Group.allCases, id: \.self) { group in
                let items = rows.filter { $0.group == group }
                if !items.isEmpty {
                    Section(group.title) {
                        ForEach(items) { row in
                            Button { router.sheet = .expense(row.id) } label: {
                                ValueRow(title: row.title, note: row.note, value: row.price)
                            }
                        }
                    }
                }
            }
        }
        .overlay {
            if rows.isEmpty {
                ContentUnavailableView {
                    Label("등록한 정기지출이 없어요", systemImage: "creditcard")
                } description: {
                    Text("구독료와 통신비, 월세처럼 되풀이해 나가는 돈을 적어 두세요.")
                } actions: {
                    Button("정기지출 추가") { router.sheet = .expense(nil) }
                        .buttonStyle(.borderedProminent)
                }
            }
        }
        .navigationTitle("정기지출")
        .toolbar {
            ToolbarItem(placement: .primaryAction) { AddButton(title: "정기지출 추가", sheet: .expense(nil)) }
        }
    }
}

struct PlanList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let rows = model.book.plans
        List {
            if !rows.isEmpty {
                Section {
                    ForEach(rows) { PlanButton(plan: $0) }
                } footer: {
                    Text("직접 적은 예정일과 금액이에요. 실제 거래는 은행 앱에서 확인하세요.")
                }
            }
        }
        .overlay {
            if rows.isEmpty {
                ContentUnavailableView {
                    Label("등록한 입출금 일정이 없어요", systemImage: "arrow.left.arrow.right")
                } description: {
                    Text("월급날과 적금 납입일을 적으면 이번 달에 남는 돈을 계산할 수 있어요.")
                } actions: {
                    Button("입출금 일정 추가") { router.sheet = .plan(nil) }
                        .buttonStyle(.borderedProminent)
                }
            }
        }
        .navigationTitle("입출금 일정")
        .toolbar {
            ToolbarItem(placement: .primaryAction) { AddButton(title: "입출금 일정 추가", sheet: .plan(nil)) }
        }
    }
}

struct AssetList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        List {
            if !book.assets.isEmpty {
                Section {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(book.assetTotal.title)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                        Text(book.assetTotal.amount)
                            .font(.title.bold())
                            .monospacedDigit()
                            .lineLimit(1)
                            .minimumScaleFactor(0.6)
                        if let change = book.assetTotal.change {
                            Text(change)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }
                    .padding(.vertical, 4)
                    .accessibilityElement(children: .combine)
                }
                Section {
                    ForEach(book.assets) { row in
                        Button { router.sheet = .asset(row.id) } label: {
                            ValueRow(title: row.name, note: row.note, value: row.price)
                        }
                    }
                } footer: {
                    Text("직접 적은 금액이에요. 실제 잔액과 평가액은 금융사 앱에서 확인하세요.")
                }
            }
        }
        .overlay {
            if book.assets.isEmpty {
                ContentUnavailableView {
                    Label("적은 자산이 없어요", systemImage: "banknote")
                } description: {
                    Text("금융사 앱에서 본 금액을 적으면 합계와 달마다 달라진 금액을 보여 드려요. 계좌를 연결하지 않아요.")
                } actions: {
                    Button("자산 추가") { router.sheet = .asset(nil) }
                        .buttonStyle(.borderedProminent)
                }
            }
        }
        .navigationTitle("자산")
        .toolbar {
            ToolbarItem(placement: .primaryAction) { AddButton(title: "자산 추가", sheet: .asset(nil)) }
        }
    }
}

struct AddButton: View {
    let title: String
    let sheet: Sheet

    @Environment(Router.self) private var router

    var body: some View {
        Button(title, systemImage: "plus") { router.sheet = sheet }
    }
}
