#if DEBUG
import Foundation
import Testing
@testable import LEAP

/// 기기에서 만든 여러 건의 확인 카드가 승인과 되돌리기 각각 한 번에 파일까지 바뀌는지 본다.
@MainActor
struct BundleTests {
    private let names = ["여행 적금", "비상금", "주택 적금", "월세", "교육 적금", "가족 용돈"]
    private let amounts: [Int64] = [70, 25, 35, 65, 12, 18]

    private func price(_ index: Int) -> String { Won(amounts[index] * 10_000).text }

    private func request(_ count: Int) -> String {
        let list = (0..<count).map { "\(names[$0]) \(amounts[$0])만 원" }.joined(separator: ", ")
        return "LEAP의 기존 일정 금액만 다음과 같이 바꿔 줘. \(list). 날짜는 유지하고 각 일정에 연결된 다음 예정일 입출금 확인 점검을 일정마다 한 번씩 추가해 줘. 금액 변경 \(count)건과 연결 점검 \(count)건, 모두 \(count * 2)건을 한 번에 검토할게."
    }

    private func seeded() async -> (LedgerFile, LedgerModel) {
        let file = LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory))
        let model = LedgerModel(file: file)
        await model.reload()
        await DebugStart.fillBundle(model)
        return (file, model)
    }

    /// 미리보기는 원문의 용도와 금액을 지키고, 임시 편집이나 ‘응’으로 저장되면 안 된다.
    @Test func threePreviewsLeaveTheQuestionAndLedgerUntouched() async throws {
        let (file, model) = await seeded()
        let before = model.ledger, original = try await file.read()
        let chat = Conversation(pause: .zero)
        await chat.ask("현재 잔액 240만 원, 월 입금 310만 원, 생활비 95만 원, 가전 구매 80만 원, 매월 추가 지출 7만 원, 남길 돈 35만 원, 저축 상한 20만 원으로 6개월 예측과 구매 점검, 저축 자동 점검 입력 화면을 세 개 모두 준비해 줘.", model)
        let turn = try #require(chat.turns.first)
        let draft = try #require(turn.budget)
        #expect(turn.record == nil && turn.cancel == nil)
        #expect(draft.pages == [.forecast, .purchase, .watch])
        let expected: [ChatBudget.Field: String] = [
            .income: "3100000", .living: "950000", .cash: "2400000", .price: "800000",
            .extra: "70000", .reserve: "350000", .limit: "200000"
        ]
        #expect(draft.amounts == expected && draft.months == 6)
        #expect(draft.preview(.forecast, in: model).contains("6개월 예상 순유입"))
        #expect(draft.preview(.purchase, in: model).contains("입력한 잔액 2,400,000원"))
        #expect(draft.preview(.watch, in: model).contains("월 저축 상한 200,000원"))
        var editing = draft
        editing.amounts[.limit] = "260000"
        #expect(editing.preview(.watch, in: model).contains("월 저축 상한 260,000원"))
        editing.amounts[.limit] = ""
        #expect(editing.preview(.watch, in: model).contains("금액을 적어 주세요"))
        #expect(chat.turns.first?.budget == draft)
        await chat.ask("응", model)
        #expect(model.ledger == before)
        #expect(try await file.read() == original)
    }

    @Test func decliningOrChangingTheLastPlanPreventsEveryWrite() async throws {
        let (file, model) = await seeded()
        let chat = Conversation(pause: .zero)
        let before = try await file.read()
        await chat.ask(request(6), model)
        let first = try #require(chat.turns.last)
        try #require(first.record?.items.count == 12)
        await chat.ask("아니", model)
        #expect(chat.turns.first?.record?.state == .declined)
        await chat.record(first.id, model)
        #expect(try await file.read() == before)

        await chat.ask(request(6), model)
        let second = try #require(chat.turns.last)
        try #require(second.record?.items.count == 12)
        let last = try #require(model.book.plans.first { $0.title == "가족 용돈" })
        var edit = try #require(model.planDraft(last.id))
        edit.amount = "160000"
        try #require(await model.save(edit) == nil)
        let newer = try await file.read()
        await chat.record(second.id, model)
        #expect(chat.turns.last?.isStale == true && model.book.goals.tasks.isEmpty)
        #expect(try await file.read() == newer)
    }

    @Test(arguments: [3, 6])
    func confirmsEveryPlanAndCheckTogether(_ count: Int) async throws {
        let (file, model) = await seeded()
        let before = model.ledger, original = try await file.read()
        let originalBook = model.book, chat = Conversation(pause: .zero)
        let text = request(count)
        #expect(text.utf16.count <= Conversation.maxLength)
        await chat.ask(text, model)
        let turn = try #require(chat.turns.last)
        let card = try #require(turn.record)
        try #require(card.items.count == 2 * count)
        #expect(card.state == .waiting && card.form == nil && card.confirmTitle == "\(2 * count)건 기록하기")
        for index in 0..<count {
            let change = card.items[index], check = card.items[count + index]
            let amount = price(index)
            #expect(change.title == names[index] && change.rows.contains { $0.value.hasSuffix(amount) })
            #expect(check.rows.contains { $0.title == "확인할 일정" && $0.value == "\(names[index]) · \(amount)" })
        }
        #expect(model.ledger == before)
        #expect(try await file.read() == original)
        await chat.record(turn.id, model, reminds: false)
        #expect(chat.turns.last?.record?.state == .saved)
        let revision = model.revision
        await chat.record(turn.id, model, reminds: false)
        #expect(model.revision == revision)

        let reopened = LedgerModel(file: file)
        await reopened.reload()
        #expect(reopened.ledger == model.ledger)
        let tasks = reopened.book.goals.tasks
        #expect(tasks.count == count && Set(tasks.compactMap(\.ideaKey)).count == count)
        #expect(tasks.allSatisfy { $0.goalID == nil && $0.next == nil && !$0.reminds })
        #expect(reopened.book.goals.goals == originalBook.goals.goals)
        #expect(reopened.book.expenses == originalBook.expenses)
        #expect(reopened.book.plans.map(\.id) == originalBook.plans.map(\.id))
        for old in originalBook.plans {
            let updated = try #require(reopened.book.plans.first { $0.id == old.id })
            if let index = names.prefix(count).firstIndex(of: old.title) {
                #expect(updated.price == price(index) && updated.note == old.note)
            } else {
                #expect(updated == old)
            }
        }
        await chat.undo(turn.id, model)
        #expect(chat.turns.first?.record?.state == .undone)
        await reopened.reload()
        #expect(reopened.ledger == before && model.ledger == before)
    }
}
#endif
