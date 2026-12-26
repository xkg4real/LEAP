import SwiftUI
import UniformTypeIdentifiers

/// 이름과 금액을 나란히 놓는 행. 아주 큰 글자에서는 위아래로 놓아 잘리지 않게 한다.
struct ValueRow: View {
    let title: String
    var note: String?
    var value: String?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 12))
        layout {
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .foregroundStyle(Color.primary)
                if let note, !note.isEmpty {
                    Text(note)
                        .font(.subheadline)
                        .foregroundStyle(Color.secondary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let value {
                Text(value)
                    .monospacedDigit()
                    .foregroundStyle(Color.primary)
            }
        }
        .multilineTextAlignment(.leading)
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
    }
}

/// 숫자 입력란. 단위를 뒤에 붙인다.
struct NumberField: View {
    let title: String
    let unit: String
    @Binding var text: String
    var usesDecimals = false

    @Environment(\.dynamicTypeSize) private var typeSize
    @FocusState private var isFocused: Bool

    var body: some View {
        let stacked = typeSize.isAccessibilitySize
        let layout = stacked
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4))
            : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 12))
        layout {
            Text(title)
                .accessibilityHidden(true)
            HStack(alignment: .firstTextBaseline, spacing: 4) {
                TextField("0", text: $text)
                    .keyboardType(usesDecimals ? .decimalPad : .numberPad)
                    .multilineTextAlignment(stacked ? .leading : .trailing)
                    .monospacedDigit()
                    .focused($isFocused)
                    .accessibilityLabel("\(title), \(unit)")
                Text(unit)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
            }
        }
        .contentShape(.rect)
        .onTapGesture { isFocused = true }
    }
}

/// 입력란 아래의 안내. 고칠 것이 있으면 안내 대신 그 까닭을 보여 준다.
struct FieldNote: View {
    var problem: String?
    var hint: String?

    var body: some View {
        if let problem {
            Label(problem, systemImage: "exclamationmark.circle.fill")
                .foregroundStyle(.red)
        } else if let hint {
            Text(hint)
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
            LabeledContent {
                Text(day.map(LocalDay.text) ?? "날짜 선택")
                    .foregroundStyle(isOpen || day == nil ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
            } label: {
                Text(title).foregroundStyle(Color.primary)
            }
        }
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

/// 입력 화면의 취소와 저장. 저장하지 못하면 까닭을 알리고 화면을 닫지 않는다.
struct FormActions: ViewModifier {
    let isReady: Bool
    let isChanged: Bool
    /// 앞 화면에서 들어왔으면 취소 대신 뒤로 가기가 보인다.
    var canCancel = true
    /// 저장한 뒤에 보여 줄 목록. 오늘 화면에 나오지 않는 기록에 쓴다.
    var landing: Screen?
    let save: () async -> String?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var problem: String?
    @State private var isLeaving = false

    func body(content: Content) -> some View {
        content
            .scrollDismissesKeyboard(.interactively)
            .navigationBarTitleDisplayMode(.inline)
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
                ToolbarItem(placement: .confirmationAction) {
                    Button("저장", action: finish)
                        .disabled(!isReady || model.isSaving)
                }
                // 숫자 자판에는 닫는 키가 없고, 입력란 아래의 안내를 가린다.
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("완료") {
                        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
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
        Button(title, role: .destructive) { isAsking = true }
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

/// 문의 초안을 복사한다. 다른 기기로 넘기지 않고, 잠시 뒤 클립보드에서 지운다.
struct CopyButton: View {
    let text: String

    @State private var isCopied = false

    static let note = "복사한 문구는 이 아이폰의 클립보드에만 두고 10분 뒤에 지워요. 자동으로 보내지 않으니 내용을 확인하고 직접 보내 주세요."

    var body: some View {
        Button(isCopied ? "복사했어요" : "문구 복사하기", systemImage: isCopied ? "checkmark" : "doc.on.doc") {
            UIPasteboard.general.setItems(
                [[UTType.utf8PlainText.identifier: text]],
                options: [.localOnly: true, .expirationDate: Date.now.addingTimeInterval(600)]
            )
            isCopied = true
            AccessibilityNotification.Announcement("문의 문구를 복사했어요.").post()
        }
        .sensoryFeedback(.success, trigger: isCopied) { _, copied in copied }
        .onChange(of: text) { isCopied = false }
    }
}

/// 화면을 여는 사이에 지워진 기록.
struct MissingRecord: View {
    var body: some View {
        ContentUnavailableView("기록을 찾을 수 없어요", systemImage: "questionmark.folder", description: Text("이미 지운 기록이에요."))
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

/// 새 기록을 추가하는 메뉴.
struct AddMenu: View {
    @Environment(Router.self) private var router

    var body: some View {
        Menu("기록 추가", systemImage: "plus") {
            Button("정기지출", systemImage: "creditcard") { router.sheet = .expense(nil) }
            Button("해지 신청", systemImage: "xmark.circle") { router.sheet = .cancel(nil) }
            Button("입출금 일정", systemImage: "arrow.left.arrow.right") { router.sheet = .plan(nil) }
            Button("자산", systemImage: "banknote") { router.sheet = .asset(nil) }
        }
    }
}

enum Notice {
    static let storage = "기록은 이 아이폰에만 저장해요. iCloud와 컴퓨터 백업에도 넣지 않아서, 휴대폰을 잃어버리거나 앱을 지우면 되살릴 수 없어요."
}
