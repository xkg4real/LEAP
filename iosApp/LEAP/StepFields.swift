import SwiftUI
import UIKit

// MARK: 바탕

/// 누를 수 있는 면. 유리 화면에서는 카드와 같은 유리이고, 다른 화면에서는 바탕과 구별되는 옅은 면이다.
struct StepSurface: View {
    var radius: CGFloat = 18

    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        if Theme.shared.look(scheme) == .glass {
            CardSurface(radius: radius)
        } else {
            let shape = RoundedRectangle(cornerRadius: radius)
            shape.fill(Palette.wash).overlay { if contrast == .increased { shape.strokeBorder(Palette.outline) } }
        }
    }
}

// MARK: 고르기

struct StepChoice<Value: Hashable & Sendable>: Identifiable, Sendable {
    let value: Value
    let title: String
    var mark: String?
    var note: String?

    var id: Value { value }
}

/// 고르면 바로 넘어가는 타일. 그림이 없는 선택지는 낮은 타일로 놓고, 세 칸으로 놓으면 작은 타일이 된다.
struct ChoiceTiles<Value: Hashable & Sendable>: View {
    private let title: String
    private let choices: [StepChoice<Value>]
    private let selected: Value?
    private let columns: Int
    private let guess: Value?
    private let pick: @MainActor (Value) -> Void

    @Environment(\.asking) private var asking
    @Environment(\.isCompact) private var isCompact

    /// `guess`는 아직 답하지 않았을 때 미리 골라 둔 것으로 보일 것이다.
    init(
        title: String, _ choices: [StepChoice<Value>], selected: Value?, columns: Int = 2, guess: Value? = nil,
        pick: @escaping @MainActor (Value) -> Void
    ) {
        self.title = title
        self.choices = choices
        self.selected = selected
        self.columns = columns
        self.guess = guess
        self.pick = pick
    }

    var body: some View {
        let chosen = asking.isAnswered ? selected : guess
        let across = isCompact ? 1 : columns
        VStack(spacing: 10) {
            ForEach(Array(stride(from: 0, to: choices.count, by: across)), id: \.self) { start in
                HStack(spacing: 10) {
                    ForEach(start..<start + across, id: \.self) { index in
                        if index < choices.count {
                            tile(choices[index], isSelected: choices[index].value == chosen).popIn(asking.isLively, order: index)
                        } else {
                            Color.clear
                        }
                    }
                }
                // 옆 타일의 글이 두 줄이어도 높이가 같다.
                .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(title)
    }

    private func tile(_ choice: StepChoice<Value>, isSelected: Bool) -> some View {
        let isSmall = columns > 2
        let radius: CGFloat = isSmall ? 18 : 22
        return Button { pick(choice.value) } label: {
            Group {
                if isCompact {
                    HStack(spacing: 14) {
                        if let mark = choice.mark { Mark(name: mark, size: 44) }
                        VStack(alignment: .leading, spacing: 0) {
                            Text(choice.title).textStyle(.item)
                            if let note = choice.note { Text(note).textStyle(.note, Palette.muted) }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .frame(maxWidth: .infinity, minHeight: 64, alignment: .leading)
                } else {
                    VStack(spacing: 0) {
                        if let mark = choice.mark { Mark(name: mark, size: isSmall ? 46 : 60).padding(.bottom, isSmall ? 8 : 10) }
                        Text(choice.title).textStyle(isSmall ? .note : .item)
                        if let note = choice.note { Text(note).textStyle(.mini, Palette.muted) }
                    }
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, isSmall ? 6 : 12)
                    .padding(.vertical, isSmall ? 14 : 18)
                    // 옆 타일의 이름이 두 줄이어도 그림은 나란히 선다.
                    .frame(maxWidth: .infinity, minHeight: 64, maxHeight: .infinity, alignment: choice.mark == nil ? .center : .top)
                }
            }
            .background { StepSurface(radius: radius) }
            .overlay { if isSelected { RoundedRectangle(cornerRadius: radius).strokeBorder(Palette.blue, lineWidth: 2) } }
        }
        .buttonStyle(.press(.row))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

/// 여럿을 고르는 목록의 한 줄. 고른 줄은 오른쪽에 파란 체크가 찬다.
struct PickRow: View {
    let title: String
    let note: String
    let mark: String
    @Binding var isOn: Bool

    var body: some View {
        Button { isOn.toggle() } label: {
            HStack(spacing: 12) {
                Mark(name: mark, size: 42)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).textStyle(.item)
                    Text(note).textStyle(.note, Palette.muted)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                CheckMark(isOn: isOn)
            }
            .multilineTextAlignment(.leading)
            .padding(.vertical, 10)
            .frame(minHeight: 68)
        }
        .buttonStyle(.press)
        .accessibilityAddTraits(isOn ? [.isToggle, .isSelected] : .isToggle)
    }
}

/// 골랐는지 보여 주는 동그라미.
struct CheckMark: View {
    let isOn: Bool

    @Environment(\.accessibilityReduceMotion) private var still
    @State private var drawn = false
    @ScaledMetric(relativeTo: .headline) private var size: CGFloat = 26

    var body: some View {
        Group {
            if isOn {
                Circle().fill(Palette.blue).overlay {
                    CheckLine(size: size, color: Palette.onBlue, drawn: drawn || still ? 1 : 0)
                }
            } else {
                Circle().strokeBorder(Palette.outline, lineWidth: 1.5)
            }
        }
        .frame(width: size, height: size)
        .onChange(of: isOn, initial: true) { wasOn, nowOn in
            withAnimation(!still && !wasOn && nowOn ? Feel.settle(0.15) : nil) { drawn = nowOn }
        }
        .accessibilityHidden(true)
    }
}

/// 체크의 선을 왼쪽 끝부터 `drawn`만큼 그린다.
struct CheckLine: View {
    let size: CGFloat
    let color: Color
    var drawn = 1.0

    var body: some View {
        let unit = size / 26
        Path { path in
            path.move(to: CGPoint(x: 7.6 * unit, y: 13.4 * unit))
            path.addLine(to: CGPoint(x: 11.4 * unit, y: 17.2 * unit))
            path.addLine(to: CGPoint(x: 18.6 * unit, y: 9.4 * unit))
        }
        .trim(from: 0, to: drawn)
        .stroke(color, style: StrokeStyle(lineWidth: 2.4 * unit, lineCap: .round, lineJoin: .round))
        .frame(width: size, height: size)
    }
}

/// 지금 답에 바로 더하는 단추. `spoken`은 화면 읽기로 읽는 말이다.
struct QuickAdd: Identifiable {
    let label: String
    let spoken: String
    let press: @MainActor () -> Void

    var id: String { label }
}

struct QuickAdds: View {
    private let adds: [QuickAdd]

    @Environment(\.asking) private var asking

    init(_ adds: [QuickAdd]) { self.adds = adds }

    var body: some View {
        FlowLayout {
            ForEach(Array(adds.enumerated()), id: \.element.id) { index, add in
                Button(action: add.press) {
                    Text(add.label)
                        .textStyle(.label)
                        .padding(.horizontal, 18)
                        .frame(minHeight: 48)
                        .background { StepSurface(radius: 100) }
                }
                .buttonStyle(.press(.row))
                .accessibilityLabel(add.spoken)
                .popIn(asking.isLively, order: index + 1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// MARK: 적기

/// 큰 숫자가 곧 입력란이다. 칸에는 쉼표와 단위를 붙여 보이고 `text`에는 적은 숫자만 둔다.
struct AmountField: View {
    private let item: StepItem
    private let title: String
    @Binding private var text: String
    private let unit: String
    private let id: String
    private let decimals: Bool
    private let limit: Int?

    @ScaledMetric(relativeTo: .largeTitle) private var hundred: CGFloat = 100
    @State private var isFocused = false
    @State private var width: CGFloat = 0

    /// `title`은 줄의 이름과 다르게 읽을 때만 넘긴다. `limit`을 넘기면 숫자만 그 길이까지 받는다.
    init(
        _ item: StepItem, title: String? = nil, text: Binding<String>, unit: String = "원", id: String, decimals: Bool = false,
        limit: Int? = nil
    ) {
        self.item = item
        self.title = title ?? item.name
        _text = text
        self.unit = unit
        self.id = id
        self.decimals = decimals
        self.limit = limit
    }

    var body: some View {
        let shown = text.isEmpty ? "0" : AmountText.grouped(text)
        let size = fit(shown)
        VStack(alignment: .leading, spacing: 6) {
            StepInput(
                kind: .amount(decimals: decimals), title: "\(title), \(unit)", prompt: "0", text: $text, isFocused: $isFocused, id: id,
                limit: limit, problem: item.problem, size: size
            )
            .frame(height: max(56, size * 1.25))
            .overlay(alignment: .leading) {
                // 칸이 줄 전체를 덮어 어디를 눌러도 적을 수 있다. 단위는 적은 숫자 바로 뒤에 그려 둔다.
                Text(unit)
                    .font(.custom(StepInput.face.face, fixedSize: size))
                    .tracking(StepInput.kern * size)
                    .foregroundStyle(text.isEmpty ? Palette.outline : Palette.ink)
                    .fixedSize()
                    .offset(x: StepInput.width(shown, size) + size * Self.gap)
                    .allowsHitTesting(false)
                    .accessibilityHidden(true)
            }
            .clipped()
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
            AnswerNote(problem: item.problem, reading: item.reading, hint: item.hint)
        }
        .scrollsIntoView(isFocused)
    }

    /// 커서가 단위에 붙지 않게 띄우는 만큼. 글자 크기에 곱한다.
    private static let gap: CGFloat = 0.14

    /// 단위까지 한 줄에 들어가는 가장 큰 글자.
    private func fit(_ shown: String) -> CGFloat {
        let sizes = [42, 36, 31, 26, 22, 18].map { $0 * hundred / 100 }
        guard width > 0 else { return sizes[0] }
        return sizes.first { StepInput.width(shown, $0) + $0 * Self.gap + StepInput.width(unit, $0) + 6 <= width } ?? sizes[5]
    }
}

/// 이름을 적는 한 줄. 테두리 없이 밑줄과 커서만 둔다.
struct NameField: View {
    private let item: StepItem
    private let title: String
    @Binding private var text: String
    private let id: String
    private let limit: Int

    /// `title`은 줄의 이름과 다르게 읽을 때만 넘긴다.
    init(_ item: StepItem, title: String? = nil, text: Binding<String>, id: String, limit: Int) {
        self.item = item
        self.title = title ?? item.name
        _text = text
        self.id = id
        self.limit = limit
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            LineInput(kind: .name, item: item, title: title, text: $text, id: id, limit: limit)
            AnswerNote(problem: item.problem, reading: item.reading, hint: item.hint)
        }
    }
}

/// 비밀번호를 적는 한 줄. 가린 글자는 적은 사람만 단추를 눌러 볼 수 있다.
struct SecretField: View {
    private let item: StepItem
    private let title: String
    @Binding private var text: String
    private let id: String

    @State private var isShown = false

    init(_ item: StepItem, title: String? = nil, text: Binding<String>, id: String) {
        self.item = item
        self.title = title ?? item.name
        _text = text
        self.id = id
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            LineInput(kind: .secret(isShown: isShown), item: item, title: title, text: $text, id: id, limit: BackupFile.maxPassword)
            AnswerNote(problem: item.problem, reading: nil, hint: item.hint)
            // 가린 칸에는 한글 자판이 나오지 않을 수 있다. 한글 비밀번호는 보이게 해야 적으므로 비어 있어도 둔다.
            Button(isShown ? "비밀번호 가리기" : "비밀번호 보기") { isShown.toggle() }.buttonStyle(.textAction).padding(.top, -10)
        }
    }
}

/// 밑줄이 있는 입력란.
private struct LineInput: View {
    let kind: StepInput.Kind
    let item: StepItem
    let title: String
    @Binding var text: String
    let id: String
    let limit: Int

    @ScaledMetric(relativeTo: .title2) private var size: CGFloat = 22
    @State private var isFocused = false

    var body: some View {
        VStack(spacing: 8) {
            StepInput(
                kind: kind, title: title, prompt: item.prompt, text: $text, isFocused: $isFocused, id: id,
                limit: limit, problem: item.problem, size: size
            )
            // 글자보다 위아래로 조금 넓게 누를 수 있다.
            .frame(height: size * 30 / 22 + 14)
            .padding(.vertical, -7)
            (item.problem != nil ? Palette.danger : isFocused ? Palette.blue : Palette.outline).frame(height: 2)
        }
        .frame(minHeight: 52)
        .scrollsIntoView(isFocused)
    }
}

/// 답하는 칸 아래의 한 줄. 넘어갈 수 없으면 그 까닭을, 아니면 읽은 금액이나 도움말을 적는다.
struct AnswerNote: View {
    var problem: String?
    var reading: String?
    var hint: String?

    var body: some View {
        VStack(spacing: 0) {
            if let text = problem ?? reading ?? hint {
                Note(text, problem != nil ? Palette.danger : reading != nil ? Palette.blue : Palette.muted)
            }
        }
        .onChange(of: problem) { if let problem { AccessibilityNotification.Announcement(problem).post() } }
    }
}

/// 목록에서 이름으로 찾는 칸.
struct SearchField: View {
    @Binding var text: String
    let prompt: String
    let spoken: String
    let id: String

    @FocusState private var isFocused: Bool

    var body: some View {
        TextField(spoken, text: $text, prompt: Text(prompt).foregroundStyle(Palette.muted))
            .typeface(.body)
            .autocorrectionDisabled()
            .submitLabel(.search)
            .focused($isFocused)
            .accessibilityLabel(spoken)
            .accessibilityIdentifier(id)
            .padding(.horizontal, 18)
            .padding(.vertical, 14)
            .frame(minHeight: 54)
            .background { StepSurface() }
            .contentShape(.rect)
            .onTapGesture { isFocused = true }
    }
}

// MARK: 시스템 입력란

/// 시스템 입력란을 감싼다. SwiftUI의 입력란은 쉼표를 넣으며 커서를 지키지 못하고, 글자를 보이는 비밀번호의 따옴표를 바꾼다.
/// 창에 놓이는 순간에 커서를 두어, 앞 질문의 자판을 내리지 않고 이어받는다.
struct StepInput: UIViewRepresentable {
    enum Kind: Equatable {
        case amount(decimals: Bool), name, secret(isShown: Bool)
    }

    let kind: Kind
    /// 화면 읽기로 읽는 이름.
    let title: String
    let prompt: String
    @Binding var text: String
    @Binding var isFocused: Bool
    let id: String
    let limit: Int?
    let problem: String?
    let size: CGFloat

    static let face = Pretendard.bold
    /// 자간. 글자 크기에 곱한다.
    static let kern: CGFloat = -0.023

    /// 이 칸에 적었을 때의 폭.
    static func width(_ text: String, _ size: CGFloat) -> CGFloat {
        (text as NSString).size(withAttributes: attributes(size)).width
    }

    private static func attributes(_ size: CGFloat) -> [NSAttributedString.Key: Any] {
        var found: [NSAttributedString.Key: Any] = [.kern: kern * size]
        found[.font] = UIFont(name: face.face, size: size)
        return found
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> FocusField {
        let field = FocusField()
        field.delegate = context.coordinator
        field.addAction(UIAction { [coordinator = context.coordinator] action in
            if let field = action.sender as? UITextField { coordinator.type(in: field) }
        }, for: .editingChanged)
        field.keyboardType = keyboard
        if case .secret(let isShown) = kind {
            field.isSecureTextEntry = !isShown
            field.autocapitalizationType = .none
        }
        if kind != .name {
            field.autocorrectionType = .no
            field.spellCheckingType = .no
            field.smartQuotesType = .no
            field.smartDashesType = .no
        }
        field.returnKeyType = .done
        field.takesFocus = context.environment.asking.takesFocus
        field.accessibilityLabel = title
        field.accessibilityIdentifier = id
        return field
    }

    func updateUIView(_ field: FocusField, context: Context) {
        let coordinator = context.coordinator
        coordinator.input = self
        coordinator.asking = context.environment.asking
        let look = Look(size: size, prompt: prompt, ink: Palette.ink, faint: Palette.outline)
        if coordinator.look != look {
            coordinator.look = look
            let attributes = Self.attributes(size)
            let place = field.selectedTextRange
            field.defaultTextAttributes = attributes.merging([.foregroundColor: UIColor(look.ink)]) { $1 }
            field.attributedPlaceholder = NSAttributedString(
                string: prompt, attributes: attributes.merging([.foregroundColor: UIColor(look.faint)]) { $1 }
            )
            // 글자의 모양을 바꾸면 커서가 끝으로 갈 수 있다.
            field.selectedTextRange = place
        }
        field.tintColor = UIColor(Palette.blue)
        field.accessibilityHint = problem
        field.isEnabled = context.environment.isEnabled && context.environment.asking.isEnabled
        // 한글을 맞추는 중에 글을 다시 넣으면 자모가 흩어진다.
        if field.text != shown, field.markedTextRange == nil { field.text = shown }
        // 소수점을 적는 통화로 바꾸면 적던 자판도 바뀐다.
        if field.keyboardType != keyboard {
            field.keyboardType = keyboard
            field.reloadInputViews()
        }
        if case .secret(let isShown) = kind, field.isSecureTextEntry == isShown {
            field.isSecureTextEntry = !isShown
            Coordinator.keepText(field)
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: FocusField, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }

    fileprivate struct Look: Equatable {
        let size: CGFloat
        let prompt: String
        let ink, faint: Color
    }

    private var shown: String { if case .amount = kind { AmountText.grouped(text) } else { text } }
    private var keyboard: UIKeyboardType { if case .amount(let decimals) = kind { decimals ? .decimalPad : .numberPad } else { .default } }

    @MainActor
    final class Coordinator: NSObject, UITextFieldDelegate {
        fileprivate var input: StepInput
        fileprivate var asking = Asking()
        fileprivate var look: Look?
        /// 고치려고 연 칸은 처음 한 번만 모두 골라 둔다. 새 숫자를 치면 바로 바뀐다.
        private var hasSelected = false

        init(_ input: StepInput) { self.input = input }

        /// 가린 입력란은 다시 적기 시작할 때 앞의 글을 모두 지운다. 지금 글을 새로 적은 것처럼 넣어 두면 지우지 않는다.
        static func keepText(_ field: UITextField) {
            guard field.isSecureTextEntry, field.isFirstResponder, let text = field.text, !text.isEmpty else { return }
            field.text = nil
            field.insertText(text)
        }

        func type(in field: UITextField) {
            guard var typed = field.text, typed != input.text else { return }
            if case .name = input.kind, let limit = input.limit, field.markedTextRange == nil, typed.utf16.count > limit {
                while typed.utf16.count > limit { typed.removeLast() }
                field.text = typed
            }
            input.text = typed
        }

        func textFieldDidBeginEditing(_ field: UITextField) {
            Self.keepText(field)
            // 화면을 그리는 도중에 커서를 두면 그 자리에서 불린다. 상태는 다 그린 뒤에 바꾼다.
            Task {
                input.isFocused = true
                guard asking.isEditing, !hasSelected, case .amount = input.kind else { return }
                hasSelected = true
                field.selectedTextRange = field.textRange(from: field.beginningOfDocument, to: field.endOfDocument)
            }
        }

        func textFieldDidEndEditing(_ field: UITextField) {
            Task { input.isFocused = false }
        }

        /// 답이 맞지 않아 머물러도 자판은 그대로 둔다.
        func textFieldShouldReturn(_ field: UITextField) -> Bool {
            asking.done()
            return false
        }

        func textField(_ field: UITextField, shouldChangeCharactersIn range: NSRange, replacementString typed: String) -> Bool {
            // 보이지 않는 제어 문자가 섞인 글은 저장할 수 없으므로 받지 않는다. 안드로이드와 같은 규칙이다.
            let isPlain = !typed.unicodeScalars.contains { $0.properties.generalCategory == .control }
            switch input.kind {
            case .name: return isPlain
            case .secret:
                // 너무 길면 잘라 내지 않고 받지 않는다.
                return isPlain && NSString(string: field.text ?? "").replacingCharacters(in: range, with: typed).utf16.count <= input.limit ?? .max
            case .amount(let decimals):
                let (raw, caret) = AmountTyping.change(shown: field.text ?? "", range: range, with: typed, decimals: decimals)
                if let limit = input.limit, raw.utf8.count > limit || !raw.utf8.allSatisfy({ (48...57).contains($0) }) { return false }
                field.text = AmountText.grouped(raw)
                if let place = field.position(from: field.beginningOfDocument, offset: caret) {
                    field.selectedTextRange = field.textRange(from: place, to: place)
                }
                input.text = raw
                return false
            }
        }
    }

    /// 창에 놓이면 커서를 한 번 둔다.
    final class FocusField: UITextField {
        fileprivate var takesFocus = false

        override func didMoveToWindow() {
            super.didMoveToWindow()
            guard takesFocus, window != nil else { return }
            takesFocus = false
            becomeFirstResponder()
        }
    }
}
