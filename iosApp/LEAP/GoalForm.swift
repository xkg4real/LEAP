import SwiftUI

struct GoalSheet: View {
    let id: String?
    /// 자금 계획에서 왔다. 적금과 CMA를 미리 고르고, 저장한 뒤에 검토 화면을 연다.
    let forPlan: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let draft = model.goalDraft(id, forPlan: forPlan) {
            GoalForm(draft, forPlan: forPlan)
        } else {
            Page(isQuiet: true) {
                PageTitle("목표가 변경됐어요")
                Button("돌아가기") { router.sheet = nil }.buttonStyle(.secondary)
            }
            .barTitle("목표 설정")
        }
    }
}

private struct GoalForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: GoalDraft
    @State private var trail: StepTrail
    /// 지우고 닫히는 동안 보일, 지우기 전의 모습.
    @State private var kept: Shown?
    /// 저장하거나 지운 결과. 화면을 닫은 뒤에 되돌리기를 권할 때 쓴다.
    @State private var change: GoalChange?
    private let original: GoalDraft
    private let forPlan: Bool

    private struct Shown {
        let items: [StepItem]
        let check: GoalCheck
    }

    init(_ draft: GoalDraft, forPlan: Bool) {
        _draft = State(initialValue: draft)
        // 자금 계획에서 오면 종류와 일정은 이미 골라 두었으므로 금액부터 묻는다.
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil, passed: forPlan ? ["kind", "plans"] : []))
        original = draft
        self.forPlan = forPlan
    }

    var body: some View {
        let shown = kept ?? Shown(items: model.questions(draft, forPlan: forPlan), check: model.check(draft))
        let check = shown.check
        let isNew = original.id == nil
        StepFlow(
            bar: "목표 설정", trail: $trail, draft: $draft, original: original, mark: check.mark, title: check.header, subtitle: check.subtitle,
            saving: Saving(
                label: isNew ? "목표 저장" : "수정 저장", isReady: check.isReady, save: { await finish(model.save(draft)) },
                saved: {
                    if forPlan, let id = change?.id { router.open(.goal(id)) }
                    router.say(GoalText.saved(isNew: isNew), undo: change?.undo)
                }
            ),
            items: { kept?.items ?? model.questions($0, forPlan: forPlan) }, answer: answer
        ) { _ in
            EmptyView()
        } top: {
            if forPlan { Note(GoalText.fromPlan).padding(.top, 8) }
            if model.isExample { Note("예시 내역에만 반영돼요.", Palette.blue).padding(.top, 8) }
        } more: {
            if !check.isCap, check.plans.isEmpty {
                Note("목표 저장 후 입출금에서 일정을 만들고 목표 수정에서 연결하세요.", Palette.blue).padding(.top, 12)
            }
            if let id = original.id { removal(id, shown) }
        }
    }

    private func finish(_ result: GoalChange) -> String? {
        change = result
        return result.problem
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<GoalDraft>) -> some View {
        switch item.key {
        case "kind":
            ChoiceTiles(title: item.name, LedgerModel.goalTiles, selected: reply.draft.kind) { kind in reply.pick { model.choose(kind, for: &$0) } }
        case "amount":
            AmountField(item, text: reply.$draft.amount, unit: model.unit(reply.draft), id: "goalAmount", limit: EntryLimit.amount)
            let adds = model.amountAdds(reply.draft) { reply.draft.amount = $0 }
            if !adds.isEmpty { QuickAdds(adds).padding(.top, 16) }
        case "months":
            AmountField(item, title: "이번 달 포함 남은 기간", text: reply.$draft.months, unit: "개월", id: "goalMonths", limit: EntryLimit.months)
            QuickAdds(model.monthAdds(reply.draft) { reply.draft.months = $0 }).padding(.top, 16)
        case "plans":
            PickPanel(item) {
                ForEach(model.check(reply.draft).plans) { plan in
                    PickRow(title: plan.title, note: plan.note, mark: plan.mark, isOn: reply.$draft.plans[has: plan.id])
                }
            }
        default:
            NameField(item, title: "목표 이름", text: reply.$draft.title.printable, id: "goalTitle", limit: EntryLimit.name)
            if original.id == nil { QuickAdds(model.nameAdds(reply.draft) { reply.draft.title = $0 }).padding(.top, 16) }
        }
    }

    private func removal(_ id: String, _ shown: Shown) -> some View {
        DeleteButton(
            title: "목표 삭제", question: "목표를 삭제할까요?",
            message: "이 목표와 월별 진행 내역만 지워져요. 연결한 일정은 유지돼요.",
            delete: {
                kept = shown
                let problem = await finish(model.deleteGoal(id))
                if problem != nil { kept = nil }
                return problem
            },
            done: {
                router.sheet = nil
                router.close(.goal(id))
                router.say(GoalText.removed, undo: change?.undo)
            }
        )
        .padding(.top, 12)
    }
}

// MARK: 목표, 점검, 공간이 함께 쓰는 칸

/// 여럿을 고르는 줄을 담은 카드와 그 아래의 도움말.
struct PickPanel<Rows: View>: View {
    private let item: StepItem
    private let rows: Rows

    init(_ item: StepItem, @ViewBuilder rows: () -> Rows) {
        self.item = item
        self.rows = rows()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            VStack(spacing: 0) { rows }
                .padding(.horizontal, 20)
                .padding(.vertical, 6)
                .background { StepSurface(radius: 24) }
                .accessibilityElement(children: .contain)
                .accessibilityLabel(item.name)
            if let hint = item.hint { Note(hint) }
        }
    }
}

extension Binding<String> {
    /// 붙여 넣은 글의 보이지 않는 제어 문자는 저장할 수 없으므로 뺀다.
    var printable: Binding<String> { Binding { wrappedValue } set: { wrappedValue = $0.replacing(/\p{Cc}/, with: "") } }
}
