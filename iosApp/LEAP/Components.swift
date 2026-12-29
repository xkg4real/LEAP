import SwiftUI
import UniformTypeIdentifiers

// MARK: 화면과 카드

/// 카드를 세로로 쌓는 화면.
struct Page<Content: View>: View {
    var isQuiet = false
    /// 화면 옆 여백. 비우면 카드가 있는 화면은 좁게, 없는 화면은 넓게 둔다.
    var side: CGFloat?
    @ViewBuilder let content: Content

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) { content }
                    .padding(.horizontal, side ?? (isQuiet ? 20 : 12))
                    .padding(.top, 6)
                    .padding(.bottom, 24)
                    .frame(maxWidth: 600)
                    .frame(maxWidth: .infinity)
                    .environment(\.scroller, proxy)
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
        .animation(.spring(response: 0.22, dampingFraction: router.snack == nil ? 0.87 : 0.97), value: router.snack?.id)
    }
}

/// 알약 하나. 짙은 바탕이라 유리 카드 위에서도 글자가 또렷하다. 아래로 밀면 치워진다.
private struct SnackPill: View {
    let snack: Snack

    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize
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
                        withAnimation(.spring(response: 0.22, dampingFraction: 0.97)) { pulled = 0 }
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
                    .animation(reduceMotion ? nil : .timingCurve(0.2, 0.7, 0.2, 1, duration: 0.18).delay(0.18), value: isShown)
            }
            .frame(width: size, height: size)
            .scaleEffect(isShown ? 1 : 0)
            .animation(reduceMotion ? nil : .spring(response: 0.32, dampingFraction: 0.5).delay(0.1), value: isShown)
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

struct Panel<Content: View>: View {
    var top: CGFloat = 20
    var bottom: CGFloat = 12
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 20)
            .padding(.top, top)
            .padding(.bottom, bottom)
            .background { CardSurface() }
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

    var body: some View { Text(text).textStyle(.note, color ?? Palette.muted) }
}

extension View {
    /// 화면 위쪽 가운데의 이름. 시스템 글꼴 대신 앱의 글꼴로 적는다. 예시를 보는 동안에는 오른쪽에 "예시"를 붙인다.
    func barTitle(_ title: String) -> some View { modifier(BarTitle(title: title, actions: nil)) }

    /// 공간 탭의 하위 화면. 이름과 함께 종을, `asks`면 LEAP AI로 가는 단추도 둔다.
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
                Button { router.open(.scenarios) } label: { ExampleTag(text: "12.20 · 예시") }
                    .accessibilityHint("체험 시나리오를 골라요")
            }
        } else if asks {
            ToolbarItem(placement: .topBarTrailing) {
                Button { router.open(.assistant) } label: {
                    HStack(spacing: 5) {
                        Symbol(.chat, 18, Palette.blue)
                        Text("AI에게 묻기").textStyle(.note, Palette.blue)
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

    var body: some View {
        Text(text)
            .textStyle(.label, Palette.blue)
            .dynamicTypeSize(...DynamicTypeSize.xLarge)
            .lineLimit(1)
            .fixedSize()
    }
}

// MARK: 단추

/// 누르는 동안 살짝 작아진다. 동작 줄이기를 켰으면 흐려지기만 한다.
struct PressStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(.rect)
            .opacity(configuration.isPressed ? 0.7 : 1)
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.98 : 1)
            .animation(.easeOut(duration: 0.06), value: configuration.isPressed)
    }
}

/// 화면의 주된 행동과 그다음 행동.
struct BlockStyle: ButtonStyle {
    let isPrimary: Bool

    @Environment(\.isEnabled) private var isEnabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeBody(configuration: Configuration) -> some View {
        let text = isPrimary ? Palette.onBlue : Palette.ink
        let fill = isPrimary ? Palette.blue : Palette.wash
        configuration.label
            .textStyle(.item, isEnabled ? text : Palette.muted)
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20)
            .padding(.vertical, 8)
            .frame(maxWidth: .infinity, minHeight: 56)
            .background(isEnabled ? fill : Palette.wash, in: .rect(cornerRadius: 18))
            .opacity(configuration.isPressed ? 0.85 : 1)
            .scaleEffect(configuration.isPressed && !reduceMotion ? 0.98 : 1)
            .animation(.easeOut(duration: 0.06), value: configuration.isPressed)
    }
}

/// 바탕이 없는 글자 단추.
struct TextActionStyle: ButtonStyle {
    var color = Palette.blue

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .textStyle(.label, color)
            .frame(minWidth: 44, minHeight: 44)
            .contentShape(.rect)
            .opacity(configuration.isPressed ? 0.6 : 1)
    }
}

extension ButtonStyle where Self == PressStyle {
    static var press: PressStyle { PressStyle() }
}

extension ButtonStyle where Self == BlockStyle {
    static var primary: BlockStyle { BlockStyle(isPrimary: true) }
    static var secondary: BlockStyle { BlockStyle(isPrimary: false) }
}

extension ButtonStyle where Self == TextActionStyle {
    static var textAction: TextActionStyle { TextActionStyle() }
    static var dangerAction: TextActionStyle { TextActionStyle(color: Palette.danger) }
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
                .textStyle(.label, valueColor)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, 13)
                .padding(.vertical, 8)
                .background { if valueColor == Palette.blue { TintSurface() } else { RoundedRectangle(cornerRadius: 12).fill(valueColor.opacity(0.12)) } }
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

/// 여럿 가운데 하나만 고르는 줄.
struct RadioRow: View {
    let title: String
    var note: String?
    let isSelected: Bool
    let select: @MainActor () -> Void

    var body: some View {
        Button(action: select) {
            HStack(spacing: 12) {
                ChoiceText(title: title, note: note)
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .font(.title2)
                    .foregroundStyle(isSelected ? Palette.blue : Palette.muted)
                    .accessibilityHidden(true)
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
        VStack(alignment: .leading, spacing: 2) {
            Text(title).textStyle(.item)
            if let note { Text(note).textStyle(.note, Palette.muted) }
        }
        .multilineTextAlignment(.leading)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading)
    }
}

/// 여러 종류 가운데 하나를 고르는 단추 묶음.
struct ChoiceChips: View {
    let title: String
    let choices: [Choice]
    @Binding var selection: String

    @ScaledMetric(relativeTo: .subheadline) private var width: CGFloat = 96

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: min(width, 240)), spacing: 6)], spacing: 6) {
            ForEach(choices) { choice in
                let isSelected = choice.id == selection
                Button { selection = choice.id } label: {
                    Text(choice.title)
                        .textStyle(.label, isSelected ? Palette.onBlue : Palette.ink)
                        .padding(.horizontal, 8)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(isSelected ? Palette.blue : Palette.wash, in: .rect(cornerRadius: 16))
                }
                .buttonStyle(.press)
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(title)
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
}

/// 이름이 안에 적힌 둥근 입력란. 고칠 것이 있으면 안내 대신 그 까닭을 아래에 보여 준다.
struct EntryField: View {
    let title: String
    var prompt = ""
    var unit: String?
    var keyboard = UIKeyboardType.default
    @Binding var text: String
    var problem: String?
    var hint: String?

    @FocusState private var isFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .textStyle(.caption, border ?? Palette.muted)
                    .accessibilityHidden(true)
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    TextField(title, text: $text, prompt: Text(prompt).foregroundStyle(Palette.muted))
                        .typeface(.item)
                        .keyboardType(keyboard)
                        .focused($isFocused)
                        .accessibilityLabel(unit.map { "\(title), \($0)" } ?? title)
                        .accessibilityHint(problem ?? "")
                    if let unit {
                        Text(unit)
                            .typeface(.item, Palette.muted)
                            .accessibilityHidden(true)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .frame(minHeight: 64)
            .background(Palette.paper, in: .rect(cornerRadius: 16))
            .overlay {
                RoundedRectangle(cornerRadius: 16).strokeBorder(border ?? Palette.outline, lineWidth: border == nil ? 1 : 2)
            }
            .contentShape(.rect)
            .onTapGesture { isFocused = true }
            FieldNote(problem: problem, hint: hint)
        }
        .scrollsIntoView(isFocused)
    }

    private var border: Color? { problem != nil ? Palette.danger : isFocused ? Palette.blue : nil }
}

struct FieldNote: View {
    var problem: String?
    var hint: String?

    var body: some View {
        if let problem {
            Label { Text(problem) } icon: { Image(systemName: "exclamationmark.circle.fill") }
                .textStyle(.note, Palette.danger)
        } else if let hint {
            Text(hint).textStyle(.note, Palette.muted)
        }
    }
}

/// 날짜를 고르는 행. 달력에서 확인을 눌러야 날짜가 들어가고, 고르기 전에는 짐작한 날짜를 채우지 않는다.
struct DateRow: View {
    let title: String
    @Binding var day: Int64?
    /// 아직 고르지 않았을 때 달력이 처음 가리킬 날.
    let start: Int64

    @State private var isOpen = false

    var body: some View {
        Button { isOpen = true } label: {
            LineItem(title: title, note: day.map(LocalDay.text) ?? "날짜 선택", mark: KindMark.calendar.rawValue)
        }
        .buttonStyle(.press)
        .accessibilityHint("달력을 열어요")
        .sheet(isPresented: $isOpen) { DatePage(title: title, start: day ?? start) { day = $0 } }
    }
}

private struct DatePage: View {
    let title: String
    let choose: (Int64) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var date: Date

    /// 2000년 1월 1일부터 2099년 12월 31일까지.
    private static let range = LocalDay.date(of: 10_957)...LocalDay.date(of: 47_481)

    init(title: String, start: Int64, choose: @escaping (Int64) -> Void) {
        self.title = title
        self.choose = choose
        _date = State(initialValue: LocalDay.date(of: start))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                DatePicker(title, selection: $date, in: Self.range, displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .labelsHidden()
                    .padding(.horizontal, 20)
            }
            .background { Palette.paper.ignoresSafeArea() }
            .barTitle(title)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("확인") {
                        choose(LocalDay.day(of: date))
                        dismiss()
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }
}

/// 입력 화면. 저장 단추를 아래에 붙여 두고, 저장하지 못하면 까닭을 알리고 화면을 닫지 않는다.
struct FormPage<Content: View>: View {
    let bar: String
    let title: String
    let note: String
    let action: String
    let isReady: Bool
    let isChanged: Bool
    /// 앞 화면에서 들어왔으면 취소 대신 뒤로 가기가 보인다.
    var canCancel = true
    let save: @MainActor () async -> String?
    /// 저장하고 화면을 닫은 뒤에 할 일. 갈 화면을 열거나 알리는 말을 띄운다.
    var saved: () -> Void = {}
    @ViewBuilder let content: Content

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Conversation.self) private var conversation
    @Environment(\.isInSheet) private var isInSheet
    @Environment(\.chatTurn) private var chatTurn
    @State private var problem: String?
    @State private var isLeaving = false

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle(title)
                if !note.isEmpty { Note(note) }
            }
            .padding(.bottom, 8)
            content
        }
        .scrollDismissesKeyboard(.interactively)
        .bottomAction { Button(action, action: finish).buttonStyle(.primary).disabled(!isReady || model.isSaving) }
        .barTitle(bar)
        .interactiveDismissDisabled(isChanged)
        .toolbar {
            if canCancel {
                ToolbarItem(placement: .cancellationAction) {
                    Button("취소") {
                        if isChanged { isLeaving = true } else { router.sheet = nil }
                    }
                    .confirmationDialog("고친 내용을 버릴까요?", isPresented: $isLeaving, titleVisibility: .visible) {
                        Button("버리기", role: .destructive) { router.sheet = nil }
                    }
                }
            }
        }
        .problemAlert($problem)
    }

    private func finish() {
        Task {
            problem = await conversation.keeping(chatTurn, model, save)
            guard problem == nil else { return }
            if isInSheet { router.back() } else { router.sheet = nil }
            saved()
        }
    }
}

extension View {
    /// 화면 아래에 붙여 두는 주된 행동. 자판이 올라오면 그 위에 자판을 닫는 단추와 함께 놓는다.
    func bottomAction(@ViewBuilder _ action: () -> some View) -> some View {
        modifier(BottomAction(action: action()))
    }
}

private struct BottomAction<Action: View>: ViewModifier {
    let action: Action

    @State private var isTyping = false

    func body(content: Content) -> some View {
        content
            .safeAreaInset(edge: .bottom, spacing: 0) {
                HStack(spacing: 8) {
                    // 숫자 자판에는 닫는 키가 없고, 입력란 아래의 안내를 가린다.
                    if isTyping {
                        Button("완료") {
                            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        }
                        .buttonStyle(.secondary)
                        .frame(maxWidth: 110)
                    }
                    action
                }
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 20)
                .padding(.vertical, 8)
                .frame(maxWidth: 600)
                .frame(maxWidth: .infinity)
                .background { BottomFade() }
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in isTyping = true }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in isTyping = false }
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

/// 문의 초안. 복사한 문구는 다른 기기로 넘기지 않고, 잠시 뒤 클립보드에서 지운다.
struct InquiryDraft: View {
    let text: String

    @State private var isCopied = false

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(text)
                .textStyle(.body)
                .textSelection(.enabled)
            Text("복사한 문구는 이 아이폰의 클립보드에만 두고 10분 뒤에 지워요. 자동으로 보내지 않으니 내용을 확인하고 직접 보내 주세요.")
                .textStyle(.note, Palette.muted)
            Button(isCopied ? "복사했어요" : "문구 복사하기") {
                UIPasteboard.general.setItems(
                    [[UTType.utf8PlainText.identifier: text]],
                    options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(600)]
                )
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
                action.padding(.top, 8)
            }
        }
    }
}

/// 화면을 여는 사이에 지워진 기록.
struct MissingRecord: View {
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        Page(isQuiet: true) {
            EmptyPanel(title: "기록을 찾을 수 없어요", note: "이미 지운 기록이에요.") {
                Button("돌아가기") { dismiss() }.buttonStyle(.secondary)
            }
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
