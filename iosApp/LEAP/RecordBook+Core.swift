import Foundation
import Shared

extension RecordBook {
    /// 공용 코어가 계산한 값을 화면이 보는 값으로 옮긴다. 금액과 날짜의 규칙은 여기에 두지 않는다.
    init(_ ledger: Ledger, today: Int64) {
        self.init()
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        let schedule = MonthSchedule(expenses: ledger.expenses, today: date)
        let left = schedule.billed.filter { $0.day >= date.dayOfMonth }
        month = Month(
            number: Int(date.monthValue),
            total: Currency.krw.format(amount: schedule.total),
            foreign: schedule.foreign.isEmpty ? nil : CurrencyKt.text(schedule.foreign),
            remaining: CurrencyKt.text(ExpenseKt.sums(left))
        )
        checks = ledger.checks(today: date).map(CheckRow.init)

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
            // 이번 달까지만 내는 항목이면 그 사실을 함께 보여 준다.
            case .subscription, .fixed: [item.cycle, item.exclusion].compactMap(\.self).joined(separator: " · ")
            }
            return ExpenseRow(
                id: item.id, title: item.title, price: item.included ? nil : item.price,
                note: note, group: group, day: day
            )
        }
        let rows = Dictionary(uniqueKeysWithValues: expenses.map { ($0.id, $0) })
        upcoming = left.sorted { $0.day < $1.day }.compactMap { rows[$0.id] }

        plans = ledger.bankPlans.map { plan in
            let isIncome = plan.kind == .salary || plan.kind == .deposit
            return PlanRow(
                id: plan.id, title: plan.label,
                price: isIncome ? "+" + Currency.krw.format(amount: plan.amount) : Currency.krw.format(amount: -plan.amount),
                note: "매월 \(plan.day)일" + (plan.label == plan.kind.title ? "" : " · \(plan.kind.title)"),
                isChecked: plan.checkedMonth == String(describing: schedule.month)
            )
        }
        assets = ledger.holdings.map { item in
            AssetRow(
                id: item.id, name: item.name, price: Currency.krw.format(amount: item.kind.debt ? -item.amount : item.amount),
                note: item.summary(today: today)
            )
        }
        let holdings = HoldingKt.overview(ledger.holdings, month: schedule.month)
        assetTotal = AssetTotal(title: holdings.title, amount: holdings.amount, change: holdings.change)
        records = FollowUpKt.forReview(ledger.records, today: today).map { record in
            RecordRow(record, expenses: ledger.expenses, today: today)
        }
        suggestions = LedgerAssistant(ledger: ledger, today: date).suggestions
    }
}

extension CheckRow {
    fileprivate init(_ check: LedgerCheck) {
        let kind: Kind = switch check.kind {
        case .expense: .expense
        case .asset: .asset
        default: .record
        }
        self.init(kind: kind, recordID: check.id, title: check.title, detail: check.detail)
    }
}

extension Shared.Expense {
    /// 합계에서 빠지는 달. 빼지 않았으면 `nil`이다.
    var exclusion: String? {
        excludedFrom.map { "\($0.year)년 \($0.monthValue)월부터 합계에서 빼요." }
    }
}

extension RecordRow {
    fileprivate init(_ record: FollowUp, expenses: [Shared.Expense], today: Int64) {
        let service = CancelService(record.service)
        let stage = record.stage(today: today)
        self.init(
            id: record.id,
            service: service,
            channel: service.routes.first { $0.id == record.channel.name } ?? CancelRoute.unknown,
            stage: Stage(stage),
            status: stage.label,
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
    fileprivate init(_ stage: Shared.Stage) {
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
