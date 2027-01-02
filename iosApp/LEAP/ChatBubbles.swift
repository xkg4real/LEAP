import SwiftUI

extension View {
    /// 말풍선과 그 아래에 붙는 것들이 쓸 수 있는 자리. 화면 폭의 84%이고 520을 넘지 않는다.
    func bubbleWidth(_ alignment: Alignment = .leading) -> some View {
        containerRelativeFrame(.horizontal, alignment: alignment) { width, _ in min(width * 0.84, 520) }
    }
}

/// 말풍선과 카드의 테두리. 대비 높이기를 켜면 `strong`으로 짙게 긋는다.
struct ChatBorder<S: InsettableShape>: View {
    let shape: S
    var color = Palette.line
    var strong = Palette.outline

    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View { shape.strokeBorder(contrast == .increased ? strong : color) }
}

// MARK: 말풍선

/// 보낸 말. 길게 누르거나 화면 읽기의 동작으로 고친다.
struct SentBubble: View {
    let text: String
    /// 지금 고칠 수 없으면 `nil`이다.
    let edit: (@MainActor () -> Void)?

    @State private var presses = 0

    var body: some View {
        Text(text.unbroken)
            .textStyle(.body, Palette.onBlue)
            .accessibilityLabel(text)
            .padding(.horizontal, 16)
            .padding(.vertical, 11)
            .background(Palette.blue, in: .rect(topLeadingRadius: 22, bottomLeadingRadius: 22, bottomTrailingRadius: 6, topTrailingRadius: 22))
            .onLongPressGesture {
                guard let edit else { return }
                presses += 1
                edit()
            }
            .sensoryFeedback(.impact, trigger: presses)
            .accessibilityValue(ChatText.sent)
            .accessibilityActions {
                if let edit { Button(ChatText.edit, action: edit) }
            }
    }
}

/// 답이 놓이는 말풍선. 답을 준비하는 동안에는 점 세 개가 있고, 답이 나오면 그 자리에서 답의 크기로 늘어난다.
struct AnswerBubble: View {
    /// 없으면 답을 준비하는 중이다.
    let title: String?
    let detail: String
    /// 답이 나온 뒤에 흐른 시간.
    let time: Double

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 본문 한 줄의 높이. 점 세 개의 말풍선이 한 줄짜리 답과 높이가 같아야 답이 나올 때 흔들리지 않는다.
    @ScaledMetric(relativeTo: .body) private var line: CGFloat = 25

    var body: some View {
        let shape = BubbleShape(time: reduceMotion ? ChatMotion.answerEnd : time, start: CGSize(width: 70, height: line + 22))
        ZStack(alignment: .topLeading) {
            if let title {
                VStack(alignment: .leading, spacing: 4) {
                    Text(title.unbroken).textStyle(.body, Palette.ink, .bold).accessibilityLabel(title)
                    if !detail.isEmpty { Text(detail.unbroken).textStyle(.body).accessibilityLabel(detail) }
                }
                .modifier(Revealing(time: time))
                .transition(.identity)
                .accessibilityElement(children: .combine)
                .accessibilityAddTraits(.isHeader)
            } else {
                TypingDots()
                    .frame(width: 38, height: line)
                    .transition(.opacity.animation(.linear(duration: 0.06)))
                    .accessibilityElement()
                    .accessibilityLabel(ChatText.typing)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 11)
        .background(Palette.paper, in: shape)
        .clipShape(shape)
        .overlay { ChatBorder(shape: shape) }
        // 늘어나는 크기는 시계가 정한다. 자리가 바뀌는 움직임과 겹치면 두 번 늦어진다.
        .animation(nil, value: title == nil)
        .bubbleWidth()
    }
}

/// 답의 말풍선. 늘어나는 동안에도 모서리와 테두리가 찌그러지지 않게 지금 크기로 그린다.
private struct BubbleShape: InsettableShape {
    var time: Double
    /// 점 세 개가 있을 때의 크기.
    let start: CGSize
    var inset: CGFloat = 0

    var animatableData: Double {
        get { time }
        set { time = newValue }
    }

    func inset(by amount: CGFloat) -> BubbleShape { BubbleShape(time: time, start: start, inset: inset + amount) }

    func path(in rect: CGRect) -> Path {
        let grown = ChatMotion.part(time, length: ChatMotion.answer)
        let now = CGRect(
            x: rect.minX, y: rect.minY,
            width: ChatMotion.mix(start.width, rect.width, grown), height: ChatMotion.mix(start.height, rect.height, grown)
        )
        return UnevenRoundedRectangle(topLeadingRadius: 22, bottomLeadingRadius: 6, bottomTrailingRadius: 22, topTrailingRadius: 22)
            .inset(by: inset)
            .path(in: now)
    }
}

/// 차례로 짙어지며 튀어 오르는 점 세 개.
private struct TypingDots: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var start = Date.now

    var body: some View {
        let color = Palette.muted
        TimelineView(.animation(paused: reduceMotion)) { moment in
            let time = reduceMotion ? 0 : moment.date.timeIntervalSince(start) * 1000
            Canvas { context, size in
                let turn = time.truncatingRemainder(dividingBy: 1050) / 350
                for index in 0..<3 {
                    let away = (turn - Double(index) + 3).truncatingRemainder(dividingBy: 3)
                    let near = max(0, 1 - min(away, 3 - away))
                    let center = CGPoint(x: 4 + CGFloat(index) * (size.width - 8) / 2, y: size.height / 2 - 3 * near)
                    let dot = Path(ellipseIn: CGRect(x: center.x - 4, y: center.y - 4, width: 8, height: 8))
                    context.fill(dot, with: .color(color.opacity(0.35 + 0.6 * near)))
                }
            }
        }
    }
}

// MARK: 고를 말

/// 눌러서 보내거나 입력란에 넣거나 화면을 여는 말. 글자 길이만큼만 차지한다.
struct ChatPill: View {
    enum Look { case strong, plain, open }

    let text: String
    var look = Look.strong
    /// 말로 기록하는 예 앞에 옅게 붙이는 말.
    var lead: String?
    /// 누른 때에 이 단추가 화면의 어디에 있었는지 넘긴다. 보낸 말풍선이 여기에서 출발한다.
    let action: (CGRect) -> Void

    @Environment(\.isEnabled) private var isEnabled
    @State private var place = Place()

    /// 대화를 밀 때마다 바뀌는 값이라, 단추를 다시 그리지 않게 참조로 둔다.
    private final class Place { var frame = CGRect.zero }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 24)
        Button { action(place.frame) } label: {
            HStack(spacing: lead == nil ? 4 : 6) {
                if let lead { Text(lead).textStyle(.note, Palette.muted) }
                Text(text)
                    .textStyle(.label, look == .strong ? Palette.onSky : Palette.blue, .medium)
                    .multilineTextAlignment(.leading)
                if look == .open { Symbol(.next, 18, Palette.blue) }
            }
            .padding(.leading, 14)
            .padding(.trailing, look == .open ? 8 : 14)
            .padding(.vertical, 8)
            .frame(minHeight: 40)
            .background(look == .strong ? Palette.sky : Palette.paper, in: shape)
            .overlay {
                if look == .strong {
                    ChatBorder(shape: shape, color: Palette.blue.opacity(0.24), strong: Palette.blue)
                } else {
                    ChatBorder(shape: shape)
                }
            }
            .opacity(isEnabled ? 1 : 0.5)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { place.frame = $0 }
            // 보이는 높이와 자리는 그대로 두고 위아래로 누를 자리만 넓힌다.
            .padding(.vertical, 4)
        }
        .buttonStyle(.press(.row))
        .padding(.vertical, -4)
    }
}

/// 말풍선과 별개로 확인 카드의 첫머리를 찾는다.
struct ChatCardAnchor: Hashable {
    let turn: Conversation.Turn.ID
}

/// 확인할 내용과 이어서 물을 만한 말. 입력란 바로 위에 한 줄로 두고 옆으로 민다.
struct FollowUpRow: View {
    let texts: [String]
    let review: (() -> Void)?
    let send: (String, CGRect) -> Void

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 답이 나온 뒤에 흐른 시간. 답이 자리 잡은 뒤에 왼쪽부터 튀어나온다.
    @State private var time: Double
    private let wait: Double

    /// `isNew`는 방금 나온 답의 것인지다. `wait`는 그 답이 늦게 나온 만큼이다.
    init(texts: [String], isNew: Bool, wait: Double, review: (() -> Void)?, send: @escaping (String, CGRect) -> Void) {
        self.texts = texts
        self.wait = wait
        self.review = review
        self.send = send
        _time = State(initialValue: isNew ? 0 : ChatMotion.answerEnd)
    }

    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                if let review {
                    ChatPill(text: "내용 보기") { _ in review() }
                        .accessibilityHint("확인 카드의 처음으로 이동해요. 기록이나 해지는 실행하지 않아요.")
                        .popping(time)
                }
                ForEach(Array(texts.enumerated()), id: \.element) { order, text in
                    ChatPill(text: text, look: .plain) { send(text, $0) }.popping(time, order + (review == nil ? 0 : 1))
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 4)
        }
        .scrollIndicators(.hidden)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("follow-ups")
        .onAppear {
            let clock = Animation.linear(duration: ChatMotion.answerEnd / 1000).delay(wait / 1000)
            withAnimation(reduceMotion ? .easeOut(duration: 0.18) : clock) { time = ChatMotion.answerEnd }
        }
    }
}

// MARK: 말 하나와 그 답

/// 보낸 말과 그 답, 답 아래에 붙는 것들을 차례로 놓는다.
struct ChatLine: View {
    let line: Conversation.Line
    /// 보고 있는 화면이다. 가려져 있는 동안 온 답은 움직이지 않고 놓아둔다.
    let isVisible: Bool
    let ask: (String, CGRect) -> Void
    /// 물었던 말을 입력란에 다시 넣는다.
    let edit: @MainActor () -> Void

    @Environment(Conversation.self) private var conversation
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 고른 말이 있던 자리. 보낸 말풍선이 여기에서 출발한다.
    @State private var origin: CGRect?
    /// 말을 보낸 뒤에, 답이 나온 뒤에 흐른 시간.
    @State private var sent: Double
    @State private var ready: Double

    /// 화면을 열 때 이미 있던 말은 `isNew`가 아니며 움직이지 않는다.
    init(
        line: Conversation.Line, isNew: Bool, origin: CGRect?, isVisible: Bool,
        ask: @escaping (String, CGRect) -> Void, edit: @escaping @MainActor () -> Void
    ) {
        self.line = line
        self.isVisible = isVisible
        self.ask = ask
        self.edit = edit
        _origin = State(initialValue: origin)
        _sent = State(initialValue: isNew ? 0 : ChatMotion.sentEnd)
        _ready = State(initialValue: isNew || line.turn == nil ? 0 : ChatMotion.answerEnd)
    }

    var body: some View {
        // 쓰던 글을 덮어쓰지 않는다.
        let isIdle = !conversation.isWaiting && !conversation.isSaving && conversation.question.isEmpty
        VStack(alignment: .leading, spacing: 0) {
            if let question = line.question { said(question, canEdit: isIdle) }
            if let readAs = line.turn?.readAs {
                caption(ChatText.heardAs(readAs))
                    .modifier(Fading(time: ready))
                    .padding(.bottom, 8)
                    .transition(.identity)
            }
            AnswerBubble(title: line.turn?.title, detail: line.turn?.body ?? "", time: ready)
                .modifier(Typing(time: sent, isBehind: line.question != nil))
            if let turn = line.turn { following(turn, canAsk: isIdle).transition(.identity) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .onAppear {
            guard sent == 0 else { return }
            withAnimation(clock(ChatMotion.sentEnd)) { sent = ChatMotion.sentEnd }
            if line.turn != nil { withAnimation(clock(ChatMotion.answerEnd)) { ready = ChatMotion.answerEnd } }
        }
        .onChange(of: line.turn == nil) {
            withAnimation(isVisible ? clock(ChatMotion.answerEnd) : nil) { ready = ChatMotion.answerEnd }
        }
    }

    /// 빨라지고 느려지는 것은 움직임마다 따로 셈하므로 시계는 같은 빠르기로 흐른다.
    private func clock(_ end: Double) -> Animation {
        if reduceMotion { return .easeOut(duration: 0.18) }
        return .linear(duration: end / 1000).delay(line.question == nil ? ChatMotion.afterUndo / 1000 : 0)
    }

    private func said(_ question: String, canEdit: Bool) -> some View {
        VStack(alignment: .trailing, spacing: 0) {
            SentBubble(text: question, edit: canEdit ? edit : nil)
                .modifier(Sending(time: sent, origin: origin))
                .bubbleWidth(.trailing)
            // 다른 말은 길게 눌러 고친다.
            if line.id == conversation.lastSent, !conversation.isWaiting {
                Button(action: edit) {
                    Text("수정")
                        .textStyle(.note, Palette.muted)
                        .opacity(canEdit ? 1 : 0.5)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .frame(minWidth: 48, minHeight: 32, alignment: .topTrailing)
                        // 누를 자리만 넓힌다.
                        .padding(.vertical, 8)
                }
                .buttonStyle(.press(.text))
                .padding(.vertical, -8)
                .disabled(!canEdit)
                .accessibilityLabel(ChatText.edit)
                .popping(ready)
                .transition(.identity)
            }
        }
        .frame(maxWidth: .infinity, alignment: .trailing)
        .padding(.bottom, 8)
    }

    /// 말풍선 위아래에 붙는 작은 설명.
    private func caption(_ text: String) -> some View { Note(text).padding(.horizontal, 6).bubbleWidth() }

    // MARK: 답 아래

    private func following(_ turn: Conversation.Turn, canAsk: Bool) -> some View {
        let isLatest = turn.id == conversation.turns.last?.id
        return VStack(alignment: .leading, spacing: 0) {
            Group {
                if let plan = turn.plan { PlanCard(plan: plan, limits: turn.detail).popping(ready) }
                if let budget = turn.budget { BudgetReviewCard(draft: budget).popping(ready) }
                if let draft = turn.draft { DraftCard(draft: draft).popping(ready) }
                // 자금 계획은 카드에 갈 곳이 있어 화면을 여는 단추를 따로 두지 않는다.
                if let action = turn.action, turn.plan == nil {
                    ChatPill(text: turn.actionTitle, look: .open) { _ in open(action) }
                        .popping(ready, turn.draft == nil ? 0 : 1)
                        .bubbleWidth()
                }
                if let record = turn.record {
                    RecordCardView(turn: turn, record: record, isVisible: isVisible, again: again)
                        .popping(ready)
                        .id(ChatCardAnchor(turn: turn.id))
                }
                if let cancel = turn.cancel {
                    CancelCardView(id: turn.id, card: cancel, isVisible: isVisible)
                        .popping(ready)
                        .id(ChatCardAnchor(turn: turn.id))
                }
                // 앞의 답은 지우지 않고, 그때의 기록으로 계산했다고 알린다.
                if turn.isStale, turn.isFromLedger {
                    caption(ChatText.answerMoved)
                    if isLatest { ChatPill(text: "다시 물어보기") { _ in again() }.disabled(!canAsk).bubbleWidth() }
                }
            }
            .padding(.top, 8)
            if isLatest, !turn.choices.isEmpty { choices(turn.choices) }
        }
    }

    /// 하나를 고르면 나머지는 옅어지며 사라진다. 자리는 바로 비워 새 말이 기다리지 않는다.
    private func choices(_ texts: [String]) -> some View {
        let isGone = conversation.isWaiting
        return FlowLayout {
            ForEach(Array(texts.enumerated()), id: \.element) { order, text in
                ChatPill(text: text) { ask(text, $0) }
                    // 고른 것은 보낸 말풍선이 되어 떠났다.
                    .opacity(conversation.asking?.question == text ? 0 : 1)
                    .animation(nil, value: isGone)
                    .popping(ready, order)
            }
        }
        .bubbleWidth()
        .opacity(isGone ? 0 : 1)
        .animation(.linear(duration: 0.09), value: isGone)
        .padding(.top, 8)
        .frame(height: isGone ? 0 : nil, alignment: .top)
        .animation(nil, value: isGone)
        .allowsHitTesting(!isGone)
        .accessibilityHidden(isGone)
        .transition(.identity)
    }

    private func again() {
        guard let turn = line.turn else { return }
        Task { await conversation.askAgain(turn, model, reminds: reminders.isOn(model)) }
    }

    private func open(_ action: Conversation.Action) {
        // 자금 계획도 이 대화에서 답하므로 화면을 새로 열지 않고 바로 묻는다.
        if case .idea(let key) = action, model.book.board.ideas.first(where: { $0.id == key })?.target == .screen(.openPlan) {
            Task { await conversation.askPlan(model) }
        } else {
            router.open(action, model.book)
        }
    }
}
