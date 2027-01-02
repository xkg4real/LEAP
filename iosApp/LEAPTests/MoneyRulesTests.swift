import Foundation
import Testing
@testable import LEAP

@MainActor
struct MoneyRulesTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private var file: LedgerFile { LedgerFile(folder: folder) }
    private let text = "매월 정기지출이 50만 원을 넘으면 알려줘"

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: file)
        await model.reload()
        return model
    }

    @Test func approvalIsSeparateAndChangingTheLedgerDoesNotDuplicateTheNotice() async throws {
        let model = await open()
        let draft = model.rules.preview(text)
        #expect(draft.canAdd)
        #expect(try await file.readRules().isEmpty)
        #expect(await model.changeRule(.add(draft)) == nil)
        #expect(try await file.read() == nil)
        #expect(model.rules.history.isEmpty)
        #expect(await model.changeRule(.add(draft)) != nil)
        #expect(!model.rules.preview("매월 정기지출이 20만 원을 넘으면 알려줘").canAdd)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "월세", isFixed: true, amount: "600000", day: "1")) == nil)
        #expect(model.rules.history.count == 1)
        let old = try await file.read()
        let reopened = await open()
        #expect(reopened.rules.history == model.rules.history)
        let item = try #require(reopened.rules.items.first)
        #expect(await reopened.changeRule(.remove(item)) == nil)
        #expect(try await file.read() == old)
        #expect(try await file.readRules().isEmpty)
        #expect(reopened.rules.history.isEmpty)
    }

    @Test func staleApprovalCannotOverwriteANewerRule() async throws {
        let first = await open()
        let second = await open()
        let old = first.rules.preview(text)
        #expect(await second.changeRule(.add(second.rules.preview("월급일 2일 전에 알려줘"))) == nil)
        let saved = try await file.readRules()
        #expect(await first.changeRule(.add(old)) != nil)
        #expect(try await file.readRules() == saved)
    }

    @Test func savingClearsOnlyTheApprovedDraftAndKeepsEditsMadeDuringTheWrite() async throws {
        let model = await open()
        let submitted = model.rules.preview(text)
        let repeated = model.rules.preview(text)
        let next = model.rules.preview("월급일 2일 전에 알려줘")
        let change = RuleBoard.Change.add(submitted)
        #expect(await model.changeRule(change) == nil)
        let board = model.rules
        let saved = board.afterSaving(change, input: text, draft: submitted)
        #expect(saved.input.isEmpty && saved.draft == nil)
        let typing = board.afterSaving(change, input: "잔액이 30", draft: submitted)
        #expect(typing.input == "잔액이 30" && typing.draft == nil)
        let rechecked = board.afterSaving(change, input: text, draft: repeated)
        #expect(rechecked.input == text)
        #expect(rechecked.draft?.canAdd == false)
        let example = board.afterSaving(change, input: next.text, draft: next)
        #expect(example.input == next.text)
        let refreshed = try #require(example.draft)
        #expect(!next.belongs(to: board) && refreshed.belongs(to: board))
        #expect(refreshed.canAdd)
        #expect(board.items.count == 1)
        #expect(try await file.readRules() == board.raw)
    }

    @Test func removingARuleKeepsTheEditorsDraftAndRechecksDuplicates() async throws {
        let model = await open()
        #expect(await model.changeRule(.add(model.rules.preview(text))) == nil)
        let duplicate = model.rules.preview(text)
        #expect(!duplicate.canAdd)
        let item = try #require(model.rules.items.first)
        let change = RuleBoard.Change.remove(item)
        #expect(await model.changeRule(change) == nil)
        let updated = model.rules.afterSaving(change, input: text, draft: duplicate)
        #expect(updated.input == text)
        #expect(updated.draft?.canAdd == true)
        #expect(try await file.readRules().isEmpty)
    }

    @Test func corruptRulesDoNotPreventReadingOrSavingTheLedger() async throws {
        let store = file
        let initial = try await store.ruleSnapshot(ledger: nil)
        _ = try await store.writeRules("invalid", replacing: initial, ledger: nil)
        let model = await open()
        #expect(model.phase == .ready)
        #expect(!model.rules.error.isEmpty)
        #expect(!model.rules.preview(text).canAdd)
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25")) == nil)
        #expect(try await store.readRules() == "invalid")
        #expect(await model.replaceEverything(with: LedgerModel.empty))
        #expect(try await store.readRules().isEmpty)
        #expect(model.rules.error.isEmpty)
    }

    @Test func approvalBelongsToOneScreenAndCannotSurviveAnIdenticalRestore() async throws {
        let first = await open()
        #expect(await first.replaceEverything(with: LedgerModel.empty))
        let previous = try await file.read()
        let draft = first.rules.preview(text)
        let other = await open()
        #expect(await other.changeRule(.add(draft)) != nil)
        let pending = other.rules.preview(text)
        #expect(await other.replaceEverything(with: LedgerModel.empty))
        #expect(try await file.read() == previous)
        #expect(await other.changeRule(.add(pending)) != nil)
        // 아직 새로고침하지 않은 다른 창도 디스크에 저장된 세대를 확인해야 한다.
        #expect(await first.changeRule(.add(draft)) != nil)
        #expect(try await file.readRules().isEmpty)
        #expect(await other.changeRule(.add(other.rules.preview(text))) == nil)
    }

    @Test func anOldDeleteNeverRemovesARecreatedRuleInEitherWindow() async throws {
        let first = await open()
        #expect(await first.changeRule(.add(first.rules.preview(text))) == nil)
        let second = await open()
        let localItem = try #require(first.rules.items.first)
        let otherItem = try #require(second.rules.items.first)
        let before = try await file.readRules()
        #expect(await first.changeRule(.remove(otherItem)) != nil)
        #expect(await first.changeRule(.remove(localItem)) == nil)
        #expect(await first.changeRule(.add(first.rules.preview(text))) == nil)
        #expect(try await file.readRules() == before)
        #expect(await first.changeRule(.remove(localItem)) != nil)
        #expect(await second.changeRule(.remove(otherItem)) != nil)
        #expect(try await file.readRules() == before)
    }

    @Test func twoWritersCannotBothCommitTheSameVersion() async throws {
        let first = file
        let second = file
        let model = await open()
        let old = try await first.ruleSnapshot(ledger: nil)
        let a = try #require(model.rules.applying(.add(model.rules.preview(text))))
        let b = try #require(model.rules.applying(.add(model.rules.preview("월급일 2일 전에 알려줘"))))
        async let writeA = try? first.writeRules(a, replacing: old, ledger: nil)
        async let writeB = try? second.writeRules(b, replacing: old, ledger: nil)
        let winners = await [writeA, writeB]
        let saved = try await first.readRules()
        #expect(winners.compactMap { $0?.raw } == [saved])
    }

    @Test func legacyRuleFilesStayReadableAcrossTheirFirstChange() async throws {
        let original = await open()
        let old = try #require(original.rules.applying(.add(original.rules.preview(text))))
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data(old.utf8).write(to: folder.appending(path: "rules.txt"))
        let reopened = await open()
        let item = try #require(reopened.rules.items.first)
        #expect(await reopened.changeRule(.remove(item)) == nil)
        #expect(try await file.readRules().isEmpty)
    }

    @Test func examplesAndErasureDoNotRetainRealRules() async throws {
        let model = await open()
        #expect(await model.changeRule(.add(model.rules.preview(text))) == nil)
        model.startExample("TRIP")
        #expect(model.isExample && model.rules.items.isEmpty)
        #expect(await model.changeRule(.add(model.rules.preview(text))) != nil)
        await model.resumeLive()
        #expect(model.rules.items.count == 1)
        #expect(await model.replaceEverything(with: LedgerModel.empty))
        #expect(try await file.readRules().isEmpty)
    }

    @Test func modelOnlyPicksAnExistingExample() {
        let choices = RuleBoard.examples
        #expect(!choices.isEmpty && choices.allSatisfy { RuleBoard.recognizes($0) })
        #expect(LocalRuleHelp.example(for: " 1\n", in: choices) == choices.first)
        for output in ["", "0", "01", "-1", "99999", "3번", "2, 3", "1\n송금 완료"] {
            #expect(LocalRuleHelp.example(for: output, in: choices) == nil)
        }
        #expect(!RuleBoard.canSuggest(text))
        #expect(!RuleBoard.recognizes("내 통장에서 20만 원 송금해 줘"))
        #expect(!RuleBoard.canSuggest("010-1234-5678에 알려줘"))
    }

    #if !targetEnvironment(simulator) && canImport(FoundationModels)
    /// 지원 기기에서만 모델을 실행한다. 원장이나 사용자의 입력은 필요하지 않다.
    @Test(.enabled(if: LocalRuleHelp.available))
    func onDeviceModelPicksTheSubscriptionExample() async throws {
        let start = ContinuousClock.now
        let result = await LocalRuleHelp.suggest("구독료를 내기 며칠 전 미리 알려주면 좋겠어", choices: RuleBoard.examples)
        print("Apple 기기 내 예시 분류 소요 시간 \(ContinuousClock.now - start)")
        #expect(result == "구독 결제 3일 전에 알려줘")
    }
    #endif

    @Test func taskReceiptsHaveNoContentAndNoExternalCharge() async {
        let model = await open()
        for _ in 0..<18 { model.measure("규칙 확인", since: ContinuousClock.now) }
        #expect(model.localWork.count == 12)
        #expect(model.localWork.allSatisfy { $0.summary.contains("외부 호출 0건") && $0.summary.contains("API 비용 0원") })
    }
}
