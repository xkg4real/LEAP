import Shared

extension CalendarMonth {
    /// 이번 달부터 열두 달 뒤까지. 보여 줄 일정이 없으면 비어 있다.
    static func all(_ ledger: Ledger, today: LocalDate, isExample: Bool) -> [CalendarMonth] {
        guard MonthCalendarKt.hasCalendar(ledger, today: today) else { return [] }
        let month = YearMonth.companion.from(date: today)
        let next = MonthCalendarKt.nextPayment(ledger, from: today).map {
            Next(text: $0.text(today: today), day: $0.reachable(today: today) ? $0.date.toEpochDay() : nil)
        }
        return (0...MonthCalendarKt.CALENDAR_MONTHS).map { ahead in
            let calendar = MonthCalendar(book: ledger, month: month.plusMonths(count: ahead), today: today, demo: isExample)
            return CalendarMonth(calendar, ahead: Int(ahead), next: next, isExample: isExample)
        }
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
