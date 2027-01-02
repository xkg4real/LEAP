import Foundation
import Shared

extension RecordBook {
    /// 공용 코어가 계산한 값을 화면이 보는 값으로 옮긴다. 금액과 날짜의 규칙은 여기에 두지 않는다.
    init(_ ledger: Ledger, today: Int64, isExample: Bool = false) {
        self.init()
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        let schedule = MonthSchedule(expenses: ledger.expenses, today: date)
        func isPast(_ item: Shared.Expense) -> Bool { item.past(today: date, demo: isExample) }
        let left = schedule.billed.filter { !isPast($0) }
        month = Month(
            number: Int(date.monthValue),
            day: Int(date.dayOfMonth),
            count: schedule.billed.count,
            total: Won(schedule.total),
            foreign: Self.foreign(schedule.billed),
            past: Won(schedule.billed.filter(isPast)),
            rest: Won(left),
            subscriptions: Won(schedule.billed.filter { !$0.fixed }),
            fixed: Won(schedule.billed.filter(\.fixed)),
            average: Self.average(schedule.active)
        )

        let billed = Dictionary(uniqueKeysWithValues: schedule.billed.map { ($0.id, $0.day) })
        let unbilled = Set(schedule.absent.map { $0.id })
        expenses = ledger.expenses.map { item in
            let day = billed[item.id].map { "\($0)일" }
            let group: ExpenseRow.Group = if day != nil {
                item.fixed ? .fixed : .subscription
            } else if unbilled.contains(item.id) {
                .notThisMonth
            } else {
                .excluded
            }
            let note = switch group {
            case .notThisMonth: item.absence(today: today)
            case .excluded: ""
            // 자동이체 은행은 예시에만 적혀 있다.
            case .subscription, .fixed:
                [item.autoDebit.map { "\($0.label) 자동이체" } ?? (item.fixed ? "고정비" : "구독료"), item.label]
                    .filter { !$0.isEmpty }.joined(separator: " · ")
            }
            return ExpenseRow(
                id: item.id, title: item.title, name: item.name, price: item.included ? nil : item.price,
                note: note, group: group, day: day, isPast: schedule.billed.contains { $0.id == item.id && isPast($0) },
                mark: item.mark,
                isFixed: item.fixed
            )
        }
        let rows = Dictionary(uniqueKeysWithValues: expenses.map { ($0.id, $0) })
        upcoming = left.sorted { $0.day < $1.day }.compactMap { rows[$0.id] }
        passed = schedule.billed.filter(isPast).sorted { $0.day > $1.day }.compactMap { rows[$0.id] }
        absent = schedule.absent
            .map { (id: $0.id, next: $0.nextCharge(from: date)?.toEpochDay() ?? .max) }
            .sorted { $0.next < $1.next }.compactMap { rows[$0.id] }

        func category(isFixed: Bool, note: (Shared.Expense) -> String) -> Category {
            let items = schedule.billed.filter { $0.fixed == isFixed }.sorted { $0.day < $1.day }
            return Category(
                rows: items.compactMap { item in
                    guard var row = rows[item.id] else { return nil }
                    row.note = note(item)
                    return row
                },
                foreign: Self.foreign(items),
                rest: CurrencyKt.text(ExpenseKt.sums(items.filter { !isPast($0) })),
                average: Self.average(items + schedule.absent.filter { $0.fixed == isFixed })
            )
        }
        subscriptions = category(isFixed: false) { item in
            "\(date.monthValue)월 \(item.day)일 · \(item.status(today: date, demo: isExample))"
        }
        bills = category(isFixed: true) { $0.billNote(today: date, demo: isExample) }
        if isExample { billTrend = BillTrend(schedule.billed.filter(\.fixed), on: date) }

        plans = ledger.bankPlans.map { BankPlanRow($0, on: date) }
        planTotal = PlanTotal(
            left: ledger.bankPlans.count { !$0.confirmed(month: schedule.month) },
            sums: BankKind.entries.compactMap { kind in
                let plans = ledger.bankPlans.filter { $0.kind == kind }
                return plans.isEmpty ? nil : NamedAmount(id: kind.name, title: kind.title, price: Won(plans.reduce(0) { $0 + $1.amount }).text)
            }
        )
        assets = ledger.holdings.map { AssetRow($0, today: today) }
        assetTotal = AssetTotal(ledger.holdings, month: schedule.month, today: today)
        records = FollowUpKt.forReview(ledger.records, today: today).map { record in
            RecordRow(record, expenses: ledger.expenses, today: today)
        }
        let open = Set(RecordTextKt.reviewing(ledger, linked: []).map(\.id))
        reviewing = records.filter { open.contains($0.id) }
        reviewed = records.filter { !open.contains($0.id) }
        goals = GoalBook(ledger, today: today)
        spaces = SpaceBook(ledger, today: today)
        board = TodayBook(ledger, today: today, isExample: isExample)
        hasReminder = TodayBoardKt.hasReminder(ledger, today: date, demo: isExample)
        fillsToday = TodayBoardKt.fillsToday(ledger, today: date)
    }

    private static func foreign(_ expenses: [Shared.Expense]) -> String? {
        let sums = ExpenseKt.foreign(expenses)
        return sums.isEmpty ? nil : CurrencyKt.text(sums)
    }

    private static func average(_ expenses: [Shared.Expense]) -> String? {
        expenses.contains { $0.every > 1 } ? CurrencyKt.text(ExpenseKt.monthlyAverage(expenses)) : nil
    }
}

extension BillTrend {
    /// 외화 고정비는 원화 추이에 섞지 않는다.
    fileprivate init?(_ expenses: [Shared.Expense], on date: LocalDate) {
        let bills = expenses.filter { $0.currency == .krw }.sorted { $0.day < $1.day }
        guard !bills.isEmpty else { return nil }
        let before = bills.reduce(0) { $0 + $1.previous }
        let total = ExpenseKt.wonTotal(bills)
        self.init(
            steps: bills.map { Step(day: Int($0.day), amount: $0.amount, before: $0.previous) },
            day: Int(date.dayOfMonth), days: Int(date.lengthOfMonth()),
            month: Int(date.monthValue), lastMonth: Int(YearMonth.companion.from(date: date).minusMonths(count: 1).monthValue),
            before: Won(before), paid: Won(bills.filter { $0.day <= date.dayOfMonth }), left: Won(bills.filter { $0.day > date.dayOfMonth }),
            growth: total - before,
            change: ExpenseKt.monthChange(amount: total, previous: before)
        )
    }
}

extension BankPlanRow {
    fileprivate init(_ plan: BankPlan, on date: LocalDate) {
        let month = YearMonth.companion.from(date: date)
        self.init(
            id: plan.id, title: plan.label, price: Won(plan.amount).text,
            note: "\(plan.on(month: month))일 · \(plan.kind.title) · \(plan.status(today: date))",
            isChecked: plan.confirmed(month: month), mark: plan.kind.icon
        )
    }
}

extension AssetRow {
    init(_ item: Holding, today: Int64) {
        // 만기까지 적은 설명은 한 줄에 들어가지 않는다. 날짜 가운데에서 꺾이지 않게 줄을 바꾼다.
        var parts = item.summary(today: today).components(separatedBy: " · ")
        let checked = parts.count > 2 ? parts.removeLast() : nil
        self.init(
            id: item.id, name: item.name, price: Currency.krw.format(amount: item.kind.debt ? -item.amount : item.amount),
            note: [parts.joined(separator: " · "), checked].compactMap(\.self).joined(separator: "\n"),
            mark: item.kind.icon, isClosed: item.amount == 0
        )
    }
}

extension Won {
    init(_ amount: Int64) { self.init(amount: amount, text: Currency.krw.format(amount: amount)) }
    /// 외화를 뺀 원화의 합계.
    init(_ expenses: [Shared.Expense]) { self.init(ExpenseKt.wonTotal(expenses)) }

    /// 달라진 금액. 늘었으면 +, 줄었으면 −를 붙인다.
    static func signed(_ amount: Int64) -> String { HoldingKt.signedWon(amount: amount) }
}

extension AssetTotal {
    fileprivate init(_ holdings: [Holding], month: YearMonth, today: Int64) {
        let overview = HoldingKt.overview(holdings, month: month)
        let change = HoldingKt.change(holdings, month: month)
        let owed = holdings.filter(\.kind.debt).reduce(0) { $0 + $1.amount }
        let owned = holdings.filter { !$0.kind.debt }.reduce(0) { $0 + $1.amount }
        let totals = HoldingKt.months(holdings, month: month, count: 6).compactMap { pair in
            pair.first.flatMap { month in pair.second.map { (month: month, amount: $0.int64Value) } }
        }
        self.init(
            title: overview.title, amount: overview.amount,
            change: overview.change,
            added: Int(change?.added ?? 0),
            sides: owed == 0 ? [] : [
                NamedAmount(id: "owned", title: "자산 합계", price: Won(owned).text), NamedAmount(id: "owed", title: "대출", price: Won(-owed).text),
            ],
            parts: HoldingKt.shares(holdings).map {
                AssetPart(id: $0.kind.name, title: $0.kind.label, amount: $0.amount, price: Won($0.amount).text, share: $0.share, color: Int($0.kind.ordinal))
            },
            months: totals.enumerated().map { index, total in
                let before = index > 0 && totals[index - 1].month == total.month.minusMonths(count: 1) ? totals[index - 1].amount : nil
                let change = before.map { " · 전달보다 \(Won.signed(total.amount - $0))" } ?? ""
                return MonthTotal(
                    id: String(describing: total.month), title: "\(total.month.monthValue)월",
                    fullTitle: "\(total.month.year)년 \(total.month.monthValue)월", amount: total.amount, price: Won(total.amount).text,
                    note: "\(total.month.monthValue)월 \(index == totals.count - 1 ? "현재" : "말")\(change)"
                )
            },
            stale: holdings.count { $0.stale(today: today) }
        )
    }
}

extension RecordRow {
    init(_ record: FollowUp, expenses: [Shared.Expense], today: Int64) {
        let service = CancelService(record.service)
        let stage = record.stage(today: today)
        self.init(
            id: record.id,
            service: service,
            channel: service.routes.first { $0.id == record.channel.name } ?? CancelRoute.unknown,
            stage: Stage(stage),
            status: stage.label,
            chip: stage.chip,
            caption: record.caption(today: today),
            requested: DateTextKt.fullDate(day: record.requestedDay),
            due: DateTextKt.fullDate(day: record.dueDay),
            checked: record.checkedDay.map { DateTextKt.fullDate(day: $0.int64Value) },
            reminds: record.remind,
            inquiry: record.outcome == .charged ? record.inquiry { DateTextKt.fullDate(day: $0.int64Value) } : nil,
            refund: record.refund.map {
                Refund(
                    expected: $0.currency.format(amount: $0.expected), confirmed: $0.currency.format(amount: $0.confirmed),
                    remaining: $0.currency.format(amount: $0.remaining), due: DateTextKt.fullDate(day: $0.dueDay)
                )
            },
            expenses: expenses.filter { !$0.fixed && $0.service == record.serviceId }.map {
                Expense(id: $0.id, title: $0.title, note: $0.included ? $0.cycle : "\($0.cycle) · \($0.price)", exclusion: $0.excludedFrom.map { "\($0.year)년 \($0.monthValue)월부터 합계와 알림에서 제외돼요." })
            }
        )
    }
}

extension RecordRow.Stage {
    init(_ stage: Shared.Stage) {
        self = switch stage {
        case .due: .due
        case .charged: .charged
        case .noCharge: .noCharge
        case .resolved: .resolved
        default: .upcoming
        }
    }
}

extension LocalDay {
    /// "2026년 12월 24일"
    static func text(_ day: Int64) -> String { DateTextKt.fullDate(day: day) }
}

extension Mark {
    /// 결제처 앞에 놓는 그림. 이름이 에셋의 이름과 같다.
    static let pictures = Set(PayeeCategoryKt.payeeMarks)
    /// 앱이 정한 종류의 이름과 에셋.
    static let kinds = KindIconsKt.kindPictures

    /// 모르는 이름에는 안드로이드처럼 영수증 그림을 쓴다.
    static func asset(_ name: String) -> String { kinds[name] ?? (pictures.contains(name) ? name : "pay-other") }
}

extension CancelService {
    static let all = CatalogKt.subscriptionServices.map(CancelService.init)
    /// 첫 화면에서 먼저 권할 몇 곳.
    static let quick = CatalogKt.quickServices.map(CancelService.init)

    fileprivate init(_ service: SubscriptionService) {
        self.init(id: service.id, name: service.name, mark: service.mark, routes: service.routes.map(CancelRoute.init))
    }
}

extension CancelRoute {
    fileprivate static let unknown = CancelRoute(id: "", name: "", steps: [], link: nil, linkTitle: "", canRecord: false)

    fileprivate init(_ route: Shared.CancelRoute) {
        // 공용 목록의 고정 주소만 연다. https가 아니면 버튼을 만들지 않는다.
        let link = route.url.flatMap(URL.init(string:)).flatMap { $0.scheme == "https" ? $0 : nil }
        self.init(
            id: route.channel.name, name: route.channel.label, steps: route.steps,
            link: link, linkTitle: route.linkLabel, canRecord: route.channel != .unknown
        )
    }
}
