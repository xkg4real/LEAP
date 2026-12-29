import SwiftUI

/// LEAP AI와의 대화. 답은 이 아이폰 안에서만 만든다. 어디에서 열어도 같은 대화를 이어서 보여 준다.
struct AssistantView: View {
    /// 열면서 자금 계획을 묻는다.
    var asksPlan = false

    @Environment(Conversation.self) private var conversation
    @Environment(LedgerModel.self) private var model
    @Environment(Reminders.self) private var reminders
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.verticalSizeClass) private var height
    /// 다른 탭에 같은 대화가 열려 있어도 보고 있는 화면에서만 움직이고 소리 내어 알린다.
    @State private var isVisible = false
    @State private var hasAsked = false
    /// 화면을 연 뒤에 생긴 말의 첫 번호. 그보다 앞의 말은 움직이지 않는다.
    @State private var firstNew = 0
    /// 권한 말 가운데 방금 고른 것과 그 자리.
    @State private var picked: (text: String, frame: CGRect)?
    /// 권하는 말이 마지막으로 튀어나온 답. 적던 글을 지워 다시 보일 때는 움직이지 않는다.
    @State private var lastPopped: Conversation.Turn.ID?
    /// 새 말이 온 뒤에 손으로 밀었다. 보던 자리를 지킨다.
    @State private var hasMoved = false
    @State private var room = Room()
    /// 권하는 말 한 줄의 높이. 기다리는 동안에도 비워 두어 대화가 오르내리지 않게 한다.
    @State private var rowHeight: CGFloat = 48
    @FocusState private var isAsking: Bool

    private static let start = "start", end = "end"

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    if let welcome = conversation.welcome {
                        ChatStart(
                            welcome: welcome, isBlank: !conversation.hasStarted, isBroken: conversation.isHealthy == false, send: ask
                        ) {
                            conversation.question = $0
                            isAsking = true
                        }
                    }
                    ForEach(conversation.lines) { line in
                        ChatLine(
                            line: line, isNew: isVisible && line.id >= firstNew,
                            origin: picked?.text == line.question ? picked?.frame : nil, isVisible: isVisible, ask: ask
                        ) {
                            guard let turn = line.turn else { return }
                            conversation.edit(turn)
                            isAsking = true
                        }
                        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: {
                            if line.id == conversation.lines.last?.id { (room.last, room.line) = (line.id, $0) }
                        }
                        // 보낸 말을 맨 위에 맞출 때 위 막대에 붙지 않게 한다.
                        .padding(.top, 6)
                        .id(line.id)
                        .transition(.identity)
                    }
                    Color.clear.frame(height: 8).id(Self.end)
                }
                .padding(.horizontal, 14)
                .padding(.top, 12)
                .animation(motion, value: tail)
                .environment(\.scroller, proxy)
                .id(Self.start)
            }
            .scrollDismissesKeyboard(.interactively)
            // 짧은 대화는 입력란 가까이에 놓는다. 넘치면 맨 위부터 보여 준다.
            .defaultScrollAnchor(.bottom, for: .alignment)
            // 키보드가 올라오면 가린 만큼 따라 올라온다. 아직 묻지 않은 화면은 맨 위부터 읽게 둔다.
            .defaultScrollAnchor(conversation.hasStarted ? .bottom : nil, for: .sizeChanges)
            .onScrollPhaseChange { _, phase in
                if phase == .interacting { hasMoved = true }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { room.view = $0 }
            // 막대처럼 아래로 지나가는 말풍선을 흐려 글이 겹쳐 보이지 않게 한다.
            .safeAreaBar(edge: .top, spacing: 0) {
                if isTall { place.padding(.horizontal, 14).padding(.vertical, 4) }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                VStack(spacing: 0) {
                    SnackBar()
                    composer
                }
            }
            .onAppear {
                firstNew = (conversation.lines.last?.id ?? -1) + 1
                // 이어서 볼 때는 마지막에 나눈 말부터 보여 준다.
                if !isVisible { follow(proxy) }
                isVisible = true
                start()
            }
            .onChange(of: tail) { old, tail in
                guard tail.last != old.last || tail.isWaiting != old.isWaiting else { return }
                hasMoved = false
                // 비운 대화는 앞에서 민 자리가 아니라 처음부터 보여 준다.
                if tail.last == nil { proxy.scrollTo(Self.start, anchor: .top) } else { follow(proxy) }
            }
            .onChange(of: room) {
                if !hasMoved { follow(proxy) }
            }
        }
        .background { Backdrop() }
        .navigationTitle("LEAP AI")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) { name }
            if conversation.canClear {
                ToolbarItem(placement: .primaryAction) {
                    Button("지우기") { conversation.clear() }
                        .accessibilityLabel("대화 지우기")
                }
            }
        }
        .onDisappear { isVisible = false }
        .task { await conversation.inspect() }
        .onChange(of: model.book) { conversation.refresh(model) }
        .onChange(of: model.today) { conversation.refresh(model) }
        .onChange(of: conversation.problem) { _, problem in announce(problem) }
        .onChange(of: conversation.asking) { _, asking in
            // 보낸 말풍선이 고른 말의 자리를 이미 가져갔다.
            picked = nil
            if asking != nil { announce(ChatText.typing, isMinor: true) }
        }
        .onChange(of: conversation.turns) { old, turns in
            guard let turn = turns.last else { return }
            if turn.id != old.last?.id {
                announce(turn.spoken)
            } else {
                // 새 답이 같은 내용을 말할 때는 카드의 말까지 겹쳐 읽지 않는다.
                let before = Dictionary(uniqueKeysWithValues: old.map { ($0.id, $0.recordStatus) })
                announce(turns.filter { before[$0.id] != $0.recordStatus }.compactMap(\.recordStatus).last)
            }
        }
    }

    // MARK: 머리글

    /// 큰 글자에서는 두 줄이 막대에 들어가지 않는다. 자물쇠 줄을 막대 아래에 붙여 둔다.
    private var isTall: Bool { typeSize > .xLarge && height != .compact }

    private var name: some View {
        // 가로 화면은 막대가 낮아 옆으로 놓는다.
        let layout = height == .compact ? AnyLayout(HStackLayout(spacing: 12)) : AnyLayout(VStackLayout(spacing: 0))
        return layout {
            Text("LEAP AI")
                .typeface(.item, Palette.ink, .bold)
                .accessibilityAddTraits(.isHeader)
            if !isTall { place }
        }
        .lineLimit(1)
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }

    /// 답을 어디에서 만드는지.
    private var place: some View {
        HStack(alignment: .firstTextBaseline, spacing: 3) {
            Symbol(.lock, 15, Palette.muted).alignmentGuide(.firstTextBaseline) { $0[.bottom] - 2 }
            Text(ChatText.place(isExample: model.isExample)).typeface(.note, Palette.muted)
        }
        .accessibilityElement(children: .combine)
    }

    // MARK: 입력란

    private var composer: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let problem = conversation.problem { Text(problem).textStyle(.caption, Palette.danger).padding(.horizontal, 20) }
            followUps
            field
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background { BottomFade() }
    }

    @ViewBuilder
    private var followUps: some View {
        if conversation.isWaiting {
            Color.clear.frame(height: rowHeight)
        } else if let last = conversation.turns.last, conversation.question.isEmpty, !conversation.related.isEmpty {
            FollowUpRow(
                texts: conversation.related, isNew: isVisible && last.id >= firstNew && last.id != lastPopped,
                wait: last.question == nil ? ChatMotion.afterUndo : 0, send: ask
            )
            .onAppear { lastPopped = last.id }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { rowHeight = $0 }
            .id(last.id)
        }
    }

    private var field: some View {
        @Bindable var conversation = conversation
        return HStack(alignment: .bottom, spacing: 0) {
            TextField("질문", text: $conversation.question, prompt: Text(ChatText.inputHint).foregroundStyle(Palette.muted), axis: .vertical)
                .typeface(.body)
                .lineLimit(1...4)
                .autocorrectionDisabled()
                .submitLabel(.send)
                .focused($isAsking)
                // 처음 안내가 부르는 이름과 같다. 화면을 읽어 주는 사람도 같은 말로 찾는다.
                .accessibilityLabel(FirstGuide.askField)
                .accessibilityIdentifier("assistant-input")
                .onChange(of: conversation.question) { old, text in
                    // 다른 탭에 열려 있는 같은 대화가 한 번 더 보내지 않게 한다.
                    guard isVisible, text.contains(where: \.isNewline) else { return }
                    // 여러 줄 입력란은 보내기 키를 줄바꿈으로 넣는다. 붙여 넣은 글의 줄바꿈은 빈칸으로 바꾸기만 한다.
                    let isSending = text.utf16.count == old.utf16.count + 1
                    conversation.question = isSending ? old : text.split(whereSeparator: \.isNewline).joined(separator: " ")
                    if isSending { send() }
                }
                .padding(.vertical, 14.5)
                .frame(minHeight: 48)
                .contentShape(.rect)
                .onTapGesture { isAsking = true }
            Button(action: send) {
                Symbol(.send, 21, conversation.canSend ? Palette.onBlue : Palette.blue)
                    .padding(9)
                    .background(conversation.canSend ? Palette.blue : Palette.sky, in: .circle)
                    .frame(minWidth: 48, minHeight: 48)
            }
            .buttonStyle(.press)
            .accessibilityLabel("보내기")
            .disabled(!conversation.canSend)
        }
        .padding(.leading, 18)
        .padding([.vertical, .trailing], 5)
        .background(Palette.paper, in: .rect(cornerRadius: 29))
        .overlay {
            ChatBorder(
                shape: RoundedRectangle(cornerRadius: 29),
                color: isAsking ? Palette.blue : Palette.line, strong: isAsking ? Palette.blue : Palette.outline
            )
        }
        .animation(.easeOut(duration: 0.16), value: isAsking)
        .guided(FirstGuide.askField, radius: 29, across: 3, along: 3)
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
    }

    // MARK: 움직임과 알림

    /// 마지막 말의 높이와 대화가 보이는 높이.
    private struct Room: Equatable {
        var last: Conversation.Turn.ID?
        var line: CGFloat = 0
        var view: CGFloat = 0
    }

    /// 대화의 높이를 바꾸는 것. 바뀌면 앞의 말들이 새 자리로 미끄러진다.
    private struct Tail: Equatable {
        let last: Conversation.Turn.ID?
        let isWaiting: Bool
        let states: [Conversation.RecordCard.State?]
    }

    private var tail: Tail {
        Tail(last: conversation.lines.last?.id, isWaiting: conversation.isWaiting, states: conversation.turns.map(\.record?.state))
    }

    private var motion: Animation? { reduceMotion ? nil : conversation.isWaiting ? .chatLeap : .chatUnfold }

    /// 마지막 말이 보이게 맨 아래로 간다. 큰 글자에서 답이 한 화면을 넘으면 보낸 말부터 읽게 한다.
    private func follow(_ proxy: ScrollViewProxy) {
        guard let last = conversation.lines.last else { return }
        // 저장한 카드는 말풍선보다 되돌리기가 보이게 끝을 맞춘다.
        let isLong = room.last == last.id && room.line + 18 > room.view && last.turn?.record?.state != .saved
        withAnimation(isVisible && last.id >= firstNew ? motion : nil) {
            if isLong {
                proxy.scrollTo(last.id, anchor: .top)
            } else {
                proxy.scrollTo(Self.end, anchor: .bottom)
            }
        }
    }

    /// `isMinor`는 곧 나올 답이 가로막아도 되는 말이다.
    private func announce(_ text: String?, isMinor: Bool = false) {
        guard isVisible, let text else { return }
        var words = AttributedString(text)
        words.accessibilitySpeechAnnouncementPriority = isMinor ? .low : .high
        AccessibilityNotification.Announcement(words).post()
    }

    // MARK: 묻기

    private func start() {
        conversation.refresh(model)
        if asksPlan, !hasAsked {
            hasAsked = true
            Task { await conversation.askPlan(model) }
        }
        #if DEBUG
        if let question = DebugStart.firstQuestion {
            DebugStart.firstQuestion = nil
            Task {
                await conversation.ask(question, model, reminds: reminders.isOn(model))
                guard DebugStart.undoesFirst, let first = conversation.turns.first else { return }
                await conversation.record(first.id, model, reminds: reminders.isOn(model))
                await conversation.undo(first.id, model)
            }
        }
        #endif
    }

    private func send() {
        if conversation.canSend { ask(conversation.question) }
    }

    private func ask(_ question: String, from frame: CGRect) {
        picked = (question, frame)
        ask(question)
    }

    private func ask(_ question: String) {
        isAsking = false
        Task { await conversation.ask(question, model, reminds: reminders.isOn(model)) }
    }
}
