import SwiftUI

struct PlanSheet: View {
    let id: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.planDraft(id) { PlanForm(draft) } else { MissingRecord() }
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
        Form {
            Section {
                Picker("종류", selection: $draft.kind) {
                    ForEach(LedgerModel.planKinds) { Text($0.title).tag($0.id) }
                }
                TextField("일정 이름", text: $draft.label, prompt: Text("일정 이름 (선택)"))
            } footer: {
                FieldNote(problem: check.labelProblem, hint: "매월 예정 금액을 기록해요. 실제 이체는 은행 앱에서 진행하세요. 계좌번호나 실명은 적지 마세요.")
            }
            Section {
                NumberField(title: "예정 금액", unit: "원", text: $draft.amount)
            } footer: {
                FieldNote(problem: check.amountProblem)
            }
            Section {
                NumberField(title: "매월 날짜", unit: "일", text: $draft.day)
            } footer: {
                FieldNote(problem: check.dayProblem, hint: check.isMonthEnd ? "해당 날짜가 없는 달에는 그달 마지막 날로 표시해요." : nil)
            }
            Section {
                Toggle("이번 달 확인 완료", isOn: $draft.isChecked)
            } footer: {
                Text("은행 앱에서 이번 달 거래를 확인했으면 켜세요. 다음 달에는 다시 꺼져요.")
            }
            if let summary = check.summary {
                Section("저장할 내용") {
                    Text("\(draft.label.isEmpty ? check.title : draft.label) · \(summary)")
                        .monospacedDigit()
                }
            }
            if let id = original.id {
                Section {
                    DeleteButton(
                        title: "일정 삭제", question: "매월 일정을 삭제할까요?",
                        message: "이 일정만 지워요. 실제 자동이체는 그대로예요.",
                        delete: { await model.deletePlan(id) }, done: { router.sheet = nil }
                    )
                }
            }
        }
        .navigationTitle(original.id == nil ? "입출금 일정 추가" : "입출금 일정 수정")
        .modifier(FormActions(isReady: check.isReady, isChanged: draft != original) { await model.save(draft) })
    }
}
