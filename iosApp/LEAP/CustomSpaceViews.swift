import SwiftUI

/// 직접 만든 공간. 연결한 목표와 일정, 저장한 자금 계획을 모아 보여 준다.
struct CustomSpaceDetail: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    /// 지우고 닫히는 동안 보일, 지우기 전의 모습.
    @State private var kept: CustomSpaceRow?

    var body: some View {
        if let space = kept ?? model.book.spaces.custom.first(where: { $0.id == id }) {
            let goals = model.book.goals.goals.filter { space.goals.contains($0.id) }
            Page {
                TitleRow(title: space.title, action: "공간 편집") { router.sheet = .customSpace(id) }
                    .padding(.horizontal, 12)
                if goals.isEmpty && space.plans.isEmpty && space.saved.isEmpty { start }
                ForEach(goals) { panel($0) }
                if !space.checks.isEmpty || space.lastCheck != nil { checks(space) }
                if !space.plans.isEmpty {
                    Panel {
                        SectionTitle("연결한 입출금 일정")
                        ForEach(space.plans) { PlanLine(plan: $0) }
                    }
                }
                saved(space)
                DeleteButton(
                    title: "공간 삭제", question: "공간을 삭제할까요?",
                    message: "이 공간과 저장한 계산이 지워져요. 연결한 목표와 일정, 점검 예약은 유지돼요.",
                    delete: {
                        kept = space
                        let problem = await model.deleteSpace(id)
                        if problem != nil { kept = nil }
                        return problem
                    },
                    done: {
                        router.close(.customSpace(id))
                        router.say("공간을 삭제했어요.")
                    }
                )
                .padding(.horizontal, 12)
            }
            .barTitle("맞춤 공간")
        } else {
            LostLink(bar: "맞춤 공간") { router.back() }
        }
    }

    private var start: some View {
        Panel {
            SectionTitle("어떤 항목을 모아 볼까요?")
            Note("이 공간에 목표나 입출금 일정을 연결해 보세요.")
            Button("항목 연결하기") { router.sheet = .customSpace(id) }.buttonStyle(.textAction)
        }
    }

    private func panel(_ goal: GoalRow) -> some View {
        let isWatched = model.book.goals.tasks.contains { $0.goalID == goal.id }
        return Panel(top: 8, bottom: isWatched ? 20 : 8) {
            GoalLine(goal: goal)
            if !isWatched {
                Button("점검 예약") { router.sheet = .task(.goal(goal.id)) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title) 점검 예약")
                    .padding(.top, 4)
            }
        }
    }

    private func checks(_ space: CustomSpaceRow) -> some View {
        Panel {
            SectionTitle("목표 점검")
            ForEach(space.checks) { check in
                Button { router.open(.tasks(check.id)) } label: {
                    LineItem(
                        title: check.title, note: check.note, value: check.isDue ? "확인" : "예정", mark: KindMark.task.rawValue,
                        ending: .pill(Palette.blue)
                    )
                }
                .buttonStyle(.press)
            }
            if let last = space.lastCheck {
                Button { router.sheet = .task(.edit(last.id)) } label: { LineItem(title: last.title, note: last.note, mark: KindMark.check.rawValue) }
                    .buttonStyle(.press)
            }
        }
    }

    private func saved(_ space: CustomSpaceRow) -> some View {
        Panel {
            SectionTitle("저장한 계획")
            if space.saved.isEmpty { Note("전체 자금 계획을 저장하면 당시 계산을 다시 볼 수 있어요.").padding(.top, 8) }
            ForEach(space.saved) { SavedCalculation(plan: $0, space: id) }
            if model.book.spaces.plan != nil {
                Button("이번 달 전체 자금 계획 검토") { router.sheet = .savePlan(.space(id)) }.buttonStyle(.textAction)
            } else {
                Note("월급과 정기지출을 등록한 뒤 계산을 저장할 수 있어요.").padding(.vertical, 8)
            }
        }
    }
}

/// 저장한 계산 하나. 누르면 그날의 금액을 펼친다.
private struct SavedCalculation: View {
    let plan: SavedPlan
    let space: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isOpen = false

    var body: some View {
        Button { isOpen.toggle() } label: {
            LineItem(
                title: "\(plan.date) · 전체 재정", note: plan.status, value: isOpen ? "접기" : "보기", mark: KindMark.history.rawValue,
                ending: .pill(Palette.blue)
            )
        }
        .buttonStyle(.press)
        if isOpen {
            PlanDetails(plan: plan.values)
            DeleteButton(
                title: "저장한 계산 삭제", question: "저장한 계산을 삭제할까요?",
                message: "이 공간의 \(plan.date) 계산만 지워져요. 원래 일정과 목표는 유지돼요.",
                delete: { await model.deleteSavedPlan(plan.id, in: space) }, done: { router.say("저장한 계산을 삭제했어요.") }
            )
        }
    }
}

/// 월급에서 뺀 금액과 남는 금액.
struct PlanTable: View {
    let plan: PlanValues

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(plan.rows) { ValueRow(title: $0.title, value: $0.price) }
            Rule()
            VStack(alignment: .leading, spacing: 0) {
                Note(plan.isShort ? "월급을 초과한 금액" : "생활비 차감 전 남은 금액")
                Text(plan.left).textStyle(.amount, plan.isShort ? Palette.danger : Palette.blue)
            }
            .padding(.top, 10)
            .accessibilityElement(children: .combine)
        }
    }
}

/// 자금 계획과, 이 계산에서 빠진 것.
private struct PlanDetails: View {
    let plan: PlanValues

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            PlanTable(plan: plan)
            Note("생활비, 변동지출, 기타 이체, 외화 결제는 빠져 있어요. 실제 잔액이나 저축 가능액과 달라요.")
        }
    }
}

/// 연결한 항목을 여는 사이에 지웠을 때.
private struct LostLink: View {
    let bar: String
    let leave: @MainActor () -> Void

    var body: some View {
        Page(isQuiet: true) {
            Note("연결한 항목이 사라졌어요. 이전 화면에서 다시 선택해 주세요.").padding(.top, 10)
            Button("돌아가기", action: leave).buttonStyle(.secondary)
        }
        .barTitle(bar)
    }
}

// MARK: 공간 설정

struct SpaceSheet: View {
    let id: String?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let draft = model.spaceDraft(id) { SpaceForm(draft) } else { LostLink(bar: "공간 설정") { router.sheet = nil } }
    }
}

private struct SpaceForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: SpaceDraft
    @State private var trail: StepTrail
    @State private var newID = UUID().uuidString.lowercased()
    /// 저장한 순간의 판단. 방금 만든 공간과 이름이 같아서 저장 단추가 꺼지는 모습이 닫히는 화면에 비치지 않게 한다.
    @State private var last: SpaceCheck?
    private let original: SpaceDraft

    init(_ draft: SpaceDraft) {
        _draft = State(initialValue: draft)
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil))
        original = draft
    }

    var body: some View {
        let check = last ?? model.check(draft)
        let isNew = original.id == nil
        StepFlow(
            bar: "공간 설정", trail: $trail, draft: $draft, original: original, review: isNew ? "이대로 만들까요?" : nil,
            mark: KindMark.space.rawValue, title: check.header,
            saving: Saving(
                label: isNew ? "공간 만들기" : "공간 수정 저장", isReady: check.isReady,
                save: {
                    let problem = await model.save(draft, newID: newID)
                    if problem == nil { last = check }
                    return problem
                },
                saved: {
                    if isNew { router.open(.customSpace(newID)) }
                    router.say(SpaceText.saved(isNew: isNew), isDone: true)
                }
            ),
            items: { model.questions($0) }, answer: answer
        ) { _ in
            EmptyView()
        } top: {
        } more: {
            if model.book.goals.goals.isEmpty, model.linkablePlans().isEmpty {
                Note("목표와 입출금 일정을 등록하면 여기서 연결할 수 있어요.").padding(.top, 12)
            }
            if model.isExample { Note("예시 내역에만 반영돼요.", Palette.blue).padding(.top, 12) }
        }
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<SpaceDraft>) -> some View {
        switch item.key {
        case "goals":
            PickPanel(item) {
                ForEach(model.book.goals.goals) { goal in
                    PickRow(title: goal.title, note: goal.kind, mark: goal.mark, isOn: reply.$draft.goals[has: goal.id])
                }
            }
        case "plans":
            PickPanel(item) {
                ForEach(model.linkablePlans()) { plan in
                    PickRow(title: plan.title, note: plan.note, mark: plan.mark, isOn: reply.$draft.plans[has: plan.id])
                }
            }
        default:
            NameField(item, text: reply.$draft.title, id: "spaceTitle", limit: EntryLimit.name)
        }
    }
}

// MARK: 자금 계획 보관

struct SavePlanSheet: View {
    let target: PlanTarget

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let draft = model.savePlanDraft(target), let plan = model.book.spaces.plan {
            SavePlanForm(draft, plan: plan)
        } else {
            LostLink(bar: "자금 계획 보관") { router.sheet = nil }
        }
    }
}

private struct SavePlanForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: SavePlanDraft
    /// 저장할 곳이 정해져 있으면 바로 확인 화면이고, 아니면 빠진 것만 묻는다.
    @State private var trail = StepTrail(isHanded: true)
    @State private var newID = UUID().uuidString.lowercased()
    /// 저장한 순간의 판단. 방금 저장한 계산을 교체한다는 말이 닫히는 화면에 비치지 않게 한다.
    @State private var last: SavePlanCheck?
    private let original: SavePlanDraft
    private let plan: PlanValues

    init(_ draft: SavePlanDraft, plan: PlanValues) {
        _draft = State(initialValue: draft)
        original = draft
        self.plan = plan
    }

    var body: some View {
        let check = last ?? model.check(draft)
        StepFlow(
            bar: "자금 계획 보관", trail: $trail, draft: $draft, original: original, review: "이번 달 전체 자금 계획",
            mark: KindMark.space.rawValue, title: check.header, subtitle: "저장할 공간", about: "이번 달 전체 자금 계획을 담을 곳이에요.",
            saving: Saving(
                label: check.replaces ? "오늘 계산 교체" : "이 공간에 계획 저장", isReady: check.isReady,
                save: {
                    let problem = await model.save(draft, newID: newID)
                    if problem == nil { last = check }
                    return problem
                },
                saved: {
                    if !draft.isFixed { router.open(.customSpace(draft.space ?? newID)) }
                    router.say(SpaceText.planSaved, isDone: true)
                }
            ),
            isQuiet: false, items: { model.questions($0) }, answer: answer
        ) { _ in
            EmptyView()
        } top: {
            Note("\(check.date) 기준 · 공간에 연결하지 않은 일정도 포함해요.").padding(.top, 6)
            Panel(bottom: 18) { PlanDetails(plan: plan) }.padding(.top, 12)
        } more: {
            VStack(alignment: .leading, spacing: 0) {
                if let goal = check.newGoal { Note("저장하면 ‘\(goal)’ 목표도 이 공간에 연결돼요.", Palette.blue) }
                Note(model.isExample
                    ? "예시 공간에만 저장해요." : "계산 결과는 기준일과 항목별 합계만 이 기기에 보관해요. 대화 원문은 남기지 않아요.")
                if check.replaces { Note("같은 날짜에 저장한 계산을 교체해요.", Palette.danger) }
            }
            .padding(.top, 12)
        }
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<SavePlanDraft>) -> some View {
        if item.key == "space" {
            let mark = KindMark.space.rawValue
            let spaces = model.book.spaces.custom.map { StepChoice(value: Optional($0.id), title: $0.title, mark: mark) }
            ChoiceTiles(title: item.name, spaces + [StepChoice(value: nil, title: "새 공간에 저장", mark: mark)], selected: .some(reply.draft.space)) { space in
                reply.pick { $0.space = space }
            }
        } else {
            NameField(item, text: reply.$draft.title, id: "spaceTitle", limit: EntryLimit.name)
        }
    }
}
