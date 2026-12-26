import Foundation
import Observation
import Shared

/// LEAP AI와 나누는 대화 하나. 파일에 저장하지 않고, 화면을 옮기면 비운다.
@MainActor
@Observable
final class Conversation {
    struct Turn: Identifiable, Equatable, Sendable {
        let id: Int
        let question: String
        let title: String
        let detail: String
        let draft: Draft?
        /// 이번 달 자금 계획을 물었을 때의 계산.
        let plan: PlanValues?
        let action: Action?
        /// 화면을 여는 단추에 적는 말.
        let actionTitle: String
        let relatedTitle: String
        let related: [String]
    }

    /// 재결제 문의 초안. 요청하는 문장만 다르고 서비스 이름과 날짜는 같다.
    struct Draft: Equatable, Sendable {
        let original: String
        let polished: String
    }

    /// 답에서 열 수 있는 화면. 답은 기록을 바꾸지 않는다.
    enum Action: Equatable, Sendable {
        case guide(String), record(String)
        case records, services, month, addExpense, subscriptions, fixed, bank, assets, goals
        /// 이미 있는 점검.
        case task(String)
        /// 새 점검. 목표에서 물었으면 그 목표에 연결한다.
        case addTask(goal: String?)
    }

    /// 대화를 시작할 때 보여 줄 말과 추천 질문.
    struct Welcome: Equatable, Sendable {
        let headline: String
        let title: String
        let asks: [Ask]
    }

    struct Ask: Equatable, Sendable {
        enum Mark: Sendable { case wallet, calendar, chart, check, guide, message }

        let mark: Mark
        let question: String
    }

    /// 앞의 답이 아직 맞는지 견줄 내용.
    private struct Basis: Equatable {
        let ledger: Ledger
        let today: Int64
        let scenario: String?
    }

    static let maxLength = Int(LedgerAssistant.companion.MAX_LENGTH)
    private static let maxTurns = 20

    private(set) var turns: [Turn] = []
    /// 적는 중인 질문.
    var question = "" {
        didSet {
            // 입력란이 같은 글을 다시 넣어도 방금 띄운 안내를 지우지 않는다.
            guard question != oldValue else { return }
            isBlocked = false
            if question.isEmpty { editing = nil }
        }
    }
    /// 지어낸 기록으로 금액을 계산해 본 결과가 맞았다. 아직 점검하지 않았으면 `nil`이다.
    private(set) var isHealthy: Bool?

    /// 방금 보낸 질문에 번호나 이메일이 들어 있어 지웠다.
    private var isBlocked = false
    /// "언제야?"처럼 이어 묻는 말의 대상.
    private var topic: Topic?
    private var assistant: LedgerAssistant?
    /// 답할 범위. 비어 있으면 모든 기록이다.
    @ObservationIgnored private var scope: String
    /// 화면을 열자마자 자금 계획을 묻는다.
    @ObservationIgnored private var opensPlan: Bool
    @ObservationIgnored private var basis: Basis?
    /// 고치고 있는 질문.
    @ObservationIgnored private var editing: Turn.ID?
    /// 질문마다 그때 이어 묻던 주제.
    @ObservationIgnored private var previous: [Turn.ID: Topic] = [:]
    @ObservationIgnored private var count = 0
    @ObservationIgnored private var keepsTopic = false

    /// `scope`는 `Space.key`나 `goal:`로 시작하는 목표의 이름이다.
    init(scope: String = "") {
        opensPlan = scope == LedgerIdeasKt.OPEN_PLAN
        self.scope = opensPlan ? "" : scope
    }

    /// 지금 답하는 범위의 이름.
    var label: String { assistant?.label ?? "" }
    var isScoped: Bool { assistant?.scoped ?? false }
    var welcome: Welcome? { assistant.map { Welcome($0.welcome(topic: topic)) } }

    private var isTooLong: Bool { question.utf16.count > Self.maxLength }
    var canSend: Bool { !question.allSatisfy(\.isWhitespace) && !isTooLong }
    var canClear: Bool { !turns.isEmpty || topic != nil || !question.isEmpty || isBlocked }
    /// 질문을 보낼 수 없거나 보내지 않은 까닭.
    var problem: String? {
        if isTooLong { return "질문은 \(Self.maxLength)자까지 입력할 수 있어요." }
        return isBlocked ? "민감한 정보가 포함될 수 있어 입력을 지웠어요. 번호와 이메일을 빼고 물어보세요." : nil
    }

    /// 화면이 보일 때마다 부른다. 자금 계획은 처음 한 번만 스스로 묻는다.
    func start(_ model: LedgerModel) {
        refresh(model)
        guard opensPlan else { return }
        opensPlan = false
        ask(PlanAnswersKt.PLAN_QUESTION, model)
    }

    /// 기록이 바뀌면 앞에서 답한 금액이 맞지 않으므로 비운다. 날짜가 바뀌거나 예시를 오가면 주제도 잇지 않는다.
    func refresh(_ model: LedgerModel) {
        let now = Basis(ledger: model.ledger, today: model.today, scenario: model.scenario)
        guard now != basis else { return }
        if now.today != basis?.today || now.scenario != basis?.scenario { topic = nil }
        basis = now
        assistant = model.assistant(scope: scope)
        empty()
    }

    func ask(_ text: String, _ model: LedgerModel) {
        let asked = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !asked.isEmpty, text.utf16.count <= Self.maxLength else { return }
        refresh(model)
        // 고친 질문은 처음 물었을 때의 주제를 잇는다.
        let subject = if let editing { previous[editing] } else { topic }
        question = ""
        keepsTopic = false
        // 번호나 이메일은 대화에 남기지 않고 답변 창구에도 넘기지 않는다.
        isBlocked = LedgerAssistant.companion.isSecret(question: asked)
        guard !isBlocked, let answer = assistant?.ask(question: asked, previous: subject) else { return topic = nil }
        topic = answer.topic
        previous[count] = subject
        turns.append(Turn(
            id: count, question: asked, title: answer.title, detail: answer.detail,
            draft: answer.draft.map { Draft(original: $0.original, polished: $0.polished) },
            plan: answer.plan.map { PlanValues($0) }, action: Action(answer), actionTitle: answer.linkLabel ?? "",
            relatedTitle: answer.relatedTitle, related: answer.related
        ))
        count += 1
        if turns.count > Self.maxTurns { previous[turns.removeFirst().id] = nil }
    }

    /// 물었던 말을 입력란에 다시 넣는다. 앞의 답은 그대로 둔다.
    func edit(_ turn: Turn) {
        question = turn.question
        editing = turn.id
    }

    func clear() {
        topic = nil
        empty()
    }

    /// 범위를 없애고 모든 기록으로 묻는다.
    func release(_ model: LedgerModel) {
        scope = ""
        assistant = model.assistant()
        clear()
    }

    /// 답에서 다른 화면을 열었다. 보고 돌아오면 그 주제를 이어 묻는다.
    func keepTopic() {
        keepsTopic = true
    }

    /// 입력 화면만 보고 돌아왔다. 대화를 떠난 적이 없으므로 다음에 떠날 때는 주제를 지운다.
    func stay() {
        keepsTopic = false
    }

    /// 화면을 옮겼다.
    func leave() {
        if !keepsTopic { topic = nil }
        keepsTopic = false
        empty()
    }

    /// 답을 만드는 코드가 이 기기에서도 맞게 계산하는지 한 번 점검한다. 내 기록은 쓰지 않는다.
    func inspect() async {
        guard isHealthy == nil else { return }
        isHealthy = await Task.detached { ReceiptAnswersKt.localAssistantCheck() }.value
    }

    private func empty() {
        turns = []
        previous = [:]
        question = ""
        isBlocked = false
    }
}

extension Conversation.Welcome {
    fileprivate init(_ welcome: Shared.Welcome) {
        self.init(headline: welcome.headline, title: welcome.title, asks: welcome.asks.map { .init(mark: .init($0.mark), question: $0.question) })
    }
}

extension Conversation.Ask.Mark {
    fileprivate init(_ mark: AskMark) {
        switch mark {
        case .wallet: self = .wallet
        case .calendar: self = .calendar
        case .chart: self = .chart
        case .check: self = .check
        case .guide: self = .guide
        default: self = .message
        }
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
        case .addTask: self = .addTask(goal: answer.target)
        default: return nil
        }
    }
}
