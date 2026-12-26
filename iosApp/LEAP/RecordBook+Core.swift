import Foundation
import Shared

extension RecordBook {
    /// 공용 코어가 계산한 값을 화면이 보는 값으로 옮긴다. 금액과 날짜의 규칙은 여기에 두지 않는다.
    init(_ ledger: Ledger, today: Int64, isExample: Bool = false) {
        self.init()
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        let schedule = MonthSchedule(expenses: ledger.expenses, today: date)
        // 예시에서는 오늘 날짜의 결제도 끝난 것으로 본다.
        func isPast(_ item: Shared.Expense) -> Bool { isExample ? item.day <= date.dayOfMonth : item.day < date.dayOfMonth }
        let left = schedule.billed.filter { !isPast($0) }
        month = Month(
            number: Int(date.monthValue),
            day: Int(date.dayOfMonth),
            count: schedule.billed.count,
            total: Won(schedule.total),
            foreign: schedule.foreign.isEmpty ? nil : CurrencyKt.text(schedule.foreign),
            past: Won(schedule.billed.filter(isPast)),
            rest: Won(left),
            subscriptions: Won(schedule.billed.filter { !$0.fixed }),
            fixed: Won(schedule.billed.filter(\.fixed)),
            average: schedule.active.contains { $0.every > 1 } ? CurrencyKt.text(ExpenseKt.monthlyAverage(schedule.active)) : nil
        )

        let billed = Dictionary(uniqueKeysWithValues: schedule.billed.map { ($0.id, $0.day) })
        let absent = Set(schedule.absent.map { $0.id })
        expenses = ledger.expenses.map { item in
            let day = billed[item.id].map { $0 == date.dayOfMonth ? "오늘" : "\($0)일" }
            let group: ExpenseRow.Group = if day != nil {
                item.fixed ? .fixed : .subscription
            } else if absent.contains(item.id) {
                .notThisMonth
            } else {
                .excluded
            }
            let note = switch group {
            case .notThisMonth: item.absence(today: today)
            case .excluded: item.exclusion ?? ""
            // 몇 달에 한 번 내거나 이번 달까지만 내는 항목이면 그 사실을 함께 보여 준다.
            case .subscription, .fixed:
                [item.fixed ? "고정비" : "구독료", item.every > 1 ? ExpenseKt.cycleName(every: item.every) : nil, item.exclusion]
                    .compactMap(\.self).joined(separator: " · ")
            }
            return ExpenseRow(
                id: item.id, title: item.title, price: item.included ? nil : item.price,
                note: note, group: group, day: day, isPast: schedule.billed.contains { $0.id == item.id && isPast($0) }, mark: item.service,
                isFixed: item.fixed
            )
        }
        let rows = Dictionary(uniqueKeysWithValues: expenses.map { ($0.id, $0) })
        upcoming = left.sorted { $0.day < $1.day }.compactMap { rows[$0.id] }
        passed = schedule.billed.filter(isPast).sorted { $0.day > $1.day }.compactMap { rows[$0.id] }

        func isChecked(_ plan: BankPlan) -> Bool { plan.checkedMonth == String(describing: schedule.month) }
        plans = ledger.bankPlans.map { PlanRow($0, isChecked: isChecked($0)) }
        planTotal = PlanTotal(
            left: ledger.bankPlans.count { !isChecked($0) },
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
        goals = GoalBook(ledger, today: today)
        spaces = SpaceBook(ledger, today: today)
        board = TodayBook(ledger, today: today, isExample: isExample)
        hasReminder = TodayBoardKt.hasReminder(ledger, today: date, demo: isExample)
    }
}

extension PlanRow {
    init(_ plan: BankPlan, isChecked: Bool) {
        let isIncome = plan.kind == .salary || plan.kind == .deposit
        self.init(
            id: plan.id, title: plan.label,
            price: isIncome ? "+" + Currency.krw.format(amount: plan.amount) : Currency.krw.format(amount: -plan.amount),
            note: ["매월 \(plan.day)일", plan.label == plan.kind.title ? nil : plan.kind.title, isChecked ? "확인 완료" : nil]
                .compactMap(\.self).joined(separator: " · "),
            isChecked: isChecked, mark: plan.kind.mark
        )
    }
}

extension AssetRow {
    init(_ item: Holding, today: Int64) {
        self.init(
            id: item.id, name: item.name, price: Currency.krw.format(amount: item.kind.debt ? -item.amount : item.amount),
            note: item.summary(today: today), mark: item.kind.mark
        )
    }
}

extension Won {
    init(_ amount: Int64) { self.init(amount: amount, text: Currency.krw.format(amount: amount)) }
    /// 외화를 뺀 원화의 합계.
    init(_ expenses: [Shared.Expense]) { self.init(ExpenseKt.wonTotal(expenses)) }
}

extension BankKind {
    var mark: String {
        switch self {
        case .salary, .deposit: "salary"
        case .savings: "savings"
        default: "bank"
        }
    }
}

extension AssetKind {
    var mark: String {
        switch self {
        case .deposit, .savings: "savings"
        case .invest: "goal"
        case .loan: "receipt"
        case .other: "folder"
        default: "bank"
        }
    }
}

extension AssetTotal {
    fileprivate init(_ holdings: [Holding], month: YearMonth, today: Int64) {
        let overview = HoldingKt.overview(holdings, month: month)
        let owed = holdings.filter(\.kind.debt).reduce(0) { $0 + $1.amount }
        let owned = holdings.filter { !$0.kind.debt }.reduce(0) { $0 + $1.amount }
        let totals = HoldingKt.months(holdings, month: month, count: 6).compactMap { pair in
            pair.first.flatMap { month in pair.second.map { (month: month, amount: $0.int64Value) } }
        }
        self.init(
            title: overview.title, amount: overview.amount, change: overview.change,
            added: overview.change == nil ? 0 : Int(HoldingKt.change(holdings, month: month)?.added ?? 0),
            sides: owed == 0 ? [] : [
                NamedAmount(id: "owned", title: "자산 합계", price: Won(owned).text), NamedAmount(id: "owed", title: "대출", price: Won(-owed).text),
            ],
            parts: HoldingKt.shares(holdings).map {
                AssetPart(id: $0.kind.name, title: $0.kind.label, amount: $0.amount, price: Won($0.amount).text, share: $0.share, color: Int($0.kind.ordinal))
            },
            months: totals.enumerated().map { index, total in
                let before = index > 0 && totals[index - 1].month == total.month.minusMonths(count: 1) ? totals[index - 1].amount : nil
                let change = before.map { " · 전달보다 " + (total.amount > $0 ? "+" : "") + Won(total.amount - $0).text } ?? ""
                return MonthTotal(
                    id: String(describing: total.month), title: "\(total.month.monthValue)월", amount: total.amount, price: Won(total.amount).text,
                    note: "\(total.month.monthValue)월 \(index == totals.count - 1 ? "현재" : "말")\(change)"
                )
            },
            stale: holdings.count { $0.stale(today: today) }
        )
    }
}

extension Shared.Expense {
    /// 합계에서 빠지는 달. 빼지 않았으면 `nil`이다.
    var exclusion: String? {
        excludedFrom.map { "\($0.year)년 \($0.monthValue)월부터 합계에서 빼요." }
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
            note: "\(record.channel.label) · 결제 예정일 \(DateTextKt.shortDate(day: record.dueDay, today: today))",
            requested: DateTextKt.fullDate(day: record.requestedDay),
            due: DateTextKt.fullDate(day: record.dueDay),
            checked: record.checkedDay.map { DateTextKt.fullDate(day: $0.int64Value) },
            inquiry: record.outcome == .charged ? record.inquiry { DateTextKt.fullDate(day: $0.int64Value) } : nil,
            expenses: expenses.filter { !$0.fixed && $0.service == record.serviceId }.map {
                Expense(id: $0.id, title: $0.title, note: $0.included ? $0.cycle : "\($0.cycle) · \($0.price)", exclusion: $0.exclusion)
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

extension CancelService {
    static let all = CatalogKt.subscriptionServices.map(CancelService.init)
    /// 해지 페이지를 바로 열 수 있는 서비스. 첫 화면에서 먼저 권한다.
    static let withLink = all.filter { service in service.routes.contains { $0.id == BillingChannel.web.name && $0.link != nil } }

    fileprivate init(_ service: SubscriptionService) {
        self.init(id: service.id, name: service.name, routes: service.routes.map(CancelRoute.init))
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
