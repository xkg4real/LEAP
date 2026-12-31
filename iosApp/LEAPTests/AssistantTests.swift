import Foundation
import Testing
@testable import LEAP

/// 질문을 읽고 계산하고 저장하는 규칙은 `shared`의 시험이 확인한다. 여기서는 대화에 남기는 것, 확인을 받고 저장하는 것, 비우는 때를 본다.
@MainActor
struct AssistantTests {
    private let total = "이번 달 정기지출 얼마야?"
    private let said = "티빙 9,500원 매달 3일"
    /// 넷플릭스에 이어서 권하는 말.
    private let follow = "해지하면 얼마나 아껴?"

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "31")) == nil)
        #expect(await model.save(ExpenseDraft(service: "mobile", amount: "55000", day: "1")) == nil)
        return model
    }

    private func start(_ model: LedgerModel, pause: Duration = .zero) -> Conversation {
        let conversation = Conversation(pause: pause)
        conversation.refresh(model)
        return conversation
    }

    @Test(arguments: ["국민은행 110-234-567890 얼마 있어?", "name@example.com 구독 찾아줘", "비밀번호 알려줘", "비번은 1234야"])
    func neverKeepsASecret(_ secret: String) async {
        let model = await open()
        let conversation = start(model)
        await conversation.ask("넷플릭스 구독료 얼마야?", model)
        conversation.question = secret
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.count == 1 && conversation.question.isEmpty)
        #expect(conversation.problem?.contains("입력을 지웠어요") == true && conversation.canClear)
        // 앞의 주제도 잊는다.
        conversation.question = "언제야?"
        #expect(conversation.problem == nil)
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.count == 2 && !conversation.related.contains(follow))
    }

    @Test func refusesALongQuestionWithoutErasingIt() async {
        let model = await open()
        let conversation = start(model)
        #expect(!conversation.canSend && !conversation.canClear)
        conversation.question = String(repeating: "가", count: Conversation.maxLength)
        #expect(conversation.canSend && conversation.problem == nil)
        conversation.question += "가"
        #expect(!conversation.canSend && conversation.problem == "질문은 200자까지 입력할 수 있어요.")
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.isEmpty && conversation.question.count == 201)
        conversation.question = " \n"
        #expect(!conversation.canSend)
    }

    @Test func keepsTheLastThirtyTurns() async {
        let model = await open()
        let conversation = start(model)
        for _ in 0..<32 { await conversation.ask(total, model) }
        #expect(conversation.turns.map(\.id) == Array(2..<32))
    }

    /// 고친 질문은 지금 주제가 아니라 그때의 주제를 잇는다.
    @Test func anEditedQuestionKeepsItsOwnSubject() async {
        let model = await open()
        let conversation = start(model)
        for question in ["넷플릭스 구독료 얼마야?", "언제야?"] { await conversation.ask(question, model) }
        #expect(conversation.related.contains(follow))
        await conversation.ask("월급 언제 들어와?", model)
        #expect(!conversation.related.contains(follow))
        conversation.edit(conversation.turns[1])
        #expect(conversation.question == "언제야?")
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.count == 4 && conversation.turns[3].title == conversation.turns[1].title)
        #expect(conversation.related.contains(follow))
        // 지우고 새로 적으면 고치는 것이 아니다.
        await conversation.ask("월급 언제 들어와?", model)
        conversation.edit(conversation.turns[1])
        conversation.question = ""
        conversation.question = "언제야?"
        await conversation.ask(conversation.question, model)
        #expect(!conversation.related.contains(follow))
    }

    // MARK: 답을 기다리는 동안

    /// 답이 나오기 전에는 하나 더 보낼 수 없다. 답은 점 세 개가 있던 자리에 들어간다.
    @Test func waitsForOneAnswerAtATime() async throws {
        let model = await open()
        let conversation = start(model, pause: .milliseconds(200))
        let answer = Task { await conversation.ask(total, model) }
        while conversation.asking == nil { await Task.yield() }
        let asking = try #require(conversation.asking)
        #expect(conversation.lines == [.init(id: asking.id, question: total)])
        #expect(conversation.hasStarted && conversation.canClear && conversation.turns.isEmpty)
        conversation.question = "언제야?"
        #expect(!conversation.canSend)
        await conversation.ask(conversation.question, model)
        #expect(conversation.question == "언제야?")
        await answer.value
        #expect(conversation.turns.map(\.id) == [asking.id] && conversation.lines.map(\.id) == [asking.id])
        #expect(!conversation.isWaiting && conversation.canSend)
    }

    @Test func clearingDropsTheAnswerOnItsWay() async {
        let model = await open()
        let conversation = start(model, pause: .milliseconds(200))
        let answer = Task { await conversation.ask(total, model) }
        while conversation.asking == nil { await Task.yield() }
        let old = conversation.asking?.id
        conversation.clear()
        #expect(!conversation.hasStarted && !conversation.canClear)
        // 바로 다시 물어도 늦게 온 답이 새 말풍선을 채우지 않는다.
        await conversation.ask("넷플릭스 구독료 얼마야?", model)
        await answer.value
        #expect(conversation.turns.map(\.question) == ["넷플릭스 구독료 얼마야?"] && conversation.turns.first?.id != old)
    }

    /// 답을 기다리는 동안에는 앞의 카드를 누를 수 없고, 그 사이에 바뀐 기록까지 보고 저장할지 정한다.
    @Test func aCardStaysPutWhileAnAnswerIsOnItsWay() async throws {
        let model = await open()
        let conversation = start(model, pause: .milliseconds(500))
        await conversation.ask(said, model)
        let card = try #require(conversation.turns.last?.id)
        let answer = Task { await conversation.ask("응", model) }
        while conversation.asking == nil { await Task.yield() }
        await conversation.record(card, model)
        conversation.decline(card)
        #expect(conversation.turns.last?.record?.state == .waiting)
        #expect(await model.save(ExpenseDraft(service: "spotify", amount: "10900", day: "12")) == nil)
        await answer.value
        #expect(conversation.turns.map(\.question) == [said, "응"] && conversation.turns.last?.title == "다시 말해 주세요")
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
    }

    // MARK: 말로 기록하기

    @Test func recordsOnlyAfterTheButtonAndTakesItBack() async throws {
        let model = await open()
        let conversation = start(model)
        let before = model.ledger
        await conversation.ask(said, model)
        let turn = try #require(conversation.turns.last)
        #expect(turn.record?.state == .waiting && turn.record?.confirmTitle == "기록하기" && conversation.related.isEmpty)
        #expect(turn.record?.status == "저장 전이에요" && !turn.body.isEmpty)
        #expect(turn.record?.items.first?.rows.contains { $0.value.contains("9,500원") } == true)
        #expect(model.ledger == before)
        await conversation.record(turn.id, model)
        #expect(conversation.turns.last?.record?.state == .saved && conversation.turns.last?.record?.canUndo == true)
        // "누르기 전에는 저장하지 않아요"는 저장한 카드와 어긋난다.
        #expect(conversation.turns.last?.record?.status == "기록했어요" && conversation.turns.last?.body.isEmpty == true)
        #expect(conversation.related.isEmpty)
        #expect(model.book.expenses.contains { $0.title == "티빙" } && model.events.first == "대화로 기록")
        // 두 번 눌러도 한 번만 저장한다.
        await conversation.record(turn.id, model)
        #expect(model.book.expenses.count { $0.title == "티빙" } == 1 && conversation.turns.count == 1)
        await conversation.undo(turn.id, model)
        #expect(conversation.turns.first?.record?.state == .undone && model.ledger == before)
    }

    /// 단추로 되돌려도 답이 새로 나온다. 말로 되돌린 것과 물은 말만 다르다.
    @Test func undoingAnswersTheSameEitherWay() async {
        let model = await open()
        let conversation = start(model)
        for spoken in [nil, "되돌려줘"] {
            await conversation.ask(said, model)
            await conversation.record(conversation.turns[0].id, model)
            if let spoken { await conversation.ask(spoken, model) } else { await conversation.undo(conversation.turns[0].id, model) }
            #expect(conversation.turns.count == 2 && conversation.turns[0].record?.status == "되돌렸어요")
            #expect(conversation.turns[0].record?.canUndo == false)
            #expect(conversation.turns[1].question == spoken && conversation.turns[1].title == "티빙 기록을 뺐어요." && conversation.turns[1].body.isEmpty)
            #expect(conversation.lastSent == conversation.turns[spoken == nil ? 0 : 1].id)
            conversation.clear()
        }
    }

    @Test func answersInWordsWorkLikeTheButtons() async {
        let model = await open()
        let conversation = start(model)
        await conversation.ask(said, model)
        await conversation.ask("응", model)
        #expect(conversation.turns.map(\.title).last == "기록했어요" && conversation.turns.first?.record?.state == .saved)
        #expect(conversation.related == ["되돌려줘", "지금 뭐부터 챙겨야 해?"])
        #expect(model.book.expenses.contains { $0.title == "티빙" })
        await conversation.ask("되돌려줘", model)
        // 되돌렸다는 말은 카드가 하고, 답은 무엇을 되돌렸는지만 말한다.
        #expect(conversation.turns.map(\.title).last == "티빙 기록을 뺐어요." && conversation.turns.last?.detail.isEmpty == true)
        #expect(conversation.turns.first?.record?.state == .undone)
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
        // 단추로 되돌린 뒤에는 "되돌려줘"를 권하지 않는다.
        await conversation.ask(said, model)
        await conversation.ask("응", model)
        await conversation.undo(conversation.turns[conversation.turns.count - 2].id, model)
        #expect(conversation.related == ["이번 달 정기지출 얼마야?", "오늘 확인할 구독은?", "구독료는 얼마야?"])
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
        conversation.clear()
        // 고친 카드와 거절한 카드로는 저장할 수 없다.
        await conversation.ask(said, model)
        await conversation.ask("아니 10,500원", model)
        #expect(conversation.turns.compactMap(\.record).map(\.state) == [.replaced, .waiting])
        #expect(conversation.turns.last?.record?.items.first?.rows.contains { $0.value.contains("10,500원") } == true)
        await conversation.ask("아니", model)
        #expect(conversation.turns.compactMap(\.record).map(\.state) == [.replaced, .declined])
        #expect(conversation.turns.compactMap(\.record).map(\.status) == ["아래에서 고친 내용을 확인해 주세요", "기록하지 않았어요"])
        for turn in conversation.turns { await conversation.record(turn.id, model) }
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
    }

    @Test func aCorrectedDepositAndReviewAreSavedAndUndoneTogether() async throws {
        let model = await open(), conversation = start(model)
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "500000", day: "27")) == nil)
        let id = try #require(model.book.plans.first?.id)
        #expect(await model.save(GoalDraft(title: "여행", amount: "2400000")).problem == nil)
        let before = model.ledger, goals = model.book.goals.goals
        await conversation.ask("여행 적금을 70만 원으로 올리고 다음 납입일에 확인할 일도 챙겨 줘", model)
        let old = try #require(conversation.turns.last)
        #expect(old.record?.items.count == 2 && old.record?.form == nil)
        await conversation.ask("아니 62만 원", model)
        let revised = try #require(conversation.turns.last?.record)
        #expect(revised.items.count == 2 && revised.items.first?.rows.contains { $0.value.contains("620,000원") } == true)
        await conversation.record(old.id, model)
        #expect(model.ledger == before)
        await conversation.ask("응", model)
        #expect(model.planDraft(id)?.amount == "620000" && model.book.goals.goals == goals)
        let task = try #require(model.book.goals.tasks.first)
        #expect(model.book.goals.tasks.count == 1 && task.ideaKey != nil && task.goalID == nil && task.next == nil)
        await conversation.ask("되돌려줘", model)
        #expect(model.ledger == before)
    }

    @Test func editingAnAmountRetiresOnlyTheEditedCard() async throws {
        let model = await open(), conversation = start(model)
        await conversation.ask("월급 300만원 25일", model)
        await conversation.ask(said, model)
        let old = try #require(conversation.turns.last)
        conversation.edit(old)
        conversation.question = "티빙 10,500원 매달 3일"
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.compactMap(\.record).map(\.state) == [.waiting, .replaced, .waiting])
        await conversation.record(old.id, model)
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
        await conversation.ask("응", model)
        #expect(model.book.expenses.filter { $0.title == "티빙" }.compactMap(\.price) == ["10,500원"])
        await conversation.ask("되돌려줘", model)
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
    }

    @Test func replayingAnOldConfirmationCannotAcceptAnotherCard() async throws {
        let model = await open(), conversation = start(model)
        await conversation.ask(said, model)
        await conversation.ask("아니 10,500원", model)
        let correction = try #require(conversation.turns.last)
        conversation.edit(correction)
        conversation.question = "응"
        await conversation.ask(conversation.question, model)
        #expect(conversation.turns.last?.title == "다시 말해 주세요")
        #expect(!model.book.expenses.contains { $0.title == "티빙" })
    }

    /// 새 기록을 되묻고 답하는 동안 앞에서 확인을 기다리던 다른 기록은 그대로 둔다.
    @Test func anotherRecordKeepsWaiting() async throws {
        let model = await open()
        let conversation = start(model)
        await conversation.ask("월급 300만원 25일", model)
        for answer in ["취소", "5일"] {
            await conversation.ask("헬스장 5만원", model)
            #expect(conversation.turns.last?.record == nil)
            await conversation.ask(answer, model)
            #expect(conversation.turns.first?.record?.state == .waiting)
        }
        #expect(conversation.turns.last?.record?.state == .waiting)
        await conversation.record(try #require(conversation.turns.first?.id), model)
        #expect(model.book.plans.count == 1)
    }

    /// 확인을 기다리는 사이에 기록이 바뀌면 다시 읽어야 저장할 수 있다.
    @Test func aCardExpiresWhenTheRecordsChange() async throws {
        let model = await open()
        let conversation = start(model)
        await conversation.ask(said, model)
        #expect(await model.save(ExpenseDraft(service: "spotify", amount: "10900", day: "12")) == nil)
        let turn = try #require(conversation.turns.last)
        await conversation.record(turn.id, model)
        #expect(conversation.turns.last?.record?.state == .waiting && conversation.turns.last?.isStale == true)
        await conversation.ask("응", model)
        #expect(conversation.turns.last?.title == "다시 말해 주세요" && !model.book.expenses.contains { $0.title == "티빙" })
        await conversation.askAgain(turn, model)
        #expect(conversation.turns.last?.record?.state == .waiting && conversation.turns.last?.isStale == false)
    }

    @Test func nothingWrittenLaterIsLostByUndo() async throws {
        let model = await open()
        let conversation = start(model)
        await conversation.ask(said, model)
        let turn = try #require(conversation.turns.last)
        await conversation.record(turn.id, model)
        #expect(await model.save(ExpenseDraft(service: "spotify", amount: "10900", day: "12")) == nil)
        await conversation.undo(turn.id, model)
        let record = conversation.turns.first?.record, answer = conversation.turns.last
        let reason = "그 뒤에 기록이 또 바뀌어 되돌리지 못했어요. 해당 화면에서 고쳐 주세요."
        #expect(record?.state == .saved && record?.canUndo == false && record?.problem == reason)
        #expect(answer?.question == nil && answer?.title == "되돌리지 못했어요" && answer?.detail == reason)
        #expect(Set(model.book.expenses.map(\.title)).isSuperset(of: ["티빙", "Spotify Premium"]))
    }

    /// 말한 값은 입력 화면에 채우고, 말하지 않은 값은 적어 둔 그대로 보여 준다.
    @Test func fillsTheFormWithWhatWasSaid() async throws {
        let model = await open()
        let conversation = start(model)
        func form(_ text: String) async -> SpokenDraft? {
            await conversation.ask(text, model)
            return conversation.turns.last?.record?.form
        }
        let id = try #require(model.book.expenses.first { $0.title == "넷플릭스" }?.id)
        var changed = try #require(model.expenseDraft(id))
        changed.amount = "18900"
        #expect(await form("넷플릭스 18,900원으로 바꿔줘") == .expense(changed))
        #expect(await form("월급 300만원 25일") == .plan(PlanDraft(kind: "SALARY", amount: "3000000", day: "25")))
        guard case .asset(let asset) = await form("예금 500만원 있어") else {
            Issue.record("자산 입력 화면을 열 수 있어야 한다")
            return
        }
        #expect(asset.kind == "DEPOSIT" && asset.amount == "5000000" && asset.id == nil && model.check(asset).isReady)
        #expect(await form("통신비 지워줘") == nil && conversation.turns.last?.record?.confirmTitle == "지우기")
    }

    /// 카드에서 연 화면에서 저장하면 말한 값이 아니라 저장한 값이 카드에 남고, 그 자리에서 되돌린다.
    @Test(arguments: ["티빙 9,500원 매달 3일", "넷플릭스 18,900원으로 바꿔줘", "월급 300만원 25일", "예금 500만원 있어", "넷플릭스 해지 신청했어"])
    func theCardShowsWhatItsScreenSaved(_ text: String) async throws {
        let model = await open()
        let conversation = start(model)
        let before = model.ledger
        await conversation.ask(text, model)
        let turn = try #require(conversation.turns.last)
        let form = try #require(turn.record?.form)
        let saved = switch form {
        case .expense: "13,900원"
        case .plan: "3,100,000원"
        case .asset: "6,000,000원"
        case .followUp: "서비스 직접 결제"
        }
        let problem = await conversation.keeping(turn.id, model) {
            switch form {
            case .expense(var draft):
                draft.amount = "13900"
                return await model.save(draft)
            case .plan(var draft):
                draft.amount = "3100000"
                return await model.save(draft)
            case .asset(var draft):
                draft.amount = "6000000"
                return await model.save(draft)
            case .followUp(let draft):
                return await model.save(FollowUpDraft(service: draft.service, channel: "WEB", requested: draft.requested, due: model.today + 20))
            }
        }
        #expect(problem == nil && model.ledger != before && conversation.turns.count == 1)
        let record = try #require(conversation.turns.last?.record)
        #expect(record.state == .saved && record.status == "화면에서 기록했어요" && record.canUndo)
        #expect(record.items.count == 1 && record.items[0].rows.contains { $0.value == saved })
        #expect(conversation.related.isEmpty)
        await conversation.undo(turn.id, model)
        #expect(conversation.turns.first?.record?.state == .undone && model.ledger == before)
    }

    @Test func theCardSaysWhenItsScreenDeletedTheRecord() async throws {
        let model = await open()
        let conversation = start(model)
        let before = model.ledger
        await conversation.ask("넷플릭스 18,900원으로 바꿔줘", model)
        let id = try #require(conversation.turns.last?.id)
        let expense = try #require(model.book.expenses.first { $0.title == "넷플릭스" }?.id)
        #expect(await conversation.keeping(id, model) { await model.deleteExpense(expense) } == nil)
        #expect(conversation.turns.last?.record?.status == "화면에서 지웠어요")
        // 화면에서 저장한 카드도 말로 되돌린다.
        await conversation.ask("되돌려줘", model)
        #expect(conversation.turns.last?.title == "넷플릭스 기록을 다시 넣었어요." && model.ledger == before)
    }

    /// 앞의 카드를 저장해도 지금 묻던 주제는 그대로 잇는다.
    @Test func anOlderCardLeavesTheSubjectAlone() async throws {
        let model = await open()
        let conversation = start(model)
        await conversation.ask(said, model)
        await conversation.ask("넷플릭스 구독료 얼마야?", model)
        guard case .expense(let draft) = conversation.turns.first?.record?.form else {
            Issue.record("정기지출 입력 화면을 열 수 있어야 한다")
            return
        }
        #expect(await conversation.keeping(conversation.turns[0].id, model) { await model.save(draft) } == nil)
        #expect(conversation.turns.first?.record?.state == .saved && conversation.related.contains(follow))
    }

    // MARK: 남기고 비우기

    @Test func keepsAnswersAndMarksTheOnesThatMayBeWrong() async throws {
        let model = await open()
        let conversation = start(model)
        await conversation.ask(total, model)
        #expect(conversation.turns.first?.isFromLedger == true)
        // 점검을 예약해도 답은 그대로 맞다.
        #expect(await model.save(TaskDraft(title: "점검", due: model.today + 9)) == nil)
        conversation.refresh(model)
        #expect(conversation.turns.first?.isStale == false)
        #expect(await model.save(ExpenseDraft(service: "spotify", amount: "10900", day: "12")) == nil)
        conversation.refresh(model)
        let old = try #require(conversation.turns.first)
        #expect(old.isStale && conversation.turns.count == 1)
        await conversation.askAgain(old, model)
        #expect(conversation.turns.count == 2 && conversation.turns[1].title.contains("82,900원") && !conversation.turns[1].isStale)
    }

    /// 예시와 내 기록, 지운 기록과 새 기록을 한 대화에 섞지 않는다.
    @Test func forgetsEverythingWhenAllRecordsAreReplaced() async {
        let model = await open()
        let conversation = start(model)
        func talk() async {
            await conversation.ask("넷플릭스 구독료 얼마야?", model)
            conversation.question = "적던 말"
            #expect(!conversation.turns.isEmpty)
        }
        func isEmpty() -> Bool {
            conversation.refresh(model)
            return conversation.turns.isEmpty && !conversation.canClear
        }
        await talk()
        model.startExample("TRIP")
        #expect(isEmpty())
        await talk()
        await model.resumeLive()
        #expect(isEmpty())
        await talk()
        #expect(await model.eraseEverything(settings: UserDefaults(suiteName: UUID().uuidString)!))
        #expect(isEmpty())
        #expect(conversation.welcome?.asks == ["넷플릭스 해지 방법 알려줘", "해지했는데 또 결제됐어"])
    }

    @Test func startsWithExamplesAndQuestions() async {
        let model = await open()
        let conversation = start(model)
        #expect(conversation.welcome?.examples == ["넷플릭스 17,000원 매달 5일", "월급 300만원 25일", "예금 500만원 있어"])
        #expect(conversation.welcome?.asks.contains(total) == true)
    }

    @Test func showsEveryAmountOfThePlan() async throws {
        let model = await open()
        model.startExample("TRIP")
        let conversation = start(model)
        await conversation.askPlan(model)
        #expect(conversation.turns.map(\.question) == ["이번 달 저축할 수 있는 돈이 얼마야?"])
        let plan = try #require(conversation.turns.first?.plan)
        #expect(plan.reserved == "800,000원" && plan.left == "2,104,000원" && !plan.isShort)
        #expect(plan.rows.map(\.price) == ["3,000,000원", "96,000원", "500,000원", "300,000원"])
        #expect(model.book.goals.planLabel == "가족 여행 목표 검토")
    }

    @Test func opensTheGoalAndItsCheck() async {
        let model = await open()
        model.startExample("TRIP")
        let conversation = start(model)
        await conversation.ask("목표 진행 상황 보여줘", model)
        #expect(conversation.turns.last?.action == .goal("trip") && conversation.turns.last?.actionTitle == "목표 보기")
        await conversation.ask("다음 점검 예약해 줘", model)
        #expect(conversation.turns.last?.action == .addTask(goal: "trip") && conversation.turns.last?.actionTitle == "점검 일정 열기")
    }

    /// 가장 먼저 챙길 일은 오늘 화면의 첫 제안과 같고, 같은 곳을 연다.
    @Test func theFirstSuggestionOpensWhereTodayDoes() async throws {
        let model = await open()
        #expect(await model.save(AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "2400000", hasMaturity: true, maturity: model.today + 6)) == nil)
        let first = try #require(model.book.board.picks.first)
        let conversation = start(model)
        await conversation.ask("뭐부터 챙겨야 해?", model)
        #expect(conversation.turns.last?.action == .idea(first.id) && conversation.turns.last?.title.contains(first.title) == true)
        let router = Router()
        router.open(.idea(first.id), model.book)
        if case .sheet(let sheet) = first.target { #expect(router.sheet == sheet) }
        if case .screen(let screen) = first.target { #expect(router[path: .today] == [screen]) }
    }

    /// 결제처를 말했으면 다시 묻지 않고 그 순서를 연다.
    @Test func opensTheGuideOfTheChannelThatWasSaid() async {
        let model = await open()
        let conversation = start(model)
        await conversation.ask("챗GPT 해지 방법 알려줘", model)
        #expect(conversation.turns.last?.choices.contains("App Store에서 결제했어") == true)
        await conversation.ask("App Store에서 결제했어", model)
        #expect(conversation.turns.last?.action == .guide("chatgpt", route: "APPLE"))
        let router = Router()
        router.open(.guide("chatgpt", route: "APPLE"), model.book)
        guard case .cancel(let service, let route) = router.sheet else {
            Issue.record("해지 순서를 바로 열어야 한다")
            return
        }
        #expect(service?.id == "chatgpt" && route?.id == "APPLE")
    }

    /// 대화는 하나뿐이라 화면을 여러 겹 쌓지 않는다.
    @Test func theChatIsNeverStackedTwice() {
        let router = Router()
        router.open(.assistant)
        router.open(.month)
        router.open(.assistant)
        #expect(router[path: .today] == [.assistant])
        router.select(.assistant)
        router.open(.month)
        router.open(.assistant)
        #expect(router[path: .assistant].isEmpty)
    }

    @Test func offersTwoWordingsForAnInquiry() async throws {
        let model = await open()
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        let id = try #require(model.book.records.first?.id)
        #expect(await model.review(id, .charged) == nil)
        let conversation = start(model)
        #expect(conversation.welcome?.asks.first == "재결제 문의 문구 써줘")
        await conversation.ask("재결제 문의 문구 써줘", model)
        let turn = try #require(conversation.turns.last)
        let draft = try #require(turn.draft)
        #expect(turn.action == .record(id) && draft.original != draft.polished)
        #expect(draft.original.contains("넷플릭스 구독 해지를 신청했습니다") && draft.polished.contains("넷플릭스 구독 해지를 신청했습니다"))
    }

    @Test func checksItsOwnArithmetic() async {
        let conversation = Conversation(pause: .zero)
        #expect(conversation.isHealthy == nil)
        await conversation.inspect()
        #expect(conversation.isHealthy == true)
    }
}
