import Foundation
import Testing
@testable import LEAP

/// 질문을 읽고 계산하는 규칙은 `shared`의 시험이 확인한다. 여기서는 대화에 남기는 것과 비우는 때를 본다.
@MainActor
struct AssistantTests {
    private let total = "이번 달 정기지출 얼마야?"

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "31")) == nil)
        #expect(await model.save(ExpenseDraft(service: "mobile", amount: "55000", day: "1")) == nil)
        return model
    }

    private func start(_ model: LedgerModel, scope: String = "") -> Conversation {
        let conversation = Conversation(scope: scope)
        conversation.start(model)
        return conversation
    }

    @Test(arguments: ["국민은행 110-234-567890 얼마 있어?", "name@example.com 구독 찾아줘", "비밀번호 알려줘"])
    func neverKeepsASecret(_ secret: String) async {
        let model = await open()
        let conversation = start(model)
        conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.question = secret
        conversation.ask(conversation.question, model)
        #expect(conversation.turns.count == 1 && conversation.question.isEmpty)
        #expect(conversation.problem?.contains("입력을 지웠어요") == true && conversation.canClear)
        // 앞의 주제도 잊는다.
        conversation.question = "언제야?"
        #expect(conversation.problem == nil)
        conversation.ask(conversation.question, model)
        #expect(conversation.turns.last?.relatedTitle == "관련 질문")
    }

    @Test func refusesALongQuestionWithoutErasingIt() async {
        let model = await open()
        let conversation = start(model)
        #expect(!conversation.canSend && !conversation.canClear)
        conversation.question = String(repeating: "가", count: Conversation.maxLength)
        #expect(conversation.canSend && conversation.problem == nil)
        conversation.question += "가"
        #expect(!conversation.canSend && conversation.problem == "질문은 200자까지 입력할 수 있어요.")
        conversation.ask(conversation.question, model)
        #expect(conversation.turns.isEmpty && conversation.question.count == 201)
        conversation.question = " \n"
        #expect(!conversation.canSend)
    }

    @Test func keepsTheLastTwentyTurns() async {
        let model = await open()
        let conversation = start(model)
        for _ in 0..<22 { conversation.ask(total, model) }
        #expect(conversation.turns.map(\.id) == Array(2..<22))
    }

    /// 고친 질문은 지금 주제가 아니라 그때의 주제를 잇는다.
    @Test func anEditedQuestionKeepsItsOwnSubject() async throws {
        let model = await open()
        let conversation = start(model)
        for question in ["넷플릭스 구독료 얼마야?", "언제야?", total] { conversation.ask(question, model) }
        #expect(conversation.turns.map(\.relatedTitle) == ["넷플릭스 이어서 묻기", "넷플릭스 이어서 묻기", "정기지출 이어서 묻기"])
        conversation.edit(conversation.turns[1])
        #expect(conversation.question == "언제야?")
        conversation.ask(conversation.question, model)
        #expect(conversation.turns.count == 4 && conversation.turns[3].title == conversation.turns[1].title)
        #expect(conversation.turns[3].relatedTitle == "넷플릭스 이어서 묻기")
        // 지우고 새로 적으면 고치는 것이 아니다.
        conversation.ask(total, model)
        conversation.edit(conversation.turns[1])
        conversation.question = ""
        conversation.question = "언제야?"
        conversation.ask(conversation.question, model)
        #expect(conversation.turns.last?.relatedTitle != "넷플릭스 이어서 묻기")
    }

    @Test func forgetsTheAnswersWhenTheRecordsChange() async {
        let model = await open()
        let conversation = start(model)
        conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.refresh(model)
        #expect(conversation.turns.count == 1)
        #expect(await model.save(ExpenseDraft(service: "spotify", amount: "10900", day: "12")) == nil)
        conversation.refresh(model)
        #expect(conversation.turns.isEmpty)
        #expect(conversation.welcome?.headline == "넷플릭스," && conversation.welcome?.title == "이어서 묻기")
        // 예시로 가면 주제도 잇지 않는다.
        model.startExample("TRIP")
        conversation.refresh(model)
        #expect(conversation.welcome?.title == "추천 질문" && !conversation.canClear)
    }

    /// 답에서 연 화면을 보고 돌아왔을 때만 주제를 잇는다.
    @Test func leavingTheScreenClearsTheConversation() async {
        let model = await open()
        let conversation = start(model)
        conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.question = "적던 말"
        conversation.keepTopic()
        conversation.leave()
        conversation.start(model)
        #expect(conversation.turns.isEmpty && conversation.question.isEmpty)
        #expect(conversation.welcome?.asks.map(\.question) == ["해지하면 얼마나 아껴?", "결제일은 언제야?", "해지 방법은?"])
        #expect(conversation.welcome?.asks.map(\.mark) == [.chart, .calendar, .guide])
        conversation.leave()
        conversation.start(model)
        #expect(conversation.welcome?.title == "추천 질문")
        // 화면을 연 뒤에 새로 물었다면 그 질문으로 다시 센다.
        conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.keepTopic()
        conversation.ask(total, model)
        conversation.leave()
        #expect(conversation.welcome?.title == "추천 질문")
        // 입력 화면만 보고 돌아왔으면 다음에 떠날 때 주제를 지운다.
        conversation.start(model)
        conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.keepTopic()
        conversation.stay()
        conversation.leave()
        conversation.start(model)
        #expect(conversation.welcome?.title == "추천 질문")
    }

    /// 제안에서 열면 자금 계획을 한 번만 스스로 묻고, 화면이 보여 줄 금액을 모두 넘긴다.
    @Test func opensThePlanOncePerVisit() async throws {
        let model = await open()
        model.startExample("TRIP")
        guard case .assistant(let scope) = Screen.openPlan else {
            Issue.record("자금 계획은 대화에서 연다")
            return
        }
        let conversation = start(model, scope: scope)
        #expect(conversation.label == "전체 재정" && !conversation.isScoped)
        #expect(conversation.turns.map(\.question) == ["이번 달 저축할 수 있는 돈이 얼마야?"])
        let plan = try #require(conversation.turns.first?.plan)
        #expect(plan.reserved == "800,000원" && plan.left == "2,104,000원" && !plan.isShort)
        #expect(plan.rows.map(\.price) == ["3,000,000원", "96,000원", "500,000원", "300,000원"])
        #expect(model.book.goals.planLabel == "가족 여행 목표 검토")
        conversation.keepTopic()
        conversation.leave()
        conversation.start(model)
        #expect(conversation.turns.isEmpty && conversation.welcome?.headline == "자금 계획,")
    }

    @Test func aScopeCanBeReleased() async {
        let model = await open()
        model.startExample("TRIP")
        let conversation = start(model, scope: "goal:trip")
        #expect(conversation.isScoped && conversation.label == "목표 · 가족 여행")
        conversation.ask("다음 점검 예약해 줘", model)
        #expect(conversation.turns.last?.action == .addTask(goal: "trip") && conversation.turns.last?.actionTitle == "점검 일정 열기")
        conversation.ask(total, model)
        #expect(conversation.turns.last?.title == "선택한 범위에서 답하기 어려워요")
        conversation.release(model)
        #expect(!conversation.isScoped && conversation.turns.isEmpty && !conversation.canClear)
        conversation.ask(total, model)
        #expect(conversation.turns.last?.title.contains("96,000원") == true)
    }

    @Test func anUnknownScopeNeverWidens() async {
        let model = await open()
        let gone = start(model, scope: "goal:gone")
        gone.ask("목표 진행 상황 보여줘", model)
        #expect(gone.label == "목표" && gone.turns.last?.title == "목표를 찾을 수 없어요")
        let unknown = start(model, scope: "nowhere")
        #expect(unknown.label == "확인할 수 없는 범위" && unknown.isScoped)
        #expect(unknown.welcome?.headline == "위의 범위를 해제해 주세요." && unknown.welcome?.asks.isEmpty == true)
        unknown.ask(total, model)
        #expect(unknown.turns.last?.title == "선택한 범위에서 답하기 어려워요" && unknown.turns.last?.related.isEmpty == true)
    }

    @Test func offersTwoWordingsForAnInquiry() async throws {
        let model = await open()
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        let id = try #require(model.book.records.first?.id)
        #expect(await model.review(id, .charged) == nil)
        let conversation = start(model)
        #expect(conversation.welcome?.asks.first == Conversation.Ask(mark: .message, question: "재결제 문의 문구 써줘"))
        conversation.ask("재결제 문의 문구 써줘", model)
        let turn = try #require(conversation.turns.last)
        let draft = try #require(turn.draft)
        #expect(turn.action == .record(id) && draft.original != draft.polished)
        #expect(draft.original.contains("넷플릭스 구독 해지를 신청했습니다") && draft.polished.contains("넷플릭스 구독 해지를 신청했습니다"))
    }

    @Test func checksItsOwnArithmetic() async {
        let conversation = Conversation()
        #expect(conversation.isHealthy == nil)
        await conversation.inspect()
        #expect(conversation.isHealthy == true)
    }
}
