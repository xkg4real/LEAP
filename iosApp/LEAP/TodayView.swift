import SwiftUI

struct TodayView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        let board = book.board
        let hasCalendar = board.calendar != nil
        Page {
            if let first = board.calendar { CalendarPanel(first: first) }
            // 달력이 있으면 오늘 날짜를 그림으로 또 보여 주지 않는다.
            UrgentRecords(board: board, day: hasCalendar ? nil : book.month.day)
            if !hasCalendar, let guide = board.guide { GuidePanel(guide: guide, board: board) }
            IdeaPanel(board: board)
            if !book.goals.tasks.isEmpty { NextTasks(tasks: book.goals.tasks) }
            plans(book)
            if board.headline == .start {
                FirstDay(day: book.month.day) { BankStart() }
            } else {
                BankStart()
                later(book)
            }
        }
        // 예시를 시작하거나 기록을 통째로 바꾸면 이 화면으로 온다. 앞의 기록에서 밀어 둔 자리와 펼친 제안을 남기지 않는다.
        .id(model.run)
        .brandBar(asks: true)
    }

    /// 첫 목표와 월급·정기이체의 요약.
    @ViewBuilder
    private func plans(_ book: RecordBook) -> some View {
        if let goal = book.goals.goals.first {
            Button { router.open(.goals(goal.id)) } label: {
                Panel(top: 8, bottom: 18, rises: false) {
                    LineItem(title: goal.title, note: "나의 목표 · \(goal.kind)", mark: goal.mark)
                    GoalBar(goal: goal, location: .today)
                }
                .multilineTextAlignment(.leading)
            }
            .buttonStyle(.press(.card))
            .modifier(RisingCard())
        }
        if !book.plans.isEmpty {
            Panel(top: 8, bottom: 8) {
                Button { router.open(.bank) } label: {
                    LineItem(
                        title: "월급과 정기이체",
                        note: "\(book.month.number)월 일정 \(book.plans.count)건 · 미확인 \(book.planTotal.left)건", mark: KindMark.bank.rawValue
                    )
                }
                .buttonStyle(.press)
            }
        }
    }

    /// 달력이 말하지 않은 나머지 일정과 이 화면의 단추.
    @ViewBuilder
    private func later(_ book: RecordBook) -> some View {
        let board = book.board
        let rest = book.upcoming.filter { board.later.contains($0.id) }
        if !rest.isEmpty { Schedule(title: model.isExample ? "앞으로 나갈 돈" : "남은 결제 일정", rows: rest) }
        if !board.absent.isEmpty {
            Panel {
                SectionTitle("이번 달에 나갈 정기지출이 없어요").padding(.bottom, 8)
                ForEach(board.absent.prefix(3)) { LineButton(line: $0) }
            }
        }
        if let record = board.reviewLater {
            Panel {
                SectionTitle("다음 명세서 확인").padding(.bottom, 4)
                RecordButton(record: record)
            }
        }
        if board.calendar != nil, let guide = board.guide { GuidePanel(guide: guide, board: board) }
        // 묶는 상자를 두면 단추가 하나도 없는 예시에서 빈자리가 남는다.
        Group {
            if !model.isExample {
                Button("정기지출 추가") { router.sheet = .expense(nil) }.buttonStyle(.primary).guided("정기지출 추가")
            }
            if !book.expenses.isEmpty || !book.records.isEmpty {
                Button("해지 방법 찾기") { router.sheet = .cancel(nil) }.buttonStyle(.secondary).guided("해지 방법 찾기")
                    .accessibilityIdentifier("today-find-cancel")
            }
        }
        .padding(.top, 4)
        if model.isExample {
            Panel(top: 8, bottom: 8) {
                Button { router.open(.assistant) } label: {
                    LineItem(title: "AI에게 묻기", note: "이번 달 정기지출 얼마야?", mark: KindMark.chat.rawValue)
                }
                .buttonStyle(.press)
            }
        }
    }
}

// MARK: 한 줄

/// 정기지출, 입출금, 자산 한 줄. 누르면 고치거나 자세히 본다.
struct LineButton: View {
    let line: TodayBook.Line

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.open(line.target) } label: {
            LineItem(title: line.title, note: line.note, value: line.price, mark: line.mark)
        }
        .buttonStyle(.press)
    }
}

/// 해지 기록 한 줄. 누르면 그 기록의 결제 확인을 연다.
struct RecordButton: View {
    let record: RecordRow

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.open(.record(record.id)) } label: {
            LineItem(
                title: record.service.name, note: record.caption, value: record.chip, mark: record.service.mark,
                ending: .pill(record.stage.tone)
            )
        }
        .buttonStyle(.press)
    }
}

/// 해지 안내로 바로 들어가는 서비스. 몇 곳만 권한다.
private struct QuickServices: View {
    @Environment(Router.self) private var router

    var body: some View {
        ForEach(CancelService.quick) { service in
            Button { router.sheet = .cancel(service) } label: { LineItem(title: service.name, mark: service.mark) }
                .buttonStyle(.press)
        }
    }
}

// MARK: 카드

private struct NextTasks: View {
    let tasks: [TaskRow]

    @Environment(Router.self) private var router

    var body: some View {
        Panel {
            SectionBar { SectionTitle("다음 점검") } action: {
                Button("전체 \(tasks.count)건") { router.open(.tasks(nil)) }.buttonStyle(.editAction)
            }
            .padding(.bottom, 6)
            ForEach(tasks.prefix(2)) { task in
                Button { router.open(.tasks(task.id)) } label: {
                    LineItem(title: task.title, note: task.when, mark: KindMark.task.rawValue)
                }
                .buttonStyle(.press)
            }
        }
    }
}

/// 직접 적은 기록에서 고른 제안. 확인할 화면만 열고 기록은 바꾸지 않는다.
private struct IdeaPanel: View {
    let board: TodayBook

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isExpanded = false
    @State private var isManaging = false
    @State private var problem: String?

    var body: some View {
        if !board.ideas.isEmpty || board.hasPausedIdeas {
            Panel(bottom: 10) {
                SectionBar { SectionTitle("LEAP의 제안") } action: {
                    if !board.ideas.isEmpty {
                        Button(isManaging ? "닫기" : "제안 관리") { isManaging.toggle() }
                            .buttonStyle(.editAction)
                    }
                }
                Note("적어 둔 기록에서 챙길 일을 골랐어요.").padding(.top, 4).padding(.bottom, 6)
                let expanded = isExpanded || isManaging
                let count = board.picks.count
                ForEach(expanded ? Array(board.ideas.prefix(count)) : board.picks, content: suggestion)
                Unfold(isOpen: expanded) {
                    ForEach(board.ideas.dropFirst(count), content: suggestion)
                }
                if !isManaging, board.ideas.count > board.picks.count {
                    Button(isExpanded ? "접기" : "전체 \(board.ideas.count)건") { isExpanded.toggle() }
                        .buttonStyle(.editAction)
                }
                if board.hasPausedIdeas {
                    Button("오늘 숨긴 제안 다시 보기") { pause(nil) }.buttonStyle(.editAction)
                }
            }
            .problemAlert($problem)
        }
    }

    @ViewBuilder
    private func suggestion(_ idea: TodayBook.Idea) -> some View {
        Button { router.open(idea.target) } label: {
            LineItem(
                title: idea.title, note: idea.reason, value: idea.action, mark: idea.mark,
                ending: .pill(idea.isBilling ? Palette.danger : Palette.blue)
            )
        }
        .buttonStyle(.press)
        Unfold(isOpen: isManaging) { choices(idea) }
    }

    private func choices(_ idea: TodayBook.Idea) -> some View {
        InlineActions {
            Button("오늘은 숨기기") { pause(idea.id) }.accessibilityLabel("\(idea.title) 오늘은 숨기기")
        } trailing: {
            book(idea)
        }
    }

    @ViewBuilder
    private func book(_ idea: TodayBook.Idea) -> some View {
        if let task = idea.taskID {
            let other = model.book.goals.tasks.first { $0.id == task && $0.otherMonthPlanNote != nil }
            let label = other.map { "\($0.day) 점검 보기" } ?? "예약 보기"
            Button(label) { router.open(.tasks(task)) }.accessibilityLabel("\(idea.title) \(label)")
        } else {
            Button("점검 예약") { router.sheet = .task(idea.start) }.accessibilityLabel("\(idea.title) 점검 예약")
        }
    }

    private func pause(_ key: String?) {
        // 빨리 두 번 눌렀을 때 숨기고도 저장하지 못했다고 하지 않게 한다.
        guard !model.isSaving else { return }
        Task {
            let result = await model.pauseIdea(key)
            problem = result.problem
            guard problem == nil else { return }
            if key == nil { router.say("숨긴 제안을 다시 표시해요.") } else { router.say("내일 다시 제안할게요.", undo: result.undo) }
        }
    }
}

/// 제안과 목표의 작은 단추 둘. 둘 다 한 줄로 들어갈 때만 나란히 놓는다.
struct InlineActions<Leading: View, Trailing: View>: View {
    @ViewBuilder let leading: Leading
    @ViewBuilder let trailing: Trailing

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                leading
                Spacer(minLength: 0)
                trailing
            }
            VStack(alignment: .leading, spacing: 0) {
                leading
                trailing
            }
        }
        .buttonStyle(.editAction)
    }
}

/// 확인할 해지 기록과, 해지를 신청한 뒤에 결제된 기록. 있을 때만 보인다.
private struct UrgentRecords: View {
    let board: TodayBook
    /// 큰 제목 옆의 그림에 적을 오늘 날짜.
    let day: Int?

    var body: some View {
        if !board.due.isEmpty {
            Panel {
                Headline(Text("해지한 구독 \(Text("\(board.due.count)개").foregroundStyle(Palette.blue)),\n정말 결제가 멈췄나요?"), day: day)
                    .padding(.bottom, 12)
                ForEach(board.due) { RecordButton(record: $0) }
            }
        }
        if !board.charged.isEmpty {
            Panel {
                // 큰 제목은 한 화면에 하나만 둔다.
                if board.due.isEmpty {
                    Headline("해지 신청 후 확인한 결제가\n\(board.charged.count)건 있어요").padding(.bottom, 12)
                } else {
                    SectionTitle("추가 결제 확인")
                }
                ForEach(board.charged) { RecordButton(record: $0) }
            }
        }
    }
}

/// 달력에 보여 줄 일정이 없을 때 대신 하는 안내.
private struct GuidePanel: View {
    let guide: TodayBook.Guide
    let board: TodayBook

    @Environment(Router.self) private var router

    var body: some View {
        Panel {
            switch guide {
            case .review:
                Headline("다음 결제 확인일은\n\(board.nextReviewDay)이에요").padding(.bottom, 8)
                if let record = board.nextReview { RecordButton(record: record) }
            case .noneThisMonth:
                Headline("이번 달에 나갈\n정기지출이 없어요").padding(.bottom, 10)
                Note("합계에서 뺀 항목은 정기지출 추가에서 다시 넣을 수 있어요.")
            case .reviewed:
                Headline("해지 기록 확인을 마쳤어요").padding(.bottom, 12)
                Button { router.showSubscriptions(records: true) } label: {
                    LineItem(title: "확인한 기록 보기", mark: KindMark.history.rawValue)
                }
                .buttonStyle(.press)
            case .explore:
                Headline("어떤 구독을\n해지하고 싶나요?").padding(.bottom, 10)
                Note("결제처별 해지 방법을 보고, 다음 결제일에 다시 청구됐는지 확인해 보세요.").padding(.bottom, 18)
                QuickServices()
                Rule().padding(.top, 12).padding(.bottom, 20)
                Note("이 화면은 가상의 날짜와 금액을 사용해요. 금융 계정이나 결제 알림에 접근하지 않아요.").padding(.bottom, 8)
            }
        }
    }
}

/// 카드 안에서 크게 말하는 글. 날짜를 넘기면 옆에 달력 그림을 놓는다.
private struct Headline: View {
    let text: Text
    let day: Int?

    @Environment(\.dynamicTypeSize) private var typeSize

    init(_ text: Text, day: Int? = nil) {
        self.text = text
        self.day = day
    }

    init(_ text: String, day: Int? = nil) { self.init(Text(text), day: day) }

    var body: some View {
        HStack(spacing: 12) {
            text
                .textStyle(.title)
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: .infinity, alignment: .leading)
            // 글자가 커지면 두 줄로 나눈 글이 더 쪼개지므로 그림을 뺀다.
            if let day, typeSize < .xxLarge { CalendarMark(day: day) }
        }
    }
}

/// 정기지출도 해지 기록도 없을 때의 안내.
private struct FirstDay<Bank: View>: View {
    let day: Int
    @ViewBuilder let bank: Bank

    @Environment(Router.self) private var router
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.guideStep) private var guide
    @Environment(\.dynamicTypeSize) private var typeSize

    @ViewBuilder private var actions: some View {
        Button("정기지출 추가") { router.sheet = .expense(nil) }.buttonStyle(.primary).guided("정기지출 추가")
        Button("해지 방법 찾기") { router.sheet = .cancel(nil) }.buttonStyle(.secondary).guided("해지 방법 찾기")
    }

    var body: some View {
        let shortGuide = height == .compact && guide != nil
        Panel(bottom: 20) {
            // 가로 화면의 안내 막대가 두 번째 단추를 덮지 않도록 두 단추부터 보여 준다.
            if shortGuide {
                if typeSize.isAccessibilitySize {
                    VStack(spacing: 10) { actions }.padding(.bottom, 20)
                } else {
                    HStack(spacing: 12) { actions }.padding(.bottom, 20)
                }
            }
            Headline("구독과 고정비를\n한곳에서 관리해요", day: day)
            Note("넷플릭스나 통신비 하나만 적어 보세요. 다음 결제일을 달력에서 알려드려요.")
                .padding(.top, 12)
            if !shortGuide {
                VStack(spacing: 10) { actions }.padding(.top, 20)
            }
        }
        bank
        Panel {
            SectionTitle("구독 해지 안내")
            Note("서비스를 고르면 결제처에 맞는 해지 방법을 알려드려요.")
                .padding(.top, 6)
                .padding(.bottom, 12)
            QuickServices()
        }
    }
}
