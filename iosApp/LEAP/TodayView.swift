import SwiftUI

struct TodayView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        let board = book.board
        Page {
            if book.expenses.contains(where: { $0.group != .excluded }) {
                Button { router.open(.month) } label: { SpendSummary(title: "이번 달 정기지출", month: book.month, isLink: true) }
                    .buttonStyle(.press)
            }
            if !book.goals.tasks.isEmpty { NextTasks(tasks: book.goals.tasks) }
            if !board.isUrgent { IdeaPanel(board: board) }
            if board.headline == .start {
                plans(book)
                FirstDay(day: book.month.day) { BankStart() }
            } else {
                HeadlinePanel(book: book)
                if board.isUrgent { IdeaPanel(board: board) }
                plans(book)
                BankStart()
                later(book)
            }
        }
        .brandBar(asks: true)
    }

    /// 첫 목표와 월급·정기이체의 요약.
    @ViewBuilder
    private func plans(_ book: RecordBook) -> some View {
        if let goal = book.goals.goals.first {
            Button { router.showGoal(goal.id) } label: {
                Panel(top: 8, bottom: 18) {
                    LineItem(title: goal.title, note: "나의 목표 · \(goal.kind)", mark: goal.mark)
                    GoalBar(goal: goal)
                }
                .multilineTextAlignment(.leading)
            }
            .buttonStyle(.press)
        }
        if !book.plans.isEmpty {
            Panel(top: 6, bottom: 6) {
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

    /// 큰 제목에서 말하지 않은 나머지 일정과 이 화면의 단추.
    @ViewBuilder
    private func later(_ book: RecordBook) -> some View {
        let board = book.board
        if !board.due.isEmpty, !board.charged.isEmpty {
            Panel {
                SectionTitle("추가 결제 확인")
                ForEach(board.charged) { RecordButton(record: $0) }
            }
        }
        let rest = book.upcoming.filter { board.later.contains($0.id) }
        if !rest.isEmpty { Schedule(title: model.isExample ? "앞으로 나갈 돈" : "남은 결제 일정", rows: rest) }
        if let record = board.reviewLater {
            Panel {
                SectionTitle("다음 명세서 확인")
                RecordButton(record: record)
            }
        }
        VStack(spacing: 12) {
            if !model.isExample {
                Button("정기지출 추가") { router.sheet = .expense(nil) }.buttonStyle(.primary).guided("정기지출 추가")
            }
            if !book.expenses.isEmpty || !book.records.isEmpty {
                Button("해지 방법 찾기") { router.sheet = .cancel(nil) }.buttonStyle(.secondary).guided("해지 방법 찾기")
            }
        }
        .padding(.top, 4)
        if model.isExample {
            Panel(top: 4, bottom: 4) {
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

/// 해지 안내로 바로 들어가는 서비스. 해지 페이지를 열 수 있는 것만 권한다.
private struct QuickServices: View {
    @Environment(Router.self) private var router

    var body: some View {
        ForEach(CancelService.withLink) { service in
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
        Panel(top: 12, bottom: 8) {
            HStack(spacing: 12) {
                SectionTitle("다음 점검").frame(maxWidth: .infinity, alignment: .leading)
                Button("전체 \(tasks.count)건") { router.open(.tasks(nil)) }.buttonStyle(.textAction)
            }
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
                HStack(spacing: 12) {
                    SectionTitle("LEAP의 제안").frame(maxWidth: .infinity, alignment: .leading)
                    if !board.ideas.isEmpty {
                        Button { isManaging.toggle() } label: {
                            Text(isManaging ? "닫기" : "제안 관리").frame(minWidth: 44, alignment: .trailing)
                        }
                        .buttonStyle(.textAction)
                    }
                }
                .padding(.bottom, 6)
                let shown = isExpanded || isManaging ? board.ideas : board.picks
                ForEach(shown) { idea in
                    if idea.id != shown.first?.id { Rule() }
                    Button { router.open(idea.target) } label: {
                        LineItem(
                            title: idea.title, note: idea.reason, value: idea.action, mark: idea.mark,
                            ending: .pill(idea.isBilling ? Palette.danger : Palette.blue)
                        )
                    }
                    .buttonStyle(.press)
                    if isManaging { choices(idea) }
                }
                if !isManaging, board.ideas.count > board.picks.count {
                    Button { isExpanded.toggle() } label: {
                        Text(isExpanded ? "접기" : "전체 \(board.ideas.count)건").frame(minWidth: 44, alignment: .leading)
                    }
                    .buttonStyle(.textAction)
                }
                if board.hasPausedIdeas {
                    Button("오늘 숨긴 제안 다시 보기") { pause(nil) }.buttonStyle(.textAction)
                }
            }
            .problemAlert($problem)
        }
    }

    private func choices(_ idea: TodayBook.Idea) -> some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                hide(idea)
                Spacer(minLength: 0)
                book(idea)
            }
            VStack(alignment: .leading, spacing: 0) {
                hide(idea)
                book(idea)
            }
        }
        .buttonStyle(.textAction)
    }

    private func hide(_ idea: TodayBook.Idea) -> some View {
        Button("오늘은 숨기기") { pause(idea.id) }.accessibilityLabel("\(idea.title) 오늘은 숨기기")
    }

    @ViewBuilder
    private func book(_ idea: TodayBook.Idea) -> some View {
        if let task = idea.taskID {
            Button("예약 보기") { router.open(.tasks(task)) }.accessibilityLabel("\(idea.title) 예약 보기")
        } else {
            Button("점검 예약") { router.sheet = .task(idea.start) }.accessibilityLabel("\(idea.title) 점검 예약")
        }
    }

    private func pause(_ key: String?) {
        Task {
            let result = await model.pauseIdea(key)
            problem = result.problem
            guard problem == nil else { return }
            if key == nil { router.say("숨긴 제안을 다시 표시해요.") } else { router.say("내일 다시 제안할게요.", undo: result.undo) }
        }
    }
}

/// 오늘 가장 먼저 볼 것 하나를 크게 말하고, 바로 볼 수 있게 그 기록을 아래에 놓는다.
private struct HeadlinePanel: View {
    let book: RecordBook

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let board = book.board
        Panel(bottom: board.headline == .allPassed ? 20 : 12) {
            switch board.headline {
            case .due:
                Headline(Text("오늘 확인할 구독이\n\(Text("\(board.due.count)개").foregroundStyle(Palette.blue)) 있어요"), day: book.month.day)
                    .padding(.bottom, 12)
                ForEach(board.due) { RecordButton(record: $0) }
            case .charged:
                Headline("해지 신청 후 확인한 결제가\n\(board.charged.count)건 있어요").padding(.bottom, 12)
                ForEach(board.charged) { RecordButton(record: $0) }
            case .next:
                Headline(nextTitle).padding(.bottom, 8)
                if let next = board.next { LineButton(line: next) }
            case .review:
                Headline("다음 결제 확인일은\n\(board.nextReviewDay)이에요").padding(.bottom, 8)
                if let record = board.nextReview { RecordButton(record: record) }
            case .noneThisMonth:
                Headline("이번 달에 나갈\n정기지출이 없어요").padding(.bottom, 8)
                ForEach(board.absent.prefix(3)) { LineButton(line: $0) }
            case .allPassed:
                Headline("이번 달 결제 예정일이\n모두 지났어요").padding(.bottom, 10)
                Note("실제로 결제됐는지는 명세서에서 확인해 주세요.")
            case .reviewed:
                Headline("해지 기록 확인을 마쳤어요").padding(.bottom, 12)
                Button { router.showSubscriptions(records: true) } label: {
                    LineItem(title: "확인한 기록 보기", mark: KindMark.history.rawValue)
                }
                .buttonStyle(.press)
            case .start, .explore:
                Headline("어떤 구독을\n해지하고 싶나요?").padding(.bottom, 10)
                Note("결제처별 해지 방법을 보고, 다음 결제일에 다시 청구됐는지 확인해 보세요.").padding(.bottom, 18)
                QuickServices()
                Rule().padding(.top, 12).padding(.bottom, 20)
                Note("이 화면은 가상의 날짜와 금액을 사용해요. 금융 계정이나 결제 알림에 접근하지 않아요.").padding(.bottom, 8)
            }
        }
    }

    private var nextTitle: String {
        let day = book.upcoming.first?.day ?? ""
        return model.isExample ? "다음 결제는 \(day)이에요" : day == "오늘" ? "오늘 결제 예정이에요" : "다음 결제 예정일은\n\(day)이에요"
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

    var body: some View {
        Panel(bottom: 20) {
            Headline("구독과 고정비를\n한곳에서 관리해요", day: day)
            Note("목록에 없는 구독이나 같은 서비스의 다른 계정, 달러로 내는 구독도 등록할 수 있어요.")
                .padding(.top, 12)
                .padding(.bottom, 20)
            // 처음 안내가 말하는 두 단추다. 밀지 않아도 보이는 곳에 함께 둔다.
            VStack(spacing: 10) {
                Button("정기지출 추가") { router.sheet = .expense(nil) }.buttonStyle(.primary).guided("정기지출 추가")
                Button("해지 방법 찾기") { router.sheet = .cancel(nil) }.buttonStyle(.secondary).guided("해지 방법 찾기")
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
