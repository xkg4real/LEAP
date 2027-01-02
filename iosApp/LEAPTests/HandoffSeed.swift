#if DEBUG
import Foundation
import Testing
@testable import LEAP

/// 인계 자료에서 읽은 과제별 합성 원장. 매번 새 파일에 앱의 입력 절차로 저장한다.
struct HandoffSeed: Decodable, Sendable {
    static let today: Int64 = 20_819 // 2027년 1월 1일

    struct Plan: Decodable, Sendable {
        let name, kind: String
        let won: Int64
        let day: Int
    }

    struct Charge: Decodable, Sendable {
        let name: String
        let won: Int64
        let day: Int
        let fixed: Bool
    }

    struct Goal: Decodable, Sendable {
        let name, kind: String
        let won: Int64
        let endMonthOffset: Int
    }

    let plans: [Plan]
    let charges: [Charge]
    let goals: [Goal]

    @MainActor
    func model() async throws -> (LedgerFile, LedgerModel) {
        let file = LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory))
        let model = LedgerModel(file: file)
        await model.reload()
        try #require(model.today == Self.today)
        for plan in plans {
            let draft = PlanDraft(kind: plan.kind, label: plan.name, amount: String(plan.won), day: String(plan.day))
            try #require(await model.save(draft) == nil)
        }
        for charge in charges {
            let draft = ExpenseDraft(
                service: "custom", name: charge.name, isFixed: charge.fixed, amount: String(charge.won), day: String(charge.day)
            )
            try #require(await model.save(draft) == nil)
        }
        for goal in goals {
            // 원장의 종료 월은 이번 달부터 센 차이고, 입력 화면의 기간은 이번 달을 포함한다.
            let draft = GoalDraft(kind: goal.kind, title: goal.name, amount: String(goal.won), months: String(goal.endMonthOffset + 1))
            try #require(await model.save(draft).problem == nil)
        }
        return (file, model)
    }
}
#endif
