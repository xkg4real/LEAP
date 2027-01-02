import SwiftUI

/// 말풍선 아래에 같은 폭으로 붙는 카드의 바탕. 화이트 글래스 모드에서도 말풍선처럼 비치지 않는다.
struct ChatCard<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: 24)
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.paper, in: shape)
            .clipShape(shape)
            .overlay { ChatBorder(shape: shape) }
            .bubbleWidth()
    }
}

/// 대화의 카드에 쓰는 낮은 단추. 화면 아래에 붙는 큰 단추(`BlockStyle`)보다 한 단계 약하다.
struct ChatButtonStyle: ButtonStyle {
    enum Look { case filled, tonal, outlined, plain }

    let look: Look
    var side: CGFloat = 24

    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: 24, style: .circular)
        configuration.label
            .textStyle(.body, isEnabled ? text : Palette.muted, .semibold)
            .multilineTextAlignment(.center)
            .padding(.horizontal, side)
            .padding(.vertical, 8)
            .frame(minWidth: 48, minHeight: 48)
            .background {
                if look == .filled && isEnabled {
                    PrimarySurface(radius: 24, lift: false)
                } else if look == .filled || look == .tonal {
                    shape.fill(isEnabled ? Palette.mintWash : Palette.disabledFill)
                }
            }
            .overlay {
                if look == .outlined { ChatBorder(shape: shape, color: Palette.blue.opacity(isEnabled ? 0.5 : 0.2), strong: Palette.blue) }
            }
            .modifier(PressEffect(pressed: configuration.isPressed, kind: look == .plain ? .text : .button))
    }

    private var text: Color {
        switch look {
        case .filled: Palette.onBlue
        case .tonal: Palette.ink
        case .outlined, .plain: Palette.blue
        }
    }
}

/// 이름은 왼쪽, 값은 오른쪽에 놓는다. 한 줄에 들어가지 않으면 값이 아래로 내려간다.
struct ChatPair<Name: View, Value: View>: View {
    @ViewBuilder let name: Name
    @ViewBuilder let value: Value

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                name
                Spacer(minLength: 0)
                value
            }
            VStack(alignment: .leading, spacing: 2) {
                name
                value
            }
        }
    }
}

// MARK: 카드의 띠

/// 카드가 어디까지 왔는지 알리는 그림. 안드로이드의 `Mark`와 같다.
enum StatusSign { case wait, done, undone, none, failed }

/// 카드 맨 위에서 지금 어디까지 왔는지 말하는 띠.
struct CardBand: View {
    let sign: StatusSign
    let text: String

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let (fill, mark, ink) = tones
        HStack(spacing: 10) {
            StatusMark(sign: sign, color: mark, band: fill)
            Text(text)
                .textStyle(.label, ink, .bold)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background { fill.animation(reduceMotion ? nil : .chatBand, value: sign) }
    }

    /// 띠의 바탕, 그림, 글의 색.
    var tones: (fill: Color, mark: Color, ink: Color) {
        switch sign {
        case .wait: (Palette.sky, Palette.onSky, Palette.onSky)
        case .done: (Palette.mintWash, Palette.mint, Palette.mint)
        case .undone, .none: (Palette.wash, Palette.muted, Palette.ink)
        case .failed: (Palette.dangerWash, Palette.onDangerWash, Palette.onDangerWash)
        }
    }
}

/// 카드의 상태를 글과 함께 알리는 그림. 색을 보지 않아도 모양으로 구별된다. 끝나기 전에만 속이 빈 원이다.
private struct StatusMark: View {
    let sign: StatusSign
    let color: Color
    /// 채운 원 위의 선은 띠의 바탕과 같은 색으로 긋는다.
    let band: Color

    @ScaledMetric(relativeTo: .subheadline) private var size: CGFloat = 22

    var body: some View {
        let lines = StatusLines(sign: sign)
        let pen = StrokeStyle(lineWidth: size * 2.2 / 24, lineCap: .round, lineJoin: .round)
        ZStack {
            if sign == .wait {
                lines.stroke(color, style: pen)
            } else {
                Circle().fill(color).padding(size / 24)
                lines.stroke(band, style: pen)
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}

/// 안드로이드의 `Marks.kt`에서 그린 것과 같은 선. 24칸 눈금에 맞춰 적는다.
private struct StatusLines: Shape {
    let sign: StatusSign

    func path(in rect: CGRect) -> Path {
        let unit = rect.width / 24
        var path = Path()
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: rect.minX + x * unit, y: rect.minY + y * unit) }
        func line(_ points: (CGFloat, CGFloat)...) { path.addLines(points.map { point($0.0, $0.1) }) }
        switch sign {
        case .wait:
            path.addEllipse(in: rect.insetBy(dx: 2.5 * unit, dy: 2.5 * unit))
            line((12, 7), (12, 12.4), (15.4, 14.4))
        case .done:
            line((7.6, 12.4), (10.8, 15.6), (16.6, 9))
        case .undone:
            line((9.6, 6.6), (6.6, 9.6), (9.6, 12.6))
            line((6.8, 9.6), (13.6, 9.6))
            path.addCurve(to: point(13.6, 16.8), control1: point(18.4, 9.6), control2: point(18.4, 16.8))
            path.addLine(to: point(9.6, 16.8))
        case .none:
            line((7.6, 12), (16.4, 12))
        case .failed:
            line((12, 6.8), (12, 13))
            // 끝이 둥근 짧은 선이라 점으로 보인다.
            line((12, 17), (12, 17.01))
        }
        return path
    }
}

// MARK: 확인 카드

/// 저장할 내용을 모두 보여 주고 한 번 확인받는다. 저장한 뒤에는 같은 자리에서 되돌릴 수 있고, 되돌리면 내용에 취소선을 긋는다.
struct RecordCardView: View {
    /// 되돌리거나 거절한 내용도 밝은 카드에서 4.5:1 이상으로 읽혀야 한다.
    static let fadedOpacity = 0.92

    let turn: Conversation.Turn
    let record: Conversation.RecordCard
    /// 같은 대화가 다른 탭에도 열려 있을 수 있어 보고 있는 화면에서만 떨린다.
    let isVisible: Bool
    let again: @MainActor () -> Void

    @Environment(Conversation.self) private var conversation
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorSchemeContrast) private var contrast
    /// 취소선을 그은 정도.
    @State private var strike: Double

    init(turn: Conversation.Turn, record: Conversation.RecordCard, isVisible: Bool, again: @escaping @MainActor () -> Void) {
        self.turn = turn
        self.record = record
        self.isVisible = isVisible
        self.again = again
        _strike = State(initialValue: record.state == .undone ? 1 : 0)
    }

    var body: some View {
        // 글자만 있는 단추는 제 아래쪽 빈칸이 있어 덜 띄운다.
        let isAsking = record.state == .saving || record.state == .waiting && !turn.isStale
        ChatCard {
            CardBand(sign: sign, text: record.status)
            VStack(alignment: .leading, spacing: 12) {
                ForEach(record.items) { item in
                    if item.id > 0 { Rule() }
                    entry(item)
                }
                actions.transition(.identity)
            }
            .padding([.horizontal, .top], 16)
            .padding(.bottom, isAsking ? 8 : 16)
        }
        .onChange(of: record.state) { _, state in
            if state == .undone { withAnimation(reduceMotion ? nil : .chatStrike) { strike = 1 } }
        }
        .sensoryFeedback(.success, trigger: record.state) { _, state in isVisible && (state == .saved || state == .undone) }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("record-card")
    }

    private var sign: StatusSign {
        switch record.state {
        case .waiting, .saving: .wait
        case .saved: .done
        case .undone: .undone
        case .declined, .replaced: .none
        case .failed: .failed
        }
    }

    private func entry(_ item: Conversation.RecordCard.Item) -> some View {
        let isFaded = [.undone, .declined, .replaced].contains(record.state)
        let dim = Palette.muted.opacity(isFaded && contrast != .increased ? Self.fadedOpacity : 1)
        let strong = isFaded ? dim : Palette.ink
        return VStack(alignment: .leading, spacing: 6) {
            Struck(text: item.title, line: strike).textStyle(.item, strong)
            ForEach(item.rows) { row in
                ChatPair {
                    Struck(text: row.title, line: strike).textStyle(.label, dim, .regular)
                } value: {
                    Struck(text: row.value, line: strike).textStyle(.label, strong)
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement()
        .accessibilityLabel(item.spoken.joined(separator: ", "))
        .accessibilityValue(record.state == .undone ? ChatText.undone : "")
    }

    @ViewBuilder
    private var actions: some View {
        let isBusy = conversation.isWaiting || conversation.isSaving
        switch record.state {
        case .waiting where turn.isStale:
            reason(ChatText.cardMoved, Palette.muted)
            Button("다시 읽기", action: again).buttonStyle(ChatButtonStyle(look: .tonal)).disabled(isBusy)
        case .waiting, .saving:
            // 저장하는 동안에도 단추를 그 자리에 두어 카드가 줄었다 늘지 않게 한다.
            VStack(spacing: 0) {
                Button {
                    Task { await conversation.record(turn.id, model, reminds: reminders.isOn(model)) }
                } label: {
                    Text(record.confirmTitle).frame(maxWidth: .infinity)
                }
                .buttonStyle(ChatButtonStyle(look: .filled))
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 0) {
                        decline
                        Spacer(minLength: 0)
                        fix
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        decline
                        fix
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(ChatButtonStyle(look: .plain, side: 12))
            }
            .disabled(isBusy)
        case .saved:
            if let problem = record.problem { reason(problem, Palette.muted) }
            if record.canUndo {
                Button("되돌리기") { Task { await conversation.undo(turn.id, model) } }
                    .buttonStyle(ChatButtonStyle(look: .outlined))
                    .disabled(isBusy)
            }
        case .failed:
            reason(record.problem ?? "", Palette.danger)
            Button("다시 읽기", action: again).buttonStyle(ChatButtonStyle(look: .tonal)).disabled(isBusy)
        case .undone, .declined, .replaced:
            EmptyView()
        }
    }

    private func reason(_ text: String, _ color: Color) -> some View { Text(text).textStyle(.label, color, .regular) }

    private var decline: some View { Button("안 할래요") { conversation.decline(turn.id) } }

    @ViewBuilder
    private var fix: some View {
        if let form = record.form { Button("화면에서 고치기") { router.sheet = .spoken(form, turn: turn.id) } }
    }
}

/// 취소선을 왼쪽에서 오른쪽으로 긋는 글. `line`은 그은 정도다. 카드가 한꺼번에 읽어 주므로 화면 읽기에서는 건너뛴다.
private struct Struck: View {
    let text: String
    let line: Double

    var body: some View {
        ZStack(alignment: .topLeading) {
            Text(text).strikethrough().clipShape(Side(line: line, isRest: false))
            Text(text).clipShape(Side(line: line, isRest: true))
        }
    }
}

/// 왼쪽부터 `line`만큼의 자리나 그 나머지.
private struct Side: Shape {
    var line: Double
    let isRest: Bool

    var animatableData: Double {
        get { line }
        set { line = newValue }
    }

    func path(in rect: CGRect) -> Path {
        let width = rect.width * line
        return Path(CGRect(
            x: isRest ? rect.minX + width : rect.minX, y: rect.minY, width: isRest ? rect.width - width : width, height: rect.height
        ))
    }
}

// MARK: 자금 계획과 초안

/// 이번 달 자금 계획. 월급에서 저축에 배정한 금액과 남는 금액을 먼저 보여 주고, 항목은 펼쳐서 본다.
struct PlanCard: View {
    let plan: PlanValues
    /// 계산에 넣지 않은 것.
    let limits: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isOpen = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        ChatCard {
            VStack(alignment: .leading, spacing: 12) {
                if let reserved = plan.reserved {
                    amount("적금·CMA에 배정한 금액", reserved, .heading, Palette.blue)
                    Rule()
                }
                amount(plan.leftTitle, plan.left, .amount, plan.isShort ? Palette.danger : Palette.ink)
                Text(limits).textStyle(.label, Palette.muted, .regular)
                FlowLayout(spacing: 10) {
                    Button(model.book.goals.planLabel) { router.openPlanGoal(model.book) }
                        .buttonStyle(ChatButtonStyle(look: .filled, side: 16))
                    Button(isOpen ? "계산 근거 접기" : "계산 근거 보기") { isOpen.toggle() }
                        .buttonStyle(ChatButtonStyle(look: .tonal, side: 16))
                }
                if isOpen {
                    VStack(alignment: .leading, spacing: 12) { ForEach(plan.rows, content: row) }
                        .transition(still ? .identity : AnyTransition(Arriving(from: CGSize(width: 0, height: 8))))
                }
                Button("공간에 계산 저장") { router.sheet = .savePlan(.any) }.buttonStyle(ChatButtonStyle(look: .plain, side: 12))
            }
            .padding(16)
            .animation(still ? nil : Feel.height, value: isOpen)
        }
    }

    private func amount(_ title: String, _ value: String, _ style: TypeStyle, _ color: Color) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).textStyle(.body, Palette.muted)
            Text(value).textStyle(style, color)
        }
        .accessibilityElement(children: .combine)
    }

    private func row(_ row: NamedAmount) -> some View {
        // 월급에서 뺀 금액에만 빼기 표시를 붙인다. 등록하지 않은 저축은 금액이 없다.
        let isTaken = row.id != "salary" && row.price != "미등록"
        return ChatPair {
            Text(row.title).textStyle(.body, Palette.muted)
        } value: {
            Text(isTaken ? "− \(row.price)" : row.price).textStyle(.body, Palette.ink, .semibold)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .combine)
    }
}

/// 재결제 문의 초안. 요청하는 문장을 정중한 말로 바꿔 볼 수 있다.
struct DraftCard: View {
    let draft: Conversation.Draft

    @State private var isPolished = false

    var body: some View {
        ChatCard {
            VStack(alignment: .leading, spacing: 12) {
                InquiryDraft(text: isPolished ? draft.polished : draft.original)
                Text(note).textStyle(.caption, Palette.muted)
                Button(isPolished ? "원문 보기" : "문장 다듬기") {
                    isPolished.toggle()
                    AccessibilityNotification.Announcement(note).post()
                }
                .buttonStyle(ChatButtonStyle(look: .plain, side: 12))
            }
            .padding(16)
        }
    }

    private var note: String {
        isPolished ? "서비스 이름과 날짜는 그대로 두고 요청 문장만 다듬었어요." : "요청 문장을 조금 더 정중하게 바꿀 수 있어요."
    }
}

// MARK: 읽는 말

extension PlanValues {
    fileprivate var leftTitle: String { isShort ? "월급을 초과한 금액" : "생활비를 빼기 전 남는 금액" }
}

extension Conversation.RecordCard.Item {
    fileprivate var spoken: [String] { [title] + rows.map { "\($0.title) \($0.value)" } }
}

extension Conversation.Turn {
    /// 카드의 띠와 까닭. 바뀌면 소리로도 알린다.
    var cardStatus: String? {
        if let cancel { return [cancel.status, cancel.problem].compactMap(\.self).joined(separator: ". ") }
        guard let record else { return nil }
        if record.state == .waiting, isStale { return ChatText.cardMoved }
        return [record.status, record.problem].compactMap(\.self).joined(separator: ". ")
    }

    /// 답이 나왔을 때 소리로 알릴 말.
    var spoken: String {
        let amounts = plan.map { plan in
            [plan.reserved.map { "적금·CMA에 배정한 금액 \($0)" }, "\(plan.leftTitle) \(plan.left)"].compactMap(\.self)
        } ?? []
        // 저장하기 전에 무엇을 적는지 모두 들을 수 있게 한다. 해지 카드는 묻는 말까지만 읽는다.
        let card = record?.items.flatMap(\.spoken) ?? [cancel?.status].compactMap(\.self)
        return ([title] + amounts + [detail] + card).filter { !$0.isEmpty }.joined(separator: ". ")
    }
}
