import Observation
import Shared

/// LEAP AI와 나눈 대화. 파일에 저장하지 않고 앱이 켜져 있는 동안만 둔다.
@MainActor
@Observable
final class Conversation {
    struct Turn: Identifiable, Equatable, Sendable {
        let id: Int
        let question: String
        let title: String
        let detail: String
        /// 재결제 문의 초안.
        let draft: String?
        let action: Action?
        let related: [String]
    }

    /// 답에서 열 수 있는 화면. 답은 기록을 바꾸지 않는다.
    enum Action: Equatable, Sendable {
        case guide(String), record(String)
        case cancellations, services, month, addExpense, expenses, plans, assets
    }

    private(set) var turns: [Turn] = []
    /// "언제야?"처럼 이어 묻는 말의 대상.
    @ObservationIgnored private var topic: Topic?

    func ask(_ question: String, _ model: LedgerModel) {
        let answer = model.assistant().ask(question: question, previous: topic)
        topic = answer.topic
        turns.append(Turn(
            id: turns.count, question: question, title: answer.title, detail: answer.detail, draft: answer.draft,
            action: Action(answer), related: answer.related
        ))
    }

    func clear() {
        turns = []
        topic = nil
    }
}

extension Conversation.Action {
    fileprivate init?(_ answer: LedgerAnswer) {
        guard let screen = answer.screen else { return nil }
        switch screen {
        case .guide:
            guard let service = answer.target else { return nil }
            self = .guide(service)
        case .record:
            guard let record = answer.target else { return nil }
            self = .record(record)
        case .records: self = .cancellations
        case .services: self = .services
        case .month: self = .month
        case .addExpense: self = .addExpense
        case .expenses: self = .expenses
        case .plans: self = .plans
        case .assets: self = .assets
        default: return nil
        }
    }
}
