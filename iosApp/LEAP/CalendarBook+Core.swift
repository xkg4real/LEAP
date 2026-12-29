import Shared

extension LedgerModel {
    /// 이번 달에서 `ahead`달 뒤의 달력. 넘겨서 볼 수 없는 달이면 없다.
    /// 저장할 때마다 열세 달을 모두 만들면 느리다. 넘겨 본 달만 만들고, 기록이 바뀔 때까지 둔다.
    func calendar(ahead: Int) -> CalendarMonth? {
        guard let first = book.board.calendar, (0...CalendarMonth.last).contains(ahead) else { return nil }
        if ahead == 0 { return first }
        if let made = months[ahead] { return made }
        let made = CalendarMonth(ledger, ahead: ahead, today: LocalDate.companion.ofEpochDay(epochDay: today), isExample: isExample)
        months[ahead] = made
        return made
    }

    /// 그날이 있는 달의 달력.
    func calendar(on day: Int64) -> CalendarMonth? {
        let dates = [today, day].map { YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: $0)) }
        return calendar(ahead: Int(dates[0].monthsUntil(other: dates[1])))
    }
}

extension CalendarMonth {
    /// 마지막으로 볼 수 있는 달.
    static let last = Int(MonthCalendarKt.CALENDAR_MONTHS)

    /// 이번 달. 보여 줄 일정이 하나도 없으면 달력도 없다.
    init?(_ ledger: Ledger, today: LocalDate, isExample: Bool) {
        guard MonthCalendarKt.hasCalendar(ledger, today: today) else { return nil }
        self.init(ledger, ahead: 0, today: today, isExample: isExample)
    }

    fileprivate init(_ ledger: Ledger, ahead: Int, today: LocalDate, isExample: Bool) {
        let month = YearMonth.companion.from(date: today).plusMonths(count: Int64(ahead))
        let next = ahead > 0 ? nil : MonthCalendarKt.nextPayment(ledger, from: today).map {
            Next(text: $0.text(today: today), day: $0.reachable(today: today) ? $0.date.toEpochDay() : nil)
        }
        self.init(MonthCalendar(book: ledger, month: month, today: today, demo: isExample), ahead: ahead, next: next, isExample: isExample)
    }

    private init(_ calendar: MonthCalendar, ahead: Int, next: Next?, isExample: Bool) {
        self.init(
            id: ahead, name: calendar.name, heading: calendar.heading, total: Won(calendar.total).text,
            foreign: calendar.foreign.isEmpty ? nil : CurrencyKt.text(calendar.foreign),
            summary: calendar.summary, lead: Int(calendar.lead),
            days: calendar.days.map { Day($0, next: next, isExample: isExample) },
            kinds: calendar.marks.map { Named(id: Kind($0), title: $0.label) },
            opening: calendar.opening.date.toEpochDay()
        )
    }
}

extension CalendarMonth.Day {
    /// 정기지출과 입출금, 자산의 식별자가 같아도 줄이 섞이지 않게 앞말을 붙인다.
    fileprivate init(_ day: CalendarDay, next: CalendarMonth.Next?, isExample: Bool) {
        let payments = day.payments.map { TodayBook.Line($0, id: "pay:\($0.id)", note: day.note(payment: $0), isExample: isExample) }
        let plans = (day.income + day.transfers).map {
            TodayBook.Line(
                id: "plan:\($0.id)", title: $0.label, note: day.note(plan: $0), price: day.price(plan: $0),
                mark: $0.kind.icon, target: .sheet(.plan($0.id))
            )
        }
        let maturing = day.maturing.map {
            TodayBook.Line(
                id: "asset:\($0.id)", title: $0.name, note: day.note(holding: $0), price: Won($0.amount).text,
                mark: $0.kind.icon, target: .sheet(.asset($0.id))
            )
        }
        self.init(
            id: day.date.toEpochDay(), number: Int(day.date.dayOfMonth), isToday: day.isToday, isPast: day.past,
            marks: day.marks.map(CalendarMonth.Kind.init), more: Int(day.more), title: day.title, spoken: day.spoken,
            sum: day.sumNote, lines: payments + plans + maturing, next: day.isToday && payments.isEmpty ? next : nil
        )
    }
}

extension CalendarMonth.Kind {
    fileprivate init(_ mark: DayMark) {
        self = switch mark {
        case .payment: .payment
        case .income: .income
        default: .saving
        }
    }
}

extension ExpenseDraft {
    /// 달력에서 고른 날의 일을 매월 결제일로 적는다.
    mutating func fill(on day: Int64) { self.day = "\(LocalDate.companion.ofEpochDay(epochDay: day).dayOfMonth)" }
}
