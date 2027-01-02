import Foundation
import Testing
@testable import LEAP

/// 처음 연 대화의 인사와 처음 할 말. 말을 고르는 규칙은 `shared`의 시험이 확인하고, 여기서는 그 말이 화면까지 그대로 오는지 본다.
@MainActor
struct ChatFrontTests {
    private let example = "넷플릭스 17,000원 매달 5일"

    /// 2026년 12월 1일부터 `day`일 뒤의 `hour`시.
    private func greeting(_ hour: Int, after day: Int = 0) throws -> Greeting {
        let date = try #require(Calendar.current.date(from: DateComponents(year: 2026, month: 12, day: 1 + day, hour: hour, minute: 30)))
        return Greeting(at: date)
    }

    @Test(arguments: [
        (4, "안녕하세요"), (5, "좋은 아침입니다"), (10, "좋은 아침입니다"), (11, "안녕하세요"), (13, "안녕하세요"), (14, "좋은 오후입니다"), (17, "좋은 오후입니다"),
        (18, "좋은 저녁입니다"), (21, "좋은 저녁입니다"), (22, "늦은 시간에도 반갑습니다"), (2, "늦은 시간에도 반갑습니다"),
    ])
    func greetsByTheClock(_ hour: Int, _ hello: String) throws {
        #expect(try greeting(hour).hello == hello)
    }

    /// 같은 시각에는 늘 같은 말이고, 시간과 날이 바뀌면 다른 말로 묻는다.
    @Test func asksInDifferentWords() throws {
        let evening = try greeting(19), later = try greeting(20), tomorrow = try greeting(19, after: 1)
        #expect(try greeting(19) == evening)
        #expect(evening.offer != later.offer && evening.offer != tomorrow.offer)
        let offers = try (0..<5).map { try greeting($0).offer }
        #expect(Set(offers).count == 5)
    }

    // MARK: 처음 할 말

    private func welcome(_ drafts: [ExpenseDraft]) async throws -> Conversation.Welcome {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        for draft in drafts { #expect(await model.save(draft) == nil) }
        let conversation = Conversation(pause: .zero)
        conversation.refresh(model)
        return try #require(conversation.welcome)
    }

    /// 기록이 없으면 물을 말이 둘뿐이라 기록의 예를 함께 보여 준다.
    @Test func theFirstDayStartsWithAnExample() async throws {
        let welcome = try await welcome([])
        #expect(welcome.opener == example && welcome.openers == ["넷플릭스 해지 방법 알려줘", "해지했는데 또 결제됐어"])
        #expect(welcome.guidedOpener == example)
    }

    /// 질문은 셋까지만 늘어놓는다. 예는 처음 안내가 가리킬 때만 다시 나온다.
    @Test func laterThreeQuestionsAreEnough() async throws {
        let welcome = try await welcome([ExpenseDraft(service: "netflix", amount: "17000", day: "31")])
        #expect(welcome.openers.count == 3 && welcome.openers == Array(welcome.asks.prefix(3)) && welcome.asks.count > 3)
        #expect(welcome.opener == nil && welcome.guidedOpener == example)
    }

    /// 지난달 말에 확인한 대출은 31일이 지나면 다시 보라는 제안이 앞선다. 자산 질문은 더 보기에 남아야 한다.
    @Test(arguments: [30, 31])
    func assetQuestionStaysInTheGuide(_ days: Int) async throws {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        let loan = AssetDraft(kind: "LOAN", name: "학자금 대출", amount: "1000000")
        #expect(await model.save(loan, on: model.today - Int64(days)) == nil)
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "비상금 통장", amount: "4000000")) == nil)
        let conversation = Conversation(pause: .zero)
        conversation.refresh(model)
        let welcome = try #require(conversation.welcome)
        let question = "내 자산 얼마야?"
        #expect(welcome.openers.contains(question) == (days == 30))
        #expect(welcome.asks.contains(question))
        await conversation.ask(question, model)
        #expect(conversation.turns.last?.title == "순자산 3,000,000원")
    }

    /// 쓰던 글을 덮어쓰거나 고른 말이 사라질 때는 고를 수 없는 까닭을 적는다.
    @Test func saysWhyNothingCanBeChosen() {
        #expect(ChatText.hold(isWaiting: false, isWritten: false) == nil)
        #expect(ChatText.hold(isWaiting: false, isWritten: true) == "쓰던 말을 보내거나 지운 뒤에 고를 수 있어요.")
        #expect(ChatText.hold(isWaiting: true, isWritten: true) == "답이 나온 뒤에 고를 수 있어요.")
        #expect(ChatText.note == "대화는 저장하지 않아요. 계좌·카드번호는 적지 마세요.")
        #expect(ChatText.place(isExample: false) == "내 기록 · 기기에서만 처리" && ChatText.place(isExample: true) == "예시 내역 · 기기에서만 처리")
    }
}

/// 글자판이 올라오거나 글자가 커져도 첫 화면의 글이 겹치지 않는지 셈으로 본다.
struct FrontRoomTests {
    /// 창의 높이가 874이고 위 막대가 116, 아래의 안내부터 `kept`만큼 쓰는 화면.
    private func room(kept: CGFloat) -> FrontRoom { FrontRoom(hanging: 94, bottom: 874 - 116 - kept, middle: 874 / 2 - 116) }

    @Test func greetsInTheMiddleOfTheScreen() {
        let room = room(kept: 230)
        #expect(room.fits(68) && room.place(68, isUp: false) + 68 / 2 == 874 / 2 - 116)
    }

    @Test func nothingOverlapsAtAnyHeight() {
        for kept in stride(from: CGFloat(200), through: 760, by: 7) {
            let room = room(kept: kept)
            for words in [CGFloat(34), 68, 150, 300] where words <= room.limit {
                let isUp = !room.fits(words), top = room.place(words, isUp: isUp)
                #expect(top >= (isUp ? 0 : room.hanging) + FrontRoom.apart - 0.001, "\(kept) \(words)")
                #expect(top + words <= room.bottom - FrontRoom.apart + 0.001, "\(kept) \(words)")
            }
        }
    }

    /// 글자판이 올라오는 동안 인사가 한쪽으로만 조금씩 밀린다.
    @Test func isPushedWithoutJumping() {
        var last = room(kept: 230).place(68, isUp: false)
        for kept in stride(from: CGFloat(230), through: 560, by: 4) where room(kept: kept).fits(68) {
            let now = room(kept: kept).place(68, isUp: false)
            #expect(now <= last + 0.001 && last - now < 12, "\(kept)")
            last = now
        }
    }

    /// 캐릭터가 막대로 올라가면 비워 준 자리까지 넣어 가운데에 놓는다. 자리가 아주 없으면 인사를 비운다.
    @Test func givesUpWhenThereIsNoRoom() {
        let small = room(kept: 600)
        #expect(!small.fits(68) && abs(small.place(68, isUp: true) + 68 / 2 - small.bottom / 2) < 0.001)
        #expect(room(kept: 750).limit == 0 && !room(kept: 750).fits(0))
    }
}
