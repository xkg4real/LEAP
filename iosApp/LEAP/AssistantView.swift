import SwiftUI

/// LEAP AI와의 대화. 답은 이 아이폰 안에서만 만든다. 어디에서 열어도 같은 대화를 이어서 보여 준다.
struct AssistantView: View {
    /// 열면서 자금 계획을 묻는다.
    var asksPlan = false

    @Environment(Conversation.self) private var conversation
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(FirstGuide.self) private var guide
    @Environment(\.guideStep) private var guideStep
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.verticalSizeClass) private var sizeClass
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
    /// 처음 할 말이나 이어서 물을 말 한 줄의 높이. 말을 고르기 전이나 적고 기다리는 동안에도 비워 두어 화면이 오르내리지 않게 한다.
    @State private var rowHeight: CGFloat = 48
    /// 막대 아래에 따로 둔 줄과 입력란의 높이. 둘까지 넣은 화면의 높이.
    @State private var placeHeight: CGFloat = 0
    @State private var fieldHeight: CGFloat = 0
    @State private var height: CGFloat = .infinity
    @State private var character = CharacterMotion()
    /// 기록했거나 캐릭터를 건드렸을 때마다 늘린다. 잠깐 웃은 뒤에 0으로 돌아온다.
    @State private var cheers = 0
    /// 인사가 나타난 정도.
    @State private var greeted = 0.0
    /// 큰 캐릭터 아래에 인사가 들어가는지. 첫 화면의 높이를 재기 전에는 모른다.
    @State private var fits: Bool?
    @State private var guiding: ChatGuide.Start?
    /// 안내 창에서 고른 말. 창이 닫힌 뒤에 묻거나 입력란에 넣는다.
    @State private var chosen: ChatGuide.Choice?
    @FocusState private var isAsking: Bool

    private static let end = "end"

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    if !isBlank {
                        Text(ChatText.note)
                            .textStyle(.mini, Palette.muted)
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: .infinity)
                            .padding(.bottom, 6)
                            // 같은 안내가 두 곳에 겹쳐 보이지 않게, 첫 화면의 것이 사라진 뒤에 나타난다.
                            .transition(.asymmetric(insertion: .opacity.animation(.linear(duration: 0.2).delay(0.11)), removal: .identity))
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
            }
            .scrollDismissesKeyboard(.interactively)
            // 짧은 대화는 입력란 가까이에 놓는다. 넘치면 맨 위부터 보여 준다.
            .defaultScrollAnchor(.bottom, for: .alignment)
            // 키보드가 올라오면 가린 만큼 따라 올라온다.
            .defaultScrollAnchor(.bottom, for: .sizeChanges)
            .onScrollPhaseChange { _, phase in
                if phase == .interacting { hasMoved = true }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { room.view = $0 }
            .overlay {
                ChatFront(
                    isBlank: isBlank, isUp: isUp, motion: character, isVisible: isVisible, greeted: greeted,
                    bar: barHeight, measure: settle, touch: { cheers += 1 }, about: { openGuide(from: .privacy) }
                )
            }
            // 막대처럼 아래로 지나가는 말풍선을 흐려 글이 겹쳐 보이지 않게 한다.
            .safeAreaBar(edge: .top, spacing: 0) {
                if isTall, isUp {
                    Button { openGuide(from: .privacy) } label: {
                        PlaceLine().multilineTextAlignment(.center).padding(.horizontal, 14).frame(minHeight: 44)
                    }
                    .buttonStyle(.press(.text))
                    .accessibilityHint(ChatText.openPrivacy)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { placeHeight = $0 }
                }
            }
            .safeAreaInset(edge: .bottom, spacing: 0) {
                VStack(spacing: 0) {
                    SnackBar()
                    // 가로 화면에 글자판이 올라오면 사이트 칸과 입력란이 함께 들어갈 자리가 없다.
                    if !(conversation.isNamingSite && sizeClass == .compact) { composer(proxy) }
                }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            .onAppear {
                firstNew = (conversation.lines.last?.id ?? -1) + 1
                // 이어서 볼 때는 마지막에 나눈 말부터 보여 준다.
                if !isVisible { follow(proxy) }
                isVisible = true
                conversation.comeBack()
                greet()
                start()
            }
            .onChange(of: tail) { old, tail in
                // 카드를 직접 찾아간 뒤에도 저장 결과와 해지 절차의 다음 단추는 보여 준다.
                let saved = tail.states.last != old.states.last && conversation.turns.last?.record?.state == .saved
                let continued = tail.stages.last != old.stages.last && conversation.turns.last?.cancel?.stage != .saving
                guard tail.last != old.last || tail.isWaiting != old.isWaiting || saved || continued else { return }
                hasMoved = false
                follow(proxy)
            }
            .onChange(of: room) {
                if !hasMoved { follow(proxy) }
            }
        }
        .background { Backdrop() }
        .navigationTitle("LEAP AI")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                ChatHeader(isUp: isUp, hasPlace: !isTall, motion: character, isVisible: isVisible) { openGuide(from: .privacy) }
            }
            // 가운데의 단추에 유리 바탕이 생기지 않게 한다.
            .sharedBackgroundVisibility(.hidden)
            if conversation.canClear {
                ToolbarItem(placement: .primaryAction) {
                    Button("지우기") { conversation.clear() }
                        .accessibilityLabel("대화 지우기")
                }
            }
        }
        .sheet(item: $guiding, onDismiss: take) { from in
            ChatGuide(start: from) {
                chosen = $0
                guiding = nil
            }
        }
        // 다른 시트를 열거나 알림을 눌러 화면이 바뀌면 안내 창이 그 위에 남지 않게 닫는다.
        .onChange(of: router.sheet) { _, sheet in
            if sheet != nil { guiding = nil }
        }
        .onDisappear {
            isVisible = false
            guiding = nil
        }
        .onChange(of: needed, initial: true) { _, needed in guide.chatHeight = needed }
        .onChange(of: isBlank) {
            // 자금 계획을 물으며 처음 들어왔다가 지운 뒤에도 인사는 이미 했다.
            if isBlank { conversation.hasGreeted = true }
        }
        .onChange(of: mood, initial: true) { _, mood in character.turn(to: mood) }
        .onChange(of: conversation.turns.count { $0.record?.state == .saved }) { old, saved in
            if isVisible, saved > old { cheers += 1 }
        }
        .task(id: cheers) {
            guard cheers > 0, (try? await Task.sleep(for: .milliseconds(1100))) != nil else { return }
            cheers = 0
        }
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
                let before = Dictionary(uniqueKeysWithValues: old.map { ($0.id, $0.cardStatus) })
                announce(turns.filter { before[$0.id] != $0.cardStatus }.compactMap(\.cardStatus).last)
            }
        }
    }

    // MARK: 첫 화면

    /// 아직 아무 말도 하지 않았다. 다른 화면에서 물으며 들어왔으면 그 말이 나오기 전에 인사가 번쩍이지 않게 한다.
    private var isBlank: Bool { !conversation.hasStarted && (!asksPlan || hasAsked) }
    /// 캐릭터가 위 막대에 올라가 있다. 낮은 화면이나 큰 글자에서는 인사가 들어갈 자리를 남기려고 처음부터 그렇다.
    private var isUp: Bool {
        // 큰 글자 안내에서는 처음부터 막대에 둔다. 인사를 다시 재도 입력란 위의 자리가 바뀌지 않는다.
        !isBlank || (guideStep != nil && isTall && typeSize.isAccessibilitySize) || fits == false
    }
    /// 큰 글자에서는 작은 캐릭터와 처리하는 곳이 막대에 함께 들어가지 않는다.
    private var isTall: Bool { typeSize > .xLarge && sizeClass != .compact }
    /// 그래서 막대 아래에 따로 둔 줄이 지금 차지하는 높이.
    private var barHeight: CGFloat { isTall && isUp ? placeHeight : 0 }

    /// 처음 할 말과 입력란까지 모두 들어가는 데 드는 높이. 자리가 모자라 줄을 비웠을 때도 그 줄의 높이를 센다.
    private var needed: CGFloat { barHeight + rowHeight + fieldHeight }

    private var mood: CharacterMood {
        if conversation.isWaiting { return .think }
        if cheers > 0 { return .glad }
        return isAsking || !conversation.question.isEmpty ? .listen : .rest
    }

    /// 캐릭터와 인사는 이 대화에서 처음 만날 때 한 번만 차례로 나타난다. 다른 탭에 다녀오면 이미 와 있다.
    private func greet() {
        let isFirst = isBlank && !reduceMotion && !conversation.hasGreeted
        character.arrival = isFirst ? .now : .distantPast
        if isBlank { conversation.hasGreeted = true }
        if isFirst {
            // 캐릭터가 자리 잡은 뒤에 인사한다. 처음 할 말은 화면이 놓인 뒤에 고르므로 그보다 늦게 시작해야 함께 차례로 나온다.
            Task {
                try? await Task.sleep(for: .milliseconds(280))
                withAnimation(.chatGreet) { greeted = 1 }
            }
        } else {
            greeted = 1
        }
    }

    private func settle(_ isRoomy: Bool) {
        // 인사하기 전에 자리를 잡는 동안에는 움직이지 않고 있어야 할 곳에 바로 있다.
        var change = Transaction()
        change.disablesAnimations = fits == nil || greeted == 0
        withTransaction(change) { fits = isRoomy }
    }

    private func openGuide(from start: ChatGuide.Start) {
        isAsking = false
        guiding = start
    }

    private func take() {
        switch chosen {
        case .ask(let question): ask(question)
        case .fill(let example): fill(example)
        case nil: break
        }
        chosen = nil
    }

    private func fill(_ example: String) {
        conversation.question = example
        isAsking = true
    }

    // MARK: 입력란

    private func composer(_ proxy: ScrollViewProxy) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            // 자리가 모자라면 입력란부터 지키고 위의 한 줄을 비운다. 반올림 때문에 비우지 않게 반 점을 봐준다.
            // 가로 화면에서 글자판이 올라오면 늘 모자라다. 줄을 두면 입력란이 글자판 뒤로 밀린다.
            if needed <= height + 0.5, !(isAsking && sizeClass == .compact) { row(proxy) }
            VStack(alignment: .leading, spacing: 0) {
                if let problem = conversation.problem { Text(problem).textStyle(.caption, Palette.danger).padding(.horizontal, 20) }
                field
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { fieldHeight = $0 }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background {
            // 첫 화면에는 아래로 지나가는 말풍선이 없다.
            if !isBlank { BackdropFade() }
        }
    }

    @ViewBuilder
    private func row(_ proxy: ScrollViewProxy) -> some View {
        if isBlank, let welcome = conversation.welcome {
            openers(welcome)
        } else if isBlank || conversation.isWaiting {
            Color.clear.frame(height: rowHeight)
        } else if let last = conversation.turns.last, conversation.question.isEmpty {
            let texts = conversation.related, review = reviewAction(last, using: proxy)
            if review != nil || !texts.isEmpty {
                FollowUpRow(
                    texts: texts, isNew: isVisible && last.id >= firstNew && last.id != lastPopped,
                    wait: last.question == nil ? ChatMotion.afterUndo : 0, review: review, send: ask
                )
                .onAppear { lastPopped = last.id }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { rowHeight = $0 }
                .id(last.id)
            }
        }
    }

    /// 긴 답에서 확인 카드가 화면 밖으로 밀려도 첫 항목부터 읽을 수 있게 한다.
    /// 여러 번 눌러도 카드 안의 기록·해지 단추를 대신 누르지 않는다.
    private func reviewAction(_ turn: Conversation.Turn, using proxy: ScrollViewProxy) -> (() -> Void)? {
        guard !isAsking, !conversation.isNamingSite,
              turn.record?.state == .waiting && !turn.isStale || turn.cancel?.stage == .asking,
              typeSize.isAccessibilitySize || (turn.record?.items.count ?? 0) > 1 || room.isLong(turn.id) else { return nil }
        return {
            hasMoved = true
            withAnimation(motion) { proxy.scrollTo(ChatCardAnchor(turn: turn.id), anchor: .top) }
        }
    }

    /// 적기 시작하면 사라지지만 자리는 비워 둔다. 처음 안내가 가리키는 예는 적어 둔 글이 있어도 그 자리에 있다.
    private func openers(_ welcome: Conversation.Welcome) -> some View {
        let isGuided = guideStep != nil, isWritten = !conversation.question.isEmpty, isHidden = isWritten && !isGuided
        return OpenerRow(
            example: isGuided ? welcome.guidedOpener : welcome.opener, asks: welcome.openers, isHeld: isGuided && isWritten,
            send: ask, fill: fill, more: { openGuide(from: .talk) }
        )
        .opacity(isHidden ? 0 : 1)
        .animation(reduceMotion ? nil : .easeOut(duration: isHidden ? 0.09 : 0.16), value: isHidden)
        .allowsHitTesting(!isHidden)
        .accessibilityHidden(isHidden)
        .coming(greeted, from: ChatMotion.lag * 2)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { rowHeight = $0 }
    }

    private var field: some View {
        @Bindable var conversation = conversation
        return HStack(alignment: .bottom, spacing: 0) {
            TextField("질문", text: $conversation.question, prompt: Text(typeSize.isAccessibilitySize ? "질문 또는 기록" : ChatText.inputHint).foregroundStyle(Palette.muted), axis: .vertical)
                .typeface(.body)
                // 가로 화면의 큰 글자로 여러 줄이 되면 앞줄이 위 막대에 가린다. 한 줄만 두고 안에서 민다.
                .lineLimit(1...(sizeClass == .compact && typeSize.isAccessibilitySize ? 1 : 4))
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
            .buttonStyle(.press(.icon))
            .accessibilityLabel("보내기")
            .disabled(!conversation.canSend)
        }
        // 큰 글자에서 위의 줄과 높이를 나눌 때 상자가 글자보다 납작해지지 않게 한다.
        .fixedSize(horizontal: false, vertical: true)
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
        // 가로 화면에서는 위아래의 여백을 줄여 대화에 자리를 준다.
        .padding(.vertical, sizeClass == .compact ? 4 : 10)
    }

    // MARK: 움직임과 알림

    /// 마지막 말의 높이와 대화가 보이는 높이.
    private struct Room: Equatable {
        var last: Conversation.Turn.ID?
        var line: CGFloat = 0
        var view: CGFloat = 0

        func isLong(_ id: Conversation.Turn.ID) -> Bool { last == id && line + 18 > view }
    }

    /// 대화의 높이를 바꾸는 것. 바뀌면 앞의 말들이 새 자리로 미끄러진다.
    private struct Tail: Equatable {
        let last: Conversation.Turn.ID?
        let isWaiting: Bool
        let states: [Conversation.RecordCard.State?]
        let stages: [CancelCard.Stage?]
    }

    private var tail: Tail {
        Tail(
            last: conversation.lines.last?.id, isWaiting: conversation.isWaiting,
            states: conversation.turns.map(\.record?.state), stages: conversation.turns.map(\.cancel?.stage)
        )
    }

    private var motion: Animation? { reduceMotion ? nil : conversation.isWaiting ? .chatLeap : .chatUnfold }

    /// 마지막 말이 보이게 맨 아래로 간다. 큰 글자에서 답이 한 화면을 넘으면 보낸 말부터 읽게 한다.
    private func follow(_ proxy: ScrollViewProxy) {
        // 사이트를 적는 동안에는 그 칸이 스스로 보이게 민다. 여기서 함께 옮기면 칸이 글자판에 가린다.
        guard let last = conversation.lines.last, !conversation.isNamingSite else { return }
        // 저장한 카드와 해지를 시작한 카드는 말풍선보다 아래의 단추가 보이게 끝을 맞춘다.
        let isStarted = last.turn?.cancel.map { $0.stage != .asking } ?? (last.turn?.record?.state == .saved)
        let isLong = room.isLong(last.id) && !isStarted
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
            Task {
                hasAsked = true
                await conversation.askPlan(model)
            }
        }
        #if DEBUG
        if DebugStart.opensChatGuide {
            DebugStart.opensChatGuide = false
            guiding = .talk
        }
        if let question = DebugStart.firstQuestion {
            DebugStart.firstQuestion = nil
            Task {
                await conversation.ask(question, model, reminds: reminders.isOn(model))
                if let first = conversation.turns.first { await DebugStart.firstAct?(conversation, model, first.id) }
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
        // 해지 카드의 사이트 칸에 적던 중이면 그 글자판도 내린다.
        if conversation.isNamingSite { endTyping() }
        if !model.isExample, RuleBoard.recognizes(question) {
            conversation.question = ""
            picked = nil
            router.open(.moneyRules(question))
            return
        }
        Task { await conversation.ask(question, model, reminds: reminders.isOn(model)) }
    }
}
