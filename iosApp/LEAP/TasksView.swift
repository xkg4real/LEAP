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
            SplitRow { PageTitle("예정된 점검") } trailing: {
                Button("점검 추가") { router.sheet = .task(.new) }.buttonStyle(.editAction)
            }
            .titleLine()
            Note(
                model.isExample
                    ? "예시 내역에만 반영돼요. 실제 알림을 보내지 않아요." : "확인한 날짜만 기록해요. 이체나 구독 해지를 실행하지 않아요."
            )
            .padding(.horizontal, 12)
            .padding(.bottom, 4)
            if tasks.isEmpty {
                EmptyPanel(title: "예정된 점검이 없어요", note: "다음 달 명세서나 저축 목표를 다시 확인할 날을 정해 보세요.") {
                    Button(book.checked.isEmpty ? "첫 점검 예약" : "다음 점검 예약") { router.sheet = .task(.new) }.buttonStyle(.primary)
                }
            }
            ForEach(tasks) { task in
                TaskCard(task: task, goal: book.goals.first { $0.id == task.goalID }, source: task.ideaKey.flatMap { sources[$0] })
            }
            if !book.checked.isEmpty { history(book.checked) }
        }
        .barTitle("점검 일정")
    }

    private func historyRow(_ item: CheckedTask) -> some View {
        Button { router.sheet = .task(.edit(item.taskID)) } label: {
            LineItem(title: item.title, note: "\(item.day) · 검토 완료", mark: KindMark.check.rawValue)
        }
        .buttonStyle(.press)
    }

    private func history(_ checked: [CheckedTask]) -> some View {
        Panel {
            SectionTitle("지난 점검").padding(.bottom, 4)
            ForEach(checked.prefix(Self.limit), content: historyRow)
            Unfold(isOpen: showsAll) {
                ForEach(checked.dropFirst(Self.limit), content: historyRow)
            }
            if checked.count > Self.limit {
                Button { showsAll.toggle() } label: {
                    Text(showsAll ? "접기" : "전체 \(checked.count)건 보기").frame(minWidth: 44, alignment: .leading)
                }
                .buttonStyle(.editAction)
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
            SectionBar { SectionTitle(task.title) } action: {
                // 글자가 짧아 누를 자리를 넓힌다.
                Button { router.sheet = .task(.edit(task.id)) } label: { Text("수정").frame(minWidth: 44, alignment: .trailing) }
                    .buttonStyle(.editAction)
                    .accessibilityLabel("\(task.title) 점검 수정")
            }
            .padding(.bottom, 4)
            Note(task.when, Palette.blue)
            Note(reminder)
            if let goal {
                Button { router.open(.goals(goal.id)) } label: { LineItem(title: goal.title, note: "연결한 목표 보기", mark: goal.mark) }
                    .buttonStyle(.press)
            }
            if let note = task.otherMonthPlanNote {
                Note(note)
            } else if let source {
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
            .padding(.top, 14)
            .alert(question, isPresented: $isAsking) {
                Button("검토 기록") {
                    Task {
                        let failure = await model.completeTask(task.id)
                        problem = failure
                        if failure == nil { router.say("오늘 점검을 마쳤어요.\(next)", isDone: true) }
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
            TaskForm(draft, isHanded: isHanded)
        } else {
            Page(isQuiet: true) {
                PageTitle("점검 일정이나 목표가 변경됐어요")
                Button("돌아가기") { router.sheet = nil }.buttonStyle(.secondary)
            }
            .barTitle("점검 설정")
        }
    }

    /// 목표나 제안에서 시작하면 이름과 날짜가 이미 차 있다.
    private var isHanded: Bool {
        switch start {
        case .goal, .idea: true
        case .new, .edit: false
        }
    }
}

private struct TaskForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @State private var draft: TaskDraft
    @State private var trail: StepTrail
    /// 지우고 닫히는 동안 보일, 지우기 전의 모습.
    @State private var kept: Shown?
    private let original: TaskDraft

    private struct Shown {
        let items: [StepItem]
        let check: TaskCheck
    }

    init(_ draft: TaskDraft, isHanded: Bool) {
        _draft = State(initialValue: draft)
        _trail = State(initialValue: StepTrail(isSaved: draft.id != nil, isHanded: isHanded))
        original = draft
    }

    var body: some View {
        let shown = kept ?? Shown(items: items(draft), check: model.check(draft))
        let check = shown.check
        StepFlow(
            bar: "점검 설정", trail: $trail, draft: $draft, original: original, mark: KindMark.task.rawValue, title: check.header, subtitle: check.subtitle,
            saving: Saving(
                label: original.id == nil ? "점검 저장" : "수정 저장", isReady: check.isReady, save: { await model.save(draft) },
                saved: { router.say(check.message, isDone: true) }
            ),
            items: { kept?.items ?? items($0) }, answer: answer
        ) { item in
            if let row = item.row { toggle(item.key, row) }
        } top: {
            Note(TaskText.note).padding(.top, 8)
            if model.isExample { Note("예시 내역에만 저장해요. 실제 알림을 보내지 않아요.", Palette.blue) }
        } more: {
            if check.keepsPlan { Note("월급·정기지출·적금·CMA 합계와 기준일만 기기에 저장해요. 같은 날 보관한 계산은 교체돼요.").padding(.top, 12) }
            if draft.reminds, reminders.isOn(model) { ReminderNotice() }
            if let id = original.id {
                TaskRemoval(isFinished: false) {
                    kept = shown
                    let problem = await model.deleteTask(id)
                    if problem != nil { kept = nil }
                    return problem
                }
                .padding(.top, 12)
            }
        }
    }

    private func items(_ draft: TaskDraft) -> [StepItem] { model.questions(draft, reminders: reminders.isOn(model)) }

    @ViewBuilder
    private func toggle(_ key: String, _ row: StepItem.Switch) -> some View {
        switch key {
        case "repeat": SwitchRow(title: row.title, note: row.note, isOn: $draft.isMonthly)
        // 전체 알림이 꺼져 있을 때의 말도 줄에 이미 담겨 온다.
        case "alarm": ReminderSwitch(title: row.title, note: row.note, offNote: row.note, showsNotice: false, isOn: $draft.reminds)
        default: SwitchRow(title: row.title, note: row.note, isOn: $draft.keepsPlan)
        }
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<TaskDraft>) -> some View {
        switch item.key {
        case "title":
            NameField(item, title: "점검 이름", text: reply.$draft.title, id: "taskTitle", limit: EntryLimit.task)
        case "due":
            MonthGrid(selected: reply.draft.due, today: model.today, id: "taskDate") { day in reply.pick { $0.due = day } }
            AnswerNote(problem: item.problem, hint: item.hint).padding(.top, 10)
        case "monthly":
            ChoiceTiles(
                title: item.name, [StepChoice(value: false, title: "한 번만"), StepChoice(value: true, title: "매월 반복")], selected: reply.draft.isMonthly
            ) { isMonthly in reply.pick { $0.isMonthly = isMonthly } }
        default:
            if let hint = item.hint { Note(hint) }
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
                ForEach(task.days, id: \.self) { LineItem(title: $0, note: "검토 완료", mark: KindMark.check.rawValue, ending: .none) }
                if let goal = model.book.goals.goals.first(where: { $0.id == task.goalID }) {
                    Button { router.open(.goals(goal.id)) } label: { LineItem(title: goal.title, note: "연결한 목표 보기", mark: goal.mark) }
                        .buttonStyle(.press)
                }
            }
            TaskRemoval(isFinished: true) { await model.deleteTask(id) }
        }
        .barTitle("점검 설정")
        .toolbar {
            ToolbarItem(placement: .cancellationAction) { Button("닫기") { router.sheet = nil } }
        }
    }
}

/// 점검을 취소하거나 지난 기록을 지운다. 먼저 한 번 묻는다.
private struct TaskRemoval: View {
    let isFinished: Bool
    let delete: @MainActor () async -> String?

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
            problem = await delete()
            guard problem == nil else { return }
            router.sheet = nil
            router.say(TaskText.removed(isFinished: isFinished))
        }
    }
}
