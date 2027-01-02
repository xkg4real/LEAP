import Foundation
import Observation
import Shared
import UIKit

/// 앱에 하나뿐인 대화. 묻는 말에 답하고, 말한 내용은 확인을 받은 뒤 저장한다.
///
/// 메모리에만 둔다. 화면을 옮겨도 남고, 앱을 닫거나 지우거나 기록을 통째로 바꾸면 비운다.
@MainActor
@Observable
final class Conversation {
    struct Turn: Identifiable, Equatable, Sendable {
        let id: Int
        /// 단추로 되돌린 뒤의 답에는 물은 말이 없다.
        let question: String?
        let title: String
        let detail: String
        /// 물은 말을 다르게 읽었으면 그 질문.
        var readAs: String?
        var draft: Draft?
        /// 이번 달 자금 계획을 물었을 때의 계산.
        var plan: PlanValues?
        /// 확인이나 저장 기능이 없는 계산용 초안.
        var budget: ChatBudget?
        var action: Action?
        /// 화면을 여는 단추에 적는 말.
        var actionTitle = ""
        /// 눌러서 바로 보낼 수 있는 말.
        var choices: [String] = []
        var record: RecordCard?
        /// 해지할지 묻는 카드.
        var cancel: CancelCard?
        /// 저장한 기록에서 계산한 답이다.
        var isFromLedger = false
        /// 답한 뒤에 기록이 바뀌었다.
        var isStale = false

        /// 말풍선에 적는 본문. 자금 계획은 카드 안에 적고, 저장하거나 그만둔 뒤에는 "누르기 전에는 저장하지 않아요"가 카드와 어긋나 뺀다.
        var body: String {
            guard plan == nil else { return "" }
            return switch record?.state {
            case nil, .waiting, .saving: detail
            default: ""
            }
        }
    }

    /// 답을 기다리는 말. 답은 같은 번호를 받아 점 세 개가 있던 말풍선이 그대로 답이 된다.
    struct Asking: Equatable, Sendable {
        let id: Turn.ID
        let question: String
    }

    /// 화면에 차례로 놓는 말. 답을 기다리는 동안에는 `turn`이 없다.
    struct Line: Identifiable, Equatable, Sendable {
        let id: Turn.ID
        let question: String?
        var turn: Turn?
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
        let confirmTitle: String
        /// 읽은 값을 채워 여는 입력 화면. 고칠 값이 없으면 `nil`이다.
        let form: SpokenDraft?
        var state = State.waiting
        /// 지금 어디까지 왔는지 카드 위의 띠에 적는 말.
        var status: String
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
        let asks: [String]
        let examples: [String]
        /// 입력란 위에 늘어놓는 질문. 나머지는 더 보기에 모은다.
        let openers: [String]
        /// 그 앞에 놓는 기록의 예. 물어볼 것이 거의 없는 첫날에만 있다.
        let opener: String?
        /// 처음 안내를 보는 동안에는 기록이 몇 건이든 안내가 말하는 예를 놓는다.
        let guidedOpener: String?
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
        /// 이 답에서 확인을 요청한 기록. 다른 카드에 한 "응"을 받지 않는다.
        let offered: Topic?
        let assistant: LedgerAssistant
        let reply: Shared.Reply
        /// 확인 카드에 적은 기록. 저장하고, 되돌린 뒤 무엇으로 돌아갔는지 말할 때 쓴다.
        var cards: [Card] = []
        var undo: (@MainActor () async -> String?)?
        /// 해지 카드의 상태. 화면에는 `Turn.cancel`로 옮겨 보인다.
        var cancel: CancelFlow?
    }

    static let maxLength = Int(LedgerAssistant.companion.MAX_LENGTH)
    static let planQuestion = PlanAnswersKt.PLAN_QUESTION
    private static let maxTurns = 30

    private(set) var turns: [Turn] = []
    private(set) var asking: Asking?
    /// 적는 중인 질문.
    var question = "" {
        didSet {
            // 입력란이 같은 글을 다시 넣어도 방금 띄운 안내를 지우지 않는다.
            guard question != oldValue else { return }
            isBlocked = false
            if question.isEmpty { editing = nil }
        }
    }
    /// 해지 카드의 사이트 칸에 적는 중이다. 글자판이 올라와도 그 칸이 보이게 화면이 자리를 비킨다.
    var isNamingSite = false
    /// 첫 화면에서 한 번 인사했다. 그 뒤에는 캐릭터와 인사가 이미 와 있다.
    @ObservationIgnored var hasGreeted = false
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
    /// 답이 일찍 나와도 점 세 개를 이만큼은 보여 준다.
    @ObservationIgnored private let pause: Duration

    init(pause: Duration = .milliseconds(500)) { self.pause = pause }

    var welcome: Welcome? { assistant.map { Welcome($0.welcome) } }
    var lines: [Line] {
        let said = turns.map { Line(id: $0.id, question: $0.question, turn: $0) }
        return asking.map { said + [Line(id: $0.id, question: $0.question)] } ?? said
    }
    /// 이어서 물을 만한 말. 되돌리거나 거절하면 주제가 달라지므로 답한 때가 아니라 지금의 주제로 고른다.
    var related: [String] {
        guard let last = turns.last, let reply = memos[last.id]?.reply, let assistant else { return [] }
        return assistant.related(question: last.question ?? "", reply: reply, topic: topic)
    }
    /// 마지막에 보낸 말. 바로 고칠 수 있는 단추를 두는 곳이다.
    var lastSent: Turn.ID? { turns.last { $0.question != nil }?.id }

    var isWaiting: Bool { asking != nil }
    /// 대화를 시작했다. 처음 안내의 카드를 감춘다.
    var hasStarted: Bool { !turns.isEmpty || isWaiting }
    private var isTooLong: Bool { question.utf16.count > Self.maxLength }
    /// 확인받은 기록을 저장하고 있다. 끝난 뒤의 기록으로 답하려고 기다린다.
    var isSaving: Bool { turns.contains { $0.record?.state == .saving || $0.cancel?.stage == .saving } }
    var canSend: Bool { !question.allSatisfy(\.isWhitespace) && !isTooLong && !isWaiting && !isSaving }
    var canClear: Bool { hasStarted || topic != nil || !question.isEmpty || isBlocked }
    /// 질문을 보낼 수 없거나 보내지 않은 까닭.
    var problem: String? {
        isTooLong ? ChatText.tooLong : isBlocked ? ChatText.heldBack : nil
    }

    /// 기록이 바뀌면 다음 질문부터 새 기록으로 답하고, 앞의 답에는 바뀌었다고 표시한다.
    func refresh(_ model: LedgerModel) {
        let now = Basis(ledger: model.ledger, today: model.today, run: model.run)
        guard now != basis else { return }
        // 예시와 내 기록, 되살린 기록과 앞의 기록을 한 대화에 섞지 않는다.
        if let basis, basis.run != now.run { clear() }
        // 날짜가 바뀌면 "그건 언제야?"의 대상이 달라질 수 있다.
        if now.today != basis?.today { topic = nil }
        basis = now
        let next = model.assistant()
        assistant = next
        for index in turns.indices { turns[index].isStale = memos[turns[index].id]?.assistant.sees(other: next) == false }
        for turn in turns where turn.cancel != nil { update(turn.id) { _ in } }
    }

    /// `reminds`는 해지했다고 말한 기록에 확인 알림을 켤지다.
    func ask(_ text: String, _ model: LedgerModel, reminds: Bool = true) async {
        // 고친 질문은 처음 물었을 때의 주제를 잇는다.
        let edited = text == question ? editing : nil
        await ask(text, after: edited.map { memos[$0]?.previous } ?? topic, model, reminds, replacing: edited)
    }

    /// 같은 말을 지금 기록으로 다시 묻는다.
    func askAgain(_ turn: Turn, _ model: LedgerModel, reminds: Bool = true) async {
        guard let question = turn.question else { return }
        await ask(question, after: memos[turn.id]?.previous, model, reminds, replacing: turn.id)
    }

    /// 앞의 주제와 상관없이 자금 계획을 묻는다.
    func askPlan(_ model: LedgerModel) async {
        await ask(Self.planQuestion, after: nil, model, true)
    }

    private func ask(_ text: String, after previous: Topic?, _ model: LedgerModel, _ reminds: Bool, replacing edited: Turn.ID? = nil) async {
        let asked = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !asked.isEmpty, text.utf16.count <= Self.maxLength, !isWaiting, !isSaving else { return }
        let before = generation
        refresh(model)
        let run = generation
        // 그 사이에 기록을 통째로 바꿨으면 앞의 대상을 잇지 않는다.
        let subject = run == before ? previous : nil
        question = ""
        // 번호나 이메일은 대화에 남기지 않고 답변 창구에도 넘기지 않는다.
        isBlocked = ConversationKt.holdsSecret(asked: asked, topic: subject)
        if isBlocked {
            // 되묻는 말에 답하던 중이면 그 기록을, 해지 카드에 답하던 중이면 그 해지를 이어서 말할 수 있게 둔다.
            if !(subject is Topic.Talk || subject is Topic.Ending) { topic = nil }
            return
        }
        guard let assistant else { return }
        let waiting = Asking(id: nextID(), question: asked)
        asking = waiting
        defer { if asking == waiting { asking = nil } }
        let start = ContinuousClock.now
        let answer = await Self.answer(asked, subject, by: assistant)
        if run == generation { model.measure("대화 응답", since: start) }
        if !UIAccessibility.isReduceMotionEnabled { try? await Task.sleep(until: start + pause, clock: .continuous) }
        // 기다리는 사이에 바뀐 기록까지 보고 앞의 카드를 저장해도 되는지 정한다.
        refresh(model)
        // 대화를 지웠거나 기록을 통째로 바꿨으면 답을 버린다.
        guard run == generation else { return }
        // ‘수정’으로 새 초안을 받았으면 이전 금액으로는 더 이상 저장할 수 없다.
        if let edited, answer.act != .accept, answer.topic is Topic.Talk,
           turns.first(where: { $0.id == edited })?.record?.state == .waiting {
            change(edited) { $0.state = .replaced }
        }
        await take(answer, to: asked, after: subject, by: assistant, model, reminds)
    }

    /// 답을 대화에 붙인다. 앞의 카드에 대한 대답이면 그 카드를 저장하거나 되돌린 결과를 붙인다.
    private func take(
        _ answer: LedgerAnswer, to asked: String, after subject: Topic?, by assistant: LedgerAssistant, _ model: LedgerModel, _ reminds: Bool
    ) async {
        let waiting = turns.last { $0.record != nil }.flatMap {
            $0.record?.state == .waiting && subject != nil && memos[$0.id]?.offered == subject ? $0 : nil
        }
        if answer.act == .accept {
            if let waiting, !waiting.isStale {
                await record(waiting.id, model, reminds: reminds, spoken: asked)
            } else {
                add(asked, assistant.expired(question: asked, topic: subject), by: assistant, model)
            }
        } else if answer.act == .undo {
            if let saved = turns.last(where: { $0.record?.canUndo == true }) {
                await undo(saved.id, model, spoken: asked)
            } else {
                topic = nil
                add(asked, assistant.undone(question: asked, problem: SuggestionsKt.UNDO_TOO_LATE), by: assistant, model)
            }
        } else {
            if let waiting, answer.act == .decline { change(waiting.id) { $0.state = .declined } }
            if let waiting, answer.act == .revise { change(waiting.id) { $0.state = .replaced } }
            topic = answer.topic
            add(asked, answer, by: assistant, model, after: subject)
        }
    }

    /// 만든 뒤에 바뀌지 않는 Kotlin 객체를 다른 스레드로 넘긴다.
    private struct Handoff<Value>: @unchecked Sendable { let value: Value }

    /// 점 세 개가 멈추지 않게 화면 밖에서 계산한다.
    private static func answer(_ asked: String, _ topic: Topic?, by assistant: LedgerAssistant) async -> LedgerAnswer {
        let given = Handoff(value: (assistant, topic))
        return await Task.detached { Handoff(value: given.value.0.ask(question: asked, previous: given.value.1)) }.value.value
    }

    // MARK: 확인 카드

    /// 카드에 보여 준 내용만 저장한다. `spoken`은 단추 대신 "응"이라고 답했을 때의 말이다.
    func record(_ id: Turn.ID, _ model: LedgerModel, reminds: Bool = true, spoken: String? = nil) async {
        guard spoken != nil || !isWaiting else { return }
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
        if run == generation, let spoken, let assistant {
            add(spoken, assistant.recorded(question: spoken, problem: result.problem), by: assistant, model)
        }
    }

    /// 그 뒤에 다른 기록이 바뀌지 않았을 때만 되돌린다. 단추를 눌러도, 말로 되돌려도 카드와 답이 같다.
    func undo(_ id: Turn.ID, _ model: LedgerModel, spoken: String? = nil) async {
        guard spoken != nil || !isWaiting, let memo = memos[id], let undo = memo.undo else { return }
        memos[id]?.undo = nil
        change(id) { $0.canUndo = false }
        let run = generation
        let problem = await undo()
        guard run == generation else { return }
        change(id) {
            if problem == nil { $0.state = .undone }
            $0.problem = problem
        }
        // 주제를 잊으면 그 주제에 이어서 권하던 말("되돌려줘")도 더는 권하지 않는다.
        topic = nil
        refresh(model)
        if run == generation, let assistant {
            add(spoken, assistant.undone(question: spoken ?? "", cards: memo.cards, problem: problem), by: assistant, model)
        }
    }

    /// 입력 화면의 저장이나 삭제를 대신 부른다. 대화의 카드에서 연 화면이면 말한 값이 아니라 저장한 값을 그 카드에 남긴다.
    func keeping(_ id: Turn.ID?, _ model: LedgerModel, _ save: @MainActor () async -> String?) async -> String? {
        guard let id else { return await save() }
        refresh(model)
        // 이미 저장한 카드에는 뒤이은 별도 저장을 연결하지 않는다.
        if turns.first(where: { $0.id == id })?.record?.state == .saved { return await save() }
        // 편집 도중 원장이 바뀌거나 사용자가 말을 정정했으면 예전 입력값을 덮어쓰지 않는다.
        guard let entry = unfinished(id) else { return ChatText.cardMoved }
        let before = model.ledger
        let run = generation
        let done = await model.undoing(SavedCardsKt.undoEvent(entry), save)
        guard done.problem == nil, run == generation,
              let card = SavedCardsKt.savedCard(entry: entry, before: before, after: model.ledger) else { return done.problem }
        if memos[id]?.cancel != nil {
            update(id) { $0.finished(card.entry, done) }
        } else {
            memos[id]?.cards = [card]
            memos[id]?.undo = done.undo
            change(id) {
                $0.items = [.init(id: 0, card)]
                $0.isEntered = true
                $0.state = .saved
                $0.canUndo = done.undo != nil
            }
            if turns.last?.id == id { topic = Topic.Recorded.shared }
        }
        refresh(model)
        return nil
    }

    /// 카드에서 연 입력 화면이 적을 기록. 이미 저장했거나 그만둔 카드면 없다.
    private func unfinished(_ id: Turn.ID) -> (any Entry)? {
        if let cancel = memos[id]?.cancel { return cancel.unfinished }
        guard let turn = turns.first(where: { $0.id == id }), !turn.isStale,
              turn.record?.state == .waiting, turn.record?.form != nil,
              let cards = memos[id]?.cards, cards.count == 1 else { return nil }
        return cards.first?.entry
    }

    func decline(_ id: Turn.ID) {
        guard !isWaiting, turns.first(where: { $0.id == id })?.record?.state == .waiting else { return }
        change(id) { $0.state = .declined }
        if turns.last?.id == id { topic = nil }
    }

    private func change(_ id: Turn.ID, _ edit: (inout RecordCard) -> Void) {
        guard let index = turns.firstIndex(where: { $0.id == id }), var card = turns[index].record, let cards = memos[id]?.cards else { return }
        edit(&card)
        card.status = CardStatusKt.statusLabel(cards, state: card.state.shared, entered: card.isEntered)
        turns[index].record = card
    }

    // MARK: 해지 카드

    /// 카드에서 고르거나 적거나 누른 것. 답을 기다리거나 저장하는 동안에는 받지 않는다.
    @discardableResult
    func press<Value>(_ id: Turn.ID, _ act: (inout CancelFlow) -> Value) -> Value? {
        isWaiting || isSaving ? nil : update(id, act)
    }

    /// 카드가 넘긴 주소를 iOS가 열지 못했다.
    func failedToOpen(_ id: Turn.ID) { update(id) { $0.failToOpen() } }

    /// 다른 앱이나 화면에 다녀왔다. 해지를 시작한 카드는 마쳤는지 묻는다.
    func comeBack() {
        for turn in turns where turn.cancel?.stage == .opened { update(turn.id) { $0.comeBack() } }
    }

    /// ‘마쳤어요’. 다음 결제일을 모르면 적지 않고, 날짜를 묻는 입력 화면에 채울 값을 돌려준다.
    /// 확인 카드와 달리 저장하거나 되돌려도 대화의 주제와 말풍선은 그대로 둔다. 해지는 말로 정하지 않아 이어서 답할 말도 없다.
    func finishCancel(_ id: Turn.ID, _ model: LedgerModel, reminds: Bool = true) async -> SpokenDraft? {
        guard !isWaiting, !isSaving else { return nil }
        refresh(model)
        guard let made = update(id, { $0.finish() }) ?? nil else { return memos[id]?.cancel?.form }
        let run = generation
        let result = await model.record([made], reminds: reminds)
        guard run == generation else { return nil }
        update(id) { $0.finished(made, result) }
        refresh(model)
        return nil
    }

    /// 그 뒤에 다른 기록이 바뀌지 않았을 때만 되돌리고, 마쳤는지 다시 묻는다.
    func takeBackCancel(_ id: Turn.ID, _ model: LedgerModel) async {
        guard let undo = press(id, { $0.takeUndo() }) ?? nil else { return }
        let run = generation
        let problem = await undo()
        guard run == generation else { return }
        update(id) { $0.undone(problem) }
        refresh(model)
    }

    /// 카드의 상태를 바꾸고, 지금 기록의 값으로 채워 화면에 보인다.
    @discardableResult
    private func update<Value>(_ id: Turn.ID, _ act: (inout CancelFlow) -> Value) -> Value? {
        guard let index = turns.firstIndex(where: { $0.id == id }), var flow = memos[id]?.cancel, let assistant, let basis else { return nil }
        let value = act(&flow)
        flow.renew(by: assistant, today: basis.today)
        memos[id]?.cancel = flow
        turns[index].cancel = flow.card
        return value
    }

    // MARK: 대화

    /// 물었던 말을 입력란에 다시 넣는다. 앞의 답은 그대로 둔다.
    func edit(_ turn: Turn) {
        guard !isWaiting, let asked = turn.question else { return }
        question = asked
        editing = turn.id
    }

    func clear() {
        turns = []
        asking = nil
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

    private func nextID() -> Turn.ID {
        defer { count += 1 }
        return count
    }

    /// `seen`은 답할 때의 기록이다. 기다리는 사이에 기록이 바뀌었으면 바뀌었다고 표시한다.
    private func add(_ asked: String?, _ answer: LedgerAnswer, by seen: LedgerAssistant, _ model: LedgerModel, after previous: Topic? = nil) {
        let reply = answer.reply
        // 답과 점 세 개가 한 장면이라도 함께 보이지 않게 여기서 바로 바꾼다.
        let id = asked == nil ? nil : asking?.id
        if id != nil { asking = nil }
        var turn = Turn(id: id ?? nextID(), question: asked, title: reply.title, detail: reply.detail)
        turn.readAs = reply.readAs
        turn.draft = reply.inquiry.map { Draft(original: $0.original, polished: $0.polished) }
        turn.plan = reply.plan.map { PlanValues($0) }
        turn.budget = answer.budget.map { ChatBudget($0) }
        turn.action = Action(answer)
        turn.actionTitle = answer.linkLabel ?? ""
        turn.choices = reply.choices
        turn.isFromLedger = answer.fromLedger
        turn.isStale = assistant.map { !seen.sees(other: $0) } ?? false
        if !reply.cards.isEmpty {
            turn.record = RecordCard(
                items: reply.cards.enumerated().map { RecordCard.Item(id: $0.offset, $0.element) },
                confirmTitle: answer.confirmLabel, form: answer.editable.flatMap { model.form(for: $0) },
                status: CardStatusKt.statusLabel(reply.cards, state: .waiting, entered: false)
            )
        }
        let cancel = reply.cancel.map { CancelFlow($0, by: assistant ?? seen, today: model.today) }
        turn.cancel = cancel?.card
        memos[turn.id] = Memo(previous: previous, offered: answer.topic, assistant: seen, reply: reply, cards: reply.cards, cancel: cancel)
        turns.append(turn)
        if turns.count > Self.maxTurns { memos[turns.removeFirst().id] = nil }
    }
}

extension Conversation.RecordCard.Item {
    fileprivate init(id: Int, _ card: Shared.Card) {
        self.init(id: id, title: card.title, rows: card.rows.map(Conversation.RecordCard.Row.init))
    }
}

extension Conversation.RecordCard.Row {
    init(_ row: KotlinPair<NSString, NSString>) {
        self.init(title: (row.first as String?) ?? "", value: (row.second as String?) ?? "")
    }
}

extension Conversation.Welcome {
    fileprivate init(_ welcome: Shared.Welcome) {
        self.init(
            asks: welcome.asks, examples: welcome.examples, openers: welcome.openers,
            opener: welcome.opener(guided: false), guidedOpener: welcome.opener(guided: true)
        )
    }
}

extension Conversation.RecordCard.State {
    fileprivate var shared: CardState {
        switch self {
        case .waiting: .waiting
        case .saving: .saving
        case .saved: .saved
        case .undone: .undone
        case .declined: .declined
        case .replaced: .replaced
        case .failed: .failed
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
