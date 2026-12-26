import SwiftUI

struct PlanSheet: View {
    let id: String?
    /// 새 일정이면 미리 골라 둘 종류.
    let kind: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.planDraft(id, kind: kind) { PlanForm(draft) } else { MissingRecord() }
    }
}

private struct PlanForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: PlanDraft
    private let original: PlanDraft

    init(_ draft: PlanDraft) {
        _draft = State(initialValue: draft)
        original = draft
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        FormPage(
            bar: isNew ? "입출금 일정 추가" : "입출금 일정 수정",
            title: isNew ? "매월 일정 추가" : "매월 일정 관리",
            note: "매월 예정 금액을 기록해요. 실제 이체는 은행 앱에서 진행하세요.",
            action: isNew ? "일정 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, save: { await model.save(draft) }
        ) {
            ChoiceChips(title: "종류", choices: LedgerModel.planKinds, selection: $draft.kind)
            EntryField(
                title: "일정 이름 (선택)", prompt: check.title, text: $draft.label, problem: check.labelProblem,
                hint: "계좌번호나 실명은 적지 마세요."
            )
            EntryField(title: "예정 금액", unit: "원", keyboard: .numberPad, text: $draft.amount, problem: check.amountProblem)
            EntryField(
                title: "매월 날짜", unit: "일", keyboard: .numberPad, text: $draft.day, problem: check.dayProblem,
                hint: check.isMonthEnd ? "해당 날짜가 없는 달에는 그달 마지막 날로 표시해요." : nil
            )
            if let summary = check.summary {
                Text("\(draft.label.isEmpty ? check.title : draft.label) · \(summary)").textStyle(.label, Palette.blue)
            }
            SwitchRow(title: "이번 달 확인 완료", note: "은행 앱에서 이번 달 거래를 확인했으면 켜세요. 다음 달에는 다시 꺼져요.", isOn: $draft.isChecked)
            if let id = original.id {
                DeleteButton(
                    title: "일정 삭제", question: "매월 일정을 삭제할까요?",
                    message: "이 일정만 지워요. 실제 자동이체는 그대로예요.",
                    delete: { await model.deletePlan(id) }, done: { router.sheet = nil }
                )
            }
        }
    }
}
