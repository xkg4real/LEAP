import SwiftUI

/// 대화에서 보낸 조건도 이 화면에서 다시 확인하고 직접 추가해야 한다.
struct MoneyRulesView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var input: String
    @State private var draft: RuleBoard.Draft?
    @State private var removing: RuleBoard.Item?
    @State private var usesModel = false
    @State private var hint: String?
    @State private var isLooking = false
    @State private var message = ""
    @FocusState private var isTyping: Bool
    @AccessibilityFocusState private var readsPreview: Bool

    init(initial: String) { _input = State(initialValue: initial) }

    var body: some View {
        Page {
            PageTitle("자동 점검").titleLine()
            if model.isExample {
                Note("내 기록으로 돌아오면 자동 점검을 쓸 수 있어요.")
            } else if !model.rules.error.isEmpty {
                Note(model.rules.error)
                Button("다시 읽기") { Task { await model.reload() } }.buttonStyle(.secondary)
            } else {
                editor
                if !model.rules.payday.isEmpty {
                    Panel {
                        SectionTitle("다음 급여일까지")
                        Text(model.rules.payday).textStyle(.body).padding(.top, 8)
                    }
                }
                if !model.rules.items.isEmpty { active }
                if !model.rules.history.isEmpty {
                    Panel {
                        SectionTitle("실행 기록")
                        Note("규칙별로 최근 여섯 번까지 남겨요.").padding(.top, 6)
                        ForEach(Array(model.rules.history.enumerated()), id: \.offset) { _, line in
                            Text(line).textStyle(.body).padding(.top, 12)
                        }
                    }
                }
                if !model.localWork.isEmpty {
                    Panel {
                        SectionTitle("AI와 기기 처리 내역")
                        Note("앱을 연 뒤 최근 12건의 처리 시간을 보여 드려요. 문장과 금액은 남기지 않아요.").padding(.top, 6)
                        ForEach(model.localWork) { work in Note(work.summary).padding(.top, 10) }
                    }
                }
            }
        }
        .barTitle("자동 점검")
        .scrollDismissesKeyboard(.interactively)
        .onAppear {
            if draft == nil, !input.isEmpty, RuleBoard.recognizes(input) { review(input) }
        }
        .onChange(of: model.rules.revision) {
            removing = nil
            hint = nil
            isLooking = false
            if let draft, !draft.belongs(to: model.rules) {
                self.draft = nil
                message = "점검 내용을 다시 읽었어요. 조건을 확인한 뒤 추가해 주세요."
            }
        }
        .onChange(of: model.run) {
            input = ""
            draft = nil
            removing = nil
            hint = nil
            isLooking = false
            message = ""
            usesModel = false
        }
        // 팝오버에서는 취소 버튼이 생략될 수 있어 두 선택을 모두 보여 주는 경고창을 쓴다.
        .alert("규칙과 실행 기록을 지울까요?", isPresented: Binding(
            get: { removing != nil }, set: { if !$0 { removing = nil } }
        ), presenting: removing) { item in
            Button("함께 지우기", role: .destructive) { change(.remove(item)) }
            Button("취소", role: .cancel) {}
        } message: { item in Text(item.title) }
    }

    private var editor: some View {
        Panel {
            VStack(alignment: .leading, spacing: 12) {
                SectionTitle("어떤 때 알려드릴까요?")
                Note("앱을 열거나 기록을 바꿀 때 조건을 확인해 앱 안에 알림을 남겨요. 송금이나 결제는 하지 않아요.")
                TextField("구독 결제 3일 전에 알려줘", text: $input, axis: .vertical)
                    .textFieldStyle(.roundedBorder)
                    .frame(minHeight: 48)
                    .accessibilityLabel("자동 점검 조건")
                    .accessibilityIdentifier("rule.input")
                    .focused($isTyping)
                    .onChange(of: input) {
                        if draft?.text != input { draft = nil; hint = nil; message = ""; isLooking = false }
                    }
                if input.utf16.count > RuleBoard.maxInput { Note("조건을 \(RuleBoard.maxInput)자 이내로 적어 주세요.") }
                Button("조건 확인하기") { review(input) }
                    .buttonStyle(.secondary)
                    .disabled(input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || input.utf16.count > RuleBoard.maxInput || isLooking)
                    .accessibilityIdentifier("rule.preview")
                if let draft, draft.text == input {
                    Text(draft.message).textStyle(.body).accessibilityFocused($readsPreview)
                    if draft.canAdd {
                        Button("이 조건으로 추가") { change(.add(draft)) }
                            .buttonStyle(.primary)
                            .disabled(model.isSaving)
                            .accessibilityIdentifier("rule.approve")
                    }
                }
                if !message.isEmpty { Note(message) }
                if isLooking { ProgressView("비슷한 예시를 찾고 있어요") }
                if let hint {
                    Note("금액과 날짜가 다를 수 있어요. 예시를 고른 뒤 조건을 고쳐 주세요.")
                    example(hint)
                }
                if LocalRuleHelp.available {
                    Toggle("아이폰 AI로 예시 찾기", isOn: $usesModel).frame(minHeight: 44)
                    Note("이 화면에서만 켜져요. 해석하기 어려운 문장과 준비된 예시만 아이폰 AI에 보여 줘요. 금융 기록은 보내지 않아요.")
                } else {
                    Note("이 기기에서 한국어 AI를 사용할 수 없어 직접 입력과 예시를 제공해요.")
                }
                if !model.rules.suggestions.isEmpty {
                    SectionTitle("기록을 보고 골랐어요")
                    ForEach(model.rules.suggestions, id: \.text) { suggestion in
                        Note(suggestion.reason)
                        example(suggestion.text)
                    }
                }
                DisclosureGroup("다른 조건 예시") {
                    ForEach(RuleBoard.examples, id: \.self) { text in example(text) }
                }
                .frame(minHeight: 44)
            }
        }
        .task(id: isLooking) {
            guard isLooking, usesModel else { return }
            let checked = input
            let generation = model.run
            let start = ContinuousClock.now
            let result = await LocalRuleHelp.suggest(checked, choices: RuleBoard.examples)
            guard !Task.isCancelled, generation == model.run, usesModel, checked == input else { return }
            model.measure("예시 찾기", since: start, route: result == nil ? "기기 AI 실패" : "기기 AI")
            hint = result
            if result == nil { message = "맞는 예시를 찾지 못했어요. 아래 예시를 직접 골라 주세요." }
            isLooking = false
        }
        .onChange(of: usesModel) {
            if !usesModel { isLooking = false; hint = nil }
        }
    }

    private func example(_ text: String) -> some View {
        Button { review(text) } label: {
            Text(text).textStyle(.body, Palette.blue)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.press)
        .accessibilityHint("조건을 입력하고 확인해요. 아직 저장하지 않아요.")
    }

    private var active: some View {
        Panel {
            SectionTitle("점검 중인 조건")
            ForEach(model.rules.items) { item in
                Text(item.title).textStyle(.item).padding(.top, 16)
                Note(item.detail).padding(.top, 6)
                Button("규칙 지우기", role: .destructive) { removing = item }
                    .frame(minHeight: 44)
                    .accessibilityLabel("\(item.title) 규칙 지우기")
                    .disabled(model.isSaving)
            }
        }
    }

    private func review(_ text: String) {
        isTyping = false
        input = text
        hint = nil
        message = ""
        let start = ContinuousClock.now
        let result = model.rules.preview(text)
        model.measure("규칙 확인", since: start)
        draft = result
        readsPreview = true
        isLooking = !result.canAdd && usesModel && LocalRuleHelp.available && RuleBoard.canSuggest(text)
    }

    private func change(_ change: RuleBoard.Change) {
        let generation = model.run
        Task {
            guard generation == model.run else { return }
            let problem = await model.changeRule(change)
            guard generation == model.run, !Task.isCancelled else { return }
            if let problem {
                router.say(problem)
                return
            }
            let updated = model.rules.afterSaving(change, input: input, draft: draft)
            if input != updated.input { input = updated.input }
            draft = updated.draft
            switch change {
            case .add:
                router.say("자동 점검을 추가했어요", isDone: true)
            case .remove:
                router.say("규칙과 실행 기록을 지웠어요")
            }
        }
    }
}
