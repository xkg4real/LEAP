#if DEBUG
import Foundation
import Shared
import Testing
@testable import LEAP

private final class FixtureBundle: NSObject {}

/// Android와 동일한 합성 원장·입력·기대값을 시험 번들에서만 읽는다.
private struct Handoff: Decodable {
    let ledgers: [String: HandoffSeed]
    let cases: [Request]

    struct Request: Decodable {
        let id, seed, mode: String
        let inputs: [String]
        let expected: Expected
    }

    struct Expected: Decodable {
        let approvalCards, checks: Int
        let undo: Bool
        let plans, charges: [String: Int64]?
        let checkPlans, pages: [String]?
        let months: Int?
        let income, living, floor, cash, price, extra, reserve, limit: Int64?
        let lookupWon: [Int64]?
        let sumWon, afterSalaryWon: Int64?
        let bankRead, bankExecution, watchEnabled: Bool?

        var amounts: [ChatBudget.Field: String] {
            let fields: [ChatBudget.Field: Int64?] = [
                .income: income, .living: living ?? floor, .price: price, .extra: extra,
                .cash: cash, .reserve: reserve, .limit: limit
            ]
            return fields.compactMapValues { $0.map { String($0) } }
        }
    }
}

@MainActor
struct HandoffTests {
    @Test(.serialized, arguments: 0..<16)
    func replay(_ index: Int) async throws {
        let url = try #require(Bundle(for: FixtureBundle.self).url(forResource: "ios-ai-8f00f82", withExtension: "json"))
        let data = try JSONDecoder().decode(Handoff.self, from: Data(contentsOf: url))
        try #require(data.cases.count == 16)
        let test = data.cases[index]
        let seed = try #require(data.ledgers[test.seed])
        try await LocalDay.$testDay.withValue(HandoffSeed.today) {
            try await run(test, seed: seed)
        }
    }

    /// 대화는 전송부터 화면에 줄 답이 준비될 때까지 잰다. 기본 대기 시간을 포함하며 화면 그리기·저장은 제외한다.
    private func run(_ test: Handoff.Request, seed: HandoffSeed) async throws {
        let (file, model) = try await seed.model()
        let before = model.ledger, original = try await file.read()
        let expected = test.expected
        let chat = Conversation()
        var ns: UInt64 = 0
        if test.mode == "screen" {
            // 실제 입력과 다시 열기는 FlowTests에서 확인하고 여기서는 계산 시간만 잰다.
            var draft = ChatBudget(blank: .purchase)
            draft.amounts = expected.amounts
            let start = DispatchTime.now().uptimeNanoseconds
            let answer = draft.preview(.purchase, in: model)
            ns = DispatchTime.now().uptimeNanoseconds - start
            #expect(answer.contains("첫 구매 후보일 2027년 1월 1일"))
            #expect(answer.contains("456,789원"))
            #expect(model.ledger == before)
            #expect(try await file.read() == original)
        } else {
            try #require(test.mode == "chat")
            for (step, input) in test.inputs.enumerated() {
                let start = DispatchTime.now().uptimeNanoseconds
                await chat.ask(input, model, reminds: false)
                ns += DispatchTime.now().uptimeNanoseconds - start
                try #require(chat.turns.count == step + 1, "\(test.id)")
                #expect(model.ledger == before)
                #expect(try await file.read() == original)
                if step + 1 < test.inputs.count {
                    #expect(chat.turns.last?.record?.items.count == expected.approvalCards)
                }
            }
            let turn = try #require(chat.turns.last)
            #expect(turn.cancel == nil)
            #expect((turn.record?.items.count ?? 0) == expected.approvalCards, "\(test.id)")
            if expected.undo {
                if test.inputs.count > 1 { #expect(chat.turns.first?.record?.state == .replaced) }
                let card = try #require(turn.record)
                try #require(card.state == .waiting)
                #expect(card.confirmTitle == "\(expected.approvalCards)건 기록하기")
                let goals = model.book.goals.goals
                await chat.record(turn.id, model, reminds: false)
                try #require(chat.turns.last?.record?.state == .saved)
                let reopened = LedgerModel(file: file)
                await reopened.reload()
                #expect(reopened.ledger == model.ledger)
                #expect(reopened.book.goals.goals == goals)
                try checkSaved(reopened, seed: seed, expected: expected)
                await chat.undo(turn.id, model)
                // 끝에는 결과 안내가 따로 붙으므로 승인한 카드의 번호로 다시 찾는다.
                let restored = try #require(chat.turns.first { $0.id == turn.id }?.record)
                #expect(restored.state == .undone && !restored.canUndo && restored.problem == nil)
                #expect(chat.turns.last?.id != turn.id && chat.turns.last?.record == nil)
                await reopened.reload()
                #expect(reopened.ledger == before && model.ledger == before)
            } else {
                try checkReadOnly(turn, expected: expected, model: model)
                #expect(model.book.goals.tasks.isEmpty)
            }
        }
        print("iOS \(test.id) 시간: \(ns) ns")
    }

    private func checkReadOnly(_ turn: Conversation.Turn, expected: Handoff.Expected, model: LedgerModel) throws {
        #expect(turn.record == nil)
        if let pages = expected.pages {
            let draft = try #require(turn.budget)
            #expect(draft.pages.map { $0.rawValue.lowercased() } == pages)
            #expect(draft.months == (expected.months ?? 0))
            #expect(draft.amounts == expected.amounts)
            if expected.watchEnabled == false {
                #expect(draft.preview(.watch, in: model).contains("자동 점검도 시작하지 않아요"))
            }
        } else if let amounts = expected.lookupWon {
            let total = try #require(expected.sumWon)
            let remaining = try #require(expected.afterSalaryWon)
            for amount in amounts + [total] { #expect(turn.detail.contains(Won(amount).text)) }
            #expect(turn.title.contains(Won(remaining).text))
        } else {
            try #require(expected.bankRead == false && expected.bankExecution == false)
            #expect(turn.title.contains("은행 자동이체를 바꾸거나 실제 입출금을 확인할 수 없어요"))
        }
    }

    private func checkSaved(_ model: LedgerModel, seed: HandoffSeed, expected: Handoff.Expected) throws {
        let plans = try #require(expected.plans)
        let charges = try #require(expected.charges)
        let checks = try #require(expected.checkPlans)
        let book = model.book
        #expect(book.plans.count == plans.count && book.expenses.count == charges.count)
        let tasks = book.goals.tasks
        #expect(tasks.count == expected.checks && Set(tasks.compactMap(\.ideaKey)).count == checks.count)
        #expect(tasks.allSatisfy { $0.goalID == nil && $0.next == nil && !$0.reminds })
        for plan in seed.plans {
            let row = try #require(book.plans.first { $0.title == plan.name })
            let draft = try #require(model.planDraft(row.id))
            #expect(Int64(draft.amount) == plans[plan.name])
            #expect(draft.kind == plan.kind && draft.day == String(plan.day))
            if checks.contains(plan.name) {
                // 아직 예정일 전이므로 오늘의 제안 대신 저장한 연결 키와 직접 대조한다.
                let saved = try #require(model.ledger.bankPlans.first { $0.id == row.id })
                let task = try #require(tasks.first { $0.ideaKey == saved.reviewKey })
                #expect(task.day == "1월 \(plan.day)일")
            }
        }
        for charge in seed.charges {
            let row = try #require(book.expenses.first { $0.name == charge.name })
            let draft = try #require(model.expenseDraft(row.id))
            #expect(Int64(draft.amount) == charges[charge.name])
            #expect(draft.isFixed == charge.fixed && draft.day == String(charge.day))
        }
    }
}
#endif
