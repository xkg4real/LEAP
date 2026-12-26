import SwiftUI

/// 직접 만든 공간. 연결한 목표와 일정, 저장한 자금 계획을 모아 보여 준다.
struct CustomSpaceDetail: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let space = model.book.spaces.custom.first(where: { $0.id == id }) {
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
                    delete: { await model.deleteSpace(id) },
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
        Panel {
            GoalLine(goal: goal)
            if !model.book.goals.tasks.contains(where: { $0.goalID == goal.id }) {
                Button("점검 예약") { router.sheet = .task(.goal(goal.id)) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title) 점검 예약")
            }
        }
    }

    private func checks(_ space: CustomSpaceRow) -> some View {
        Panel {
            SectionTitle("목표 점검")
            ForEach(space.checks) { check in
                Button { router.open(.tasks(check.id)) } label: {
                    LineItem(
                        title: check.title, note: check.note, value: check.isDue ? "확인" : "예정", mark: Icon.calendar.rawValue,
                        ending: .pill(Palette.blue)
                    )
                }
                .buttonStyle(.press)
            }
            if let last = space.lastCheck {
                Button { router.sheet = .task(.edit(last.id)) } label: { LineItem(title: last.title, note: last.note, mark: Icon.check.rawValue) }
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
                title: "\(plan.date) · 전체 재정", note: plan.status, value: isOpen ? "접기" : "보기", mark: Icon.history.rawValue,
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
            Note("생활비, 변동지출, 기타 이체는 빠져 있어요. 실제 잔액이나 저축 가능액과 달라요.")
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
    @State private var newID = UUID().uuidString.lowercased()
    /// 저장한 순간의 판단. 방금 만든 공간과 이름이 같다는 말이 닫히는 화면에 비치지 않게 한다.
    @State private var last: SpaceCheck?
    private let original: SpaceDraft

    init(_ draft: SpaceDraft) {
        _draft = State(initialValue: draft)
        original = draft
    }

    var body: some View {
        let check = last ?? model.check(draft)
        let isNew = original.id == nil
        let goals = model.book.goals.goals
        let plans = model.linkablePlans()
        FormPage(
            bar: "공간 설정", title: isNew ? "새로운 공간 만들기" : "공간 편집", note: "", action: isNew ? "공간 만들기" : "공간 수정 저장",
            isReady: check.isReady, isChanged: draft != original,
            save: {
                let problem = await model.save(draft, newID: newID)
                if problem == nil { last = check }
                return problem
            },
            saved: {
                if isNew { router.open(.customSpace(newID)) }
                router.say(isNew ? "공간을 만들었어요." : "공간을 수정했어요.")
            }
        ) {
            SpaceNameField(name: $draft.title, problem: check.problem)
            VStack(alignment: .leading, spacing: 6) {
                SectionTitle("연결할 항목")
                Note("같은 항목을 여러 공간에 표시할 수 있어요. 연결을 바꿔도 원래 금액과 기록은 유지돼요.")
            }
            .padding(.top, 8)
            if !goals.isEmpty {
                Panel {
                    SectionTitle("목표")
                    ForEach(goals) { SwitchRow(title: $0.title, note: $0.kind, isOn: $draft.goals[has: $0.id]) }
                }
            }
            if !plans.isEmpty {
                Panel {
                    SectionTitle("입출금 일정")
                    ForEach(plans) { SwitchRow(title: $0.title, note: $0.note, isOn: $draft.plans[has: $0.id]) }
                }
            }
            if goals.isEmpty && plans.isEmpty { Note("목표와 입출금 일정을 등록하면 여기서 연결할 수 있어요.") }
            if model.isExample { Note("예시 내역에만 반영돼요.", Palette.blue) }
        }
    }
}

extension Set<String> {
    /// 스위치 하나를 묶음의 항목 하나와 잇는다.
    fileprivate subscript(has id: String) -> Bool {
        get { contains(id) }
        set { if newValue { insert(id) } else { remove(id) } }
    }
}

private struct SpaceNameField: View {
    @Binding var name: String
    let problem: String?

    var body: some View {
        EntryField(
            title: "공간 이름", prompt: "가족 여행",
            // 붙여 넣은 글의 보이지 않는 제어 문자는 저장할 수 없으므로 뺀다.
            text: Binding { name } set: { name = $0.replacing(/\p{Cc}/, with: "") }, problem: problem,
            hint: "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요."
        )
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
        let spaces = model.book.spaces.custom
        FormPage(
            bar: "자금 계획 보관", title: "이번 달 전체 자금 계획", note: "\(check.date) 기준 · 공간에 연결하지 않은 일정도 포함해요.",
            action: check.replaces ? "오늘 계산 교체" : "이 공간에 계획 저장",
            isReady: check.isReady, isChanged: draft != original,
            save: {
                let problem = await model.save(draft, newID: newID)
                if problem == nil { last = check }
                return problem
            },
            saved: {
                if !draft.isFixed { router.open(.customSpace(draft.space ?? newID)) }
                router.say("자금 계획을 저장했어요.")
            }
        ) {
            Panel(bottom: 18) { PlanDetails(plan: plan) }
            VStack(alignment: .leading, spacing: 0) {
                SectionTitle("저장할 공간")
                if draft.isFixed {
                    LineItem(title: spaces.first { $0.id == draft.space }?.title ?? "", mark: Icon.folder.rawValue, ending: .none)
                } else {
                    ForEach(spaces) { space in
                        RadioRow(title: space.title, isSelected: draft.space == space.id) { draft.space = space.id }
                    }
                    RadioRow(title: "새 공간에 저장", isSelected: draft.space == nil) { draft.space = nil }
                }
            }
            .padding(.top, 4)
            if draft.space == nil { SpaceNameField(name: $draft.title, problem: check.problem) }
            if let goal = check.newGoal { Note("저장하면 ‘\(goal)’ 목표도 이 공간에 연결돼요.", Palette.blue) }
            Note(model.isExample
                ? "예시 공간에만 저장해요." : "계산 결과는 기준일과 항목별 합계만 이 기기에 보관해요. 대화 원문은 남기지 않아요.")
            if check.replaces { Note("같은 날짜에 저장한 계산을 교체해요.", Palette.danger) }
        }
    }
}
