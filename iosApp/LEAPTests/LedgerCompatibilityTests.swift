#if DEBUG
import Foundation
import Testing
@testable import LEAP

/// 백업을 내보내는 임시 폴더를 쓰므로 기존 백업 시험과 한 묶음으로 차례대로 실행한다.
extension BackupTests {
    @Test(arguments: [7, 8, 9])
    func encryptedBackupPreservesTheEntireLedger(_ version: Int) async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer {
            BackupFile.discard()
            try? FileManager.default.removeItem(at: folder)
        }
        let source = LedgerFile(folder: folder)
        let input = try DebugStart.sampleLedger(version)
        try await source.overwrite(input)
        let model = LedgerModel(file: source)
        await model.reload()
        try #require(model.phase == .ready)
        #expect(model.book.goals.goals.first?.months.first?.price == (version == 7 ? "300,000원" : "350,000원"))
        let key = "여행 경비 시험 2024"
        let exported = try await model.exportBackup(password: key)
        let sealed = try await BackupFile.read(exported)
        #expect(try await source.read() == input)

        let target = LedgerFile(folder: folder.appending(path: "restored", directoryHint: .isDirectory))
        let previous = try DebugStart.sampleLedger(7)
        try await target.overwrite(previous)
        let other = LedgerModel(file: target)
        await other.reload()
        let opened = try await LedgerModel.openBackup(sealed, password: key)
        #expect(try await target.read() == previous)
        try #require(await other.restore(opened))
        #expect(other.ledger == model.ledger)

        // 화면에서 다루지 않는 은행 예약과 잔액 재확인 표식도 다른 지출을 저장했을 때 사라지면 안 된다.
        #expect(await other.save(ExpenseDraft(service: "melon", amount: "7900", day: "1")) == nil)
        let added = try #require(other.book.expenses.first?.id)
        #expect(await other.deleteExpense(added) == nil)
        let saved = try await target.read()
        let object = try JSONSerialization.jsonObject(with: #require(saved))
        #expect(try JSONSerialization.data(withJSONObject: object, options: .sortedKeys) == input)
        let reopened = LedgerModel(file: target)
        await reopened.reload()
        #expect(reopened.ledger == model.ledger)
    }

    @Test func changingOnlyTheReminderKeepsTheBankReservation() async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = LedgerFile(folder: folder)
        try await file.overwrite(DebugStart.sampleLedger(9))
        let model = LedgerModel(file: file)
        await model.reload()
        var draft = try #require(model.planDraft("p"))
        #expect(draft.label == "여행 적금" && draft.amount == "300000")
        draft.reminds = false
        #expect(model.check(draft).hasReservation && !model.check(draft).clearsReservation)
        try #require(await model.save(draft) == nil)

        let next = LedgerModel(file: file)
        await next.reload()
        var changed = try #require(next.planDraft("p"))
        #expect(!changed.reminds && next.check(changed).hasReservation)
        changed.amount = "400000"
        #expect(next.check(changed).hasReservation && next.check(changed).clearsReservation)
        try #require(await next.save(changed) == nil)

        await model.reload()
        let saved = try #require(model.planDraft("p"))
        #expect(saved.amount == "400000" && !model.check(saved).hasReservation)
        // 마지막 은행 예약을 지워도 환불 내역과 추가 납입은 v8로 남는다.
        let data = try await file.read()
        let object = try JSONSerialization.jsonObject(with: #require(data)) as? [String: Any]
        #expect(object?["version"] as? Int == 8)
        #expect(model.book.records.first?.refund?.confirmed == "USD 100.00")
        #expect(model.book.goals.goals.first?.months.first?.price == "350,000원")
    }

    @Test(arguments: [8, 9])
    func refundCannotBeClearedByAnOldFormOrAReview(_ version: Int) async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = LedgerFile(folder: folder)
        let original = try DebugStart.sampleLedger(version)
        try await file.overwrite(original)
        let model = LedgerModel(file: file)
        await model.reload()
        let refund = try #require(model.book.records.first?.refund)
        #expect(refund.expected == (version == 8 ? "10,000원" : "USD 100.00"))
        #expect(refund.confirmed == (version == 8 ? "3,500원" : "USD 100.00"))
        #expect(refund.remaining == (version == 8 ? "6,500원" : "USD 0.00"))
        #expect(refund.due == "2024년 12월 15일")
        var draft = try #require(model.followUpDraft("r"))
        draft.due = model.today + 1
        #expect(await model.save(draft) == FollowUpText.refundProtected)
        for result in [ReviewResult.charged, .noCharge, .resolved, .undo] {
            #expect(await model.review("r", result) == FollowUpText.refundProtected)
        }
        #expect(try await file.read() == original)
    }

    /// 백업 봉투는 알아도 그 안의 원장이 더 새로우면 기존 기록을 건드리지 않는다.
    @Test func refusesNewerLedgersOnDiskAndInAnEncryptedBackup() async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        defer { try? FileManager.default.removeItem(at: folder) }
        let file = LedgerFile(folder: folder)
        let future = try DebugStart.sampleLedger(10)
        let key = "새 기록 시험 2024"
        let envelope: [String: Any] = ["version": 1, "made": 1733788800000, "ledger": String(decoding: future, as: UTF8.self)]
        let content = try JSONSerialization.data(withJSONObject: envelope)
        let sealed = try await BackupFile.seal(String(decoding: content, as: UTF8.self), password: key)
        let old = try DebugStart.sampleLedger(7)
        try await file.overwrite(old)
        let model = LedgerModel(file: file)
        await model.reload()
        await #expect(throws: BackupFile.Problem.newer) { _ = try await LedgerModel.openBackup(sealed, password: key) }
        #expect(try await file.read() == old)

        try await file.overwrite(future)
        await model.reload()
        #expect(model.phase == .unreadable)
        #expect(await model.save(ExpenseDraft(service: "melon", amount: "7900", day: "1")) != nil)
        #expect(try await file.read() == future)
    }
}
#endif
