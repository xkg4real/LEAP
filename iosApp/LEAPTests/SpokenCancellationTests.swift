import Foundation
import Testing
@testable import LEAP

@MainActor
struct SpokenCancellationTests {
    /// 대화에서 결제처를 나중에 말해도 확인 카드와 입력 화면, 저장한 기록의 신청일은 그대로다.
    @Test func cancellationKeepsTheRequestedDay() async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "28")) == nil)
        let chat = Conversation(pause: .zero)
        await chat.ask("넷플릭스 어제 해지 신청했어", model)
        await chat.ask("App Store에서 결제했어", model)
        let turn = try #require(chat.turns.last)
        guard case .followUp(let draft) = turn.record?.form else {
            Issue.record("대화에서 해지 신청 기록을 고칠 수 있어야 한다")
            return
        }
        let due = try #require(draft.due)
        #expect(draft.requested == model.today - 1 && due >= model.today && draft.channel == "APPLE")
        #expect(model.book.records.isEmpty)
        await chat.record(turn.id, model)
        let id = try #require(model.newestRecord)
        let saved = try #require(model.followUpDraft(id))
        #expect(saved.requested == draft.requested && saved.due == draft.due)
        let row = try #require(turn.record?.items.first?.rows.first { $0.title == "해지 신청일" })
        #expect(row.value == model.book.records.first?.requested)
    }
}
