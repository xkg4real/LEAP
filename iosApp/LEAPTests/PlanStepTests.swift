import Foundation
import Testing
@testable import LEAP

/// 목표와 점검, 공간, 자금 계획 보관, 해지 신청 기록을 묻는 차례. 묻는 말은 `shared`의 시험이 확인한다.
@MainActor
struct PlanStepTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open(example: String? = nil) async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        if let example { model.startExample(example) }
        return model
    }

    private func asked(_ items: [StepItem]) -> [String] { items.filter(\.isAsked).map(\.key) }
    private func rows(_ items: [StepItem]) -> [String] { items.filter { $0.row != nil }.map(\.key) }

    // MARK: 목표

    @Test func asksForANewGoalInOrder() async throws {
        let model = await open(example: "TRIP")
        var draft = try #require(model.goalDraft(nil))
        func items() -> [StepItem] { model.questions(draft, forPlan: false) }
        #expect(asked(items()) == ["kind", "amount", "months", "plans", "title"])
        var trail = StepTrail().begun(items())
        #expect(trail.counts && trail.current(items()) == "kind")
        trail = trail.passing("kind", items())
        #expect(trail.current(items()) == "amount")
        draft.amount = "1000000"
        trail = trail.passing("amount", items()).passing("months", items()).passing("plans", items())
        #expect(trail.current(items()) == "title" && !model.check(draft).isReady)
        draft.title = "여행 자금"
        #expect(trail.passing("title", items()).current(items()).isEmpty && model.check(draft).isReady)
        #expect(model.check(draft).header == "통합 저축 목표" && model.check(draft).subtitle == nil && model.check(draft).mark == "together")
    }

    /// 종류와 일정은 이미 골라 두었다.
    @Test func startsFromTheAmountWhenComingFromThePlan() async throws {
        let model = await open(example: "TRIP")
        var draft = try #require(model.goalDraft(nil, forPlan: true))
        var trail = StepTrail(passed: ["kind", "plans"]).begun(model.questions(draft, forPlan: true))
        #expect(trail.counts && trail.current(model.questions(draft, forPlan: true)) == "amount")
        draft.amount = "1000000"
        let items = model.questions(draft, forPlan: true)
        trail = trail.passing("amount", items).passing("months", items)
        #expect(trail.current(items) == "title" && items.first { $0.key == "amount" }?.hint == GoalText.fromPlan)
    }

    @Test func fillsTheGoalFromTheButtons() async throws {
        let model = await open()
        var draft = GoalDraft(amount: "1000000")
        var typed: [String] = []
        for add in model.amountAdds(draft, change: { typed.append($0) }) { add.press() }
        #expect(typed == ["1100000", "2000000", "11000000"])
        typed = []
        for add in model.monthAdds(draft, change: { typed.append($0) }) { add.press() }
        #expect(typed == ["13", "18", "24"])
        let names = model.nameAdds(draft) { draft.title = $0 }
        #expect(names.map(\.label) == ["여행 자금", "비상금", "내 집 마련"] && names.first?.spoken == "여행 자금 이름 쓰기")
        names[1].press()
        #expect(draft.title == "비상금")
        #expect(model.amountAdds(GoalDraft(kind: "SUBSCRIPTION_CAP")) { _ in }.isEmpty)
    }

    /// 기한이 지난 목표는 기간을 고쳐야 저장할 수 있지만, 그대로 열어 지울 수는 있어야 한다.
    @Test func opensAnOverdueGoalOnTheReview() async throws {
        let text = """
        {"version":5,"records":[],"expenses":[],"bankPlans":[],"goals":[
        {"id":"old","title":"지난 여행","kind":"COMBINED","target":1000000,"start":"2024-01","deadline":"2024-06","planIds":[],"history":{}}
        ],"tasks":[],"spaces":[],"ideaPauses":{}}
        """
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data(text.utf8).write(to: folder.appending(path: "ledger.json"))
        let model = await open()
        let draft = try #require(model.goalDraft("old"))
        let items = model.questions(draft, forPlan: false), trail = StepTrail(isSaved: true).begun(items)
        #expect(asked(items) == ["amount", "months", "title"] && items.filter(\.isMissing).map(\.key) == ["months"])
        #expect(trail.current(items).isEmpty && !trail.counts && !model.check(draft).isReady)
        #expect(model.check(draft).header == "지난 여행" && model.check(draft).subtitle == "통합 저축")
        #expect(await model.deleteGoal("old").problem == nil)
        #expect(model.book.goals.goals.isEmpty)
    }

    // MARK: 점검

    @Test func asksForANewCheckInOrder() async throws {
        let model = await open()
        var draft = try #require(model.taskDraft(.new))
        var items = model.questions(draft, reminders: true)
        #expect(asked(items) == ["title", "due", "monthly", "askAlarm"] && rows(items) == ["repeat", "alarm"])
        #expect(StepTrail().begun(items).current(items) == "title" && model.check(draft).header == "점검 등록")
        draft.title = "카드 명세서 확인"
        draft.due = model.today - 1
        items = model.questions(draft, reminders: true)
        #expect(items.filter(\.isMissing).map(\.key) == ["due"] && items.first { $0.key == "due" }?.problem != nil)

        // 알림을 받겠다고 해도 전체 알림이 꺼져 있으면 그 까닭을 말한다.
        draft.acceptAlarm()
        #expect(draft.reminds)
        let alarm = model.questions(draft, reminders: false).first { $0.key == "alarm" }?.row
        #expect(alarm?.note == "내 정보에서 결제 알림을 켜세요.")
        draft.skip(StepItem.alarm)
        #expect(!draft.reminds && draft.title == "카드 명세서 확인")
    }

    /// 목표에서 온 점검은 다 차 있어 확인 화면부터 보이고, 예시에서는 알림을 묻지 않는다.
    @Test func showsTheCheckOfAGoalForReview() async throws {
        let model = await open(example: "TRIP")
        let draft = try #require(model.taskDraft(.goal("trip")))
        let items = model.questions(draft, reminders: true), trail = StepTrail(isHanded: true).begun(items)
        #expect(asked(items) == ["title", "due", "monthly"] && rows(items) == ["repeat", "plan"])
        #expect(trail.current(items).isEmpty && !trail.counts)
    }

    // MARK: 공간과 자금 계획

    @Test func savesANewSpaceRightAfterItsName() async throws {
        let model = await open(example: "TRIP")
        var draft = try #require(model.spaceDraft(nil))
        var items = model.questions(draft)
        let trail = StepTrail().begun(items)
        #expect(asked(items) == ["title", "goals", "plans"] && trail.current(items) == "title")
        #expect(!trail.savesEarly(items[0], items, canSave: model.check(draft).isReady))
        draft.title = "가족 여행"
        items = model.questions(draft)
        #expect(trail.savesEarly(items[0], items, canSave: model.check(draft).isReady))

        draft.goals = ["trip"]
        draft.plans = ["savings", "cma"]
        #expect(model.questions(draft).map(\.answer) == ["가족 여행", "가족 여행", "여행 적금 외 1개"])
        draft.skip("plans")
        #expect(draft == SpaceDraft(title: "가족 여행", goals: ["trip"]))
    }

    @Test func asksWhereToKeepThePlanOnlyWhenItIsUnknown() async throws {
        let model = await open(example: "TRIP")
        func start(_ draft: SavePlanDraft) -> String {
            let items = model.questions(draft)
            return StepTrail(isHanded: true).begun(items).current(items)
        }
        // 공간이 없으면 새 공간의 이름만 묻고, 목표에서 왔으면 목표의 이름이 차 있다.
        var draft = try #require(model.savePlanDraft(.any))
        #expect(asked(model.questions(draft)) == ["title"] && start(draft) == "title")
        draft = try #require(model.savePlanDraft(.goal("trip")))
        #expect(start(draft).isEmpty && model.questions(draft).first?.answer == "가족 여행")

        #expect(await model.save(SpaceDraft(title: "가족 여행"), newID: "trip") == nil)
        #expect(await model.save(SpaceDraft(title: "내 집 마련"), newID: "home") == nil)
        draft = try #require(model.savePlanDraft(.any))
        #expect(asked(model.questions(draft)) == ["space", "title"] && start(draft) == "title")
        #expect(model.questions(draft).first?.answer == "새 공간" && model.check(draft).header == "새 공간")
        draft.space = "home"
        #expect(asked(model.questions(draft)) == ["space"] && model.check(draft).header == "내 집 마련" && model.check(draft).isReady)
        // 공간에서 열었으면 물을 것이 없다.
        draft = try #require(model.savePlanDraft(.space("trip")))
        #expect(model.questions(draft).isEmpty && start(draft).isEmpty && model.check(draft).header == "가족 여행")
    }

    // MARK: 해지 신청 기록

    @Test func asksWhenTheCancellationWasRequested() async {
        let model = await open()
        var draft = FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today)
        func item(_ key: String) -> StepItem? { model.questions(draft, reminders: true).first { $0.key == key } }
        var items = model.questions(draft, reminders: true)
        #expect(asked(items) == ["requested", "due", "askAlarm"] && rows(items) == ["alarm"])
        let trail = StepTrail().begun(items)
        #expect(trail.current(items) == "requested" && trail.passing("requested", items).current(items) == "due")

        // 틀린 날의 까닭은 그 날을 묻는 자리에만 적는다.
        draft.requested = model.today + 1
        draft.due = model.today
        #expect(item("requested")?.problem != nil && item("due")?.problem == nil && !model.isReady(draft))
        draft.requested = model.today
        draft.due = model.today - 1
        #expect(item("requested")?.problem == nil && item("due")?.problem != nil && !model.isReady(draft))

        // 대화에서 말한 기록은 다 차 있어 확인 화면부터 보인다.
        draft.due = model.today + 5
        items = model.questions(draft, reminders: true)
        #expect(StepTrail(isHanded: true).begun(items).current(items).isEmpty && model.isReady(draft))
        draft.acceptAlarm()
        #expect(draft.reminds)
        draft.skip(StepItem.alarm)
        #expect(!draft.reminds && draft.due == model.today + 5)
    }
}
