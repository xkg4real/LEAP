import Foundation
import Testing
@testable import LEAP

/// 계산과 문구의 규칙은 `shared`의 시험이 확인한다. 여기서는 저장과, 값이 화면까지 그대로 오가는지를 본다.
@MainActor
struct LedgerModelTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private var path: URL { folder.appending(path: "ledger.json") }

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    private let netflix = ExpenseDraft(service: "netflix", amount: "17000", day: "31")

    @Test func startsEmptyAndKeepsWhatWasSaved() async throws {
        let model = await open()
        #expect(model.phase == .ready && model.book.isEmpty)
        #expect(await model.save(netflix) == nil)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "월세", isFixed: true, amount: "500,000", day: "1")) == nil)
        #expect(await model.save(ExpenseDraft(service: "claude", currency: "USD", amount: "20.00", day: "1")) == nil)
        #expect(await model.save(ExpenseDraft(service: "youtube", cycle: 0)) == nil)
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25")) == nil)
        #expect(await model.save(AssetDraft(kind: "LOAN", name: "전세대출", amount: "5000", hasMaturity: true, maturity: model.today + 90)) == nil)
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 3, due: model.today)) == nil)

        let book = model.book
        #expect(book.month.total == "517,000원" && book.month.foreign == "USD 20.00")
        #expect(book.expenses.first { $0.title == "월세" }?.group == .fixed)
        #expect(book.expenses.first { $0.id == "youtube" }?.price == nil)
        #expect(book.plans.map(\.price) == ["+3,000,000원"])
        #expect(book.assets.map(\.price) == ["-5,000원"] && book.assetTotal.title == "순자산")
        #expect(book.checks.map(\.kind) == [.record])
        #expect(await open().book == book)
    }

    /// 고치지 않고 다시 저장하면 파일이 한 글자도 바뀌지 않아야 한다.
    @Test func openingAFormAndSavingChangesNothing() async throws {
        let model = await open()
        #expect(await model.save(netflix) == nil)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "도메인", amount: "33000", cycle: 12, next: model.today - 400)) == nil)
        #expect(await model.save(ExpenseDraft(service: "claude", label: "회사", currency: "USD", amount: "20.00", isTrial: true, next: model.today + 5)) == nil)
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "31", isChecked: true)) == nil)
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", amount: "1000000")) == nil)
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "APPLE", requested: model.today, due: model.today + 9)) == nil)

        let before = try Data(contentsOf: path)
        for row in model.book.expenses {
            let draft = try #require(model.expenseDraft(row.id))
            #expect(await model.save(draft) == nil)
        }
        for row in model.book.plans {
            let draft = try #require(model.planDraft(row.id))
            #expect(await model.save(draft) == nil)
        }
        for row in model.book.assets {
            let draft = try #require(model.assetDraft(row.id))
            #expect(await model.save(draft) == nil)
        }
        for row in model.book.records {
            let draft = try #require(model.followUpDraft(row.id))
            #expect(await model.save(draft) == nil)
        }
        #expect(try Data(contentsOf: path) == before)
        #expect(model.expenseDraft("netflix")?.day == "31")
    }

    /// 읽지 못한 파일을 빈 기록으로 덮으면 되살릴 수 없다.
    @Test(arguments: ["{", "", "{\"version\":999}"])
    func neverOverwritesAFileItCannotRead(_ content: String) async throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data(content.utf8).write(to: path)
        let model = await open()
        #expect(model.phase == .unreadable)
        #expect(await model.save(netflix) != nil)
        #expect(try Data(contentsOf: path) == Data(content.utf8))
    }

    @Test func aStaleScreenDoesNotEraseNewerRecords() async throws {
        let old = await open()
        let new = await open()
        #expect(await new.save(netflix) == nil)
        #expect(await old.save(PlanDraft(amount: "1000", day: "1")) != nil)
        #expect(old.book.isEmpty)
        await old.reload()
        #expect(old.book == new.book)
        #expect(await old.save(PlanDraft(amount: "1000", day: "1")) == nil)
    }

    /// 공용 코어가 던진 예외가 앱을 끄지 않고 그 문구로 넘어와야 한다.
    @Test func showsTheReasonFromTheSharedCore() async {
        let model = await open()
        let draft = FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today, due: model.today + 1)
        #expect(await model.save(draft) == nil)
        #expect(await model.save(draft) == "같은 서비스와 결제처에 같은 날짜로 남긴 기록이 있어요.")
        #expect(model.book.records.count == 1)
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "0", day: "32")) != nil)
        #expect(model.check(ExpenseDraft(service: "netflix", amount: "0", day: "32")).dayProblem != nil)
    }

    @Test func recordsOnlyTheResultTheUserChose() async throws {
        let model = await open()
        #expect(await model.save(netflix) == nil)
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today)) == nil)
        let id = try #require(model.book.records.first?.id)
        var record: RecordRow? { model.book.records.first }

        #expect(record?.stage == .due && record?.inquiry == nil)
        #expect(await model.review(id, .resolved) != nil)
        #expect(await model.review(id, .charged) == nil)
        #expect(record?.stage == .charged && record?.inquiry?.contains("넷플릭스") == true)
        #expect(await model.review(id, .resolved) == nil)
        #expect(record?.stage == .resolved)
        #expect(await model.review(id, .undo) == nil)
        #expect(await model.review(id, .noCharge) == nil)
        #expect(record?.stage == .noCharge && record?.checked != nil)

        #expect(record?.expenses.map(\.id) == ["netflix"])
        #expect(await model.exclude("netflix", true) == nil)
        #expect(record?.expenses.first?.exclusion != nil && model.book.month.total == "17,000원")
        #expect(model.expenseDraft("netflix")?.exclusion != nil)
        #expect(await model.exclude("netflix", false) == nil)
        #expect(record?.expenses.first?.exclusion == nil)

        #expect(await model.deleteRecord(id) == nil)
        #expect(await model.deleteExpense("netflix") == nil)
        #expect(model.book.isEmpty)
    }

    @Test func answersFromTheRecordsAndOpensOnlyScreensThatExist() async throws {
        let model = await open()
        let conversation = Conversation()
        #expect(await model.save(netflix) == nil)
        conversation.ask("이번 달 정기지출 얼마야?", model)
        #expect(conversation.turns.last?.title.contains("17,000원") == true)
        #expect(conversation.turns.last?.action != nil)
        conversation.ask("넷플릭스 해지 방법 알려줘", model)
        #expect(conversation.turns.last?.action == .guide("netflix"))
        conversation.ask("중복 결제 있어?", model)
        #expect(conversation.turns.last?.action == nil)
        #expect(conversation.turns.map(\.id) == [0, 1, 2])
        conversation.clear()
        #expect(conversation.turns.isEmpty)
    }

    @Test func cancellationGuidesKeepTheirStepsAndLinks() throws {
        #expect(CancelService.all.flatMap(\.routes).allSatisfy { !$0.steps.isEmpty })
        let netflix = try #require(CancelService.all.first { $0.id == "netflix" })
        #expect(netflix.routes.allSatisfy { $0.link?.scheme == "https" })
        // 결제처를 모르면 해지를 신청했다고 기록할 수 없다.
        #expect(netflix.routes.filter { !$0.canRecord }.map(\.id) == ["UNKNOWN"])
        #expect(LedgerModel.cancelServices(matching: "넷플").map(\.id) == ["netflix"])
        #expect(LedgerModel.cancelServices(matching: "없는 서비스").isEmpty)
    }
}
