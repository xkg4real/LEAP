import SwiftUI
import UniformTypeIdentifiers

// MARK: 화면과 카드

/// 카드를 세로로 쌓는 화면.
struct Page<Content: View>: View {
    var isQuiet = false
    /// 화면 옆 여백. 비우면 카드가 있는 화면은 좁게, 없는 화면은 넓게 둔다.
    var side: CGFloat?
    /// 화면의 위 여백.
    var top: CGFloat = 6
    var rises = true
    @ViewBuilder let content: Content

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) { content }
                    .padding(.horizontal, side ?? (isQuiet ? 20 : 12))
                    .padding(.top, top)
                    .padding(.bottom, 24)
                    .frame(maxWidth: 600)
                    .frame(maxWidth: .infinity)
                    .environment(\.scroller, proxy)
                    .environment(\.isOnPaper, isQuiet)
                    .modifier(PageMotion(enabled: rises))
            }
        }
        .background { Backdrop(isQuiet: isQuiet) }
        .safeAreaInset(edge: .bottom, spacing: 0) { SnackBar() }
    }
}

/// 방금 한 일을 알리는 말. 탭 막대와 아래에 붙인 단추 위에 잠깐 떠 있다.
struct SnackBar: View {
    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.isInSheet) private var isInSheet

    var body: some View {
        ZStack {
            // 입력 화면이 떠 있으면 닫힌 뒤에 뒤의 화면이 보여 준다.
            if let snack = router.snack, router.sheet == nil || isInSheet {
                SnackPill(snack: snack)
                    .id(snack.id)
                    .transition(reduceMotion ? .opacity : .offset(y: 48).combined(with: .opacity))
            }
        }
        .frame(maxWidth: .infinity)
        .animation(reduceMotion ? nil : router.snack == nil ? Feel.rapid : Feel.quick, value: router.snack?.id)
    }
}

/// 알약 하나. 짙은 바탕이라 유리 카드 위에서도 글자가 또렷하다. 아래로 밀면 치워진다.
private struct SnackPill: View {
    let snack: Snack

    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var pulled: CGFloat = 0

    var body: some View {
        // 아주 큰 글자에서는 단추를 아래로 내려 글이 좁은 자리에서 꺾이지 않게 한다.
        let row = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .trailing, spacing: 0)) : AnyLayout(HStackLayout(spacing: 0))
        row {
            HStack(spacing: 10) {
                if snack.isDone { DoneMark() }
                Text(snack.text).textStyle(.label, Palette.paper, .regular)
            }
            .padding(.vertical, 14)
            if let undo = snack.undo {
                Button("되돌리기") {
                    router.dismiss(snack)
                    Task { if let problem = await undo() { router.say(problem) } }
                }
                .buttonStyle(TextActionStyle(color: Palette.paper))
                .padding(.horizontal, 12)
            }
        }
        .padding(.leading, 20)
        .padding(.trailing, snack.undo == nil ? 20 : 8)
        .frame(minHeight: 52)
        .background(Palette.ink, in: .rect(cornerRadius: 26))
        .shadow(color: .black.opacity(0.2), radius: 6, y: 3)
        .offset(y: pulled)
        .gesture(
            DragGesture()
                .onChanged { pulled = max($0.translation.height, 0) }
                .onEnded {
                    if $0.translation.height > 20 || $0.velocity.height > 600 { router.dismiss(snack) } else {
                        withAnimation(reduceMotion ? nil : Feel.quick) { pulled = 0 }
                    }
                }
        )
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .frame(maxWidth: 600)
    }
}

/// 잘 끝난 일에만 붙는다. 알약이 또렷해지면 초록 원이 튀어나오고, 조금 뒤에 체크가 그려진다.
private struct DoneMark: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @ScaledMetric(relativeTo: .subheadline) private var size: CGFloat = 22
    @State private var isShown = false

    /// 네 화면 모드의 알약 위에서 모두 3:1을 넘는 초록.
    private static let green = Color(argb: 0xFF00_917A)

    var body: some View {
        Circle()
            .fill(Self.green)
            .overlay {
                CheckLine(size: size, color: .white, drawn: isShown ? 1 : 0)
                    .animation(reduceMotion ? nil : Feel.settle(0.18).delay(0.18), value: isShown)
            }
            .frame(width: size, height: size)
            .scaleEffect(isShown ? 1 : 0)
            .animation(reduceMotion ? nil : Feel.bounce.delay(0.1), value: isShown)
            .onAppear { isShown = true }
            .accessibilityHidden(true)
    }
}

extension EnvironmentValues {
    /// 화면을 원하는 곳으로 밀 때 쓴다. 적는 입력란과 처음 안내가 말하는 단추를 보이게 한다.
    @Entry var scroller: ScrollViewProxy?
    /// 정기지출을 추가하는 시트에서 이어 보는 화면. 방금 한 일을 뒤의 화면이 아니라 여기서 알리고, 저장하면 한 단계만 돌아간다.
    @Entry var isInSheet = false
    /// 이 입력 화면을 연 대화의 카드. 저장하거나 지우면 그 내용을 카드가 이어받는다.
    @Entry var chatTurn: Int?
}

extension DynamicTypeSize {
    /// 달력처럼 카드의 가장자리까지 쓰는 곳도 같은 여백을 뺀다.
    var panelInset: CGFloat { isAccessibilitySize ? 16 : 20 }
}

struct Panel<Content: View>: View {
    var top: CGFloat = 20
    var bottom: CGFloat = 12
    var rises = true
    @ViewBuilder let content: Content
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, typeSize.panelInset)
            .padding(.top, top)
            .padding(.bottom, bottom)
            .background { CardSurface() }
            .modifier(RisingCard(enabled: rises))
    }
}

/// 양 끝에 놓는 두 부분. 아주 큰 글자에서는 위아래로 놓아 앞의 글이 좁아지지 않게 한다.
struct SplitRow<Leading: View, Trailing: View>: View {
    @ViewBuilder let leading: Leading
    @ViewBuilder let trailing: Trailing

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: 12))
        layout {
            leading.frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
    }
}

extension Set {
    /// 하나가 들어 있는지. 스위치처럼 켜고 끌 때 쓴다.
    subscript(has item: Element) -> Bool {
        get { contains(item) }
        set { if newValue { insert(item) } else { remove(item) } }
    }
}

struct Rule: View {
    var body: some View { Palette.line.frame(height: 1).accessibilityHidden(true) }
}

/// 한 줄에 놓다가 넘치면 다음 줄로 넘긴다.
struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let frames = frames(in: proposal.width ?? .infinity, subviews)
        return CGSize(width: frames.map(\.maxX).max() ?? 0, height: frames.map(\.maxY).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, frames(in: bounds.width, subviews)) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }

    private func frames(in width: CGFloat, _ subviews: Subviews) -> [CGRect] {
        var frames: [CGRect] = []
        for view in subviews {
            // 한 줄보다 긴 말은 그 안에서 줄을 바꾼다.
            let size = view.sizeThatFits(ProposedViewSize(width: width, height: nil))
            var origin = frames.last.map { CGPoint(x: $0.maxX + spacing, y: $0.minY) } ?? .zero
            // 잰 폭 그대로 놓을 때 반올림 때문에 줄이 바뀌지 않게 반 점을 봐준다.
            if origin.x > 0, origin.x + size.width > width + 0.5 { origin = CGPoint(x: 0, y: (frames.map(\.maxY).max() ?? 0) + spacing) }
            frames.append(CGRect(origin: origin, size: size))
        }
        return frames
    }
}

/// 화면의 큰 제목.
struct PageTitle: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .textStyle(.title)
            .accessibilityAddTraits(.isHeader)
            .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// 제목 아래와 카드 안의 설명.
struct Note: View {
    let text: String
    var color: Color?

    init(_ text: String, _ color: Color? = nil) {
        self.text = text
        self.color = color
    }

    var body: some View { Text(text.unbroken).textStyle(.note, color ?? Palette.muted).accessibilityLabel(text) }
}

extension View {
    /// 화면 위쪽 가운데의 이름. 시스템 글꼴 대신 앱의 글꼴로 적는다. 예시를 보는 동안에는 오른쪽에 "예시"를 붙인다.
    func barTitle(_ title: String) -> some View { modifier(BarTitle(title: title, actions: nil)) }

    /// 카드가 놓이는 화면의 제목 줄. 카드가 없는 화면의 제목과 왼쪽 끝이 같다.
    func titleLine() -> some View { frame(maxWidth: .infinity, minHeight: 48, alignment: .leading).padding(.horizontal, 12).padding(.top, 2) }

    /// 공간과 목표의 하위 화면. 이름과 함께 종을, `asks`면 LEAP AI로 가는 단추도 둔다.
    func spaceBar(_ title: String, asks: Bool = false) -> some View { modifier(BarTitle(title: title, actions: BarActions(asks: asks))) }

    /// 탭의 첫 화면에는 화면 이름 대신 앱의 이름을 둔다. 오른쪽에는 종을, `asks`면 LEAP AI로 가는 단추도 둔다.
    func brandBar(asks: Bool = false) -> some View {
        navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { BrandTitle() }
                    .sharedBackgroundVisibility(.hidden)
                BarActions(asks: asks)
            }
    }
}

private struct BarTitle: ViewModifier {
    let title: String
    let actions: BarActions?

    @Environment(LedgerModel.self) private var model

    func body(content: Content) -> some View {
        content
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Text(title)
                        .textStyle(.item)
                        .lineLimit(1)
                        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                        .accessibilityAddTraits(.isHeader)
                }
                if let actions {
                    actions
                } else if model.isExample {
                    ToolbarItem(placement: .topBarTrailing) { ExampleTag(text: "예시") }
                        .sharedBackgroundVisibility(.hidden)
                }
            }
    }
}

/// 위쪽 막대의 오른쪽 단추. 예시를 보는 동안에는 LEAP AI 대신 예시의 날짜를 보여 준다.
struct BarActions: ToolbarContent {
    let asks: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders

    var body: some ToolbarContent {
        // 빈 항목을 남기면 종 옆에 빈 유리 단추가 보인다.
        if model.isExample {
            ToolbarItem(placement: .topBarTrailing) {
                Button { router.open(.scenarios) } label: { ExampleTag(text: "12.20 · 예시", opens: true) }
                    .accessibilityHint("체험 시나리오를 골라요")
            }
        } else if asks {
            ToolbarItem(placement: .topBarTrailing) {
                Button { router.open(.assistant) } label: {
                    HStack(spacing: 5) {
                        Symbol(.chat, 19, Palette.blue)
                        Text("AI에게 묻기").textStyle(.caption, Palette.blue)
                    }
                    .dynamicTypeSize(...DynamicTypeSize.xLarge)
                }
            }
        }
        ToolbarSpacer(.fixed, placement: .topBarTrailing)
        ToolbarItem(placement: .topBarTrailing) {
            let isNew = model.book.hasReminder && reminders.isOn(model)
            Button { router.open(.notices) } label: {
                Symbol(.bell, 22)
                    .overlay(alignment: .topTrailing) {
                        if isNew {
                            Circle()
                                .fill(Palette.danger)
                                .frame(width: 9, height: 9)
                                .overlay { Circle().strokeBorder(Palette.base) }
                        }
                    }
            }
            .accessibilityLabel("알림")
            .accessibilityValue(isNew ? "새 알림 있음" : "")
        }
    }
}

private struct ExampleTag: View {
    let text: String
    /// 누르면 다른 예시를 고를 수 있다.
    var opens = false

    var body: some View {
        HStack(spacing: 3) {
            Text(text).textStyle(.caption, Palette.muted)
            if opens { Symbol(.down, 14, Palette.muted) }
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
        .lineLimit(1)
        .fixedSize()
    }
}

// MARK: 단추

/// 화면의 주된 행동과 그다음 행동.
struct BlockStyle: ButtonStyle {
    let isPrimary: Bool

    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        let text = isPrimary ? Palette.onBlue : Palette.ink
        configuration.label
            .textStyle(.item, isEnabled ? text : Palette.muted)
            .multilineTextAlignment(.center)
            .lineLimit(nil)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background {
                if !isEnabled {
                    RoundedRectangle(cornerRadius: 28, style: .circular).fill(Palette.disabledFill)
                } else if isPrimary {
                    PrimarySurface()
                } else {
                    SecondarySurface()
                }
            }
            .modifier(PressEffect(pressed: configuration.isPressed, kind: .button))
    }
}

/// 바탕이 없는 글자 단추.
struct TextActionStyle: ButtonStyle {
    var color = Palette.blue

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .textStyle(.label, color)
            .lineLimit(nil)
            .fixedSize(horizontal: false, vertical: true)
            .frame(minWidth: 48, minHeight: 48)
            .modifier(PressEffect(pressed: configuration.isPressed, kind: .text))
    }
}

/// 낮은 알약 아래위로 5pt씩 더 눌린다. 여러 줄이 되어도 글이 위아래에 붙지 않는다.
struct SoftActionStyle: ButtonStyle {
    var isDanger = false
    @Environment(\.isEnabled) private var isEnabled

    func makeBody(configuration: Configuration) -> some View {
        let color = isDanger ? Palette.danger : Palette.blue
        configuration.label
            .textStyle(.label, isEnabled ? Palette.softText(color) : Palette.muted)
            .multilineTextAlignment(.center)
            .lineLimit(nil)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .background {
                if isEnabled { SoftSurface(color: color) }
                else { RoundedRectangle(cornerRadius: 24).fill(Palette.disabledFill) }
            }
            .padding(.vertical, 5)
            .frame(minWidth: 48, minHeight: 48)
            .modifier(PressEffect(pressed: configuration.isPressed, kind: .text))
    }
}

extension ButtonStyle where Self == BlockStyle {
    static var primary: BlockStyle { BlockStyle(isPrimary: true) }
    static var secondary: BlockStyle { BlockStyle(isPrimary: false) }
}

extension ButtonStyle where Self == TextActionStyle {
    static var textAction: TextActionStyle { TextActionStyle() }
}

extension ButtonStyle where Self == SoftActionStyle {
    static var editAction: SoftActionStyle { SoftActionStyle() }
    static var dangerAction: SoftActionStyle { SoftActionStyle(isDanger: true) }
}

// MARK: 행

/// 색 타일, 이름과 설명, 금액을 놓는 행. 아주 큰 글자에서는 타일을 빼고 위아래로 놓아 잘리지 않게 한다.
struct LineItem: View {
    enum Ending: Equatable {
        case none, arrow
        /// 값을 색 바탕에 넣어 누를 수 있음을 알린다.
        case pill(Color)
    }

    /// 날짜 순서로 놓은 행을 잇는 세로선과 날짜.
    struct Stop: Equatable {
        let day: String
        var isPast = false
        var isFirst = false
        var isLast = false
    }

    let title: String
    var note: String?
    var value: String?
    var mark: String?
    var ending = Ending.arrow
    var stop: Stop?
    /// 상태를 알리는 금액의 색. 상태는 글로도 적는다.
    var tint: Color?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let isLarge = typeSize.isAccessibilitySize
        let length = value?.count ?? 0
        // 글자를 키우면 통화를 둘 이상 적은 값이 이름의 자리를 다 차지한다.
        let isStacked = isLarge || title.count + length > 24 || typeSize > .large && length > 12
        // 설명이 길면 누를 말을 이름 옆에 두고 설명은 아래를 넓게 쓴다. 나란히 두면 좁은 칸에서 여러 줄로 접힌다.
        let isWordy = value != nil && isAction && !isStacked && (note?.count ?? 0) > 26
        let isBeside = value != nil && !isAction && !isStacked
        HStack(alignment: isWordy ? .top : .center, spacing: 0) {
            if let stop, !isLarge { StopMark(stop: stop).padding(.trailing, 8) }
            if let mark, !isLarge {
                Mark(name: mark, size: stop == nil ? 42 : 38)
                    .padding(.top, isWordy ? 9 : 0)
                    .padding(.trailing, stop == nil ? 12 : 9)
            }
            VStack(alignment: .leading, spacing: 2) {
                // 금액을 이름과 같은 줄에 두면 아래의 설명이 금액 밑까지 넓게 쓰인다.
                HStack(alignment: isWordy ? .center : .firstTextBaseline, spacing: 0) {
                    Text(title).textStyle(.item).frame(maxWidth: .infinity, alignment: .leading)
                    if isWordy { pill }
                    if let value, isBeside {
                        Text(value).textStyle(.item, valueColor).lineLimit(1).fixedSize().padding(.leading, 8)
                        // 그림에는 기준선이 없으므로 글자의 가운데에 오게 내린다.
                        if ending == .arrow { arrow.alignmentGuide(.firstTextBaseline) { $0.height * 0.85 } }
                    }
                }
                let caption = [isLarge ? stop?.day : nil, note].compactMap(\.self).filter { !$0.isEmpty }
                if !caption.isEmpty { Text(caption.joined(separator: " · ")).textStyle(.note, Palette.muted) }
                if let value, isStacked { Text(value).textStyle(.label, valueColor) }
            }
            .multilineTextAlignment(.leading)
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity, minHeight: 68, alignment: .leading)
            if isAction, !isStacked, !isWordy { pill }
            if ending == .arrow, !isBeside { arrow }
        }
        // 날짜를 잇는 선이 행의 높이를 채우게 한다.
        .fixedSize(horizontal: false, vertical: true)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    /// 이 줄을 누르면 하게 될 일. 줄 전체가 눌리므로 단추로 따로 읽히지 않게 글자로만 둔다.
    @ViewBuilder
    private var pill: some View {
        if let value {
            Text(value)
                .textStyle(.label, Palette.softText(valueColor))
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 15)
                .padding(.vertical, 8)
                .background { SoftSurface(color: valueColor) }
                .padding(.leading, 12)
        }
    }

    private var arrow: some View { Symbol(.next, 17, Palette.muted).padding(.leading, 6) }

    private var isAction: Bool { if case .pill = ending { true } else { false } }

    private var valueColor: Color {
        if case .pill(let color) = ending { color } else { tint ?? Palette.ink }
    }
}

private struct StopMark: View {
    let stop: LineItem.Stop

    var body: some View {
        ZStack {
            VStack(spacing: 0) {
                Palette.line.opacity(stop.isFirst ? 0 : 1)
                Palette.line.opacity(stop.isLast ? 0 : 1)
            }
            .frame(width: 2)
            Text(stop.day)
                .textStyle(.caption, stop.isPast ? Palette.muted : Palette.blue)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.vertical, 7)
                .frame(maxWidth: .infinity)
                .background(stop.isPast ? Palette.wash : Palette.sky, in: .rect(cornerRadius: 12))
        }
        .frame(width: 38)
    }
}

/// 이름과 값만 나란히 놓는 줄. 자리가 모자라면 위아래로 놓는다.
struct ValueRow: View {
    let title: String
    let value: String
    var isStrong = false

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                name
                Spacer(minLength: 0)
                amount
            }
            VStack(alignment: .leading, spacing: 2) {
                name
                amount
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.vertical, 5)
        .accessibilityElement(children: .combine)
    }

    private var name: some View { Text(title).textStyle(isStrong ? .label : .note, isStrong ? Palette.ink : Palette.muted) }
    private var amount: some View { Text(value).textStyle(.label) }
}

struct SwitchRow: View {
    let title: String
    var note: String?
    @Binding var isOn: Bool

    var body: some View {
        Toggle(isOn: $isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).textStyle(.item)
                if let note { Text(note).textStyle(.note, Palette.muted) }
            }
        }
        .tint(Palette.blue)
        .padding(.vertical, 10)
        .frame(minHeight: 64)
    }
}

/// 여럿 가운데 하나만 고르는 줄. 고른 줄에만 체크를 두고, 나머지는 자리만 남겨 글의 줄바꿈이 달라지지 않게 한다.
struct RadioRow: View {
    let title: String
    var note: String?
    let isSelected: Bool
    let select: @MainActor () -> Void

    var body: some View {
        Button(action: select) {
            HStack(spacing: 16) {
                ChoiceText(title: title, note: note)
                CheckMark(isOn: isSelected).opacity(isSelected ? 1 : 0)
            }
        }
        .buttonStyle(.press)
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

/// 여러 개를 함께 고를 수 있는 줄.
struct TickRow: View {
    let title: String
    var note: String?
    @Binding var isOn: Bool

    var body: some View {
        Button { isOn.toggle() } label: {
            HStack(spacing: 12) {
                ChoiceText(title: title, note: note)
                Image(systemName: isOn ? "checkmark.square.fill" : "square")
                    .font(.title2)
                    .foregroundStyle(isOn ? Palette.blue : Palette.muted)
                    .accessibilityHidden(true)
            }
        }
        .buttonStyle(.press)
        .accessibilityAddTraits(isOn ? [.isToggle, .isSelected] : .isToggle)
    }
}

private struct ChoiceText: View {
    let title: String
    let note: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).textStyle(.item)
            if let note { Text(note).textStyle(.note, Palette.muted) }
        }
        .multilineTextAlignment(.leading)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
    }
}

// MARK: 입력

/// 적는 동안 입력란을 자판 위로 올린다.
private struct FocusScroll: ViewModifier {
    let isFocused: Bool

    @Environment(\.scroller) private var scroller
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var id = UUID()

    func body(content: Content) -> some View {
        content
            .id(id)
            .task(id: isFocused) {
                // 시스템은 글자만 보이게 밀어서 테두리와 아래 안내가 저장 단추에 가린다. 자판이 다 올라온 뒤에 맞춘다.
                guard isFocused, (try? await Task.sleep(for: .milliseconds(400))) != nil else { return }
                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { scroller?.scrollTo(id, anchor: .center) }
            }
    }
}

extension View {
    func scrollsIntoView(_ isFocused: Bool) -> some View { modifier(FocusScroll(isFocused: isFocused)) }

    /// 화면 아래에 붙여 두는 주된 행동.
    func bottomAction(on color: Color = Palette.base, @ViewBuilder _ action: () -> some View) -> some View {
        safeAreaInset(edge: .bottom, spacing: 0) { BottomBar(color: color, action: action) }
    }
}

/// 아래에 붙인 단추의 자리. 단추가 없을 때도 있는 화면은 `bottomAction` 대신 이것을 조건 안에 두어 자리까지 비운다.
struct BottomBar<Action: View>: View {
    /// 화면의 바탕과 같은 색.
    var color = Palette.base
    @ViewBuilder let action: Action

    var body: some View {
        action
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .frame(maxWidth: 600)
            .frame(maxWidth: .infinity)
            .background { BottomFade(color: color) }
    }
}

/// 아래에 붙인 단추 밑으로 글이 비치지 않게 가린다.
struct BottomFade: View {
    var color = Palette.base

    var body: some View {
        VStack(spacing: 0) {
            LinearGradient(colors: [color.opacity(0), color], startPoint: .top, endPoint: .bottom).frame(height: 12)
            color
        }
        .padding(.top, -12)
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

// MARK: 확인과 알림

/// 되돌릴 수 없으므로 지우기 전에 한 번 묻는다.
struct DeleteButton: View {
    let title: String
    let question: String
    let message: String
    let delete: @MainActor () async -> String?
    let done: () -> Void

    @Environment(LedgerModel.self) private var model
    @Environment(Conversation.self) private var conversation
    @Environment(\.chatTurn) private var chatTurn
    @State private var isAsking = false
    @State private var problem: String?

    var body: some View {
        Button(title) { isAsking = true }
            .buttonStyle(.dangerAction)
            .alert(question, isPresented: $isAsking) {
                Button("삭제", role: .destructive) {
                    Task {
                        problem = await conversation.keeping(chatTurn, model, delete)
                        if problem == nil { done() }
                    }
                }
                Button("취소", role: .cancel) {}
            } message: {
                Text(message)
            }
            .problemAlert($problem)
    }
}

/// 구독 이름과 날짜가 든 문구를 복사한다. 이 아이폰의 클립보드에만 두고 10분 뒤에 지운다.
@MainActor
func copyBriefly(_ text: String) {
    UIPasteboard.general.setItems(
        [[UTType.utf8PlainText.identifier: text]], options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(600)]
    )
}

/// 문의 초안.
struct InquiryDraft: View {
    let text: String

    @State private var isCopied = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            // 골라서 복사하면 10분 뒤에 지워지지 않으므로 아래의 단추로만 복사하게 한다.
            Text(text.unbroken).textStyle(.body).accessibilityLabel(text)
            Text("복사한 문구는 이 아이폰의 클립보드에만 두고 10분 뒤에 지워요. 자동으로 보내지 않으니 내용을 확인하고 직접 보내 주세요.")
                .textStyle(.note, Palette.muted)
            Button(isCopied ? "복사했어요" : "문구 복사하기") {
                copyBriefly(text)
                isCopied = true
                AccessibilityNotification.Announcement("문의 문구를 복사했어요.").post()
            }
            .buttonStyle(.primary)
            .sensoryFeedback(.success, trigger: isCopied) { _, copied in copied }
        }
        .onChange(of: text) { isCopied = false }
    }
}

/// 기록이 없거나 열 수 없을 때 할 말과 할 일.
struct EmptyPanel<Action: View>: View {
    let title: String
    let note: String
    @ViewBuilder let action: Action

    var body: some View {
        Panel(bottom: 20) {
            VStack(alignment: .leading, spacing: 8) {
                Text(title)
                    .textStyle(.section)
                    .accessibilityAddTraits(.isHeader)
                Text(note).textStyle(.note, Palette.muted)
                action.padding(.top, 6)
            }
        }
    }
}

/// 화면을 여는 사이에 지워진 기록. 말을 넘기지 않으면 해지 기록에 쓰는 말이다.
struct MissingRecord: View {
    var title = "기록을 찾을 수 없어요"
    var action = "이전 화면으로 돌아가기"

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Page(isQuiet: true) {
            PageTitle(title)
            Button(action) { dismiss() }.buttonStyle(.secondary).padding(.top, 4)
        }
    }
}

extension View {
    func problemAlert(_ problem: Binding<String?>) -> some View {
        alert(
            "저장하지 못했어요",
            isPresented: Binding { problem.wrappedValue != nil } set: { if !$0 { problem.wrappedValue = nil } }
        ) {
            Button("확인", role: .cancel) {}
        } message: {
            Text(problem.wrappedValue ?? "")
        }
    }
}
