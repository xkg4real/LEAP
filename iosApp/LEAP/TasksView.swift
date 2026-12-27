import SwiftUI

/// 예정된 점검과 지난 점검.
struct TasksView: View {
    /// 맨 앞에 보여 줄 점검.
    let first: String?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var showsAll = false

    private static let limit = 5

    var body: some View {
        let book = model.book.goals
        let tasks = book.tasks.filter { $0.id == first } + book.tasks.filter { $0.id != first }
        let sources = model.sources(of: tasks)
        Page {
            VStack(alignment: .leading, spacing: 8) {
                SplitRow { PageTitle("예정된 점검") } trailing: {
                    Button("점검 추가") { router.sheet = .task(.new) }.buttonStyle(.textAction)
                }
                Note(
                    model.isExample
                        ? "예시 내역에만 반영돼요. 실제 알림을 보내지 않아요." : "확인한 날짜만 기록해요. 이체나 구독 해지를 실행하지 않아요."
                )
            }
            .padding(.horizontal, 8)
            .padding(.bottom, 4)
            if tasks.isEmpty {
                EmptyPanel(title: "예정된 점검이 없어요", note: "다음 달 명세서나 저축 목표를 다시 확인할 날을 정해 보세요.") {}
            }
            ForEach(tasks) { task in
                TaskCard(task: task, goal: book.goals.first { $0.id == task.goalID }, source: task.ideaKey.flatMap { sources[$0] })
            }
            if !book.checked.isEmpty { history(book.checked) }
        }
        .barTitle("점검 일정")
    }

    @ViewBuilder
    private func history(_ checked: [CheckedTask]) -> some View {
        SectionTitle("지난 점검")
            .padding(.horizontal, 8)
            .padding(.top, 8)
        Panel(top: 8) {
            ForEach(showsAll ? checked : Array(checked.prefix(Self.limit))) { item in
                Button { router.sheet = .task(.edit(item.taskID)) } label: {
                    LineItem(title: item.title, note: "\(item.day) · 검토 완료", mark: Icon.check.rawValue)
                }
                .buttonStyle(.press)
            }
            if checked.count > Self.limit {
                Button { showsAll.toggle() } label: {
                    Text(showsAll ? "접기" : "전체 \(checked.count)건 보기").frame(minWidth: 44, alignment: .leading)
                }
                .buttonStyle(.textAction)
            }
        }
    }
}

private struct TaskCard: View {
    let task: TaskRow
    let goal: GoalRow?
    let source: TaskSource?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @State private var isAsking = false
    @State private var problem: String?

    var body: some View {
        Panel(bottom: 16) {
            SplitRow { SectionTitle(task.title) } trailing: {
                // 글자가 짧아 누를 자리를 넓힌다.
                Button { router.sheet = .task(.edit(task.id)) } label: { Text("수정").frame(minWidth: 44, alignment: .trailing) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(task.title) 점검 수정")
            }
            Note(task.when, Palette.blue)
            Note(reminder)
            if let goal {
                Button { router.showGoal(goal.id) } label: { LineItem(title: goal.title, note: "연결한 목표 보기", mark: Icon.goal.rawValue) }
                    .buttonStyle(.press)
            }
            if let source {
                Button { router.open(source.place) } label: {
                    LineItem(title: source.title, note: source.reason, value: source.action, mark: source.mark, ending: .pill(Palette.blue))
                }
                .buttonStyle(.press)
            } else if task.ideaKey != nil {
                Note("기록이 바뀌어 원래 제안은 더 이상 표시되지 않아요.")
            }
            if task.isDue { complete }
        }
        .problemAlert($problem)
    }

    private var reminder: String {
        if model.isExample { return "체험용 점검" }
        if !task.reminds { return "앱에서만 확인" }
        if !reminders.isOn(model) || reminders.access != .allowed { return "알림 꺼짐" }
        return reminders.hasFailed ? "알림 예약 확인 필요" : "오전 9시 무렵 알림"
    }

    private var complete: some View {
        let question = "‘\(task.title)’ 검토를 마쳤나요?"
        let next = task.next.map { " 다음 점검일은 \($0)이에요." } ?? ""
        return Button("검토 완료") { isAsking = true }
            .buttonStyle(.secondary)
            .disabled(model.isSaving)
            .padding(.top, 8)
            .alert(question, isPresented: $isAsking) {
                Button("검토 기록") {
                    Task {
                        let failure = await model.completeTask(task.id)
                        problem = failure
                        if failure == nil { router.say("오늘 점검을 마쳤어요.\(next)") }
                    }
                }
                Button("나중에", role: .cancel) {}
            } message: {
                Text("점검 기록만 남겨요. 납입 확인과 목표 달성률은 바뀌지 않아요.\(next)")
            }
    }
}

// MARK: 만들기와 고치기

struct TaskSheet: View {
    let start: TaskStart

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if case .edit(let id) = start, let task = model.finishedTask(id) {
            FinishedTaskPage(id: id, task: task)
        } else if let draft = model.taskDraft(start) {
            TaskForm(draft)
        } else {
            Page(isQuiet: true) {
                PageTitle("점검 일정이나 목표가 변경됐어요")
                Button("돌아가기") { router.sheet = nil }.buttonStyle(.secondary)
            }
            .barTitle("점검 설정")
        }
    }
}

private struct TaskForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: TaskDraft
    private let original: TaskDraft

    init(_ draft: TaskDraft) {
        _draft = State(initialValue: draft)
        original = draft
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        let keepsPlan = draft.keepsPlan && check.space != nil
        FormPage(
            bar: "점검 설정", title: isNew ? "점검 추가" : "점검 수정",
            note: "정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요.",
            action: isNew ? "점검 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, save: { await model.save(draft) },
            saved: { router.say(keepsPlan ? "점검 일정을 저장하고 계획을 보관했어요." : "\(check.day) 점검을 저장했어요.") }
        ) {
            if let goal = check.goal { Note("연결한 목표 · \(goal)", Palette.blue) }
            EntryField(
                title: "점검 이름", prompt: "예: 카드 명세서 확인", text: $draft.title, problem: check.titleProblem,
                hint: "실명이나 계좌번호를 빼고 32자 이내로 입력하세요."
            )
            VStack(alignment: .leading, spacing: 0) {
                DateRow(title: "다음 점검일", day: Binding { draft.due } set: { draft.due = $0 ?? draft.due }, start: model.today)
                FieldNote(problem: check.dateProblem)
            }
            SwitchRow(title: "매월 반복", note: check.frequency, isOn: $draft.isMonthly)
            if model.isExample {
                Note("예시 내역에만 저장해요. 실제 알림을 보내지 않아요.", Palette.blue)
            } else {
                ReminderSwitch(
                    title: "점검 알림", note: "점검일 오전 9시 무렵에 알려드려요.", offNote: "내 정보에서 결제 알림을 켜세요.", isOn: $draft.reminds
                )
            }
            if let space = check.space {
                VStack(alignment: .leading, spacing: 0) {
                    SwitchRow(title: "자금 계획도 공간에 보관", note: "보관할 공간 · \(space)", isOn: $draft.keepsPlan)
                    if keepsPlan { Note("월급·정기지출·적금·CMA 합계와 기준일만 기기에 저장해요. 같은 날 보관한 계산은 교체돼요.") }
                }
            }
            if let id = original.id { TaskRemoval(id: id, isFinished: false) }
        }
    }
}

/// 마친 점검에는 저장할 것이 없다. 기록을 보고 지울 수만 있다.
private struct FinishedTaskPage: View {
    let id: String
    let task: FinishedTask

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 10) {
                PageTitle(task.title)
                Note("검토 완료 · 납입액과 목표 달성률은 바뀌지 않았어요.")
            }
            VStack(spacing: 0) {
                ForEach(task.days, id: \.self) { LineItem(title: $0, note: "검토 완료", mark: Icon.check.rawValue, ending: .none) }
                if let goal = model.book.goals.goals.first(where: { $0.id == task.goalID }) {
                    Button { router.showGoal(goal.id) } label: { LineItem(title: goal.title, note: "연결한 목표 보기", mark: Icon.goal.rawValue) }
                        .buttonStyle(.press)
                }
            }
            TaskRemoval(id: id, isFinished: true)
        }
        .barTitle("점검 설정")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("닫기") { router.sheet = nil } }
        }
    }
}

/// 점검을 취소하거나 지난 기록을 지운다. 먼저 한 번 묻는다.
private struct TaskRemoval: View {
    let id: String
    let isFinished: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isAsking = false
    @State private var problem: String?

    var body: some View {
        Button(isFinished ? "점검 기록 삭제" : "점검 취소") { isAsking = true }
            .buttonStyle(.dangerAction)
            .disabled(model.isSaving)
            .alert(isFinished ? "점검 기록을 삭제할까요?" : "점검을 취소할까요?", isPresented: $isAsking) {
                Button(isFinished ? "기록 삭제" : "예약 취소", role: .destructive) { remove() }
                Button("유지", role: .cancel) {}
            } message: {
                Text("이 점검과 관련된 예약과 검토 기록이 지워져요. 보관한 자금 계획, 목표와 납입 기록은 유지돼요.")
            }
            .problemAlert($problem)
    }

    private func remove() {
        Task {
            problem = await model.deleteTask(id)
            guard problem == nil else { return }
            router.sheet = nil
            router.say(isFinished ? "점검 기록을 삭제했어요." : "점검을 취소했어요.")
        }
    }
}
