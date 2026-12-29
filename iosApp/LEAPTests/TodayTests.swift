import Foundation
import Testing
@testable import LEAP

/// 무엇을 먼저 보여 줄지는 `shared`의 시험이 확인한다. 여기서는 그 결과가 화면의 값과 갈 곳으로 옮겨지는지를 본다.
@MainActor
struct TodayTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    private func netflix(_ model: LedgerModel, due: Int64 = 0, reminds: Bool = false) -> FollowUpDraft {
        FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today - 9, due: model.today + due, reminds: reminds)
    }

    // MARK: 오늘 화면

    @Test func startsWithTheGuideAndThenShowsTheCalendar() async throws {
        let model = await open()
        #expect(model.book.board == TodayBook())

        let day = model.book.month.day
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "\(day)")) == nil)
        let board = model.book.board
        #expect(board.headline == .next && board.guide == nil && board.later.isEmpty && board.due.isEmpty && board.charged.isEmpty)
        let shown = try #require(board.calendar.first?.day(model.today)?.lines.first)
        #expect(shown.id == "pay:netflix" && shown.note == "구독료 · 예정" && shown.price == "17,000원")
        #expect(shown.target == .sheet(.expense("netflix")))
        // 알림 목록에는 날짜를 적는다.
        let payment = try #require(board.payments.first)
        #expect(board.payments.count == 1 && payment.note == "\(model.book.month.number)월 \(day)일 · 예정")
        #expect(payment.price == shown.price && payment.target == shown.target)
    }

    @Test func putsTheRecordToCheckFirst() async throws {
        let model = await open()
        #expect(await model.save(netflix(model, due: 5)) == nil)
        #expect(model.book.board.headline == .review && model.book.board.guide == .review && model.book.board.calendar.isEmpty)
        #expect(model.book.board.nextReview?.service.id == "netflix" && model.book.board.reviewLater == nil)
        #expect(!model.book.board.nextReviewDay.isEmpty)

        #expect(await model.save(FollowUpDraft(service: "spotify", channel: "WEB", requested: model.today - 3, due: model.today)) == nil)
        let board = model.book.board
        #expect(board.headline == .due && board.guide == nil && board.due.map(\.service.id) == ["spotify"])
        #expect(board.reviewLater?.service.id == "netflix")
        #expect(model.newestRecord == board.due.first?.id)
    }

    @Test func saysWhyNothingIsPaidThisMonth() async throws {
        let model = await open()
        // 매년 내는 항목의 다음 결제는 열한 달쯤 뒤다.
        #expect(await model.save(ExpenseDraft(service: "custom", name: "도메인", amount: "33000", cycle: 12, next: model.today - 400)) == nil)
        let board = model.book.board
        #expect(board.headline == .noneThisMonth && board.guide == nil && !board.calendar.isEmpty)
        #expect(board.absent.map(\.title) == ["도메인"] && board.absent.first?.note.hasPrefix("매년 · 다음 결제") == true)
    }

    @Test func examplesOpenDetailsInsteadOfForms() async {
        let model = await open()
        model.startExample("NORMAL")
        let board = model.book.board
        #expect(board.headline == .next && board.later == ["power", "claude"] && board.reviewLater?.service.id == "chatgpt")
        #expect(board.calendar.first?.day(model.today)?.next?.text == "12월 22일 전기요금 30,000원")
        #expect(board.ideas.map(\.title) == ["전기요금 변동"] && board.ideas.first?.target == .screen(.bill("power")))

        model.startExample("CHARGED")
        #expect(model.book.board.headline == .charged && model.book.board.later == ["power", "claude"])
        model.startExample("FIRST")
        #expect(model.book.board.headline == .explore && model.book.board.guide == .explore)
        model.startExample("TRIP")
        #expect(model.book.board.ideas.contains { $0.target == .screen(.openPlan) })
    }

    // MARK: 제안

    @Test func anIdeaOpensItsRecordAndCanWaitUntilTomorrow() async throws {
        let model = await open()
        let day = model.book.month.day
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "\(day)")) == nil)
        let plan = try #require(model.book.plans.first?.id)
        let idea = try #require(model.book.board.ideas.first)
        #expect(model.book.board.ideas.count == 1 && idea.reason == "\(day)일 300,000원 일정이에요. 넣었으면 확인해 주세요" && !idea.isBilling)
        #expect(idea.target == .sheet(.plan(plan)) && idea.start == .idea(idea.id) && idea.taskID == nil)

        let hidden = await model.pauseIdea(idea.id)
        #expect(hidden.problem == nil && model.book.board.ideas.isEmpty && model.book.board.hasPausedIdeas)
        let undo = try #require(hidden.undo)
        #expect(await undo() == nil)
        #expect(model.book.board.ideas == [idea] && !model.book.board.hasPausedIdeas)

        #expect(await model.pauseIdea(idea.id).problem == nil)
        #expect(await open().book.board.hasPausedIdeas)
        #expect(await model.pauseIdea(nil).problem == nil)
        #expect(model.book.board.ideas == [idea])
    }

    /// 공용 코어가 만기와 목표의 제안에 적은 그림은 하나뿐이라, 목록에서 본 그림을 다시 찾아 쓴다.
    @Test func everyLineShowsTheKindItNames() async throws {
        let model = await open()
        #expect(await model.save(PlanDraft(kind: "TRANSFER", label: "생활비 이체", amount: "300000", day: "\(model.book.month.day)")) == nil)
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "여행 예금", amount: "2400000", hasMaturity: true, maturity: model.today)) == nil)
        #expect(await model.save(GoalDraft(kind: "EXPENSE_CAP", title: "지출 줄이기", amount: "10000")).problem == nil)
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "1")) == nil)
        let board = model.book.board
        #expect(board.plans.map(\.mark) == ["transfer"] && board.maturing.map(\.mark) == ["deposit"])
        #expect(board.ideas.first { $0.title == "지출 줄이기" }?.mark == "cap")
        let end = try #require(board.ideas.first { $0.title == "여행 예금 만기" })
        #expect(await model.save(try #require(model.taskDraft(end.start))) == nil)
        #expect(end.mark == "deposit" && model.sources(of: model.book.goals.tasks)[end.id]?.mark == "deposit")
    }

    /// 접었을 때 보이는 세 건이 모두 같은 종류이면 다른 할 일을 놓친다.
    @Test func theFirstThreeIdeasAreNotAllTheSameKind() async {
        let model = await open()
        for name in ["여행 적금", "비상금 적금", "이사 적금"] {
            #expect(await model.save(AssetDraft(kind: "SAVINGS", name: name, amount: "2400000", hasMaturity: true, maturity: model.today)) == nil)
        }
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "청약", amount: "100000", day: "\(model.book.month.day)")) == nil)
        let board = model.book.board
        #expect(board.ideas.count == 4 && board.picks.count == 3 && Set(board.picks.map(\.id)).isSubset(of: board.ideas.map(\.id)))
        #expect(board.ideas.last?.title == "청약 납입 확인" && board.picks.contains { $0.title == "청약 납입 확인" })
    }

    /// 되돌리기가 그 뒤에 적은 기록을 지우면 안 된다.
    @Test func undoNeverErasesALaterRecord() async throws {
        let model = await open()
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "\(model.book.month.day)")) == nil)
        let hidden = await model.pauseIdea(try #require(model.book.board.ideas.first?.id))
        #expect(await model.save(netflix(model)) == nil)
        let undo = try #require(hidden.undo)
        #expect(await undo() != nil)
        #expect(model.book.records.count == 1 && model.book.board.hasPausedIdeas)
    }

    // MARK: 해지 확인

    @Test func undoBringsBackTheEarlierResult() async throws {
        let model = await open()
        #expect(await model.save(netflix(model)) == nil)
        let id = try #require(model.newestRecord)
        #expect(model.checkedTime(id) == nil)

        let charged = await model.recordResult(id, .charged)
        let checked = try #require(model.checkedTime(id))
        #expect(model.book.board.headline == .charged && checked.hasPrefix("\(LocalDay.text(model.today)) "))
        let resolved = await model.recordResult(id, .resolved)
        #expect(model.book.board.headline == .reviewed && model.book.board.guide == .reviewed)

        var undo = try #require(resolved.undo)
        #expect(await undo() == nil)
        #expect(model.book.records.first?.stage == .charged && model.checkedTime(id) == checked)
        undo = try #require(charged.undo)
        #expect(await undo() == nil)
        #expect(model.book.records.first?.stage == .due && model.checkedTime(id) == nil)
        // 확인할 날이 아니면 까닭만 알리고 기록은 그대로 둔다.
        #expect(await model.recordResult(id, .resolved).problem != nil)
        #expect(model.book.records.first?.stage == .due)
    }

    // MARK: 알림 목록

    @Test func listsOnlyWhatIsDueToday() async throws {
        let model = await open()
        let day = model.book.month.day
        #expect(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "\(day)")) == nil)
        #expect(await model.save(ExpenseDraft(service: "claude", currency: "USD", amount: "20.00", isTrial: true, next: model.today + 1)) == nil)
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "예금", amount: "1000000", hasMaturity: true, maturity: model.today + 3)) == nil)
        #expect(await model.save(AssetDraft(kind: "SAVINGS", name: "적금", amount: "1000000", hasMaturity: true, maturity: model.today + 90)) == nil)
        let board = model.book.board
        #expect(board.plans.map(\.title) == ["여행 적금"] && board.plans.first?.price == "300,000원" && board.plans.first?.note == "적금")
        #expect(board.renewals.map(\.id) == ["claude"] && board.renewals.first?.price == "USD 20.00")
        #expect(board.maturing.map(\.title) == ["예금"] && board.maturing.first?.note.hasSuffix(" 만기") == true)
        #expect(board.payments.isEmpty)
    }

    /// 정기지출이 없어도 적은 내용이 첫 단추를 아래로 밀면 처음 안내의 카드를 짧게 바꾼다.
    @Test func knowsWhatPushesTheFirstButtonsDown() async throws {
        // 앞의 기록이 섞이지 않게 저마다 새 폴더에 적는다.
        func blank() async -> LedgerModel {
            let model = LedgerModel(file: LedgerFile(folder: folder.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
            await model.reload()
            return model
        }
        let empty = await blank()
        #expect(!empty.book.fillsToday)
        let goal = await blank()
        #expect(await goal.save(GoalDraft(title: "여행", amount: "1000000")).problem == nil)
        #expect(goal.book.fillsToday && goal.book.board.headline == .start)
        let task = await blank()
        #expect(await task.save(TaskDraft(title: "월말 확인", due: task.today + 11)) == nil)
        #expect(task.book.fillsToday && task.book.board.headline == .start)
        let salary = await blank()
        #expect(await salary.save(PlanDraft(kind: "SALARY", label: "월급", amount: "3000000", day: "25")) == nil)
        #expect(salary.book.fillsToday && salary.book.board.headline == .start)
        // 만기가 달력에 보이는 자산만 센다.
        func deposit(_ ahead: Int64?) async -> Bool {
            let model = await blank()
            let maturity = ahead.map { model.today + $0 }
            let draft = AssetDraft(kind: "DEPOSIT", name: "예금", amount: "1000000", hasMaturity: maturity != nil, maturity: maturity)
            #expect(await model.save(draft) == nil)
            return model.book.fillsToday
        }
        #expect(await deposit(90))
        #expect(await !deposit(730))
        #expect(await !deposit(nil))
    }

    /// 확인일이 된 해지 기록은 알림을 끄고 적었어도 오늘 화면과 알림 화면에 똑같이 나온다. 종의 점만 알림을 켠 기록을 센다.
    @Test func onlyTheBellAsksForAReminder() async throws {
        let model = await open()
        #expect(await model.save(netflix(model)) == nil)
        #expect(model.book.board.due.count == 1 && model.book.board.reviews == model.book.board.due && !model.book.hasReminder)
        let newest = try #require(model.newestRecord)
        var draft = try #require(model.followUpDraft(newest))
        draft.reminds = true
        #expect(await model.save(draft) == nil)
        #expect(model.book.board.reviews.count == 1 && model.book.hasReminder)
    }
}
