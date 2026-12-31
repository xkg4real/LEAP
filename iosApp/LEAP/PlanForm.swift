import SwiftUI

struct PlanSheet: View {
    let id: String?
    /// 새 일정이면 미리 골라 둘 종류.
    let kind: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.planDraft(id, kind: kind) {
            PlanForm(draft, answered: kind == nil ? [] : ["kind"])
        } else {
            MissingRecord(title: "일정이 변경됐어요", action: "돌아가기")
        }
    }
}

struct PlanForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.chatTurn) private var chatTurn
    @State private var draft: PlanDraft
    @State private var trail: StepTrail
    /// 저장하거나 지우고 닫히는 동안 보일, 그 전의 모습.
    @State private var kept: Shown?
    /// 방금 저장하거나 지운 일과 되돌릴 길.
    @State private var done: Undoable?
    private let original: PlanDraft

    private struct Shown {
        let items: [StepItem]
        let check: PlanCheck
    }

    /// `isHanded`는 대화에서 값이 넘어왔다는 뜻이고, `answered`는 묻지 않아도 되게 채워 온 질문이다.
    init(_ draft: PlanDraft, isHanded: Bool = false, answered: Set<String> = []) {
        _draft = State(initialValue: draft)
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil, isHanded: isHanded, passed: answered))
        original = draft
    }

    var body: some View {
        let shown = kept ?? Shown(items: items(draft), check: model.check(draft))
        let check = shown.check
        StepFlow(
            bar: "입출금 일정", trail: $trail, draft: $draft, original: original, mark: check.mark, title: check.header,
            saving: Saving(
                label: original.id == nil ? "일정 저장" : "수정 저장", isReady: check.isReady,
                save: { await change(from: shown) { await model.save(draft) } },
                saved: { say(check.message, isDone: true) }
            ),
            items: { kept?.items ?? items($0) }, answer: answer
        ) { item in
            row(item)
        } top: {
            Note("매월 예정 금액을 기록해요. 실제 이체는 은행 앱에서 진행하세요.").padding(.top, 8)
            if model.isExample { Note("예시에만 반영돼요. 실제 알림을 보내지 않아요.", Palette.blue) }
        } more: {
            if check.isMonthEnd { Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.").padding(.top, 12) }
            if check.hasReservation {
                Note(check.clearsReservation
                    ? "수정하면 이 일정의 예약 대조 기록이 사라져요. 은행의 실제 예약은 바뀌지 않아요."
                    : "은행 예약과 대조한 기록이 있어요. 종류, 이름, 금액이나 날짜를 바꾸면 대조 기록이 사라져요.")
                    .padding(.top, 12)
            }
            if check.isLinked {
                Note("금액이나 확인 상태를 바꾸면 연결한 목표의 이번 달 납입액도 다시 계산해요. 지난달까지의 기록은 유지돼요.").padding(.top, 12)
            }
            if draft.reminds, reminders.isOn(model) { ReminderNotice() }
            if let id = original.id { removal(id, shown).padding(.top, 12) }
        }
        // 화면을 연 채 달이 바뀌어도 지난달에 확인한 표시를 새 달의 확인으로 저장하지 않는다.
        .onChange(of: model.monthKey) { draft.isChecked = false }
    }

    private func items(_ draft: PlanDraft) -> [StepItem] { model.questions(draft, reminders: reminders.isOn(model)) }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<PlanDraft>) -> some View {
        switch item.key {
        case "kind":
            ChoiceTiles(title: item.name, LedgerModel.planTiles, selected: reply.draft.kind) { kind in reply.pick { $0.kind = kind } }
        case "amount":
            AmountField(item, text: reply.$draft.amount, id: "bankAmount")
            QuickAdds(model.amountAdds(reply.draft) { reply.draft.amount = $0 }).padding(.top, 16)
        case "day":
            DayGrid(selected: Int(reply.draft.day), id: "bankDay") { day in reply.pick { $0.day = "\(day)" } }
        case "label":
            NameField(item, text: reply.$draft.label, id: "bankLabel", limit: 24)
        default:
            if let hint = item.hint { Note(hint) }
        }
    }

    @ViewBuilder
    private func row(_ item: StepItem) -> some View {
        if let row = item.row {
            if item.key == "checked" {
                SwitchRow(title: row.title, note: row.note, isOn: $draft.isChecked)
            } else {
                ReminderSwitch(title: row.title, note: row.note, offNote: row.note, showsNotice: false, isOn: $draft.reminds)
            }
        }
    }

    private func removal(_ id: String, _ shown: Shown) -> some View {
        let message = model.removal(ofPlan: id)
        return DeleteButton(
            title: "일정 삭제", question: "매월 일정을 삭제할까요?",
            message: (shown.check.hasReservation ? "은행 예약과 대조한 기록도 함께 지워져요. " : "") + (shown.check.isLinked
                ? "일정과 알림 예약을 삭제하고 연결한 목표의 이번 달 납입액을 다시 계산해요. 지난달까지의 기록과 실제 자동이체는 그대로예요."
                : "일정과 알림 예약을 삭제해요. 실제 자동이체는 그대로예요."),
            delete: { await change(from: shown) { await model.deletePlan(id) } },
            done: {
                router.sheet = nil
                say(message)
            }
        )
    }

    /// 닫히는 동안 바뀐 기록으로 다시 그리지 않게 지금 모습을 남기고 저장하거나 지운다.
    private func change(from shown: Shown, _ save: @MainActor () async -> String?) async -> String? {
        kept = shown
        done = await model.undoing(LedgerModel.planUndone, save)
        if done?.problem != nil { kept = nil }
        return done?.problem
    }

    /// 대화의 카드에서 열었으면 그 카드가 결과와 되돌리기를 보여 준다.
    private func say(_ message: String, isDone: Bool = false) {
        if chatTurn == nil { router.say(message, isDone: isDone, undo: done?.undo) }
    }
}
