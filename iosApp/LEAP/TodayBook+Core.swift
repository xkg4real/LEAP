import Foundation
import Shared

extension TodayBook {
    init(_ ledger: Ledger, today: Int64, isExample: Bool) {
        let date = LocalDate.companion.ofEpochDay(epochDay: today)
        // 결제 알림을 읽지 않으므로 알림에 이어진 해지 기록은 없다.
        let board = TodayBoard(book: ledger, today: date, linked: [], demo: isExample)
        let schedule = MonthSchedule(expenses: ledger.expenses, today: date)

        let ideas = LedgerIdeasKt.ideas(ledger, today: today, signals: [], rows: [], demo: isExample, includePaused: false, payments: [])
            .filter { Destination($0) != nil }

        func row(_ record: FollowUp) -> RecordRow { RecordRow(record, expenses: ledger.expenses, today: today) }
        func line(_ item: Shared.Expense, _ note: String) -> Line {
            // 예시의 기록은 고치지 않고 상세만 보여 준다.
            let target: Destination = if !isExample { .sheet(.expense(item.id)) } else { .screen(item.fixed ? .bill(item.id) : .subscription(item.id)) }
            return Line(
                id: item.id, title: item.title, note: note, price: item.included ? nil : item.price,
                mark: item.autoDebit?.id ?? item.service, target: target
            )
        }
        func planned(_ item: Shared.Expense) -> Line {
            line(item, "\(date.monthValue)월 \(item.day)일 · " + (item.autoDebit.map { "\($0.label) 자동이체" } ?? "예정"))
        }

        self.init(
            picks: LedgerIdeasKt.picks(ideas, count: 3).compactMap { Idea($0, in: ledger) },
            headline: Headline(board.headline),
            isUrgent: board.urgent,
            due: board.due.map(row),
            charged: board.charged.map(row),
            next: board.upcoming.first.map(planned),
            nextReview: board.nextReview.map(row),
            nextReviewDay: board.nextReview.map { DateTextKt.shortDate(day: $0.dueDay, today: today) } ?? "",
            absent: schedule.absent.map { line($0, $0.absence(today: today)) },
            later: Set(board.later.map(\.id)),
            reviewLater: board.reviewLater.map(row),
            ideas: ideas.compactMap { Idea($0, in: ledger) },
            hasPausedIdeas: LedgerIdeasKt.hasPausedIdeas(ledger, today: today),
            plans: TodayBoardKt.bankToday(ledger, today: date).map {
                Line(
                    id: $0.id, title: $0.label, note: $0.kind.title, price: Won($0.amount).text,
                    mark: Icon.bank.rawValue, target: .sheet(.plan($0.id))
                )
            },
            payments: schedule.billed.filter { $0.day == date.dayOfMonth }.map(planned),
            renewals: schedule.renewals.compactMap(\.first).map { line($0, $0.absence(today: today)) },
            maturing: TodayBoardKt.maturing(ledger, today: today).map {
                Line(
                    id: $0.id, title: $0.name,
                    note: $0.maturity.map { "\(DateTextKt.shortDate(day: $0.int64Value, today: today)) 만기" } ?? "",
                    price: Won($0.amount).text, mark: Icon.savings.rawValue, target: .sheet(.asset($0.id))
                )
            },
            reviews: TodayBoardKt.recordsToReview(ledger, today: today, linked: []).map(row)
        )
    }
}

extension TodayBook.Headline {
    fileprivate init(_ headline: Shared.Headline) {
        self = switch headline {
        case .start: .start
        case .due: .due
        case .charged: .charged
        case .next: .next
        case .review: .review
        case .noneThisMonth: .noneThisMonth
        case .allPassed: .allPassed
        case .reviewed: .reviewed
        default: .explore
        }
    }
}

extension TodayBook.Idea {
    fileprivate init?(_ idea: Shared.Idea, in ledger: Ledger) {
        guard let target = Destination(idea) else { return nil }
        self.init(
            id: idea.key, title: idea.title, reason: idea.reason, action: idea.action, mark: idea.icon,
            isBilling: idea.priority == .billing, target: target,
            start: idea.goalId.map { .goal($0) } ?? .idea(idea.key),
            taskID: LedgerIdeasKt.scheduledFor(ledger, idea: idea)?.id
        )
    }
}

extension Destination {
    /// 제안을 누르면 갈 곳.
    init?(_ idea: Idea) {
        switch idea.page {
        case .expense: self = .sheet(.expense(idea.id))
        case .assetForm: self = .sheet(.asset(idea.id))
        case .bankForm where idea.id.hasPrefix("new:"): self = .sheet(.plan(nil, kind: String(idea.id.dropFirst(4))))
        case .bankForm: self = .sheet(.plan(String(idea.id.trimmingPrefix("plan:"))))
        case .bank: self = .screen(.bank)
        case .money: self = .screen(.month)
        case .subs: self = .screen(.subscriptions(records: false))
        case .spaceDetail: self = .screen(.space(idea.id))
        case .assistant: self = .screen(.openPlan)
        case .goalReview: self = .screen(.goal(idea.id))
        case .bill: self = .screen(.bill(idea.id))
        case .sub: self = .screen(.subscription(idea.id))
        // 결제 알림에서 찾은 제안은 알림을 읽는 앱에만 나온다.
        default: return nil
        }
    }
}

/// 저장한 결과와 그 일을 되돌리는 방법.
struct Undoable {
    /// 저장하지 못한 까닭.
    let problem: String?
    /// 그사이 기록을 또 고쳤으면 덮지 않고 까닭을 돌려준다.
    let undo: @MainActor () async -> String?
}

extension LedgerModel {
    /// 가장 나중에 새로 적은 해지 기록. 새 기록은 맨 앞에 저장된다.
    var newestRecord: String? { ledger.records.first?.id }

    /// 해지 기록을 확인한 때. "2026년 12월 20일 14:05". 확인하기 전이면 `nil`이다.
    func checkedTime(_ id: String) -> String? {
        guard let record = ledger.records.first(where: { $0.id == id }), let day = record.checkedDay else { return nil }
        // 시각을 남기기 전에 확인한 옛 기록은 날짜만 있다.
        guard let millis = record.checkedAtMillis else { return LocalDay.text(day.int64Value) }
        let date = Date(timeIntervalSince1970: Double(millis.int64Value) / 1000)
        let time = Date.VerbatimFormatStyle(
            format: "\(hour: .twoDigits(clock: .twentyFourHour, hourCycle: .zeroBased)):\(minute: .twoDigits)",
            timeZone: .current, calendar: .current
        )
        return "\(LocalDay.text(LocalDay.day(of: date))) \(date.formatted(time))"
    }

    /// 제안을 내일까지 숨긴다. 열쇠가 없으면 숨긴 제안을 모두 다시 보여 준다.
    func pauseIdea(_ key: String?) async -> Undoable {
        let before = ledger
        let today = today
        let problem = await save(key == nil ? "제안 다시 보기" : "제안 내일까지 보류") { $0.pausingIdea(key: key, today: today) }
        return undoable(problem, to: before, "제안 다시 보기")
    }

    /// 명세서를 보고 고른 결과를 적는다. 되돌리면 이전에 확인한 날과 시각도 함께 돌아온다.
    func recordResult(_ id: String, _ result: ReviewResult) async -> Undoable {
        let before = ledger
        let problem = await review(id, result)
        let changed = ledger.records.first { $0.id == id }
        let event = before.records.first { $0.id == id }.map { RecordTextKt.recordEvent(before: changed, after: $0) }
        return undoable(problem, to: before, event ?? "")
    }

    /// `event`는 되돌린 뒤에 활동 기록에 적는 말, `tooLate`는 그사이 기록이 또 바뀌었을 때 하는 말이다.
    func undoable(
        _ problem: String?, to before: Ledger, _ event: String, tooLate: String = "그사이 기록이 바뀌어 되돌리지 않았어요."
    ) -> Undoable {
        let after = ledger
        return Undoable(problem: problem) {
            guard self.ledger == after else { return tooLate }
            return await self.save(event) { _ in before }
        }
    }
}
