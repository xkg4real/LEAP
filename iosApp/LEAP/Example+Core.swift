import Shared

/// 내 기록 없이 둘러보는 예시.
struct ExampleRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let note: String
}

/// 예시 구독의 상세. 결제 내역은 지어낸 것이다.
struct ExampleSubscription: Equatable, Sendable {
    let title: String
    let mark: String
    let price: String
    /// 매월 며칠에 나가고, 이번 달에 결제했는지.
    let note: String
    /// 최근 세 번의 결제.
    let charges: [NamedAmount]
}

/// 예시 고정비의 상세. 지난달 금액은 예시에만 있다.
struct ExampleBill: Equatable, Sendable {
    struct Month: Identifiable, Equatable, Sendable {
        /// "12월".
        let id: String
        let date: String
        let isPaid: Bool
        let amount: Won
    }

    let title: String
    let mark: String
    let previous: Month
    let current: Month
    /// 자동이체로 나가는 은행.
    let bank: String?

    var change: Int64 { current.amount.amount - previous.amount.amount }
    var changeNote: String {
        if change == 0 { "지난달과 같아요" } else { "지난달보다 \(Won(abs(change)).text) \(change > 0 ? "늘었어요" : "줄었어요")" }
    }
}

/// 예시에서 신청해 보는 혜택. 실제로 있는 지원 제도가 아니다.
enum ExampleBenefit {
    static let id = "transit"
    static let title = "대중교통비 지원"
    static let documents = ["이용 내역서", "주소 확인서", "본인 명의 통장 사본"]
}

extension LedgerModel {
    /// 결제 알림을 읽어야 볼 수 있는 예시는 그 기능을 만든 뒤에 넣는다.
    static let examples = Scenario.entries.filter { !$0.detected }.map { ExampleRow(id: $0.name, title: $0.label, note: $0.detail) }
    /// 처음 둘러볼 때 골라 두는 예시.
    static let firstExample = Scenario.normal.name
    /// 예시의 오늘. 어느 날 열어도 같은 내용이 보인다.
    static let exampleDay = Examples.shared.today

    static func example(_ name: String) -> Ledger? {
        Scenario.entries.first { $0.name == name && !$0.detected }.map { Examples.shared.ledger(scenario: $0) }
    }

    /// "12월 20일".
    var todayText: String { DateTextKt.shortDate(day: today, today: today) }

    // MARK: 예시의 상세

    /// 이번 달에 나가는 예시 구독. 내 기록에는 실제 결제 내역이 없으므로 만들지 않는다.
    func exampleSubscription(_ id: String) -> ExampleSubscription? {
        guard isExample else { return nil }
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        guard let item = MonthSchedule(expenses: ledger.expenses, today: date).billed.first(where: { $0.id == id && !$0.fixed }) else { return nil }
        let isPaid = item.day <= date.dayOfMonth
        return ExampleSubscription(
            title: item.name, mark: item.id, price: item.price,
            note: "매월 \(item.day)일 · \(isPaid ? "이번 달 결제 완료" : "이번 달 결제 예정")",
            charges: (0..<3).map { (back: Int64) in
                let title = "\(month.minusMonths(count: back + (isPaid ? 0 : 1)).monthValue)월 \(item.day)일"
                return NamedAmount(id: title, title: title, price: item.price)
            }
        )
    }

    func exampleBill(_ id: String) -> ExampleBill? {
        guard isExample, let item = ledger.expenses.first(where: { $0.id == id && $0.fixed }) else { return nil }
        func bill(_ month: YearMonth, _ amount: Int64, isPaid: Bool) -> ExampleBill.Month {
            ExampleBill.Month(id: "\(month.monthValue)월", date: "\(month.monthValue)월 \(item.day)일", isPaid: isPaid, amount: Won(amount))
        }
        return ExampleBill(
            title: item.title, mark: item.service,
            previous: bill(month.minusMonths(count: 1), item.previous, isPaid: true),
            current: bill(month, item.amount, isPaid: item.day <= LocalDate.companion.ofEpochDay(epochDay: today).dayOfMonth),
            bank: item.autoDebit?.label
        )
    }

    // MARK: 예시의 혜택

    var readyDocuments: Int { ExampleBenefit.documents.count(where: documents.contains) }

    func setDocument(_ name: String, _ isReady: Bool) {
        guard documents.contains(name) != isReady else { return }
        if isReady { documents.insert(name) } else { documents.remove(name) }
        record(isReady ? "\(name) 준비 완료" : "\(name) 준비 표시 해제")
    }

    func apply(_ applies: Bool) {
        guard hasApplied != applies else { return }
        hasApplied = applies
        record(applies ? "혜택 신청 체험 완료" : "혜택 신청 체험 취소")
    }
}
