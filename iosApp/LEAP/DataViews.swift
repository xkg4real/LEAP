import SwiftUI
import UniformTypeIdentifiers

/// 내 정보 → 데이터 관리.
struct DataView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("저장한 기록을 관리해요")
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
            Note("자동 점검 규칙과 실행 기록은 백업에 포함되지 않아요. 백업을 되살리면 기존 규칙과 실행 기록은 지워져요.")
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
        VStack(alignment: .leading, spacing: 12) {
            Button(title) { isAsking = true }
                .buttonStyle(.dangerAction)
                .disabled(work.isBusy)
                .alert("모든 기록을 지울까요?", isPresented: $isAsking) {
                    Button("모두 지우기", role: .destructive, action: erase)
                    Button("취소", role: .cancel) {}
                } message: {
                    Text("지우면 되돌릴 수 없고 처음 상태로 돌아가요." + (advisesBackup ? " 남겨 둘 기록이 있다면 먼저 백업 파일을 만드세요." : ""))
                }
            Problem(text: work.problem)
        }
    }

    private func erase() {
        work.run("지우지 못했어요. 다시 시도해도 지워지지 않으면 LEAP을 삭제했다가 다시 설치해 주세요.") {
            guard await model.eraseEverything() else { throw CocoaError(.fileWriteUnknown) }
            LaunchDay.clear()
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
    @State private var draft = BackupDraft()
    @State private var trail = StepTrail()
    /// 위치를 기다리는 잠근 파일.
    @State private var file: URL?
    @State private var isMoving = false

    var body: some View {
        StepFlow(
            bar: "백업 만들기", trail: $trail, draft: $draft, original: BackupDraft(), review: "이대로 백업할까요?",
            mark: KindMark.lock.rawValue, title: "LEAP 백업 파일", subtitle: "비밀번호로 잠근 파일 하나예요",
            saving: Saving(label: work.isBusy ? "잠그는 중이에요" : "저장할 위치 고르기", isReady: !work.isBusy && draft.isSame, save: lock),
            asksToLeave: false, items: { $0.questions }, answer: answer
        ) { _ in
            EmptyView()
        } top: {
        } more: {
            if let again = draft.missingConfirmation { retype(again) }
            Note("LEAP은 이 파일을 어디에도 보내지 않아요. iCloud Drive 같은 클라우드 위치를 고르면 잠긴 파일이 그 서비스에 올라가요.").padding(.top, 14)
            Problem(text: work.problem).padding(.top, 12)
        }
        .fileMover(isPresented: $isMoving, file: file, onCompletion: finish, onCancellation: BackupFile.discard)
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<BackupDraft>) -> some View {
        if item.key == "password" {
            SecretField(item, text: reply.$draft.password, id: "backupPassword")
        } else {
            SecretField(item, title: "비밀번호 한 번 더", text: reply.$draft.again, id: "backupAgain")
        }
    }

    /// 비밀번호만 고치고 다시 적는 창을 닫으면 저장할 수 없다. 이 질문은 확인 화면에 줄이 없어 여기서 다시 연다.
    private func retype(_ item: StepItem) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            AnswerNote(problem: item.problem, hint: item.hint)
            Button("비밀번호 한 번 더 적기") { trail = trail.going(to: item.key) }.buttonStyle(.textAction)
        }
        .padding(.top, 12)
    }

    /// 잠근 파일을 옮길 곳을 고르게 한다. 파일을 옮겨야 끝나므로 화면을 닫지 않는다. 못 한 까닭은 확인 화면에 적는다.
    private func lock() async -> String? {
        await work.perform("백업을 만들지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요.") {
            file = try await model.exportBackup(password: draft.password)
            isMoving = true
        }
        return ""
    }

    private func finish(_ result: Result<URL, any Error>) {
        BackupFile.discard()
        switch result {
        case .success:
            router.sheet = nil
            router.say("백업 파일을 저장했어요", isDone: true)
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
    @State private var isPicking = false
    @State private var isAsking = false

    var body: some View {
        Page(isQuiet: true) {
            PageTitle(model.phase == .unreadable ? "백업에서 되살리기" : "어떤 백업으로 되살릴까요?")
            if let opened {
                preview(opened)
            } else if let file {
                unlock(file)
            } else {
                Note("LEAP에서 만든 .leapbackup 파일을 골라 주세요. 내용을 먼저 보여 드리고, 확인하기 전에는 아무것도 바꾸지 않아요.")
                Problem(text: work.problem)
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
        SecretField(StepItem(key: "password", name: "비밀번호", prompt: "비밀번호"), text: $password, id: "restorePassword")
            .environment(\.asking, Asking(done: endTyping))
        Problem(text: work.problem)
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
        Problem(text: warning)
        Note("되살리면 이 기기의 자동 점검 규칙과 실행 기록도 지워져요.")
        if backup.hasDetected {
            Note("감지한 내역은 안드로이드에서만 볼 수 있어 되살리지 않아요. 백업 파일에는 그대로 있어요.")
        }
        Problem(text: work.problem)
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
            Problem(text: work.problem)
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

/// 하지 못한 까닭과 되살리기 전의 주의. 못 한 까닭은 생길 때 `Work`가 소리로도 알린다.
private struct Problem: View {
    let text: String?

    var body: some View { if let text { Note(text, Palette.danger) } }
}

/// 시간이 걸리는 일 하나와 그 결과. 하는 동안에는 다음 일을 받지 않는다.
@MainActor
@Observable
private final class Work {
    private(set) var isBusy = false
    /// 마지막으로 한 일을 마치지 못한 까닭.
    private(set) var problem: String?

    /// 백업 파일의 문제는 그 까닭을, 나머지는 `failure`를 보여 준다.
    func perform(_ failure: String, _ job: @MainActor () async throws -> Void) async {
        guard !isBusy else { return }
        isBusy = true
        problem = nil
        do { try await job() } catch { fail((error as? BackupFile.Problem)?.text ?? failure) }
        isBusy = false
    }

    func run(_ failure: String, _ job: @escaping @MainActor () async throws -> Void) { Task { await perform(failure, job) } }

    func fail(_ text: String) {
        problem = text
        AccessibilityNotification.Announcement(text).post()
    }

    func forget() { problem = nil }
}

/// 떠 있는 자판을 내린다.
@MainActor
func endTyping() {
    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
}
