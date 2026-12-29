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
    /// 저장하거나 지운 결과. 화면을 닫은 뒤에 되돌리기를 권할 때 쓴다.
    @State private var change: GoalChange?
    private let original: GoalDraft
    private let forPlan: Bool

    init(_ draft: GoalDraft, forPlan: Bool) {
        _draft = State(initialValue: draft)
        original = draft
        self.forPlan = forPlan
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        FormPage(
            bar: "목표 설정", title: isNew ? "목표 만들기" : "목표 수정",
            note: forPlan ? "자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요." : "",
            action: isNew ? "목표 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, save: { await finish(model.save(draft)) },
            saved: {
                if forPlan, let id = change?.id { router.open(.goal(id)) }
                router.say(isNew ? "목표를 만들었어요." : "목표를 수정했어요.", undo: change?.undo)
            }
        ) {
            if isNew { kinds } else { Note(check.kind) }
            EntryField(
                title: "목표 이름", prompt: check.isCap ? "예: 이번 달 지출 관리" : "예: 여행 자금", text: $draft.title, problem: check.titleProblem,
                hint: "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요."
            )
            EntryField(
                title: check.isCap ? "매월 상한" : "목표 금액", unit: draft.countsSubscriptions ? "개" : "원", keyboard: .numberPad,
                text: $draft.amount, problem: check.amountProblem
            )
            if check.isCap {
                Note("매달 등록된 \(draft.countsSubscriptions ? "구독 수" : "구독료와 고정비 합계")를 기준으로 비교해요.")
            } else {
                period(check)
                plans(check.plans)
            }
            if model.isExample { Note("예시 내역에만 반영돼요.", Palette.blue) }
            if let id = original.id {
                DeleteButton(
                    title: "목표 삭제", question: "목표를 삭제할까요?",
                    message: "이 목표와 월별 진행 내역만 지워져요. 연결한 일정은 유지돼요.",
                    delete: { await finish(model.deleteGoal(id)) },
                    done: {
                        router.sheet = nil
                        router.close(.goal(id))
                        router.say("목표를 삭제했어요.", undo: change?.undo)
                    }
                )
            }
        }
    }

    private func finish(_ result: GoalChange) -> String? {
        change = result
        return result.problem
    }

    private var kinds: some View {
        VStack(spacing: 0) {
            ForEach(LedgerModel.goalKinds) { kind in
                RadioRow(title: kind.title, isSelected: draft.kind == kind.id) { draft.choose(kind.id) }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("목표의 종류")
    }

    private func period(_ check: GoalCheck) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            EntryField(title: "이번 달 포함 남은 기간", unit: "개월", keyboard: .numberPad, text: $draft.months, problem: check.monthsProblem)
            if let until = check.until { Note(until, Palette.blue) }
        }
    }

    /// 목표에 넣을 입출금 일정. 사용자가 확인한 달의 금액만 목표에 더한다.
    private func plans(_ choices: [GoalPlan]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("연결할 일정")
            Note("직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요.")
            if choices.isEmpty { Note("목표 저장 후 입출금에서 일정을 만들고 목표 수정에서 연결하세요.", Palette.blue) }
            VStack(spacing: 0) {
                ForEach(choices) { plan in
                    SwitchRow(title: plan.title, note: plan.note, isOn: $draft.plans[has: plan.id])
                }
            }
        }
        .padding(.top, 8)
    }
}
