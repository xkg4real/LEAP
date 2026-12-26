import SwiftUI

/// LEAP AI와의 대화. 답은 이 아이폰 안에서만 만들고, 화면을 옮기면 비운다.
struct AssistantView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var conversation: Conversation
    /// 이 화면의 자리. 탭의 첫 화면이면 `nil`이다.
    private let screen: Screen?
    @FocusState private var isAsking: Bool

    /// `scope`는 답할 범위다. 탭의 첫 화면이면 `nil`이다.
    init(scope: String?) {
        screen = scope.map { .assistant(scope: $0) }
        _conversation = State(initialValue: Conversation(scope: scope ?? ""))
    }

    var body: some View {
        VStack(spacing: 0) {
            // 아주 큰 글자에서는 대화가 보일 자리를 남기려고 대화와 함께 밀려 올라가게 한다.
            if !typeSize.isAccessibilitySize { scopeLine.padding(.horizontal, 20) }
            ScrollViewReader { proxy in
                ScrollView {
                    VStack(spacing: 20) {
                        if typeSize.isAccessibilitySize { scopeLine }
                        promise
                        if conversation.turns.isEmpty, let welcome = conversation.welcome { WelcomeView(welcome: welcome, ask: ask) }
                        ForEach(conversation.turns) { turn in
                            TurnView(turn: turn, conversation: conversation, ask: ask) {
                                conversation.edit(turn)
                                isAsking = true
                            }
                            .id(turn.id)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .frame(maxWidth: 600)
                    .frame(maxWidth: .infinity)
                }
                .scrollDismissesKeyboard(.interactively)
                // 처음 화면은 가운데에, 짧은 답은 입력란 가까이에 놓는다. 넘치면 맨 위부터 보여 준다.
                .defaultScrollAnchor(conversation.turns.isEmpty ? UnitPoint.center : UnitPoint.bottom, for: .alignment)
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    VStack(spacing: 0) {
                        SnackBar()
                        field
                    }
                }
                .onChange(of: conversation.turns.last?.id) {
                    guard let turn = conversation.turns.last else { return }
                    // 답이 길어도 질문부터 읽을 수 있게 질문을 맨 위에 맞춘다.
                    withAnimation(reduceMotion ? nil : .default) { proxy.scrollTo(turn.id, anchor: .top) }
                    AccessibilityNotification.Announcement(turn.spoken).post()
                }
            }
        }
        .background { Backdrop() }
        .barTitle("LEAP AI")
        .toolbar {
            if conversation.canClear {
                ToolbarItem(placement: .primaryAction) {
                    Button("지우기") { conversation.clear() }
                        .accessibilityLabel("대화 지우기")
                }
            }
        }
        .onAppear(perform: start)
        .onDisappear { conversation.leave() }
        .onChange(of: router.sheet) { _, sheet in
            if sheet == nil, router[path: router.tab].last == screen { conversation.stay() }
        }
        .task { await conversation.inspect() }
        .onChange(of: model.book) { conversation.refresh(model) }
        .onChange(of: model.today) { conversation.refresh(model) }
        .onChange(of: conversation.problem) { _, problem in
            if let problem { AccessibilityNotification.Announcement(problem).post() }
        }
    }

    /// 지금 답하는 범위. 공간이나 목표로 좁혔으면 눌러서 모든 기록으로 넓힌다.
    private var scopeLine: some View {
        Group {
            if conversation.isScoped {
                Button { conversation.release(model) } label: {
                    HStack(spacing: 10) {
                        Text(conversation.label)
                            .textStyle(.label, Palette.onSky)
                            .lineLimit(typeSize.isAccessibilitySize ? nil : 2)
                            .multilineTextAlignment(.leading)
                        Text("×").textStyle(.heading, Palette.onSky)
                    }
                    .padding(.horizontal, 20)
                    .frame(minHeight: 48)
                    .background(Palette.sky, in: .rect(cornerRadius: 24))
                }
                .buttonStyle(.press)
                .accessibilityLabel("\(conversation.label) 해제하고 전체 재정 보기")
            } else {
                Text(conversation.label).textStyle(.label, Palette.muted)
            }
        }
        .padding(.bottom, 8)
    }

    /// 답을 어디에서 만드는지. 대화를 시작하기 전에는 계산을 점검한 결과도 알린다.
    @ViewBuilder
    private var promise: some View {
        Label { Text(model.isExample ? "예시 내역 · 기기에서만 처리" : "내 기록 · 기기에서만 처리") } icon: { Symbol(.lock, 17, Palette.muted) }
            .textStyle(.label, Palette.muted)
        if conversation.turns.isEmpty {
            Group {
                switch conversation.isHealthy {
                case nil: Text("질문 처리 점검 중…").textStyle(.note, Palette.muted)
                case true?: Text("질문 처리 점검 완료 · 외부 AI를 쓰지 않아요").textStyle(.note, Palette.muted)
                case false?: Text("질문 처리 점검 실패 · 금액을 직접 확인하세요").textStyle(.note, Palette.danger)
                }
            }
            .multilineTextAlignment(.center)
        }
    }

    private var field: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let problem = conversation.problem { FieldNote(problem: problem).padding(.horizontal, 8) }
            HStack(alignment: .bottom, spacing: 8) {
                // 아주 큰 글자에서는 짧게 적어 잘리지 않게 한다.
                TextField(
                    "질문", text: $conversation.question,
                    prompt: Text(typeSize.isAccessibilitySize ? "질문 입력" : "질문을 입력하세요").foregroundStyle(Palette.muted), axis: .vertical
                )
                .typeface(.body)
                .lineLimit(1...4)
                .autocorrectionDisabled()
                .submitLabel(.send)
                .focused($isAsking)
                .accessibilityLabel("질문 입력")
                .onChange(of: conversation.question) { old, text in
                    guard text.contains(where: \.isNewline) else { return }
                    // 여러 줄 입력란은 보내기 키를 줄바꿈으로 넣는다. 붙여 넣은 글의 줄바꿈은 빈칸으로 바꾸기만 한다.
                    let isSending = text.utf16.count == old.utf16.count + 1
                    conversation.question = isSending ? old : text.split(whereSeparator: \.isNewline).joined(separator: " ")
                    if isSending { send() }
                }
                .padding(.vertical, 16)
                Button(action: send) {
                    Symbol(.send, 21, conversation.canSend ? Palette.onBlue : Palette.blue)
                        .padding(9)
                        .background(conversation.canSend ? Palette.blue : Palette.sky, in: .circle)
                        .frame(minWidth: 44, minHeight: 44)
                }
                .buttonStyle(.press)
                .accessibilityLabel("보내기")
                .disabled(!conversation.canSend)
                .padding(6)
            }
            .padding(.leading, 18)
            .background(Palette.paper, in: .rect(cornerRadius: 28))
            .overlay { RoundedRectangle(cornerRadius: 28).strokeBorder(isAsking ? Palette.blue : Palette.line, lineWidth: isAsking ? 2 : 1) }
            .animation(.easeOut(duration: 0.16), value: isAsking)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .frame(maxWidth: 600)
        .frame(maxWidth: .infinity)
        .background { BottomFade() }
    }

    private func start() {
        conversation.start(model)
        #if DEBUG
        if let question = DebugStart.firstQuestion {
            DebugStart.firstQuestion = nil
            ask(question)
        }
        #endif
    }

    private func send() {
        if conversation.canSend { ask(conversation.question) }
    }

    private func ask(_ question: String) {
        isAsking = false
        conversation.ask(question, model)
    }
}

private struct WelcomeView: View {
    let welcome: Conversation.Welcome
    let ask: (String) -> Void

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        // 아주 큰 글자에서는 그림을 빼고 질문을 넓게 적는다.
        let hasSymbol = !typeSize.isAccessibilitySize
        VStack(spacing: 0) {
            Text(welcome.headline).textStyle(.title, Palette.blue)
            if !welcome.asks.isEmpty { Text("무엇이 궁금하세요?").textStyle(.title) }
        }
        .multilineTextAlignment(.center)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
        if !welcome.asks.isEmpty {
            Suggestions(title: welcome.title) {
                VStack(spacing: 0) {
                    ForEach(Array(welcome.asks.enumerated()), id: \.element.question) { index, item in
                        if index > 0 { Rule().padding(.leading, hasSymbol ? 52 : 18).padding(.trailing, 18) }
                        Button { ask(item.question) } label: {
                            HStack(spacing: 12) {
                                if hasSymbol { AskSymbol(mark: item.mark) }
                                Text(item.question)
                                    .textStyle(.body)
                                    .multilineTextAlignment(.leading)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                Symbol(.next, 17, Palette.blue)
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .frame(minHeight: 56)
                        }
                        .buttonStyle(.press)
                    }
                }
                .background { CardSurface() }
            }
        }
        Text("대화 내용은 저장하지 않아요. 화면을 옮기면 비워져요.\n계좌번호나 카드번호는 입력하지 마세요.")
            .textStyle(.caption, Palette.muted)
            .multilineTextAlignment(.center)
    }
}

/// 접었다 펼 수 있는 질문 묶음.
private struct Suggestions<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    @State private var isOpen = true

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { isOpen.toggle() } label: {
                HStack(spacing: 12) {
                    Text(title)
                        .textStyle(.label, Palette.muted)
                        .multilineTextAlignment(.leading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    Text(isOpen ? "접기" : "펼치기").textStyle(.label, Palette.blue)
                }
                .padding(.horizontal, 4)
                .frame(minHeight: 48)
            }
            .buttonStyle(.press)
            .accessibilityLabel(title)
            .accessibilityValue(isOpen ? "펼쳐짐" : "접힘")
            .accessibilityHint(isOpen ? "접기" : "펼치기")
            .accessibilityAddTraits(.isHeader)
            if isOpen { content }
        }
    }
}

/// 질문 하나와 그 답.
private struct TurnView: View {
    let turn: Conversation.Turn
    let conversation: Conversation
    let ask: (String) -> Void
    let edit: @MainActor () -> Void

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var isShown = false

    var body: some View {
        // 새 질문을 적는 동안에는 다른 질문을 권하거나 앞의 질문을 불러오지 않는다.
        let isIdle = conversation.question.isEmpty
        VStack(alignment: .leading, spacing: 18) {
            question(canEdit: isIdle)
            answer
                .opacity(isShown ? 1 : 0)
                .offset(y: isShown || reduceMotion ? 0 : 6)
                .onAppear { withAnimation(.easeOut(duration: 0.18)) { isShown = true } }
            if isIdle, turn.id == conversation.turns.last?.id, turn.draft == nil, !turn.related.isEmpty { related }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func question(canEdit: Bool) -> some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .trailing, spacing: 0)) : AnyLayout(HStackLayout(spacing: 4))
        return layout {
            if canEdit {
                Button(action: edit) { Text("수정") }
                    .buttonStyle(TextActionStyle(color: Palette.muted))
                    .accessibilityLabel("질문 수정하기")
            }
            Text(turn.question)
                .textStyle(.body, Palette.onSky)
                .padding(.horizontal, 16)
                .padding(.vertical, 9)
                .background(Palette.sky, in: .rect(topLeadingRadius: 22, bottomLeadingRadius: 22, bottomTrailingRadius: 6, topTrailingRadius: 22))
                .accessibilityLabel("질문: \(turn.question)")
        }
        .padding(.leading, 24)
        .frame(maxWidth: .infinity, alignment: .trailing)
    }

    private var answer: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(turn.title)
                .textStyle(.heading)
                .accessibilityAddTraits(.isHeader)
                .textSelection(.enabled)
            // 자금 계획은 카드에 갈 곳이 있어 화면을 여는 단추를 따로 두지 않는다.
            if let plan = turn.plan {
                PlanCard(plan: plan, limits: turn.detail) { conversation.keepTopic() }
            } else {
                Text(turn.detail)
                    .textStyle(.body, Palette.muted)
                    .textSelection(.enabled)
                if let draft = turn.draft { DraftCard(draft: draft) }
                if let action = turn.action { link(action) }
            }
        }
    }

    private func link(_ action: Conversation.Action) -> some View {
        Button {
            conversation.keepTopic()
            router.open(action, model.book)
        } label: {
            HStack {
                Text(turn.actionTitle).textStyle(.item, Palette.blue).frame(maxWidth: .infinity, alignment: .leading)
                Symbol(.next, 18, Palette.blue)
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(minHeight: 52)
            .background(Palette.paper.opacity(0.84), in: .rect(cornerRadius: 16))
            .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(Palette.line) }
        }
        .buttonStyle(.press)
        .accessibilityElement(children: .combine)
    }

    private var related: some View {
        Suggestions(title: turn.relatedTitle) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) { pills }
                VStack(alignment: .leading, spacing: 8) { pills }
            }
        }
    }

    private var pills: some View {
        ForEach(turn.related, id: \.self) { question in
            Button { ask(question) } label: {
                Text(question)
                    .textStyle(.label)
                    .multilineTextAlignment(.leading)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .frame(minHeight: 44)
                    .background(Palette.wash, in: .rect(cornerRadius: 22))
            }
            .buttonStyle(.press)
        }
    }
}

/// 이번 달 자금 계획. 월급에서 저축에 배정한 금액과 남는 금액을 먼저 보여 주고, 항목은 펼쳐서 본다.
private struct PlanCard: View {
    let plan: PlanValues
    /// 계산에 넣지 않은 것.
    let limits: String
    /// 다른 화면을 열기 전에 부른다.
    let willOpen: () -> Void

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isOpen = false

    var body: some View {
        Panel {
            VStack(alignment: .leading, spacing: 12) {
                if let reserved = plan.reserved {
                    amount("적금·CMA에 배정한 금액", reserved, .heading, Palette.blue)
                    Rule()
                }
                amount(plan.leftTitle, plan.left, .amount, plan.isShort ? Palette.danger : Palette.ink)
                Note(limits)
                Button(model.book.goals.planLabel) {
                    willOpen()
                    router.openPlanGoal(model.book)
                }
                .buttonStyle(.primary)
                Button(isOpen ? "계산 근거 접기" : "계산 근거 보기") { isOpen.toggle() }
                    .buttonStyle(.secondary)
                if isOpen {
                    VStack(spacing: 0) {
                        ForEach(plan.rows) { row in
                            // 월급에서 뺀 금액에만 빼기 표시를 붙인다. 등록하지 않은 저축은 금액이 없다.
                            let isTaken = row.id != "salary" && row.price != "미등록"
                            ValueRow(title: row.title, value: isTaken ? "− \(row.price)" : row.price)
                        }
                    }
                }
                Button("공간에 계산 저장") {
                    willOpen()
                    router.sheet = .savePlan(.any)
                }
                .buttonStyle(.textAction)
            }
        }
    }

    private func amount(_ title: String, _ value: String, _ style: TypeStyle, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Note(title)
            Text(value).textStyle(style, color)
        }
        .accessibilityElement(children: .combine)
    }
}

/// 재결제 문의 초안. 요청하는 문장을 정중한 말로 바꿔 볼 수 있다.
private struct DraftCard: View {
    let draft: Conversation.Draft

    @State private var isPolished = false

    var body: some View {
        Panel(bottom: 8) {
            InquiryDraft(text: isPolished ? draft.polished : draft.original)
            Note(note).padding(.top, 16)
            Button(isPolished ? "원문 보기" : "문장 다듬기") {
                isPolished.toggle()
                AccessibilityNotification.Announcement(note).post()
            }
            .buttonStyle(.textAction)
        }
    }

    private var note: String {
        isPolished ? "서비스 이름과 날짜는 그대로 두고 요청 문장만 다듬었어요." : "요청 문장을 조금 더 정중하게 바꿀 수 있어요."
    }
}

/// 추천 질문 앞의 그림.
private struct AskSymbol: View {
    let mark: Conversation.Ask.Mark

    @ScaledMetric private var size: CGFloat = 21

    var body: some View {
        AskShape(mark: mark)
            .stroke(mark == .check || mark == .chart ? Palette.mint : Palette.blue, style: StrokeStyle(lineWidth: size * 1.9 / 24, lineCap: .round))
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

/// 안드로이드의 `AssistantScreen.kt`에서 그린 것과 같은 선. 24칸 눈금에 맞춰 적는다.
private struct AskShape: Shape {
    let mark: Conversation.Ask.Mark

    func path(in rect: CGRect) -> Path {
        let unit = rect.width / 24
        var path = Path()
        func line(_ points: (CGFloat, CGFloat)...) {
            path.addLines(points.map { CGPoint(x: rect.minX + $0.0 * unit, y: rect.minY + $0.1 * unit) })
        }
        func area(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat) -> CGRect {
            CGRect(x: rect.minX + x * unit, y: rect.minY + y * unit, width: width * unit, height: height * unit)
        }
        func box(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat) {
            path.addRoundedRect(in: area(x, y, width, height), cornerSize: CGSize(width: 2 * unit, height: 2 * unit))
        }
        switch mark {
        case .wallet:
            box(3, 6, 18, 14)
            line((5, 4), (17, 3))
            line((16, 13), (18, 13))
        case .calendar:
            box(3, 5, 18, 16)
            line((8, 3), (8, 7))
            line((16, 3), (16, 7))
            line((3, 10), (21, 10))
            // 선이 굵어 안까지 칠해진 점으로 보인다.
            path.addEllipse(in: area(8.35, 14.35, 1.3, 1.3))
        case .chart:
            line((3, 21), (21, 21))
            line((6, 16), (6, 13))
            line((12, 16), (12, 9))
            line((18, 16), (18, 4))
        case .check:
            path.addEllipse(in: area(3, 3, 18, 18))
            line((8, 12), (11, 15), (16, 9))
        case .guide:
            box(5, 3, 14, 18)
            line((9, 8), (15, 8))
            line((9, 12), (15, 12))
            line((9, 16), (12, 16))
        case .message:
            box(3, 5, 18, 14)
            line((4, 7), (12, 13), (20, 7))
        }
        return path
    }
}

extension PlanValues {
    fileprivate var leftTitle: String { isShort ? "월급을 초과한 금액" : "생활비를 빼기 전 남는 금액" }
}

extension Conversation.Turn {
    /// 답이 나왔을 때 소리로 알릴 말.
    fileprivate var spoken: String {
        let amounts = plan.map { plan in
            [plan.reserved.map { "적금·CMA에 배정한 금액 \($0)" }, "\(plan.leftTitle) \(plan.left)"].compactMap(\.self)
        } ?? []
        return ([title] + amounts + [detail]).joined(separator: ". ")
    }
}
