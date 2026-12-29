import SwiftUI
import UniformTypeIdentifiers

/// 내 정보 → 데이터 관리.
struct DataView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("데이터 관리")
                Note("기록은 이 아이폰에만 저장해요. 앱을 지우거나 휴대폰을 바꾸면 함께 사라져요.")
            }
            if model.isExample { example } else { records }
        }
        .barTitle("데이터 관리")
    }

    @ViewBuilder
    private var records: some View {
        let counts = model.counts
        section("저장한 내용") {
            if counts.isEmpty { Note("아직 저장한 기록이 없어요.") }
            VStack(spacing: 0) {
                ForEach(counts) { CountRow(saved: $0) }
            }
        }
        section("백업") {
            Note("비밀번호로 잠근 파일 하나에 기록을 담아요. 자동으로 백업하지 않고, 저장할 위치도 직접 골라요.")
            VStack(spacing: 0) {
                Button { router.sheet = .backup } label: {
                    LineItem(title: "백업 파일 만들기", note: "휴대폰을 바꾸기 전에", mark: KindMark.lock.rawValue)
                }
                Button { router.sheet = .restore } label: {
                    LineItem(title: "백업에서 되살리기", note: "만들어 둔 파일 열기", mark: KindMark.history.rawValue)
                }
            }
            .buttonStyle(.press)
        }
        section("모두 지우기") {
            Note("저장한 기록과 설정을 모두 지우고 처음 상태로 돌려요. 다른 곳에 저장한 백업 파일은 남아요.")
            EraseButton(title: "모든 기록 지우기", advisesBackup: !counts.isEmpty)
        }
    }

    /// 지어낸 기록을 내 기록으로 알고 백업하거나 지우지 않게 한다.
    private var example: some View {
        EmptyPanel(title: "예시를 보고 있어요", note: "백업과 되살리기, 모두 지우기는 내 기록에서만 할 수 있어요.") {
            Button("내 기록으로 돌아가기") {
                Task {
                    await model.resumeLive()
                    router.reset()
                }
            }
            .buttonStyle(.secondary)
        }
    }

    private func section(_ title: String, @ViewBuilder content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle(title)
            content()
        }
        .padding(.top, 12)
    }
}

private struct CountRow: View {
    let saved: SavedCount

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(saved.name)
                .textStyle(.body)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text("\(saved.count)건")
                .textStyle(.item)
                .fixedSize()
        }
        .padding(.vertical, 6)
        .accessibilityElement(children: .combine)
    }
}

/// 기록과 설정을 모두 지우는 단추. 되돌릴 수 없으므로 먼저 묻는다.
private struct EraseButton: View {
    let title: String
    /// 남겨 둘 기록이 있으면 백업부터 권한다.
    let advisesBackup: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(FirstGuide.self) private var guide
    @Environment(Conversation.self) private var conversation
    @State private var work = Work()
    @State private var isAsking = false

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Button(title) { isAsking = true }
                .buttonStyle(.dangerAction)
                .disabled(work.isBusy)
                .alert("모든 기록을 지울까요?", isPresented: $isAsking) {
                    Button("모두 지우기", role: .destructive, action: erase)
                    Button("취소", role: .cancel) {}
                } message: {
                    Text("지우면 되돌릴 수 없고 처음 상태로 돌아가요." + (advisesBackup ? " 남겨 둘 기록이 있다면 먼저 백업 파일을 만드세요." : ""))
                }
            FieldNote(problem: work.problem)
        }
    }

    private func erase() {
        work.run("지우지 못했어요. 다시 시도해도 지워지지 않으면 LEAP을 삭제했다가 다시 설치해 주세요.") {
            guard await model.eraseEverything() else { throw CocoaError(.fileWriteUnknown) }
            Theme.shared.mode = .glass
            reminders.reset()
            // 지운 뒤에는 기록이 없으므로 처음 설치한 사람처럼 안내를 바로 다시 시작한다. 지난 대화가 남아 있으면 LEAP AI를 본 것으로 세므로 먼저 비운다.
            conversation.refresh(model)
            guide.reset()
            guide.decide(hasRecords: false)
            router.reset()
            router.say("모든 기록을 지웠어요")
        }
    }
}

/// 비밀번호를 정하고, 잠근 파일을 사용자가 고른 위치로 옮긴다.
struct BackupSheet: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var work = Work()
    @State private var password = ""
    @State private var again = ""
    @State private var isShown = false
    /// 위치를 기다리는 잠근 파일.
    @State private var file: URL?
    @State private var isMoving = false

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("백업 만들기")
                Note("이 파일을 열 비밀번호를 정해 주세요. 잊으면 아무도 되찾아 줄 수 없으니 따로 적어 두세요.")
            }
            .padding(.bottom, 8)
            PasswordField(title: "비밀번호 (\(BackupFile.minPassword)자 이상)", text: $password, isShown: isShown, hasNext: true)
            // 앞부분이 맞는 동안에는 아직 적는 중이다.
            PasswordField(
                title: "비밀번호 확인", text: $again, isShown: isShown,
                problem: again.isEmpty || password.hasPrefix(again) ? nil : "위에 적은 비밀번호와 달라요."
            )
            ShowSwitch(isOn: $isShown)
            Note("LEAP은 이 파일을 어디에도 보내지 않아요. iCloud Drive 같은 클라우드 위치를 고르면 잠긴 파일이 그 서비스에 올라가요.")
            FieldNote(problem: work.problem)
        }
        .disabled(work.isBusy)
        .scrollDismissesKeyboard(.interactively)
        .bottomAction {
            Button(work.isBusy ? "잠그는 중이에요" : "저장할 위치 고르기", action: lock)
                .buttonStyle(.primary)
                .disabled(work.isBusy || password.utf16.count < BackupFile.minPassword || password != again)
        }
        .barTitle("백업 만들기")
        .interactiveDismissDisabled(work.isBusy)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("취소") { router.sheet = nil }.disabled(work.isBusy)
            }
        }
        .fileMover(isPresented: $isMoving, file: file, onCompletion: finish, onCancellation: BackupFile.discard)
    }

    private func lock() {
        endTyping()
        work.run("백업을 만들지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요.") {
            file = try await model.exportBackup(password: password)
            isMoving = true
        }
    }

    private func finish(_ result: Result<URL, any Error>) {
        BackupFile.discard()
        switch result {
        case .success:
            router.sheet = nil
            router.say("백업 파일을 저장했어요")
        case .failure:
            work.fail("파일을 저장하지 못했어요. 다른 위치를 골라 주세요.")
        }
    }
}

/// 파일 고르기, 비밀번호, 내용 확인의 세 단계. 기록을 열지 못한 첫 화면에서도 쓴다.
struct RestoreSheet: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(FirstGuide.self) private var guide
    @Environment(\.dismiss) private var dismiss
    @State private var work = Work()
    /// 비밀번호를 기다리는 파일.
    @State private var file: Data?
    @State private var opened: OpenedBackup?
    @State private var password = ""
    @State private var isShown = false
    @State private var isPicking = false
    @State private var isAsking = false

    var body: some View {
        Page(isQuiet: true) {
            PageTitle("백업에서 되살리기")
            if let opened {
                preview(opened)
            } else if let file {
                unlock(file)
            } else {
                Note("LEAP에서 만든 .leapbackup 파일을 골라 주세요. 내용을 먼저 보여 드리고, 확인하기 전에는 아무것도 바꾸지 않아요.")
                FieldNote(problem: work.problem)
                actions {
                    Button(work.isBusy ? "여는 중이에요" : "백업 파일 고르기") { isPicking = true }.buttonStyle(.primary)
                }
            }
        }
        .disabled(work.isBusy)
        .scrollDismissesKeyboard(.interactively)
        .barTitle("백업에서 되살리기")
        .interactiveDismissDisabled(work.isBusy)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("취소") { dismiss() }.disabled(work.isBusy)
            }
        }
        // 확장자를 모르는 파일 앱이 많아 모든 파일을 보여 주고, 고른 뒤에 LEAP 백업인지 확인한다.
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.data], onCompletion: read)
    }

    @ViewBuilder
    private func unlock(_ file: Data) -> some View {
        Note("백업을 만들 때 정한 비밀번호를 입력해 주세요.")
        PasswordField(title: "비밀번호", text: $password, isShown: isShown)
        ShowSwitch(isOn: $isShown)
        FieldNote(problem: work.problem)
        actions {
            Button(work.isBusy ? "여는 중이에요" : "백업 열기") {
                endTyping()
                work.run("백업을 열지 못했어요. 다시 시도해 주세요.") { opened = try await LedgerModel.openBackup(file, password: password) }
            }
            .buttonStyle(.primary)
            .disabled(password.isEmpty)
            Button("다른 파일 고르기") { isPicking = true }.buttonStyle(.secondary)
        }
    }

    @ViewBuilder
    private func preview(_ backup: OpenedBackup) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("\(backup.made)에 만든 백업")
            Note(backup.summary.isEmpty ? "담긴 기록이 없어요." : backup.summary)
        }
        .padding(.bottom, 4)
        FieldNote(problem: warning)
        if backup.hasDetected {
            Note("감지한 내역은 안드로이드에서만 볼 수 있어 되살리지 않아요. 백업 파일에는 그대로 있어요.")
        }
        FieldNote(problem: work.problem)
        actions {
            Button("이 백업으로 되살리기") { if warning == nil { restore(backup) } else { isAsking = true } }
                .buttonStyle(.primary)
                .alert("백업의 내용으로 바꿀까요?", isPresented: $isAsking) {
                    Button("되살리기", role: .destructive) { restore(backup) }
                    Button("취소", role: .cancel) {}
                } message: {
                    Text("\(warning ?? "") 바꾼 뒤에는 되돌릴 수 없어요.")
                }
            Button("다른 파일 고르기") {
                file = nil
                opened = nil
                work.forget()
                isPicking = true
            }
            .buttonStyle(.secondary)
        }
    }

    private func actions(@ViewBuilder _ buttons: () -> some View) -> some View {
        VStack(spacing: 8, content: buttons).padding(.top, 8)
    }

    /// 되살리면 사라지는 기록이 있을 때의 말.
    private var warning: String? {
        if model.phase == .unreadable { return "열 수 없는 지금 기록은 백업의 내용으로 바뀌어요." }
        let current = model.counts.reduce(0) { $0 + $1.count }
        return current == 0 ? nil : "지금 저장된 기록 \(current)건은 백업의 내용으로 바뀌어요."
    }

    private func read(_ choice: Result<URL, any Error>) {
        work.run("파일을 읽지 못했어요. 다른 위치에 옮긴 뒤 다시 골라 주세요.") {
            file = nil
            password = ""
            file = try await BackupFile.read(choice.get())
        }
    }

    private func restore(_ backup: OpenedBackup) {
        work.run("백업을 되살리지 못했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도해 주세요. 백업 파일은 그대로 있어요.") {
            guard await model.restore(backup) else { throw CocoaError(.fileWriteUnknown) }
            // 쓰던 기록을 되살린 사람에게는 처음 안내가 필요 없다.
            guide.finish()
            dismiss()
            router.reset()
            let isReminding = reminders.access == .allowed && reminders.isEnabled
            router.say("백업에서 되살렸어요." + (isReminding ? "" : " 알림은 이 아이폰에서 직접 켜야 해요."))
        }
    }
}

/// 기록 파일을 열지 못한 첫 화면. 파일은 사용자가 되살리거나 지우기 전까지 그대로 둔다.
struct UnreadableView: View {
    @Environment(LedgerModel.self) private var model
    @State private var work = Work()
    @State private var isRestoring = false

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("기록을 열 수 없어요")
                Note("파일을 그대로 보존했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도하세요.")
            }
            FieldNote(problem: work.problem)
            VStack(spacing: 8) {
                Button("다시 시도", action: retry).buttonStyle(.primary)
                Button("백업에서 되살리기") { isRestoring = true }.buttonStyle(.secondary)
            }
            .padding(.top, 8)
            .disabled(work.isBusy)
            EraseButton(title: "모두 지우고 새로 시작", advisesBackup: false)
        }
        .defaultScrollAnchor(.center, for: .alignment)
        // 탭이 없는 화면이라 Router가 여는 입력 화면이 뜨지 않는다.
        .sheet(isPresented: $isRestoring) { NavigationStack { RestoreSheet() } }
    }

    private func retry() {
        work.run("아직 열 수 없어요. 앱을 업데이트해도 열리지 않으면 백업에서 되살리거나 새로 시작할 수 있어요.") {
            await model.reload()
            guard model.phase != .unreadable else { throw CocoaError(.fileReadUnknown) }
        }
    }
}

/// 시간이 걸리는 일 하나와 그 결과. 하는 동안에는 다음 일을 받지 않는다.
@MainActor
@Observable
private final class Work {
    private(set) var isBusy = false
    /// 마지막으로 한 일을 마치지 못한 까닭.
    private(set) var problem: String?

    /// 백업 파일의 문제는 그 까닭을, 나머지는 `failure`를 보여 준다.
    func run(_ failure: String, _ job: @escaping @MainActor () async throws -> Void) {
        guard !isBusy else { return }
        isBusy = true
        problem = nil
        Task {
            do { try await job() } catch { fail((error as? BackupFile.Problem)?.text ?? failure) }
            isBusy = false
        }
    }

    func fail(_ text: String) {
        problem = text
        AccessibilityNotification.Announcement(text).post()
    }

    func forget() { problem = nil }
}

// MARK: 비밀번호 입력

private struct ShowSwitch: View {
    @Binding var isOn: Bool

    var body: some View {
        // 가린 입력란에는 한글 자판이 나오지 않을 수 있다.
        SwitchRow(title: "비밀번호 보기", note: "한글을 적을 수 없으면 켜 주세요.", isOn: $isOn)
    }
}

/// 비밀번호를 적는 칸. 모양은 `EntryField`와 같다.
private struct PasswordField: View {
    let title: String
    @Binding var text: String
    let isShown: Bool
    var problem: String?
    /// 이어서 적을 칸이 있으면 자판의 다음 키로 넘어간다.
    var hasNext = false

    @ScaledMetric(relativeTo: .headline) private var line: CGFloat = 26
    @ScaledMetric(relativeTo: .headline) private var size: CGFloat = 17
    @State private var isFocused = false

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title)
                .textStyle(.caption, border ?? Palette.muted)
                .accessibilityHidden(true)
                .padding(.bottom, line)
                .frame(maxWidth: .infinity, alignment: .leading)
                // 이름을 눌러도 적을 수 있게 입력란이 이름까지 덮는다.
                .overlay {
                    PasswordInput(
                        title: title, text: $text, isFocused: $isFocused, isShown: isShown, problem: problem, hasNext: hasNext, size: size
                    )
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .frame(minHeight: 64)
                .background(Palette.paper, in: .rect(cornerRadius: 16))
                .overlay {
                    RoundedRectangle(cornerRadius: 16).strokeBorder(border ?? Palette.outline, lineWidth: border == nil ? 1 : 2)
                }
            FieldNote(problem: problem)
        }
        .scrollsIntoView(isFocused)
    }

    private var border: Color? { problem != nil ? Palette.danger : isFocused ? Palette.blue : nil }
}

/// 시스템 입력란을 감싼다. SwiftUI의 입력란은 글자를 보이면 따옴표와 줄표가 비슷한 다른 글자로 바뀌는데,
/// 그대로 잠그면 다른 휴대폰에서 같은 자판을 눌러도 파일이 열리지 않는다.
private struct PasswordInput: UIViewRepresentable {
    let title: String
    @Binding var text: String
    @Binding var isFocused: Bool
    let isShown: Bool
    let problem: String?
    let hasNext: Bool
    let size: CGFloat

    /// 이어지는 두 칸을 창에서 찾는 번호.
    private static let tag = 7_100

    func makeCoordinator() -> Coordinator { Coordinator(isFocused: $isFocused) }

    func makeUIView(context: Context) -> UITextField {
        let field = UITextField()
        field.delegate = context.coordinator
        field.addAction(UIAction { action in
            guard let typed = (action.sender as? UITextField)?.text, typed != text else { return }
            text = typed
        }, for: .editingChanged)
        field.isSecureTextEntry = !isShown
        field.autocorrectionType = .no
        field.autocapitalizationType = .none
        field.spellCheckingType = .no
        field.smartQuotesType = .no
        field.smartDashesType = .no
        field.returnKeyType = hasNext ? .next : .done
        field.tag = hasNext ? Self.tag : Self.tag + 1
        field.contentVerticalAlignment = .bottom
        field.accessibilityLabel = title
        return field
    }

    func updateUIView(_ field: UITextField, context: Context) {
        field.font = UIFont(name: Pretendard.semibold.face, size: size)
        field.textColor = UIColor(Palette.ink)
        field.tintColor = UIColor(Palette.blue)
        field.accessibilityHint = problem
        // 잠그는 동안 비밀번호를 고치면 적은 것과 다른 비밀번호로 잠긴다.
        field.isEnabled = context.environment.isEnabled
        if field.text != text { field.text = text }
        if field.isSecureTextEntry == isShown {
            field.isSecureTextEntry = !isShown
            Coordinator.keepText(field)
        }
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: UITextField, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }

    final class Coordinator: NSObject, UITextFieldDelegate {
        private let isFocused: Binding<Bool>

        init(isFocused: Binding<Bool>) { self.isFocused = isFocused }

        /// 가린 입력란은 다시 적기 시작할 때 앞의 글을 모두 지운다. 지금 글을 새로 적은 것처럼 넣어 두면 지우지 않는다.
        static func keepText(_ field: UITextField) {
            guard field.isSecureTextEntry, field.isFirstResponder, let text = field.text, !text.isEmpty else { return }
            field.text = nil
            field.insertText(text)
        }

        func textFieldDidBeginEditing(_ field: UITextField) {
            isFocused.wrappedValue = true
            Self.keepText(field)
        }

        func textFieldDidEndEditing(_ field: UITextField) {
            isFocused.wrappedValue = false
        }

        func textFieldShouldReturn(_ field: UITextField) -> Bool {
            let next = field.window?.viewWithTag(field.tag + 1)
            return next?.becomeFirstResponder() ?? field.resignFirstResponder()
        }

        /// 안드로이드와 같은 규칙이다. 너무 길거나 제어 문자가 섞이면 잘라 내지 않고 받지 않는다.
        func textField(_ field: UITextField, shouldChangeCharactersIn range: NSRange, replacementString string: String) -> Bool {
            let next = NSString(string: field.text ?? "").replacingCharacters(in: range, with: string)
            return next.utf16.count <= BackupFile.maxPassword && !next.unicodeScalars.contains { $0.properties.generalCategory == .control }
        }
    }
}

/// 떠 있는 자판을 내린다.
@MainActor
func endTyping() {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
}
