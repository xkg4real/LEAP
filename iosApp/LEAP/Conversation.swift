import Observation
import Shared

/// LEAP AI와 나눈 대화 하나. 파일에 저장하지 않는다.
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
        /// 이번 달 자금 계획을 물었을 때의 계산.
        let plan: PlanValues?
        let action: Action?
        /// 화면을 여는 단추에 적는 말.
        let actionTitle: String
        let relatedTitle: String
        let related: [String]
    }

    /// 답에서 열 수 있는 화면. 답은 기록을 바꾸지 않는다.
    enum Action: Equatable, Sendable {
        case guide(String), record(String)
        case records, services, month, addExpense, subscriptions, fixed, bank, assets, goals
        /// 이미 있는 점검.
        case task(String)
        /// 새 점검. 목표에서 물었으면 그 목표에 연결한다.
        case newTask(goal: String?)
    }

    private(set) var turns: [Turn] = []
    /// "언제야?"처럼 이어 묻는 말의 대상.
    @ObservationIgnored private var topic: Topic?
    @ObservationIgnored private var count = 0

    func ask(_ question: String, _ model: LedgerModel, scope: String = "") {
        let answer = model.assistant(scope: scope).ask(question: question, previous: topic)
        topic = answer.topic
        count += 1
        turns.append(Turn(
            id: count, question: question, title: answer.title, detail: answer.detail, draft: answer.draft?.original,
            plan: answer.plan.map { PlanValues($0) }, action: Action(answer), actionTitle: answer.linkLabel ?? "",
            relatedTitle: answer.relatedTitle, related: answer.related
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
        case .records: self = .records
        case .services: self = .services
        case .month: self = .month
        case .addExpense: self = .addExpense
        case .subscriptions: self = .subscriptions
        case .fixed: self = .fixed
        case .plans: self = .bank
        case .assets: self = .assets
        case .goals: self = .goals
        case .task:
            guard let task = answer.target else { return nil }
            self = .task(task)
        case .newTask: self = .newTask(goal: answer.target)
        default: return nil
        }
    }
}
