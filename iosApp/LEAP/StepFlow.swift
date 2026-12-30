import SwiftUI
import UIKit

// MARK: 답하는 칸에 건네는 것

/// 질문이 놓인 자리. 화면 전체에서 물을 때와, 올라온 창에서 하나만 고칠 때가 다르다.
struct Asking {
    /// 저장하는 동안에는 적지 못한다.
    var isEnabled = true
    /// 이미 답한 적이 있다. 처음 묻는 질문에는 고른 표시를 하지 않는다.
    var isAnswered = true
    /// 있던 값을 고치는 중이다.
    var isEditing = false
    /// 튀어나오며 나타난다.
    var isLively = false
    /// 나타나면 칸에 커서를 둔다.
    var takesFocus = false
    /// 자판의 완료. 답이 맞으면 넘어간다.
    var done: @MainActor () -> Void = {}
}

private struct AskingKey: EnvironmentKey {
    static let defaultValue = Asking()
}

extension EnvironmentValues {
    var asking: Asking {
        get { self[AskingKey.self] }
        set { self[AskingKey.self] = newValue }
    }
    /// 글자에 견주어 화면이 좁다. 나란히 놓던 것을 위아래로 놓는다.
    @Entry var isCompact = false
}

/// 폼이 답을 적는 길. `pick`은 적고 바로 넘어가고, `reply.$draft`는 적기만 한다.
@MainActor
struct Reply<Draft: StepDraft> {
    @Binding var draft: Draft
    fileprivate let move: @MainActor (Draft, _ passing: Set<String>, _ asking: Set<String>) -> Void

    /// 고른 답을 적고 넘어간다. 고른 답이 맞지 않으면 적기만 하고 머문다.
    /// 함께 답한 셈인 질문은 `passing`에, 다시 물을 질문은 `asking`에 적는다.
    func pick(passing: Set<String> = [], asking: Set<String> = [], _ change: (inout Draft) -> Void) {
        var next = draft
        change(&next)
        move(next, passing, asking)
    }
}

// MARK: 화면

/// 한 번에 하나만 묻는 입력 화면. 답한 것은 아래에 줄로 남기고, 마지막에 한 장으로 보여 준다.
struct StepFlow<Draft: StepDraft, Answer: View, Row: View, Top: View, More: View>: View {
    /// 화면 위쪽의 이름.
    let bar: String
    @Binding var trail: StepTrail
    @Binding var draft: Draft
    let original: Draft
    /// 확인 화면의 제목. 비우면 새로 적는지 고치는지에 따라 정한다.
    var review: String?
    /// 확인 화면 카드의 첫 줄.
    let mark: String
    let title: String
    var subtitle: String?
    /// 질문 위에 남기는 한 줄. 무엇에 대한 질문인지 알려 준다.
    var about: String?
    let saving: Saving
    /// 앞 화면에서 들어왔으면 취소 대신 뒤로 가기가 보인다.
    var canCancel = true
    /// 버리기 전에 묻는다. 백업처럼 잃을 기록이 없으면 끈다.
    var asksToLeave = true
    /// 카드가 놓이는 바탕을 쓰면 끈다.
    var isQuiet = true
    /// 초안으로 만드는 질문 목록. 답에 따라 다음 질문이 달라지므로 부를 때마다 새로 만든다.
    let items: @MainActor (Draft) -> [StepItem]
    /// 답하는 칸. 하나만 고칠 때는 초안의 복사본을 고치므로, 안에서는 폼의 초안이 아니라 `reply.draft`를 읽는다.
    @ViewBuilder let answer: @MainActor (StepItem, Reply<Draft>) -> Answer
    /// 확인 화면의 스위치 줄.
    @ViewBuilder let row: @MainActor (StepItem) -> Row
    /// 확인 화면에서 제목 아래에 둘 것.
    @ViewBuilder let top: Top
    /// 확인 화면에서 적은 것 아래에 둘 것.
    @ViewBuilder let more: More

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(Conversation.self) private var conversation
    @Environment(\.dismiss) private var dismiss
    @Environment(\.isInSheet) private var isInSheet
    @Environment(\.chatTurn) private var chatTurn
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var isReading
    /// 1에서 재면 화면의 점에 맞춰 반올림되어 거칠어진다.
    @ScaledMetric(relativeTo: .body) private var hundred: CGFloat = 100
    @State private var width: CGFloat = 0
    /// 저장하고 닫히는 동안 보일, 저장하기 전의 모습.
    @State private var leaving: Shown?
    @State private var problem: String?
    @State private var isLeaving = false
    /// 확인 화면에서 고치려고 연 질문.
    @State private var open: OpenStep?
    /// 고치는 창이 떠 있거나 내려가는 중이다. 이때 새 창을 열면 iOS가 버린다.
    @State private var isAnswering = false
    /// 비어 있는 줄 이미 아는 답. 처음부터 비어 있던 것과 방금 그냥 닫은 것은 다시 묻지 않는다.
    @State private var known: String?

    /// 묻고 있는 질문. 비어 있으면 확인 화면이다.
    private struct Place: Equatable { let key: String? }

    private struct Shown {
        let items: [StepItem]
        let mark, title: String
        let subtitle: String?
        /// 저장하고 나면 같은 이름이 이미 있어, 다시 계산하면 저장할 수 없는 것이 된다.
        let isReady: Bool
    }

    private var now: Shown { Shown(items: items(draft), mark: mark, title: title, subtitle: subtitle, isReady: saving.isReady) }

    var body: some View {
        let shown = leaving ?? now
        let trail = trail.begun(shown.items)
        let here = trail.current(shown.items)
        let question = shown.items.first { $0.key == here }
        let canGoBack = trail.canGoBack(shown.items)
        Page(isQuiet: isQuiet, side: 20, top: 0, rises: false) {
            VStack(alignment: .leading, spacing: 0) {
                // 화면의 위 여백. 맨 위로 되돌릴 때 이 여백까지 보인다.
                Color.clear.frame(height: 6).id(StartAtTop.id)
                if trail.counts { StepProgress(items: shown.items, here: here) }
                Group {
                    if let question { ask(question, shown.items, trail) } else { summary(shown) }
                }
                .modifier(StartAtTop())
                .id(here)
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            // 앞 질문의 단추를 누른 채로 질문이 바뀌면, 손을 뗄 때 새 질문의 단추가 눌리지 않게 다른 단추로 바꾼다.
            bottom(question, shown, trail).id(here).transition(.identity)
        }
        .allowsHitTesting(!isBusy)
        .ignoresHurriedTaps(after: Place(key: here), isNew: true)
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .environment(\.isCompact, width > 0 && width / (hundred / 100) < 295)
        .gesture(EdgeBack(isOn: canGoBack && !isBusy, back: goBack))
        .accessibilityAction(.escape) { if canGoBack { goBack() } else { leave() } }
        .barTitle(bar)
        .toolbar {
            if canGoBack {
                ToolbarItem(placement: .topBarLeading) {
                    Button(action: goBack) { Symbol(.next, 22).rotationEffect(.degrees(180)) }
                        .dynamicTypeSize(...DynamicTypeSize.xLarge)
                        .accessibilityLabel("뒤로")
                }
                if canCancel { ToolbarItem(placement: .topBarTrailing) { cancel } }
            } else if canCancel {
                ToolbarItem(placement: .cancellationAction) { cancel }
            }
        }
        .navigationBarBackButtonHidden(canGoBack)
        .interactiveDismissDisabled(isChanged || isBusy)
        .problemAlert($problem)
        .onAppear { self.trail = trail }
    }

    private var isBusy: Bool { model.isSaving || leaving != nil }
    private var isChanged: Bool { asksToLeave && draft != original }
    /// 시작 자리를 정한 뒤의 차례.
    private var started: StepTrail { trail.begun(items(draft)) }

    private var cancel: some View {
        Button("취소", action: leave)
            .confirmationDialog("고친 내용을 버릴까요?", isPresented: $isLeaving, titleVisibility: .visible) {
                Button("버리기", role: .destructive) { router.sheet = nil }
            }
    }

    private func asking(_ item: StepItem, _ trail: StepTrail) -> Asking {
        Asking(
            isEnabled: !isBusy, isAnswered: trail.passed.contains(item.key), isLively: !reduceMotion,
            // 자판이 먼저 올라오면 화면 읽기가 질문을 읽지 못한다.
            takesFocus: item.isTyping && !isReading, done: { act(item.key) }
        )
    }

    // MARK: 묻는 화면

    private func ask(_ item: StepItem, _ items: [StepItem], _ trail: StepTrail) -> some View {
        // 마지막에 답한 것이 질문 바로 아래에 온다.
        let past = items.reversed().filter { $0.key != item.key && $0.answer != nil && trail.passed.contains($0.key) }
        let reply = Reply(draft: $draft) { move($0, passing: $1, asking: $2, from: item.key) }
        return VStack(alignment: .leading, spacing: 0) {
            if let about { Note(about).padding(.bottom, 4) }
            StepHeading(text: item.ask).popIn(!reduceMotion)
            VStack(alignment: .leading, spacing: 0) { answer(item, reply) }
                .environment(\.asking, asking(item, trail))
                .popIn(!reduceMotion)
                .padding(.top, 22)
            VStack(spacing: 8) {
                ForEach(past) { old in
                    Button { self.trail = started.going(to: old.key) } label: {
                        AnswerLine(item: old) { if let mark = old.mark { Mark(name: mark, size: 32).padding(.leading, 10) } }
                            .padding(.horizontal, 18)
                            .background { StepSurface() }
                    }
                    .buttonStyle(.press(.card))
                    .accessibilityHint("답을 고쳐요")
                    .popIn(!reduceMotion, from: -40)
                }
            }
            .padding(.top, 28)
        }
        .padding(.top, 24)
    }

    // MARK: 확인 화면

    private func summary(_ shown: Shown) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            StepHeading(text: review ?? trail.reviewTitle).popIn(!reduceMotion)
            top
            StepCard(mark: shown.mark, title: shown.title, note: shown.subtitle, items: shown.items.filter(\.isListed), row: row) { key in
                guard !isBusy else { return }
                isAnswering = true
                open = OpenStep(key: key)
            }
            .popIn(!reduceMotion)
            .padding(.top, 20)
            more
        }
        .padding(.top, 24)
        .onAppear { known = missing }
        // 스위치를 켜서 답이 비게 된 때도 묻는다.
        .onChange(of: draft) { askMissing() }
        .sheet(item: $open, onDismiss: { isAnswering = false; askMissing() }) { open in
            OneAnswer(key: open.key, draft: draft, items: items, answer: answer) { changed, passing, asking in
                let next = started.answering(passing).asking(asking)
                draft = changed
                trail = next
            }
        }
    }

    private var missing: String? { items(draft).first(where: \.isMissing)?.key }

    /// 하나를 고쳐서 다른 답이 비면 그것만 이어서 묻는다.
    private func askMissing() {
        guard !isAnswering, !isBusy else { return }
        if let missing, missing != known {
            isAnswering = true
            open = OpenStep(key: missing)
        }
        known = missing
    }

    // MARK: 아래 단추

    @ViewBuilder
    private func bottom(_ item: StepItem?, _ shown: Shown, _ trail: StepTrail) -> some View {
        if let item {
            if item.action != nil || item.canSkip {
                StepButtons(
                    color: isQuiet ? Palette.paper : Palette.base,
                    first: item.action.map { label in StepButtons.Press(label: label, isReady: item.isReady) { act(item.key) } },
                    second: item.canSkip ? StepButtons.Press(label: StepText.skip) { skip(item.key) }
                        : trail.savesEarly(item, shown.items, canSave: shown.isReady) ? StepButtons.Press(label: StepText.saveNow, press: save) : nil
                )
            }
        } else {
            StepButtons(
                color: isQuiet ? Palette.paper : Palette.base,
                first: StepButtons.Press(label: saving.label, isReady: shown.isReady, press: save), second: nil
            )
        }
    }

    // MARK: 넘어가는 일

    /// 아직 그 질문을 묻는 중이다. 화면이 바뀌기 전에 한 번 더 눌린 앞 질문의 단추는 듣지 않는다.
    private func isAsking(_ key: String) -> Bool { !isBusy && started.current(items(draft)) == key }

    /// 답을 적고 다음 질문으로 간다. 답이 맞지 않으면 까닭을 보이고 머문다.
    private func move(_ next: Draft, passing: Set<String> = [], asking: Set<String> = [], from key: String) {
        guard isAsking(key) else { return }
        let moved = started.answering(passing).asking(asking)
        let list = items(next)
        draft = next
        trail = list.first { $0.key == key }?.isReady == false ? moved : moved.passing(key, list)
    }

    /// 질문의 단추나 자판의 완료를 눌렀다.
    private func act(_ key: String) {
        guard isAsking(key) else { return }
        var next = draft
        let takesAlarm = key == StepItem.alarm
        if takesAlarm { next.acceptAlarm() }
        move(next, from: key)
        if takesAlarm, reminders.isOn(model) { reminders.ask(model) }
    }

    private func skip(_ key: String) {
        guard isAsking(key) else { return }
        let from = started
        var next = draft
        next.skip(key)
        draft = next
        trail = from.passing(key, items(next))
    }

    private func goBack() {
        guard !isBusy else { return }
        trail = started.goingBack(items(draft))
    }

    /// 취소. 고친 것이 있으면 버릴지 묻는다.
    private func leave() {
        guard !isBusy else { return }
        if !canCancel { dismiss() } else if isChanged { isLeaving = true } else { router.sheet = nil }
    }

    private func save() {
        guard !isBusy, saving.isReady else { return }
        leaving = now
        // 자판이 저장하지 못한 까닭을 가리지 않게 한다.
        endTyping()
        Task {
            if let failure = await conversation.keeping(chatTurn, model, saving.save) {
                if !failure.isEmpty { problem = failure }
                leaving = nil
                return
            }
            if isInSheet { router.back() } else { router.sheet = nil }
            saving.saved()
        }
    }
}

extension Task where Success == Never, Failure == Never {
    /// 화면이 바뀐 뒤 급하게 두 번 누른 것의 두 번째가 지나갈 때까지 기다린다.
    ///
    /// 새 화면을 그리느라 바쁘면 그사이에 누른 것이 늦게 온다. 한 번에 기다리면 그리는 동안 시간이 다 지나 버리므로 나누어 센다.
    @MainActor
    static func settle() async throws {
        for _ in 0..<3 { try await sleep(for: .milliseconds(100)) }
    }
}

/// 급하게 여러 번 누른 것을 한 번으로 센다. 첫 번째에 화면이 바뀌면 다음 것은 같은 자리에 막 놓인 다른 단추를 누르게 되므로, 막 바뀐 화면은 받지 않는다.
private struct HurriedTaps<Place: Equatable & Sendable>: ViewModifier {
    let place: Place
    /// 누름을 받기 시작한 모습.
    @State var settled: Place?
    @State private var press = Press()

    /// 막는 동안의 누름. 멈추지 않고 이어서 누르는 동안은 모두 같은 한 번이라, 닿아 있으면 풀지 않고 뗀 때부터 다시 기다린다.
    private struct Press: Equatable {
        var isDown = false
        var count = 0
    }

    private struct Wait: Equatable {
        let place: Place
        let press: Press
    }

    func body(content: Content) -> some View {
        content
            .allowsHitTesting(settled == place)
            .background { if settled != place { catcher } }
            .task(id: Wait(place: place, press: press)) {
                if settled != place {
                    // 뗐다는 소식이 오지 않더라도 영영 막히지는 않게 한다.
                    guard (try? await press.isDown ? Task.sleep(for: .seconds(1)) : Task.settle()) != nil else { return }
                    settled = place
                }
                press = Press()
            }
    }

    /// 받지 않는 누름이 떨어지는 바탕.
    private var catcher: some View {
        Color.clear
            .contentShape(.rect)
            .onLongPressGesture(minimumDuration: .infinity) {} onPressingChanged: { isDown in
                press.isDown = isDown
                press.count += 1
            }
            .accessibilityHidden(true)
    }
}

extension View {
    /// `place`가 바뀐 뒤 잠깐 누름을 받지 않는다. `isNew`면 처음 나타났을 때도 그렇다.
    func ignoresHurriedTaps(after place: some Equatable & Sendable, isNew: Bool = false) -> some View {
        modifier(HurriedTaps(place: place, settled: isNew ? nil : place))
    }
}

/// 고치려고 연 질문. 같은 질문을 두 번 열어도 새 창으로 뜬다.
private struct OpenStep: Identifiable {
    let id = UUID()
    let key: String
}

/// 차례로 물을 때만 보이는 것. 하나만 고치는 창에는 두지 않는다.
struct OnlyWhileAsking<Content: View>: View {
    @ViewBuilder let content: Content

    @Environment(\.asking) private var asking

    var body: some View { if !asking.isEditing { content } }
}

// MARK: 하나만 고치는 창

/// 고칠 것 하나만 아래에서 올라온다. 초안의 복사본을 고치므로 그냥 닫으면 고치기 전 그대로다.
private struct OneAnswer<Draft: StepDraft, Answer: View>: View {
    let key: String
    @State var draft: Draft
    let items: @MainActor (Draft) -> [StepItem]
    let answer: @MainActor (StepItem, Reply<Draft>) -> Answer
    /// 바뀐 초안, 답한 것으로 둘 질문, 다시 물을 질문.
    let commit: @MainActor (Draft, Set<String>, Set<String>) -> Void

    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityVoiceOverEnabled) private var isReading
    @State private var height: CGFloat = 0
    @State private var bottom: CGFloat = 0
    /// 줄을 급하게 두 번 누르면 두 번째는 올라오는 창에 닿는다. 그것으로 창이 닫히거나 답이 바뀌지 않게 한다.
    @State private var isSettled = false
    @State private var isDone = false

    var body: some View {
        let item = items(draft).first { $0.key == key }
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 20) {
                    if let item {
                        StepHeading(text: item.ask, style: .heading)
                        VStack(alignment: .leading, spacing: 0) {
                            answer(item, Reply(draft: $draft) { finish($0, passing: $1, asking: $2) })
                        }
                        .environment(\.asking, asking(item))
                    }
                }
                .padding(.horizontal, 20)
                .padding(.top, 28)
                .padding(.bottom, 20)
                .frame(maxWidth: 600)
                .frame(maxWidth: .infinity)
                .environment(\.scroller, proxy)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if let item, item.action != nil {
                StepButtons(
                    color: Palette.paper,
                    first: StepButtons.Press(label: StepText.change, isReady: item.isReady) { finish(draft) },
                    second: item.canSkip && item.answer != nil ? StepButtons.Press(label: StepText.clear, press: clear) : nil
                )
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { bottom = $0 }
            }
        }
        .allowsHitTesting(!isDone)
        .ignoresHurriedTaps(after: true, isNew: true)
        .interactiveDismissDisabled(!isSettled)
        .presentationDetents(height > 0 ? [.height(height + bottom)] : [.medium])
        // 가로 화면에서 기본대로 화면을 다 덮으면 쓸어내려 닫을 수 없다.
        .presentationCompactAdaptation(.none)
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.paper)
        .task {
            guard (try? await Task.settle()) != nil else { return }
            isSettled = true
        }
    }

    private func asking(_ item: StepItem) -> Asking {
        Asking(isAnswered: item.answer != nil, isEditing: true, takesFocus: item.isTyping && !isReading, done: { finish(draft) })
    }

    private func finish(_ next: Draft, passing: Set<String> = [], asking: Set<String> = []) {
        draft = next
        guard items(next).first(where: { $0.key == key })?.isReady != false else { return }
        close(next, passing: passing.union([key]), asking: asking)
    }

    private func clear() {
        var next = draft
        next.skip(key)
        close(next)
    }

    private func close(_ next: Draft, passing: Set<String> = [], asking: Set<String> = []) {
        guard !isDone else { return }
        isDone = true
        commit(next, passing, asking)
        dismiss()
    }
}

// MARK: 화면의 부분

/// 크게 묻는 말. 화면 읽기를 쓰면 질문이 바뀔 때 초점이 여기로 온다.
private struct StepHeading: View {
    let text: String
    var style = TypeStyle.title

    @Environment(\.accessibilityVoiceOverEnabled) private var isReading
    @AccessibilityFocusState private var isFocused: Bool

    var body: some View {
        Text(text)
            .textStyle(style)
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused($isFocused)
            .frame(maxWidth: .infinity, alignment: .leading)
            .task {
                // 붙자마자 옮기면 놓친다.
                guard isReading, (try? await Task.sleep(for: .milliseconds(100))) != nil else { return }
                isFocused = true
            }
    }
}

/// 이름은 왼쪽, 답은 오른쪽. 묻는 동안의 줄과 확인 화면이 같은 모양을 쓴다. 끝에는 그림이나 화살표를 둔다.
private struct AnswerLine<End: View>: View {
    let item: StepItem
    @ViewBuilder let end: End

    @Environment(\.isCompact) private var isCompact

    var body: some View {
        let layout = isCompact
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: 16))
        HStack(spacing: 0) {
            layout {
                Text(item.name).textStyle(.note, Palette.muted)
                Text(item.answer ?? item.blank)
                    .textStyle(.item, item.answer != nil ? Palette.ink : item.canSkip ? Palette.muted : Palette.danger)
                    .multilineTextAlignment(isCompact ? .leading : .trailing)
                    .frame(maxWidth: .infinity, alignment: isCompact ? .leading : .trailing)
            }
            end
        }
        .padding(.vertical, 10)
        .frame(minHeight: 56)
    }
}

/// 확인 화면의 카드. 줄을 누르면 그것만 고친다.
private struct StepCard<Row: View>: View {
    let mark: String
    let title: String
    let note: String?
    let items: [StepItem]
    let row: @MainActor (StepItem) -> Row
    let open: @MainActor (String) -> Void

    @Environment(\.isCompact) private var isCompact

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                Mark(name: mark, size: 42)
                VStack(alignment: .leading, spacing: 0) {
                    SectionTitle(title)
                    if let note { Note(note) }
                }
            }
            .padding(.vertical, 10)
            .frame(minHeight: 68)
            ForEach(items) { item in
                Rule()
                if item.row != nil {
                    row(item)
                } else {
                    Button { open(item.key) } label: { AnswerLine(item: item) { Symbol(.next, 17, Palette.muted).padding(.leading, 4) } }
                        .buttonStyle(.press)
                        .accessibilityHint("답을 고쳐요")
                }
            }
        }
        .padding(.horizontal, isCompact ? 16 : 20)
        .padding(.vertical, 6)
        .background { StepSurface(radius: 24) }
    }
}

/// 몇 번째 질문인지. 확인 화면까지 한 칸으로 센다.
private struct StepProgress: View {
    let items: [StepItem]
    let here: String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let asked = items.filter(\.isAsked)
        let index = asked.firstIndex { $0.key == here } ?? asked.count
        let part = CGFloat(index + 1) / CGFloat(asked.count + 1)
        Palette.line
            .frame(height: 4)
            .overlay(alignment: .leading) { Palette.blue.scaleEffect(x: part, anchor: .leading) }
            .clipShape(.capsule)
            .animation(reduceMotion ? nil : .stepIn, value: part)
            .accessibilityElement()
            .accessibilityLabel(StepText.progress(index, of: asked.count))
    }
}

/// 아래에 붙여 두는 단추 하나나 둘. 나란히 놓으면 다음으로 가는 것이 오른쪽에 넓게 온다.
private struct StepButtons: View {
    struct Press {
        let label: String
        var isReady = true
        let press: @MainActor () -> Void
    }

    let color: Color
    let first: Press?
    let second: Press?

    @Environment(\.isCompact) private var isCompact

    var body: some View {
        Group {
            if let first, let second, !isCompact {
                SideBySide {
                    button(second).buttonStyle(.secondary)
                    button(first).buttonStyle(.primary)
                }
            } else {
                VStack(spacing: 8) {
                    if let first { button(first).buttonStyle(.primary) }
                    if let second { button(second).buttonStyle(.secondary) }
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, 20)
        .padding(.vertical, 8)
        .frame(maxWidth: 600)
        .frame(maxWidth: .infinity)
        .background { BottomFade(color: color) }
    }

    private func button(_ press: Press) -> some View {
        // 한쪽의 글이 두 줄이어도 높이가 같다.
        Button(action: press.press) { Text(press.label).frame(maxHeight: .infinity) }.disabled(!press.isReady)
    }

    /// 폭을 1 대 1.5로 나눈다.
    private struct SideBySide: Layout {
        private let gap: CGFloat = 10

        func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
            let width = proposal.replacingUnspecifiedDimensions().width
            let heights = zip(subviews, widths(width)).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }
            return CGSize(width: width, height: heights.max() ?? 0)
        }

        func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
            var x = bounds.minX
            for (button, width) in zip(subviews, widths(bounds.width)) {
                button.place(at: CGPoint(x: x, y: bounds.minY), proposal: ProposedViewSize(width: width, height: bounds.height))
                x += width + gap
            }
        }

        private func widths(_ all: CGFloat) -> [CGFloat] {
            let narrow = max(0, all - gap) / 2.5
            return [narrow, max(0, all - gap) - narrow]
        }
    }
}

// MARK: 움직임과 누름

extension Animation {
    /// 처음에 빠르고 끝에 천천히 앉는다.
    static let stepIn = Animation.timingCurve(0, 0, 0.2, 1, duration: 0.26)
}

/// 조금 위에서 작게 나타나 제자리에 앉는다.
private struct PopIn: ViewModifier {
    let isLively: Bool
    let order: Int
    let from: CGFloat

    @State private var isShown = false

    func body(content: Content) -> some View {
        let isSettled = isShown || !isLively
        content
            .opacity(isSettled ? 1 : 0)
            .scaleEffect(isSettled ? 1 : 0.96)
            .offset(y: isSettled ? 0 : from)
            .onAppear { withAnimation(isLively ? .stepIn.delay(Double(order) * 0.03) : nil) { isShown = true } }
    }
}

extension View {
    /// `isLively`가 아니면 처음부터 제자리에 있다. `order`가 클수록 조금 늦게 나타난다.
    func popIn(_ isLively: Bool, order: Int = 0, from: CGFloat = -18) -> some View {
        modifier(PopIn(isLively: isLively, order: order, from: from))
    }
}

/// 질문이 바뀌면 화면을 맨 위로 되돌린다. 앞 질문에서 민 자리가 남지 않게 한다.
private struct StartAtTop: ViewModifier {
    @Environment(\.scroller) private var scroller

    static let id = "step-top"

    func body(content: Content) -> some View {
        content.onAppear { scroller?.scrollTo(Self.id, anchor: .top) }
    }
}

/// 왼쪽 끝을 밀면 앞 질문으로 간다. 질문은 화면으로 쌓지 않으므로 시스템의 뒤로 밀기가 없다.
private struct EdgeBack: UIGestureRecognizerRepresentable {
    let isOn: Bool
    let back: @MainActor () -> Void

    func makeUIGestureRecognizer(context: Context) -> UIScreenEdgePanGestureRecognizer {
        let edge = UIScreenEdgePanGestureRecognizer(target: nil, action: nil)
        edge.edges = .left
        edge.isEnabled = isOn
        return edge
    }

    func updateUIGestureRecognizer(_ edge: UIScreenEdgePanGestureRecognizer, context: Context) {
        edge.isEnabled = isOn
    }

    func handleUIGestureRecognizerAction(_ edge: UIScreenEdgePanGestureRecognizer, context: Context) {
        guard edge.state == .ended else { return }
        // 충분히 밀었거나 빠르게 튕겼을 때만 간다.
        if edge.translation(in: edge.view).x > 60 || edge.velocity(in: edge.view).x > 500 { back() }
    }
}
