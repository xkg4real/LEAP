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
            if model.isExample { Note("예시에만 반영돼요. 실제 알림을 보내지 않아요.", Palette.blue) }
            ChoiceChips(title: "종류", choices: LedgerModel.planKinds, selection: $draft.kind)
            EntryField(
                title: "일정 이름 (선택)", prompt: check.title, text: $draft.label, problem: check.labelProblem,
                hint: "계좌번호나 실명은 입력하지 마세요."
            )
            EntryField(title: "예정 금액", unit: "원", keyboard: .numberPad, text: $draft.amount, problem: check.amountProblem)
            EntryField(title: "매월 날짜", unit: "일", keyboard: .numberPad, text: $draft.day, problem: check.dayProblem)
            if check.summary != nil || check.isMonthEnd {
                VStack(alignment: .leading, spacing: 6) {
                    if let summary = check.summary { Text(summary).textStyle(.label, Palette.blue) }
                    if check.isMonthEnd { Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.") }
                }
            }
            VStack(alignment: .leading, spacing: 0) {
                SwitchRow(title: "이번 달 확인 완료", note: "직접 확인하면 이번 달 알림은 건너뛰어요.", isOn: $draft.isChecked)
                if check.isLinked {
                    Note("금액이나 확인 상태를 바꾸면 연결한 목표의 이번 달 납입액도 다시 계산해요. 지난달까지의 기록은 유지돼요.")
                }
            }
            if !model.isExample {
                ReminderSwitch(
                    title: "매월 일정 알림", note: "예정일 오전 9시 무렵에 알려드려요.", offNote: "내 정보에서 결제 알림을 켜세요.",
                    isOn: $draft.reminds
                )
            }
            if let id = original.id {
                DeleteButton(
                    title: "일정 삭제", question: "매월 일정을 삭제할까요?",
                    message: check.isLinked
                        ? "일정과 알림 예약을 삭제하고 연결한 목표의 이번 달 납입액을 다시 계산해요. 지난달까지의 기록과 실제 자동이체는 그대로예요."
                        : "일정과 알림 예약만 삭제해요. 실제 자동이체는 그대로예요.",
                    delete: { await model.deletePlan(id) }, done: { router.sheet = nil }
                )
            }
        }
        // 화면을 연 채 달이 바뀌어도 지난달에 확인한 표시를 새 달의 확인으로 저장하지 않는다.
        .onChange(of: model.monthKey) { draft.isChecked = false }
    }
}
