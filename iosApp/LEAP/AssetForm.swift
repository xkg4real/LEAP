import SwiftUI

struct AssetSheet: View {
    let id: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.assetDraft(id) { AssetForm(draft) } else { MissingRecord() }
    }
}

private struct AssetForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: AssetDraft
    private let original: AssetDraft

    init(_ draft: AssetDraft) {
        _draft = State(initialValue: draft)
        original = draft
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        // 금액이 그대로여도 저장하면 오늘 확인한 금액으로 적는다.
        FormPage(
            bar: isNew ? "자산 추가" : "자산 금액 고치기",
            title: isNew ? "지금 금액을\n적어 주세요" : "금액을 확인하고\n고쳐요",
            note: isNew ? "금융사 앱에서 본 금액을 그대로 적으세요. 계좌를 연결하지 않고 이 아이폰에만 저장해요."
                : "저장하면 오늘 확인한 금액으로 기록해요. 지난달까지 적은 금액은 그대로 남아요.",
            action: isNew ? "자산 저장" : "오늘 금액으로 저장",
            isReady: check.isReady, isChanged: draft != original, landing: isNew ? .assets : nil, save: { await model.save(draft) }
        ) {
            ChoiceChips(title: "종류", choices: LedgerModel.assetKinds, selection: $draft.kind)
            EntryField(
                title: "이름 (선택)", prompt: check.title, text: $draft.name, problem: check.nameProblem,
                hint: "예: 청년 적금, 비상금. 계좌번호는 적지 마세요."
            )
            EntryField(
                title: check.amountTitle, unit: "원", keyboard: .numberPad, text: $draft.amount, problem: check.amountProblem,
                hint: check.reading ?? "외화 자산은 원화로 바꿔 적어 주세요."
            )
            if check.canMature {
                VStack(alignment: .leading, spacing: 0) {
                    SwitchRow(title: "만기일 적기", note: "만기 일주일 전부터 오늘 화면에 보여 드려요.", isOn: $draft.hasMaturity)
                    if draft.hasMaturity { DateRow(title: "만기일", day: $draft.maturity, start: model.today) }
                }
            }
            if let id = original.id { existing(id, check) }
        }
    }

    @ViewBuilder
    private func existing(_ id: String, _ check: AssetCheck) -> some View {
        let history = model.assetHistory(id)
        if !history.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                SectionTitle("지난 기록").padding(.bottom, 6)
                ForEach(history) { ValueRow(title: $0.title, value: $0.price) }
            }
        }
        DeleteButton(
            title: "자산 삭제", question: "\(original.name.isEmpty ? check.title : original.name) 항목을 삭제할까요?",
            message: "지난 기록도 함께 지워져서 월별 금액이 다시 계산돼요. 통장을 해지했다면 삭제하지 말고 금액을 0원으로 저장하세요.",
            delete: { await model.deleteAsset(id) }, done: { router.sheet = nil }
        )
    }
}
