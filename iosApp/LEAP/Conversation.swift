import Foundation
import Observation
import Shared

/// 앱에 하나뿐인 대화. 묻는 말에 답하고, 말한 내용은 확인을 받은 뒤 저장한다.
///
/// 메모리에만 둔다. 화면을 옮겨도 남고, 앱을 닫거나 지우거나 기록을 통째로 바꾸면 비운다.
@MainActor
@Observable
final class Conversation {
    struct Turn: Identifiable, Equatable, Sendable {
        let id: Int
        let question: String
        let title: String
        let detail: String
        /// 물은 말을 다르게 읽었으면 그 질문.
        var readAs: String?
        var draft: Draft?
        /// 이번 달 자금 계획을 물었을 때의 계산.
        var plan: PlanValues?
        var action: Action?
        /// 화면을 여는 단추에 적는 말.
        var actionTitle = ""
        var relatedTitle = ""
        var related: [String] = []
        /// 눌러서 바로 보낼 수 있는 말.
        var choices: [String] = []
        var record: RecordCard?
        /// 저장한 기록에서 계산한 답이다.
        var isFromLedger = false
        /// 답한 뒤에 기록이 바뀌었다.
        var isStale = false
    }

    /// 확인을 기다리거나 이미 저장한 기록. 저장할 값은 모두 여기에 보여 준다.
    struct RecordCard: Equatable, Sendable {
        enum State: Sendable { case waiting, saving, saved, undone, declined, replaced, failed }

        struct Item: Identifiable, Equatable, Sendable {
            let id: Int
            let title: String
            let rows: [Row]
        }

        struct Row: Identifiable, Equatable, Sendable {
            var id: String { title }
            let title: String
            let value: String
        }

        var items: [Item]
        /// 저장하는 단추와, 저장한 뒤 그 자리에 적는 말.
        let confirmTitle: String
        let savedTitle: String
        /// 읽은 값을 채워 여는 입력 화면. 고칠 값이 없으면 `nil`이다.
        let form: SpokenDraft?
        var state = State.waiting
        /// 저장하거나 되돌리지 못한 까닭.
        var problem: String?
        var canUndo = false
        /// 이 카드에서 연 입력 화면이 저장하거나 지웠다.
        var isEntered = false
    }

    /// 재결제 문의 초안. 요청하는 문장만 다르고 서비스 이름과 날짜는 같다.
    struct Draft: Equatable, Sendable {
        let original: String
        let polished: String
    }

    /// 답에서 열 수 있는 화면. 화면을 여는 것만으로는 기록이 바뀌지 않는다.
    enum Action: Equatable, Sendable {
        /// 해지 방법. 결제처를 이미 말했으면 `route`에 `CancelRoute.id`가 있다.
        case guide(String, route: String?)
        case record(String), goal(String)
        case records, services, month, addExpense, subscriptions, fixed, bank, assets, goals
        /// 이미 있는 점검.
        case task(String)
        /// 새 점검. 목표에 대해 물었으면 그 목표에 연결한다.
        case addTask(goal: String?)
        /// 오늘 화면의 제안이 여는 곳.
        case idea(String)
    }

    /// 대화를 시작할 때 보여 줄 말. `examples`는 말로 적을 수 있는 기록의 예다.
    struct Welcome: Equatable, Sendable {
        let headline: String
        let asks: [Ask]
        let examples: [String]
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
        let run: Int
    }

    /// 답할 때의 기록과, 다시 묻거나 저장할 때 쓸 것.
    private struct Memo {
        /// 그때 이어 묻던 주제.
        let previous: Topic?
        let assistant: LedgerAssistant
        /// 확인 카드에 적은 기록. 저장하고, 되돌린 뒤 무엇으로 돌아갔는지 말할 때 쓴다.
        var cards: [Card] = []
        var undo: (@MainActor () async -> String?)?
    }

    static let maxLength = Int(LedgerAssistant.companion.MAX_LENGTH)
    /// 처음에 펼쳐 두는 추천 질문의 수.
    static let shownAsks = Int(SuggestionsKt.SHOWN_ASKS)
    static let planQuestion = PlanAnswersKt.PLAN_QUESTION
    private static let maxTurns = 30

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
    @ObservationIgnored private var basis: Basis?
    /// 고치고 있는 질문.
    @ObservationIgnored private var editing: Turn.ID?
    @ObservationIgnored private var memos: [Turn.ID: Memo] = [:]
    /// 지운 뒤에도 이어 센다. 늦게 끝난 저장이 새 대화의 답을 바꾸지 않는다.
    @ObservationIgnored private var count = 0
    /// 대화를 비운 횟수.
    @ObservationIgnored private var generation = 0

    var welcome: Welcome? { assistant.map { Welcome($0.welcome) } }

    /// 대화를 시작했다. 처음 안내의 카드를 감춘다.
    var hasStarted: Bool { !turns.isEmpty }
    private var isTooLong: Bool { question.utf16.count > Self.maxLength }
    /// 확인받은 기록을 저장하고 있다. 끝난 뒤의 기록으로 답하려고 기다린다.
    var isSaving: Bool { turns.contains { $0.record?.state == .saving } }
    var canSend: Bool { !question.allSatisfy(\.isWhitespace) && !isTooLong && !isSaving }
    var canClear: Bool { !turns.isEmpty || topic != nil || !question.isEmpty || isBlocked }
    /// 질문을 보낼 수 없거나 보내지 않은 까닭.
    var problem: String? {
        if isTooLong { return "질문은 \(Self.maxLength)자까지 입력할 수 있어요." }
        return isBlocked ? "번호나 이메일처럼 보이는 내용이 있어 입력을 지웠어요. 금액이면 ‘17,000원’처럼 ‘원’을 붙여 주세요." : nil
    }

    /// 기록이 바뀌면 다음 질문부터 새 기록으로 답하고, 앞의 답에는 바뀌었다고 표시한다.
    func refresh(_ model: LedgerModel) {
        let now = Basis(ledger: model.ledger, today: model.today, run: model.run)
        guard now != basis else { return }
        // 예시와 내 기록, 되살린 기록과 앞의 기록을 한 대화에 섞지 않는다.
        if let basis, basis.run != now.run { clear() }
        // 날짜가 바뀌면 "그건 언제야?"의 대상이 달라질 수 있다.
        if now.today != basis?.today { forget() }
        basis = now
        let next = model.assistant()
        assistant = next
        for index in turns.indices { turns[index].isStale = memos[turns[index].id]?.assistant.sees(other: next) == false }
    }

    /// `reminds`는 해지했다고 말한 기록에 확인 알림을 켤지다.
    func ask(_ text: String, _ model: LedgerModel, reminds: Bool = true) async {
        // 고친 질문은 처음 물었을 때의 주제를 잇는다.
        await ask(text, after: editing.map { memos[$0]?.previous } ?? topic, model, reminds)
    }

    /// 같은 말을 지금 기록으로 다시 묻는다.
    func askAgain(_ turn: Turn, _ model: LedgerModel, reminds: Bool = true) async {
        await ask(turn.question, after: memos[turn.id]?.previous, model, reminds)
    }

    /// 앞의 주제와 상관없이 자금 계획을 묻는다.
    func askPlan(_ model: LedgerModel) async {
        await ask(Self.planQuestion, after: nil, model, true)
    }

    private func ask(_ text: String, after previous: Topic?, _ model: LedgerModel, _ reminds: Bool) async {
        let asked = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !asked.isEmpty, text.utf16.count <= Self.maxLength, !isSaving else { return }
        let run = generation
        refresh(model)
        // 그 사이에 기록을 통째로 바꿨으면 앞의 대상을 잇지 않는다.
        let subject = run == generation ? previous : nil
        question = ""
        // 번호나 이메일은 대화에 남기지 않고 답변 창구에도 넘기지 않는다.
        isBlocked = ConversationKt.holdsSecret(asked: asked, topic: subject)
        if isBlocked {
            // 되묻는 말에 답하던 중이면 그 기록을 이어서 적을 수 있게 둔다.
            if !(subject is Topic.Talk) { topic = nil }
            return
        }
        guard let assistant else { return }
        let answer = assistant.ask(question: asked, previous: subject)
        let waiting = turns.last { $0.record != nil }.flatMap { $0.record?.state == .waiting ? $0 : nil }
        if answer.act == .accept {
            if let waiting, !waiting.isStale {
                await record(waiting.id, model, reminds: reminds, spoken: asked)
            } else {
                add(asked, assistant.expired(question: asked, topic: subject), model)
            }
        } else if answer.act == .undo {
            if let saved = turns.last(where: { $0.record?.canUndo == true }) {
                await undo(saved.id, model, spoken: asked)
            } else {
                topic = nil
                add(asked, assistant.undone(question: asked, problem: SuggestionsKt.UNDO_TOO_LATE), model)
            }
        } else {
            if let waiting, answer.act == .decline { change(waiting.id) { $0.state = .declined } }
            if let waiting, answer.act == .revise { change(waiting.id) { $0.state = .replaced } }
            topic = answer.topic
            add(asked, answer, model, after: subject)
        }
    }

    // MARK: 확인 카드

    /// 카드에 보여 준 내용만 저장한다. `spoken`은 단추 대신 "응"이라고 답했을 때의 말이다.
    func record(_ id: Turn.ID, _ model: LedgerModel, reminds: Bool = true, spoken: String? = nil) async {
        refresh(model)
        guard let turn = turns.first(where: { $0.id == id }), turn.record?.state == .waiting, !turn.isStale, !isSaving,
              let entries = memos[id]?.cards.map(\.entry), !entries.isEmpty else { return }
        change(id) { $0.state = .saving }
        let run = generation
        let result = await model.record(entries, reminds: reminds)
        // 기다리는 사이 대화를 지웠으면 새 대화에 답을 붙이지 않는다.
        guard run == generation else { return }
        memos[id]?.undo = result.undo
        change(id) {
            $0.state = result.problem == nil ? .saved : .failed
            $0.problem = result.problem
            $0.canUndo = result.undo != nil
        }
        topic = result.problem == nil ? Topic.Recorded.shared : nil
        refresh(model)
        if let spoken, let assistant { add(spoken, assistant.recorded(question: spoken, problem: result.problem), model) }
    }

    /// 그 뒤에 다른 기록이 바뀌지 않았을 때만 되돌린다.
    func undo(_ id: Turn.ID, _ model: LedgerModel, spoken: String? = nil) async {
        guard let memo = memos[id], let undo = memo.undo else { return }
        memos[id]?.undo = nil
        change(id) { $0.canUndo = false }
        let run = generation
        let problem = await undo()
        guard run == generation else { return }
        change(id) {
            if problem == nil { $0.state = .undone }
            $0.problem = problem
        }
        forget()
        refresh(model)
        if let spoken, let assistant { add(spoken, assistant.undone(question: spoken, cards: memo.cards, problem: problem), model) }
    }

    /// 입력 화면의 저장이나 삭제를 대신 부른다. 대화의 카드에서 연 화면이면 말한 값이 아니라 저장한 값을 그 카드에 남긴다.
    func keeping(_ id: Turn.ID?, _ model: LedgerModel, _ save: @MainActor () async -> String?) async -> String? {
        guard let id, turns.first(where: { $0.id == id })?.record?.state == .waiting,
              let entry = memos[id]?.cards.first?.entry else { return await save() }
        let before = model.ledger
        let run = generation
        let done = await model.undoing(SavedCardsKt.undoEvent(entry), save)
        guard done.problem == nil, run == generation,
              let card = SavedCardsKt.savedCard(entry: entry, before: before, after: model.ledger) else { return done.problem }
        memos[id]?.cards = [card]
        memos[id]?.undo = done.undo
        change(id) {
            $0.items = [.init(id: 0, card)]
            $0.isEntered = true
            $0.state = .saved
            $0.canUndo = done.undo != nil
        }
        if turns.last?.id == id { topic = Topic.Recorded.shared }
        refresh(model)
        return nil
    }

    func decline(_ id: Turn.ID) {
        guard turns.first(where: { $0.id == id })?.record?.state == .waiting else { return }
        change(id) { $0.state = .declined }
        if turns.last?.id == id { forget() }
    }

    /// 주제를 잊는다. 그 주제에 이어서 권하던 말("되돌려줘")도 더는 통하지 않는다.
    private func forget() {
        topic = nil
        if let last = turns.indices.last { turns[last].related = [] }
    }

    private func change(_ id: Turn.ID, _ edit: (inout RecordCard) -> Void) {
        guard let index = turns.firstIndex(where: { $0.id == id }), var card = turns[index].record else { return }
        edit(&card)
        turns[index].record = card
    }

    // MARK: 대화

    /// 물었던 말을 입력란에 다시 넣는다. 앞의 답은 그대로 둔다.
    func edit(_ turn: Turn) {
        question = turn.question
        editing = turn.id
    }

    func clear() {
        turns = []
        memos = [:]
        topic = nil
        question = ""
        isBlocked = false
        generation += 1
    }

    /// 답을 만드는 코드가 이 기기에서도 맞게 계산하는지 한 번 점검한다. 내 기록은 쓰지 않는다.
    func inspect() async {
        guard isHealthy == nil else { return }
        isHealthy = await Task.detached { ReceiptAnswersKt.localAssistantCheck() }.value
    }

    private func add(_ asked: String, _ answer: LedgerAnswer, _ model: LedgerModel, after previous: Topic? = nil) {
        guard let assistant else { return }
        let reply = answer.reply
        var turn = Turn(id: count, question: asked, title: reply.title, detail: reply.detail)
        turn.readAs = reply.readAs
        turn.draft = reply.inquiry.map { Draft(original: $0.original, polished: $0.polished) }
        turn.plan = reply.plan.map { PlanValues($0) }
        turn.action = Action(answer)
        turn.actionTitle = answer.linkLabel ?? ""
        turn.relatedTitle = answer.relatedTitle
        turn.related = answer.related
        turn.choices = reply.choices
        turn.isFromLedger = answer.fromLedger
        if !reply.cards.isEmpty {
            turn.record = RecordCard(
                items: reply.cards.enumerated().map { RecordCard.Item(id: $0.offset, $0.element) },
                confirmTitle: answer.confirmLabel, savedTitle: answer.savedLabel,
                form: answer.editable.flatMap { model.form(for: $0) }
            )
        }
        memos[turn.id] = Memo(previous: previous, assistant: assistant, cards: reply.cards)
        turns.append(turn)
        count += 1
        if turns.count > Self.maxTurns { memos[turns.removeFirst().id] = nil }
    }
}

extension Conversation.RecordCard.Item {
    fileprivate init(id: Int, _ card: Shared.Card) {
        self.init(id: id, title: card.title, rows: card.rows.map {
            .init(title: ($0.first as String?) ?? "", value: ($0.second as String?) ?? "")
        })
    }
}

extension Conversation.Welcome {
    fileprivate init(_ welcome: Shared.Welcome) {
        self.init(
            headline: welcome.headline, asks: welcome.asks.map { .init(mark: .init($0.mark), question: $0.question) },
            examples: welcome.examples
        )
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
        // 대상이 있어야 여는 화면이다.
        func aimed(_ make: (String) -> Self) -> Self? { answer.target.map(make) }
        let action: Self? = switch screen {
        case .guide: aimed { .guide($0, route: answer.channel?.name) }
        case .record: aimed { .record($0) }
        case .goal: aimed { .goal($0) }
        case .task: aimed { .task($0) }
        case .idea: aimed { .idea($0) }
        case .addTask: .addTask(goal: answer.target)
        case .records: .records
        case .services: .services
        case .month: .month
        case .addExpense: .addExpense
        case .subscriptions: .subscriptions
        case .fixed: .fixed
        case .plans: .bank
        case .assets: .assets
        case .goals: .goals
        default: nil
        }
        guard let action else { return nil }
        self = action
    }
}
