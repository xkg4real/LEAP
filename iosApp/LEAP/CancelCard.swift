import SwiftUI

/// 해지할지 묻는 카드에서 화면이 보는 값. 단계를 옮기는 규칙은 `CancelFlow`에 있다.
struct CancelCard: Equatable, Sendable {
    /// 묻기 → 열었음 → 돌아와서 마쳤는지 묻기 → 적기. 앞의 셋에서는 기록이 바뀌지 않는다.
    enum Stage: Sendable { case asking, opened, checking, saving, recorded, kept }

    let stage: Stage
    let name: String
    /// 띠의 말.
    let status: String
    /// 앱이 아는 값. 계정이 여럿이면 이름이 같은 줄이 있을 수 있다.
    let rows: [Conversation.RecordCard.Row]
    /// 고를 수 있는 결제처와 고른 것.
    let channels: [Choice]
    let channel: Choice?
    /// 결제한 사이트를 물을지와 정한 사이트, 적는 중인 글.
    let asksSite: Bool
    let site: String?
    let typed: String
    let isMisread: Bool
    /// ‘해지하기’를 고르면 할 일 한 줄과 직접 누를 순서.
    let promise: String
    let steps: [String]
    /// 순서가 할 수 있는 전부라 처음부터 펴 둔다.
    let opensSteps: Bool
    /// 보여 주고 복사할 요청 문구.
    let request: String?
    /// 마쳤다고 하면 다음 결제일을 물어야 한다.
    let asksDay: Bool
    /// 열지 못했거나, 저장하거나 되돌리지 못한 까닭.
    let problem: String?
    /// 남긴 기록을 확인할 날과 그날 할 일.
    let checkDate: String?
    let after: String
    let canUndo: Bool
}

/// 구독을 해지할지 묻고, 고른 대로 화면을 열고, 돌아오면 마쳤는지 묻는 카드. 단추를 누르기 전에는 아무 화면도 열지 않는다.
struct CancelCardView: View {
    let id: Conversation.Turn.ID
    let card: CancelCard
    /// 같은 대화가 다른 탭에도 열려 있을 수 있어 보고 있는 화면에서만 떨리고 소리 내어 알린다.
    let isVisible: Bool

    @Environment(Conversation.self) private var conversation
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.openURL) private var openURL
    /// 누름을 받기 시작한 모습. 급하게 두 번 누르면 두 번째는 ‘해지하기’가 있던 자리에 막 놓인 ‘마쳤어요’를 누르게 되어, 막 바뀐 카드는 받지 않는다.
    @State private var settled: Place

    private struct Place: Equatable {
        let stage: CancelCard.Stage
        let channel: Choice?
        let site: String?

        init(_ card: CancelCard) { (stage, channel, site) = (card.stage, card.channel, card.site) }
    }

    init(id: Conversation.Turn.ID, card: CancelCard, isVisible: Bool) {
        self.id = id
        self.card = card
        self.isVisible = isVisible
        _settled = State(initialValue: Place(card))
    }

    var body: some View {
        let place = Place(card)
        ChatCard {
            CardBand(sign: sign, text: card.status)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
            VStack(alignment: .leading, spacing: 12) {
                // 묻는 동안에는 띠에 이름이 있다.
                if card.stage != .asking { Text(card.name).textStyle(.item) }
                content.transition(.identity)
            }
            .padding(16)
        }
        .allowsHitTesting(settled == place)
        .task(id: place) {
            guard settled != place, (try? await Task.settle()) != nil else { return }
            settled = place
        }
        .sensoryFeedback(.success, trigger: card.stage) { _, stage in isVisible && stage == .recorded }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("cancel-card")
    }

    private var sign: StatusSign {
        switch card.stage {
        case .asking, .opened, .checking, .saving: .wait
        case .recorded: .done
        case .kept: .none
        }
    }

    private var isBusy: Bool { conversation.isWaiting || conversation.isSaving }

    @ViewBuilder
    private var content: some View {
        switch card.stage {
        case .asking: asking
        case .opened, .checking: checking
        case .saving: EmptyView()
        case .recorded:
            if let day = card.checkDate { fact(CancelText.checkDate, day) }
            quiet(card.problem ?? card.after)
            if card.canUndo {
                Button(CancelText.undo) { Task { await conversation.takeBackCancel(id, model) } }
                    .buttonStyle(ChatButtonStyle(look: .outlined))
                    .disabled(isBusy)
            }
        case .kept: quiet(CancelText.kept)
        }
    }

    // MARK: 묻는 동안

    @ViewBuilder
    private var asking: some View {
        ForEach(Array(card.rows.enumerated()), id: \.offset) { _, row in fact(row.title, row.value) }
        if let channel = card.channel {
            VStack(alignment: .leading, spacing: 0) {
                fact(CancelText.channel, channel.title)
                link(CancelText.changeChannel) { $0.pick(nil) }
                quiet(card.promise)
                StepList(steps: card.steps, isOpen: false)
            }
            if card.asksSite { site }
        } else {
            Text(CancelText.wherePaid).textStyle(.label)
            FlowLayout {
                ForEach(card.channels) { channel in
                    ChatPill(text: channel.title) { _ in conversation.press(id) { $0.pick(channel.id) } }
                }
            }
            .disabled(isBusy)
        }
        if model.isExample { quiet(CancelText.example) }
        Twins {
            Button(action: start) { wide(CancelText.start) }
                .buttonStyle(ChatButtonStyle(look: .filled))
                .disabled(card.channel == nil)
            Button { conversation.press(id) { $0.keep() } } label: { wide(CancelText.keep) }
                .buttonStyle(ChatButtonStyle(look: .outlined))
        }
        .disabled(isBusy)
    }

    /// 앱이 해지 화면을 모르는 구독의 사이트. 적지 않아도 순서와 문구로 이어 갈 수 있다.
    @ViewBuilder
    private var site: some View {
        if let site = card.site {
            VStack(alignment: .leading, spacing: 0) {
                fact(CancelText.site, site)
                link(CancelText.changeSite) { $0.visit(nil) }
            }
        } else {
            SiteField(id: id, card: card, isVisible: isVisible).disabled(isBusy)
        }
    }

    private func start() {
        guard let (link, isMisread) = conversation.press(id, { ($0.start(), $0.isMisread) }) else { return }
        // 적은 사이트를 읽지 못했으면 바로 고칠 수 있게 글자판을 둔다.
        if !isMisread { endTyping() }
        if let link { openURL(link) { if !$0 { conversation.failedToOpen(id) } } }
    }

    // MARK: 다녀온 뒤

    @ViewBuilder
    private var checking: some View {
        if let problem = card.problem { quiet(problem, Palette.danger) }
        VStack(alignment: .leading, spacing: 0) {
            if card.stage == .opened, !card.opensSteps { quiet(CancelText.comeBack) }
            StepList(steps: card.steps, isOpen: card.opensSteps)
        }
        if let request = card.request {
            // 골라서 복사하면 10분 뒤에 지워지지 않으므로 아래의 단추로만 복사하게 한다.
            quiet(request, Palette.ink)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(14)
                .background(Palette.wash, in: .rect(cornerRadius: 20))
            Button(CancelText.copyRequest) {
                copyBriefly(request)
                router.say(CancelText.requestCopied, isDone: true)
            }
            .buttonStyle(ChatButtonStyle(look: .tonal))
        }
        if card.asksDay { quiet(CancelText.asksDay) }
        Twins {
            Button(action: finish) { wide(CancelText.finished) }.buttonStyle(ChatButtonStyle(look: .filled))
            Button { conversation.press(id) { $0.later() } } label: { wide(CancelText.notYet) }
                .buttonStyle(ChatButtonStyle(look: .outlined))
        }
        .disabled(isBusy)
    }

    private func finish() {
        Task {
            guard let form = await conversation.finishCancel(id, model, reminds: reminders.isOn(model)) else { return }
            router.sheet = .spoken(form, turn: id)
        }
    }

    // MARK: 조각

    private func quiet(_ text: String, _ color: Color = Palette.muted) -> some View { Text(text).textStyle(.label, color, .regular) }

    private func fact(_ title: String, _ value: String) -> some View {
        ChatPair {
            quiet(title)
        } value: {
            Text(value).textStyle(.label)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }

    /// 고른 것을 되돌리는, 글자만 있는 단추.
    private func link<Value>(_ title: String, _ press: @escaping (inout CancelFlow) -> Value) -> some View {
        Button(title) { conversation.press(id, press) }.flushButton().disabled(isBusy)
    }

    private func wide(_ text: String) -> some View { Text(text).frame(maxWidth: .infinity, maxHeight: .infinity) }
}

extension View {
    /// 글자만 있는 단추. 글자를 위아래 글과 왼쪽에 맞춘다.
    fileprivate func flushButton() -> some View { buttonStyle(ChatButtonStyle(look: .plain, side: 12)).offset(x: -12) }
}

/// 직접 누를 순서. `isOpen`이면 펴 두고 접는 단추도 없다.
private struct StepList: View {
    let steps: [String]
    let isOpen: Bool

    @State private var isShown = false

    var body: some View {
        if !isOpen { Button(CancelText.steps(isShown: isShown)) { isShown.toggle() }.flushButton() }
        if isOpen || isShown {
            VStack(alignment: .leading, spacing: 8) {
                ForEach(Array(steps.enumerated()), id: \.offset) { index, step in
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Text("\(index + 1)").textStyle(.label, Palette.blue, .bold)
                        Text(step).textStyle(.label, Palette.ink, .regular)
                    }
                    .accessibilityElement(children: .combine)
                }
            }
        }
    }
}

/// 크기가 같은 두 단추. 한 줄에 글자가 다 들어가지 않으면 위아래로 놓는다.
private struct Twins: Layout {
    private let gap: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let width = proposal.replacingUnspecifiedDimensions().width
        let (size, isBeside) = measure(width, subviews)
        return CGSize(width: width, height: isBeside ? size.height : size.height * 2 + gap)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        let (size, isBeside) = measure(bounds.width, subviews)
        var origin = bounds.origin
        for button in subviews {
            button.place(at: origin, proposal: ProposedViewSize(size))
            if isBeside { origin.x += size.width + gap } else { origin.y += size.height + gap }
        }
    }

    /// 단추 하나의 크기와, 둘을 나란히 놓는지.
    private func measure(_ all: CGFloat, _ subviews: Subviews) -> (CGSize, Bool) {
        let half = max(0, (all - gap) / 2)
        let isBeside = subviews.allSatisfy { $0.sizeThatFits(.unspecified).width <= half }
        let width = isBeside ? half : all
        let height = subviews.map { $0.sizeThatFits(ProposedViewSize(width: width, height: nil)).height }.max() ?? 0
        return (CGSize(width: width, height: height), isBeside)
    }
}

/// 결제한 사이트의 주소를 적는 칸.
private struct SiteField: View {
    let id: Conversation.Turn.ID
    let card: CancelCard
    let isVisible: Bool

    @Environment(Conversation.self) private var conversation
    @FocusState private var isWriting: Bool

    var body: some View {
        let note = CancelText.siteNote(isMisread: card.isMisread)
        let accent = card.isMisread ? Palette.danger : isWriting ? Palette.blue : nil
        VStack(alignment: .leading, spacing: 8) {
            VStack(alignment: .leading, spacing: 4) {
                Text(CancelText.siteField)
                    .textStyle(.caption, accent ?? Palette.muted)
                    .accessibilityHidden(true)
                TextField(
                    CancelText.siteField, text: Binding { card.typed } set: { text in conversation.press(id) { $0.type(text) } },
                    prompt: Text(CancelText.siteHint).foregroundStyle(Palette.muted)
                )
                .typeface(.body)
                .keyboardType(.URL)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.done)
                .focused($isWriting)
                // 읽지 못했으면 바로 고칠 수 있게 글자판을 둔다.
                .onSubmit { isWriting = !enter() }
                .accessibilityLabel(CancelText.siteField)
                .accessibilityIdentifier("cancel-site")
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(accent ?? Palette.line, lineWidth: isWriting ? 2 : 1) }
            .contentShape(.rect)
            .onTapGesture { isWriting = true }
            .scrollsIntoView(isWriting)
            Text(note).textStyle(.caption, card.isMisread ? Palette.danger : Palette.muted).padding(.horizontal, 16)
            if !card.typed.allSatisfy(\.isWhitespace) {
                Button(CancelText.useSite) { enter() }.buttonStyle(ChatButtonStyle(look: .tonal))
            }
        }
        .onChange(of: isWriting) { conversation.isNamingSite = isWriting }
        // 칸이 사라질 때는 초점을 잃었다고 알려 주지 않는다.
        .onDisappear { conversation.isNamingSite = false }
        .onChange(of: card.isMisread) { _, isMisread in
            if isMisread, isVisible { AccessibilityNotification.Announcement(CancelText.siteNote(isMisread: true)).post() }
        }
    }

    /// 적은 사이트로 정한다. 사이트의 이름으로 읽을 수 없으면 거짓이다.
    @discardableResult
    private func enter() -> Bool { conversation.press(id) { $0.visit(card.typed) } ?? false }
}
