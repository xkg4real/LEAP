import SwiftUI

struct AssetSheet: View {
    let id: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.assetDraft(id) { AssetForm(draft) } else { MissingRecord(title: "이 자산은 삭제됐어요", action: "돌아가기") }
    }
}

struct AssetForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.chatTurn) private var chatTurn
    @State private var draft: AssetDraft
    @State private var trail: StepTrail
    /// 저장하거나 지우고 닫히는 동안 보일, 그 전의 모습.
    @State private var kept: Shown?
    /// 방금 저장하거나 지운 일과 되돌릴 길.
    @State private var done: Undoable?
    private let original: AssetDraft

    private struct Shown {
        let items: [StepItem]
        let check: AssetCheck
        let history: [NamedAmount]
        let removal: (name: String, message: String)?
    }

    /// `isHanded`는 대화에서 값이 넘어왔다는 뜻이다.
    init(_ draft: AssetDraft, isHanded: Bool = false) {
        _draft = State(initialValue: draft)
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil, isHanded: isHanded))
        original = draft
    }

    var body: some View {
        let shown = kept ?? Shown(
            items: items(draft), check: model.check(draft),
            history: original.id.map(model.assetHistory) ?? [], removal: original.id.map(model.removal(ofAsset:))
        )
        let check = shown.check
        // 금액이 그대로여도 저장하면 오늘 확인한 금액으로 적는다.
        StepFlow(
            bar: "자산 금액", trail: $trail, draft: $draft, original: original, mark: check.mark, title: check.header, subtitle: check.subtitle,
            saving: Saving(
                label: original.id == nil ? "자산 저장" : "오늘 금액으로 저장", isReady: check.isReady,
                save: { await change(from: shown) { await model.save(draft) } },
                saved: { say(check.message, isDone: true) }
            ),
            items: { kept?.items ?? items($0) }, answer: answer
        ) { item in
            if let row = item.row { alarm(row, $draft.reminds) }
        } top: {
            if model.isExample { Note("예시에만 반영돼요.", Palette.blue).padding(.top, 8) }
        } more: {
            if draft.maturity != nil, draft.reminds, reminders.isOn(model) { ReminderNotice() }
            if let id = original.id, let removal = shown.removal { past(id, shown, removal) }
        }
    }

    private func items(_ draft: AssetDraft) -> [StepItem] { model.questions(draft, reminders: reminders.isOn(model)) }

    private func alarm(_ row: StepItem.Switch, _ isOn: Binding<Bool>) -> some View {
        ReminderSwitch(title: row.title, note: row.note, showsNotice: false, isOn: isOn)
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<AssetDraft>) -> some View {
        switch item.key {
        case "kind":
            ChoiceTiles(title: item.name, LedgerModel.assetTiles, selected: reply.draft.kind) { kind in reply.pick { $0.choose(kind) } }
            if original.id == nil { OnlyWhileAsking { Note("계좌를 연결하지 않고 이 아이폰에만 저장해요.").padding(.top, 16) } }
        case "amount":
            AmountField(item, text: reply.$draft.amount, id: "assetAmount")
            QuickAdds(model.amountAdds(reply.draft) { reply.draft.amount = $0 }).padding(.top, 16)
        case "name":
            NameField(item, text: reply.$draft.name, id: "assetName", limit: 40)
        default:
            if let hint = item.hint { Note(hint).padding(.bottom, 14) }
            QuickAdds(model.maturityAdds(reply.draft) { reply.draft.mature(on: $0) }).padding(.bottom, 8)
            // 더하기 단추로도 옮길 수 있게, 날을 눌러도 바로 넘어가지 않는다.
            MonthGrid(selected: reply.draft.maturity, today: model.today, id: "assetMaturity") { reply.draft.mature(on: $0) }
            if let row = items(reply.draft).first(where: { $0.key == "alarm" })?.row {
                OnlyWhileAsking { alarm(row, reply.$draft.reminds) }
            }
        }
    }

    /// 지난달까지 적은 금액과 삭제.
    @ViewBuilder
    private func past(_ id: String, _ shown: Shown, _ removal: (name: String, message: String)) -> some View {
        Note("저장하면 오늘 확인한 금액으로 기록해요. 지난달까지 적은 금액은 그대로 남아요.").padding(.top, 12)
        if !shown.history.isEmpty {
            SectionTitle("지난 기록").padding(.top, 20).padding(.bottom, 6)
            ForEach(shown.history) { Note("\($0.title)  ·  \($0.price)", Palette.ink).padding(.vertical, 4) }
        }
        DeleteButton(
            title: "자산 삭제", question: "\(removal.name) 항목을 삭제할까요?",
            message: "지난 기록도 함께 지워져서 월별 금액이 다시 계산돼요. 통장을 해지했다면 삭제하지 말고 금액을 0원으로 저장하세요.",
            delete: { await change(from: shown) { await model.deleteAsset(id) } },
            done: {
                router.sheet = nil
                say(removal.message)
            }
        )
        .padding(.top, 12)
    }

    /// 닫히는 동안 바뀐 기록으로 다시 그리지 않게 지금 모습을 남기고 저장하거나 지운다.
    private func change(from shown: Shown, _ save: @MainActor () async -> String?) async -> String? {
        kept = shown
        done = await model.undoing(LedgerModel.assetUndone, save)
        if done?.problem != nil { kept = nil }
        return done?.problem
    }

    /// 대화의 카드에서 열었으면 그 카드가 결과와 되돌리기를 보여 준다.
    private func say(_ message: String, isDone: Bool = false) {
        if chatTurn == nil { router.say(message, isDone: isDone, undo: done?.undo) }
    }
}
