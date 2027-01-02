import Foundation
import Shared

/// Kotlin 객체를 화면에 보관하지 않는다. 승인한 규칙과 이력은 원장과 분리한다.
struct RuleBoard {
    struct Item: Identifiable {
        let id: String
        let title: String
        let detail: String
        fileprivate let source: UUID
    }

    struct Suggestion {
        let text: String
        let reason: String
    }

    struct Draft {
        fileprivate let id = UUID()
        let text: String
        let message: String
        let canAdd: Bool
        fileprivate let source: UUID

        func belongs(to board: RuleBoard) -> Bool { source == board.revision }
    }

    enum Change {
        case add(Draft)
        case remove(Item)
    }

    /// 이 화면에서 본 목록에 대한 확인만 허용한다. 다른 창·복원 전 화면의 동의는 가져오지 않는다.
    let revision = UUID()
    private(set) var raw = ""
    private(set) var items: [Item] = []
    private(set) var history: [String] = []
    private(set) var suggestions: [Suggestion] = []
    private(set) var payday = ""
    var error = ""

    static var examples: [String] { MoneyRules.shared.examples }
    static let maxInput = 160

    static func recognizes(_ text: String) -> Bool {
        MoneyRules.shared.preview(raw: "", text: text).canAdd
    }

    static func canSuggest(_ text: String) -> Bool {
        !text.isEmpty && text.utf16.count <= maxInput && !recognizes(text)
            && !ConversationKt.holdsSecret(asked: text, topic: nil)
    }

    init() {}

    init(raw: String, ledger: Ledger, today: Int64) {
        let report = MoneyRules.shared.evaluate(raw: raw, ledger: ledger, today: today)
        self.raw = report.raw
        error = report.error
        guard error.isEmpty else { return }
        let source = revision
        items = report.rules.map { Item(id: $0.id, title: $0.title, detail: $0.detail, source: source) }
        history = report.history
        suggestions = report.suggestions.map { Suggestion(text: $0.text, reason: $0.reason) }
        payday = PaydayPlanner.shared.review(ledger: ledger, today: today, living: 0, delay: 0).summary
    }

    func preview(_ text: String) -> Draft {
        let result = MoneyRules.shared.preview(raw: raw, text: text)
        return Draft(text: text, message: result.message, canAdd: result.canAdd && error.isEmpty, source: revision)
    }

    /// 저장 도중 다시 검토한 조건은 같은 문장이라도 새 초안이다. 최신 규칙과 대조하고 추가하려면 다시 승인을 받는다.
    func afterSaving(_ change: Change, input: String, draft: Draft?) -> (input: String, draft: Draft?) {
        guard let draft, draft.text == input else { return (input, nil) }
        if case .add(let saved) = change, saved.id == draft.id { return ("", nil) }
        return (input, preview(input))
    }

    /// 입력과 확인 이후에 상태가 달라지거나 같은 규칙이 생기면 다시 검토해야 한다.
    func applying(_ change: Change) -> String? {
        guard error.isEmpty else { return nil }
        let next: String
        switch change {
        case .add(let draft):
            guard draft.belongs(to: self), draft.canAdd, preview(draft.text).canAdd else { return nil }
            next = MoneyRules.shared.approve(raw: raw, text: draft.text)
        case .remove(let item):
            guard item.source == revision, items.contains(where: { $0.id == item.id && $0.title == item.title }) else { return nil }
            next = MoneyRules.shared.remove(raw: raw, id: item.id)
        }
        return next == raw ? nil : next
    }
}
