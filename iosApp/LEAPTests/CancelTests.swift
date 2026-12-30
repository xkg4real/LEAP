import Foundation
import Testing
@testable import LEAP

/// 채팅의 해지 카드. 무엇을 열고 적을지는 `shared`의 시험이 확인한다. 여기서는 단계가 옮겨 가는 것과, 저장하고 되돌리는 것, 대화에 남는 것을 본다.
@MainActor
struct CancelTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private let task = "새봄헬스 결제가 멈췄는지 확인"

    /// 두 구독 모두 닷새 뒤에 결제된다. 새봄헬스는 앱이 해지 화면을 모르는 구독이다.
    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "170000", cycle: 12, next: model.today + 5)) == nil)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "새봄헬스", amount: "360000", cycle: 12, next: model.today + 5)) == nil)
        return model
    }

    /// 물은 뒤 마지막 답에 붙은 카드.
    private func ask(_ text: String, _ model: LedgerModel, _ conversation: Conversation = Conversation(pause: .zero)) async throws -> Shown {
        await conversation.ask(text, model)
        let turn = try #require(conversation.turns.last)
        #expect(turn.cancel != nil, "\(text)")
        return Shown(conversation: conversation, id: turn.id)
    }

    @MainActor
    private struct Shown {
        let conversation: Conversation
        let id: Conversation.Turn.ID

        var card: CancelCard { conversation.turns.first { $0.id == id }!.cancel! }
        func press(_ act: (inout CancelFlow) -> Void) { conversation.press(id, act) }
        func start() -> String? { (conversation.press(id) { $0.start() } ?? nil)?.absoluteString }
        /// 해지하기를 누르고 다녀온다.
        func visit() {
            _ = start()
            conversation.comeBack()
            #expect(card.stage == .checking && card.status == "해지를 마쳤나요?")
        }
    }

    private func value(_ title: String, _ card: CancelCard) -> String? { card.rows.first { $0.title == title }?.value }

    // MARK: 묻고 열기

    @Test func nothingOpensUntilTheBillerAndTheButtonAreChosen() async throws {
        let model = await open()
        let shown = try await ask("넷플릭스 해지해 줘", model)
        #expect(shown.card.stage == .asking && shown.card.status == "넷플릭스를 해지할까요?" && shown.card.channel == nil)
        #expect(value("다음 결제일", shown.card) == LocalDay.text(model.today + 5) && value("1년에 줄어드는 금액", shown.card) == "170,000원")
        #expect(shown.card.channels.map(\.title) == ["서비스 직접 결제", "Apple App Store", "통신사·제휴사", "잘 모르겠어요"])
        #expect(shown.start() == nil && shown.card.stage == .asking)
        shown.press { $0.pick("WEB") }
        #expect(shown.card.channel?.id == "WEB" && shown.card.promise == "넷플릭스 멤버십 관리 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.")
        #expect(shown.start() == "https://www.netflix.com/cancelplan")
        #expect(shown.card.stage == .opened && shown.card.status == "화면을 열었어요" && !shown.card.opensSteps && shown.card.request == nil)
        // 급하게 한 번 더 눌러도 다시 열지 않고, 연 것만으로 적지 않는다.
        #expect(shown.start() == nil && model.book.records.isEmpty)
    }

    /// 해지는 되돌리기 어려워 말로 시작하지 않는다. 결제처를 말하면 그것을 담은 카드가 새로 나온다.
    @Test func wordsOnlyChooseTheBiller() async throws {
        let model = await open()
        let shown = try await ask("넷플릭스 해지해 줘", model)
        await shown.conversation.ask("응", model)
        #expect(shown.conversation.turns.last?.title == "카드에서 골라 주세요" && shown.card.stage == .asking)
        // 번호가 섞여 보내지 않은 말 뒤에도 이어서 답할 수 있다.
        await shown.conversation.ask("카드번호 1234-5678-9012-3456", model)
        #expect(shown.conversation.problem != nil)
        let next = try await ask("애플", model, shown.conversation)
        #expect(next.card.channel?.id == "APPLE" && next.card.stage == .asking && shown.card.channel == nil)
    }

    @Test func comingBackAsksAndNotYetOpensAgain() async throws {
        let model = await open()
        let shown = try await ask("넷플릭스 해지해 줘", model)
        shown.conversation.comeBack()
        #expect(shown.card.stage == .asking)
        shown.press { $0.pick("APPLE") }
        for _ in 0..<2 {
            #expect(shown.start() == "https://account.apple.com/account/manage/section/subscriptions")
            shown.conversation.comeBack()
            #expect(shown.card.status == "해지를 마쳤나요?")
            shown.press { $0.later() }
            // 고른 결제처는 남는다.
            #expect(shown.card.stage == .asking && shown.card.channel?.id == "APPLE")
        }
        #expect(model.book.records.isEmpty)
        // 바꾸면 다시 골라야 시작한다.
        shown.press { $0.pick(nil) }
        #expect(shown.start() == nil && shown.card.stage == .asking)
    }

    @Test func keepingEndsTheCard() async throws {
        let model = await open()
        let shown = try await ask("직접 결제한 넷플릭스 해지해 줘", model)
        shown.press { $0.keep() }
        #expect(shown.card.stage == .kept && shown.card.status == "그대로 두었어요")
        shown.press { $0.later() }
        #expect(shown.start() == nil && shown.card.stage == .kept && model.book.records.isEmpty)
    }

    /// 답을 기다리는 동안에는 카드를 누를 수 없다.
    @Test func theCardStaysPutWhileAnAnswerIsOnItsWay() async throws {
        let model = await open()
        let conversation = Conversation(pause: .milliseconds(300))
        let shown = try await ask("직접 결제한 넷플릭스 해지해 줘", model, conversation)
        let answer = Task { await conversation.ask("이번 달 정기지출 얼마야?", model) }
        while conversation.asking == nil { await Task.yield() }
        shown.press { $0.keep() }
        #expect(shown.start() == nil && shown.card.stage == .asking)
        await answer.value
        shown.press { $0.keep() }
        #expect(shown.card.stage == .kept)
    }

    // MARK: 사이트

    /// 적기만 한 사이트로는 시작하지 않는다. 그 사이트에서 무엇을 하는지 보고 한 번 더 누르게 한다.
    @Test func aTypedSiteIsShownBeforeItOpens() async throws {
        let model = await open()
        let shown = try await ask("직접 결제한 새봄헬스 해지해 줘", model)
        #expect(shown.card.asksSite && shown.card.site == nil && shown.card.promise == "해지하는 순서와 보낼 문구를 알려드려요. 신청은 직접 해 주세요.")
        // 적지 않아도 되는 칸이다. 빈 채로 완료를 눌러도 잘못 적었다고 하지 않는다.
        for blank in ["", "  "] {
            shown.press { $0.type(blank) }
            #expect(shown.conversation.press(shown.id) { $0.visit(blank) } == true)
            #expect(!shown.card.isMisread && shown.card.asksSite && shown.card.site == nil && shown.card.stage == .asking)
        }
        shown.press { $0.type("새봄 헬스장") }
        #expect(shown.start() == nil && shown.card.isMisread && shown.card.typed == "새봄 헬스장" && shown.card.stage == .asking)
        // 입력란이 같은 글을 다시 넣어도 안내는 남는다.
        shown.press { $0.type("새봄 헬스장") }
        #expect(shown.card.isMisread)
        shown.press { $0.type("https://www.Example.com/plans?id=1") }
        #expect(!shown.card.isMisread)
        #expect(shown.start() == nil && shown.card.stage == .asking && shown.card.site == "www.example.com" && shown.card.typed.isEmpty)
        #expect(shown.card.promise == "www.example.com 화면을 열어요. 마지막 버튼은 직접 눌러 주세요.")
        #expect(shown.start() == "https://www.example.com/")
        shown.press { $0.later() }
        shown.press { $0.visit(nil) }
        #expect(shown.card.site == nil && shown.card.asksSite)
        shown.press { $0.type(String(repeating: "a", count: 300)) }
        #expect(shown.card.typed.count == 200)
    }

    /// 결제처를 바꿔도 적던 글은 남고, 사이트를 묻지 않는 결제처는 막지 않는다.
    @Test func aTypedSiteWaitsOnlyWhereItIsAsked() async throws {
        let model = await open()
        let shown = try await ask("직접 결제한 새봄헬스 해지해 줘", model)
        shown.press { $0.type("example.com") }
        shown.press { $0.pick("GOOGLE_PLAY") }
        #expect(!shown.card.asksSite && shown.card.typed == "example.com")
        #expect(shown.start() == "https://play.google.com/store/account/subscriptions")
        shown.press { $0.later() }
        shown.press { $0.pick("WEB") }
        #expect(shown.card.asksSite && shown.card.typed == "example.com")
    }

    // MARK: 메일과 열지 못했을 때

    /// 받는 곳과 문구를 메일 앱에 써 둔다. 안드로이드와 같은 글자로 넘긴다.
    @Test func aWrittenMailKeepsItsLines() async throws {
        let mail = URL.mail(to: "care@superhuman.com", subject: "Cancel my Grammarly subscription", body: "Hello & bye?\nAccount email: ")
        #expect(mail?.absoluteString == "mailto:care@superhuman.com?subject=Cancel%20my%20Grammarly%20subscription&body=Hello%20%26%20bye%3F%0AAccount%20email%3A%20")
        let model = await open()
        let shown = try await ask("그래머리 해지해 줘", model)
        shown.press { $0.pick("WEB") }
        let link = try #require(shown.start())
        #expect(link.hasPrefix("mailto:care@superhuman.com?subject=Cancel%20my%20Grammarly%20subscription&body=Hello.%20"))
        #expect(link.hasSuffix("%0AAccount%20email%3A%20") && shown.card.status == "메일 앱에 써 뒀어요" && shown.card.request == nil)
        // 메일 앱이 없으면 받는 곳과 문구를 보여 준다.
        shown.conversation.failedToOpen(shown.id)
        #expect(shown.card.status == "메일 앱을 열 수 없어요" && shown.card.problem == "care@superhuman.com로 아래 문구를 보내 주세요.")
        #expect(shown.card.request?.hasSuffix("Account email: ") == true && shown.card.opensSteps)
    }

    /// 열지 못하거나 저장하지 못하면 까닭과 순서를 보이고, 다시 할 수 있다.
    @Test func failingToOpenOrSaveSaysWhyAndKeepsTheWay() async throws {
        let model = await open()
        let shown = try await ask("직접 결제한 넷플릭스 해지해 줘", model)
        _ = shown.start()
        shown.conversation.failedToOpen(shown.id)
        #expect(shown.card.stage == .opened && shown.card.status == "화면을 열 수 없어요" && shown.card.opensSteps)
        #expect(shown.card.problem == "인터넷 앱에서 www.netflix.com/cancelplan를 열어 주세요.")
        // 카드가 떠 있는 사이에 같은 기록을 다른 화면에서 적었다.
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today, due: model.today + 5)) == nil)
        #expect(await shown.conversation.finishCancel(shown.id, model) == nil)
        #expect(shown.card.stage == .checking && shown.card.opensSteps && model.book.records.count == 1)
        #expect(shown.card.problem == "같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요.")
        shown.press { $0.later() }
        #expect(shown.card.stage == .asking && shown.card.problem == nil)
        // 다시 묻는 동안 늦게 온 소식은 버린다.
        shown.conversation.failedToOpen(shown.id)
        #expect(shown.card.problem == nil)
    }

    // MARK: 적고 되돌리기

    @Test func finishingRecordsOnceAndCanBeTakenBack() async throws {
        let model = await open()
        let before = model.ledger
        let shown = try await ask("직접 결제한 넷플릭스 해지해 줘", model)
        let conversation = shown.conversation, talk = conversation.turns.map(\.title), related = conversation.related
        // 묻는 동안에는 마쳤다고 할 수 없다.
        #expect(await conversation.finishCancel(shown.id, model) == nil && model.ledger == before)
        shown.visit()
        for _ in 0..<2 { #expect(await conversation.finishCancel(shown.id, model) == nil) }
        let record = try #require(model.book.records.first)
        #expect(model.book.records.count == 1 && record.channel.id == "WEB" && record.due == LocalDay.text(model.today + 5))
        #expect(record.requested == LocalDay.text(model.today) && model.events.first == "대화로 기록")
        #expect(shown.card.stage == .recorded && shown.card.status == "해지 기록을 남겼어요" && shown.card.canUndo)
        #expect(shown.card.checkDate == LocalDay.text(model.today + 5) && shown.card.after == "그날이 지나면 또 결제됐는지 확인해 주세요.")
        // 대화의 주제와 말풍선은 그대로라, 되돌려 달라고 하면 카드를 가리킨다.
        #expect(conversation.turns.map(\.title) == talk && conversation.related == related)
        await conversation.takeBackCancel(shown.id, model)
        #expect(shown.card.stage == .checking && model.ledger == before && model.events.first == "대화 기록 되돌리기")
        #expect(conversation.turns.map(\.title) == talk && conversation.related == related)
        await conversation.ask("되돌려줘", model)
        #expect(conversation.turns.last?.title == "카드에서 되돌릴 수 있어요")

        // 그 뒤에 다른 기록이 바뀌었으면 되돌리지 못한 까닭만 적는다.
        #expect(await conversation.finishCancel(shown.id, model) == nil)
        #expect(await model.save(ExpenseDraft(service: "tving", amount: "9500", day: "3")) == nil)
        await conversation.takeBackCancel(shown.id, model)
        #expect(shown.card.stage == .recorded && !shown.card.canUndo && model.book.records.count == 1)
        #expect(shown.card.problem == "그 뒤에 기록이 또 바뀌어 되돌리지 못했어요. 해당 화면에서 고쳐 주세요.")
    }

    /// 해지 카드가 남긴 기록 때문에 그 답을 다시 물어보게 하지 않는다. 같은 구독을 또 말하면 그 기록을 연다.
    @Test func finishingTheCancellationDoesNotAskAgain() async throws {
        let model = await open()
        let shown = try await ask("직접 결제한 넷플릭스 해지해 줘", model)
        shown.visit()
        #expect(await shown.conversation.finishCancel(shown.id, model) == nil)
        #expect(shown.conversation.turns.last?.isFromLedger == false)
        await shown.conversation.ask("넷플릭스 해지해 줘", model)
        let record = try #require(model.book.records.first?.id)
        #expect(shown.conversation.turns.last?.cancel == nil && shown.conversation.turns.last?.action == .record(record))
    }

    /// 다음 결제일을 모르면 고른 결제처로 입력 화면을 연다. 적지 않고 닫으면 그대로이고, 저장하면 카드가 이어받는다.
    @Test func anUnknownPaymentDayIsAskedOnTheRecordScreen() async throws {
        let model = await open()
        let before = model.ledger
        let shown = try await ask("직접 결제한 스포티파이 해지해 줘", model)
        let conversation = shown.conversation, talk = conversation.turns.map(\.title), related = conversation.related
        #expect(shown.card.rows.isEmpty)
        // 다른 앱에 다녀오지 않고 바로 마쳤다고 해도, 날짜를 묻는 화면을 닫으면 마쳤는지 묻는다.
        _ = shown.start()
        #expect(shown.card.stage == .opened && shown.card.asksDay)
        let form = await conversation.finishCancel(shown.id, model)
        #expect(form == .followUp(FollowUpDraft(service: "spotify", channel: "WEB", requested: model.today)))
        #expect(shown.card.stage == .checking && shown.card.status == "해지를 마쳤나요?" && model.ledger == before)
        #expect(await conversation.keeping(shown.id, model) { "저장하지 못했어요" } == "저장하지 못했어요")
        #expect(shown.card.stage == .checking && shown.card.problem == nil)
        let draft = FollowUpDraft(service: "spotify", channel: "WEB", requested: model.today, due: model.today + 9)
        #expect(await conversation.keeping(shown.id, model) { await model.save(draft) } == nil)
        #expect(shown.card.stage == .recorded && shown.card.status == "해지 기록을 남겼어요" && shown.card.checkDate == LocalDay.text(model.today + 9))
        #expect(conversation.turns.map(\.title) == talk && conversation.related == related)
        await conversation.takeBackCancel(shown.id, model)
        #expect(shown.card.stage == .checking && model.ledger == before && model.events.first == "해지 기록 되돌리기")
    }

    /// 해지 기록에 담을 수 없는 구독은 확인할 일로 남긴다.
    @Test func aSubscriptionOutsideTheCatalogLeavesATask() async throws {
        let model = await open()
        let shown = try await ask("새봄헬스 해지해 줘", model)
        #expect(shown.card.channels.count == 5)
        shown.press { $0.pick("WEB") }
        #expect(shown.start() == nil && shown.card.stage == .opened && shown.card.status == "이 순서로 신청해 주세요")
        #expect(shown.card.problem == nil && shown.card.opensSteps && shown.card.request?.contains("새봄헬스 해지를 신청합니다.") == true)
        shown.conversation.comeBack()
        #expect(shown.card.request != nil && !shown.card.asksDay)
        #expect(await shown.conversation.finishCancel(shown.id, model) == nil)
        #expect(shown.card.status == "확인할 일로 남겼어요" && shown.card.after.contains("‘새봄헬스 지워줘’"))
        #expect(model.book.records.isEmpty && model.book.goals.tasks.map(\.title) == [task])
        await shown.conversation.takeBackCancel(shown.id, model)
        #expect(shown.card.stage == .checking && model.book.goals.tasks.isEmpty)
    }

    /// 카드를 둔 채 정기지출을 고치면 카드와 남길 기록이 새 값을 따른다. 고른 결제처와 이미 남긴 기록은 그대로다.
    @Test func theCardFollowsTheChargeItWasMadeFrom() async throws {
        let model = await open()
        let shown = try await ask("넷플릭스 해지해 줘", model)
        shown.press { $0.pick("WEB") }
        func change(_ amount: String, _ days: Int64) async throws {
            var draft = try #require(model.expenseDraft("netflix"))
            draft.amount = amount
            draft.next = model.today + days
            #expect(await model.save(draft) == nil)
            shown.conversation.refresh(model)
        }
        try await change("195000", 20)
        #expect(value("금액", shown.card)?.contains("195,000원") == true && value("다음 결제일", shown.card) == LocalDay.text(model.today + 20))
        #expect(shown.card.channel?.id == "WEB")
        shown.visit()
        try await change("195000", 21)
        #expect(await shown.conversation.finishCancel(shown.id, model) == nil)
        #expect(model.book.records.first?.due == LocalDay.text(model.today + 21))
        try await change("170000", 5)
        #expect(shown.card.stage == .recorded && shown.card.checkDate == LocalDay.text(model.today + 21))
        #expect(value("다음 결제일", shown.card) == LocalDay.text(model.today + 21))
    }

    /// 예시에서 마친 해지는 예시에만 남는다. 예시를 끝내면 카드도 사라진다.
    @Test func anExampleNeverReachesTheRealRecords() async throws {
        let model = await open()
        model.startExample("TRIP")
        let shown = try await ask("직접 결제한 유튜브 프리미엄 해지해 줘", model)
        shown.visit()
        #expect(await shown.conversation.finishCancel(shown.id, model) == nil)
        #expect(shown.card.stage == .recorded && model.book.records.count == 1)
        await model.resumeLive()
        shown.conversation.refresh(model)
        #expect(shown.conversation.turns.isEmpty && model.book.records.isEmpty)
    }
}
