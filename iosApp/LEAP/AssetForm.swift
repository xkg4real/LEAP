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
        Form {
            Section {
                Picker("종류", selection: $draft.kind) {
                    ForEach(LedgerModel.assetKinds) { Text($0.title).tag($0.id) }
                }
                TextField("이름", text: $draft.name, prompt: Text("이름 (선택)"))
            } footer: {
                FieldNote(problem: check.nameProblem, hint: "예: 청년 적금, 비상금. 계좌번호는 적지 마세요.")
            }
            Section {
                NumberField(title: check.amountTitle, unit: "원", text: $draft.amount)
            } footer: {
                FieldNote(problem: check.amountProblem, hint: amountHint(check))
            }
            if check.canMature {
                Section {
                    Toggle("만기일 적기", isOn: $draft.hasMaturity)
                    if draft.hasMaturity {
                        DateRow(title: "만기일", day: $draft.maturity, start: model.today)
                    }
                } footer: {
                    Text("만기 일주일 전부터 오늘 화면의 확인할 일에 보여 드려요.")
                }
            }
            if let id = original.id { existing(id, check) }
        }
        .navigationTitle(original.id == nil ? "자산 추가" : "자산 금액 고치기")
        // 금액이 그대로여도 저장하면 오늘 확인한 금액으로 적는다.
        .modifier(FormActions(isReady: check.isReady, isChanged: draft != original, landing: original.id == nil ? .assets : nil) {
            await model.save(draft)
        })
    }

    private func amountHint(_ check: AssetCheck) -> String {
        if let reading = check.reading {
            return original.id == nil ? reading : "\(reading). 저장하면 오늘 확인한 금액으로 적고, 지난달까지 적은 금액은 그대로 둬요."
        }
        return "금융사 앱에서 본 금액을 그대로 적으세요. 외화 자산은 원화로 바꿔 적어 주세요."
    }

    @ViewBuilder
    private func existing(_ id: String, _ check: AssetCheck) -> some View {
        let history = model.assetHistory(id)
        if !history.isEmpty {
            Section("지난 기록") {
                ForEach(history) { ValueRow(title: $0.title, value: $0.price) }
            }
        }
        Section {
            DeleteButton(
                title: "자산 삭제", question: "\(original.name.isEmpty ? check.title : original.name) 항목을 삭제할까요?",
                message: "지난 기록도 함께 지워져서 월별 금액이 다시 계산돼요. 통장을 해지했다면 삭제하지 말고 금액을 0원으로 저장하세요.",
                delete: { await model.deleteAsset(id) }, done: { router.sheet = nil }
            )
        }
    }
}
