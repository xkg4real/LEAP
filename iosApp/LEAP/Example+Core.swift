import Shared

/// 내 기록 없이 둘러보는 예시.
struct ExampleRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let note: String
}

extension LedgerModel {
    /// 결제 알림을 읽어야 볼 수 있는 예시는 그 기능을 만든 뒤에 넣는다.
    static let examples = Scenario.entries.filter { !$0.detected }.map { ExampleRow(id: $0.name, title: $0.label, note: $0.detail) }
    /// 예시의 오늘. 어느 날 열어도 같은 내용이 보인다.
    static let exampleDay = Examples.shared.today

    static func example(_ name: String) -> Ledger? {
        Scenario.entries.first { $0.name == name && !$0.detected }.map { Examples.shared.ledger(scenario: $0) }
    }
}
