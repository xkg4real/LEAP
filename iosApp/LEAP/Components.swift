import SwiftUI
import UniformTypeIdentifiers

// MARK: 화면과 카드

/// 카드를 세로로 쌓는 화면.
struct Page<Content: View>: View {
    var isQuiet = false
    @ViewBuilder let content: Content

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) { content }
                    .padding(.horizontal, isQuiet ? 20 : 12)
                    .padding(.top, 6)
                    .padding(.bottom, 24)
                    .frame(maxWidth: 600)
                    .frame(maxWidth: .infinity)
                    .environment(\.scroller, proxy)
            }
        }
        .background { Backdrop(isQuiet: isQuiet) }
    }
}

extension EnvironmentValues {
    @Entry fileprivate var scroller: ScrollViewProxy?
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

struct Rule: View {
    var body: some View { Palette.line.frame(height: 1).accessibilityHidden(true) }
}

extension View {
    /// 화면 위쪽 가운데의 이름. 시스템 글꼴 대신 앱의 글꼴로 적는다.
    func barTitle(_ title: String) -> some View {
        navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .principal) {
                    Text(title)
                        .textStyle(.item)
                        .lineLimit(1)
                        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                        .accessibilityAddTraits(.isHeader)
                }
            }
    }

    /// 탭의 첫 화면에는 화면 이름 대신 앱의 이름을 둔다.
    func brandBar() -> some View {
        navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { BrandTitle() }
                    .sharedBackgroundVisibility(.hidden)
            }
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
            .frame(minHeight: 44)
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

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let isLarge = typeSize.isAccessibilitySize
        let isStacked = isLarge || title.count + (value?.count ?? 0) > 24
        HStack(spacing: 0) {
            if let stop, !isLarge { StopMark(stop: stop).padding(.trailing, 8) }
            if let mark, !isLarge {
                Mark(name: mark, size: stop == nil ? 42 : 38)
                    .padding(.trailing, stop == nil ? 12 : 9)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .textStyle(.item)
                let caption = [isLarge ? stop?.day : nil, note].compactMap(\.self).filter { !$0.isEmpty }
                if !caption.isEmpty { Text(caption.joined(separator: " · ")).textStyle(.note, Palette.muted) }
                if let value, isStacked { Text(value).textStyle(.label, valueColor) }
            }
            .multilineTextAlignment(.leading)
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity, minHeight: 68, alignment: .leading)
            if let value, !isStacked {
                Group {
                    if case .pill(let color) = ending {
                        Text(value)
                            .textStyle(.label, color)
                            .padding(.horizontal, 13)
                            .padding(.vertical, 6)
                            .background { if color == Palette.blue { TintSurface() } else { RoundedRectangle(cornerRadius: 12).fill(color.opacity(0.12)) } }
                    } else {
                        Text(value).textStyle(.item)
                    }
                }
                .lineLimit(1)
                .fixedSize()
                .padding(.leading, 8)
            }
            if ending == .arrow { Symbol(.next, 17, Palette.muted).padding(.leading, 4) }
        }
        // 날짜를 잇는 선이 행의 높이를 채우게 한다.
        .fixedSize(horizontal: false, vertical: true)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }

    private var valueColor: Color {
        if case .pill(let color) = ending { color } else { Palette.ink }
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
                .textStyle(.caption, stop.isPast ? Palette.muted : Palette.onSky)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .padding(.vertical, 6)
                .frame(maxWidth: .infinity)
                .background(stop.isPast ? Palette.wash : Palette.sky, in: .rect(cornerRadius: 12))
        }
        .frame(width: 40)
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

/// 누르면 고를 수 있는 값의 목록이 펼쳐지는 행.
struct MenuRow<Value: Hashable, Options: View>: View {
    let title: String
    let current: String
    @Binding var selection: Value
    @ViewBuilder let options: Options

    var body: some View {
        Menu {
            Picker(title, selection: $selection) { options }
                .pickerStyle(.inline)
        } label: {
            LineItem(title: title, note: current, value: "변경", ending: .pill(Palette.blue))
        }
        .buttonStyle(.press)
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

/// 이름이 안에 적힌 둥근 입력란. 고칠 것이 있으면 안내 대신 그 까닭을 아래에 보여 준다.
struct EntryField: View {
    let title: String
    var prompt = ""
    var unit: String?
    var keyboard = UIKeyboardType.default
    @Binding var text: String
    var problem: String?
    var hint: String?

    @Environment(\.scroller) private var scroller
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @FocusState private var isFocused: Bool
    @State private var id = UUID()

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
        .id(id)
        .task(id: isFocused) {
            // 시스템은 글자만 보이게 밀어서 테두리와 아래 안내가 저장 단추에 가린다. 자판이 다 올라온 뒤에 맞춘다.
            guard isFocused, (try? await Task.sleep(for: .milliseconds(400))) != nil else { return }
            withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { scroller?.scrollTo(id, anchor: .center) }
        }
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

/// 날짜를 고르는 행. 고르기 전에는 짐작한 날짜를 채우지 않고, 누르면 달력을 펼친다.
struct DateRow: View {
    let title: String
    @Binding var day: Int64?
    /// 처음 펼칠 때 달력이 가리킬 날.
    let start: Int64

    @State private var isOpen = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// 2000년 1월 1일부터 2099년 12월 31일까지.
    private static let range = LocalDay.date(of: 10_957)...LocalDay.date(of: 47_481)

    var body: some View {
        Button {
            if day == nil { day = start }
            withAnimation(reduceMotion ? nil : .default) { isOpen.toggle() }
        } label: {
            LineItem(title: title, note: day.map(LocalDay.text) ?? "날짜 선택", mark: Icon.calendar.rawValue)
        }
        .buttonStyle(.press)
        .accessibilityHint(isOpen ? "달력을 접어요" : "달력을 펼쳐요")
        if isOpen {
            DatePicker(
                title,
                selection: Binding { LocalDay.date(of: day ?? start) } set: { day = LocalDay.day(of: $0) },
                in: Self.range,
                displayedComponents: .date
            )
            .datePickerStyle(.graphical)
            .labelsHidden()
        }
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
    /// 저장한 뒤에 보여 줄 목록. 오늘 화면에 나오지 않는 기록에 쓴다.
    var landing: Screen?
    let save: () async -> String?
    @ViewBuilder let content: Content

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var problem: String?
    @State private var isLeaving = false

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                Text(title)
                    .textStyle(.title)
                    .accessibilityAddTraits(.isHeader)
                Text(note).textStyle(.note, Palette.muted)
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
            problem = await save()
            guard problem == nil else { return }
            router.sheet = nil
            if let landing { router.show(landing) }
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
    var body: some View {
        VStack(spacing: 0) {
            LinearGradient(colors: [Palette.base.opacity(0), Palette.base], startPoint: .top, endPoint: .bottom).frame(height: 12)
            Palette.base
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
    let delete: () async -> String?
    let done: () -> Void

    @State private var isAsking = false
    @State private var problem: String?

    var body: some View {
        Button(title) { isAsking = true }
            .buttonStyle(.dangerAction)
            .alert(question, isPresented: $isAsking) {
                Button("삭제", role: .destructive) {
                    Task {
                        problem = await delete()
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
    var body: some View {
        Page(isQuiet: true) { EmptyPanel(title: "기록을 찾을 수 없어요", note: "이미 지운 기록이에요.") {} }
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

enum Notice {
    static let storage = "기록은 이 아이폰에만 저장해요. iCloud와 컴퓨터 백업에도 넣지 않아서, 휴대폰을 잃어버리거나 앱을 지우면 되살릴 수 없어요."
}
