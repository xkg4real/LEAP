package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 오늘 화면의 한 달 달력. 어느 달을 보아도 정기지출 화면과 건수와 합계가 같아야 한다. */
class MonthCalendarTest {
    private val today = LocalDate.of(2026, 12, 15)
    private val now = YearMonth.from(today)
    private fun date(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun plan(id: String, kind: BankKind, day: Int, amount: Long = 100_000) = BankPlan(id, kind, id, amount, day)
    private fun asset(id: String, maturity: Long?, amount: Long = 5_000_000, kind: AssetKind = AssetKind.DEPOSIT) =
        Holding(id, kind, id, mapOf(now to amount), today.toEpochDay(), maturity)
    private fun calendar(book: Ledger, year: Int = 2026, month: Int = 12, demo: Boolean = false) =
        MonthCalendar(book, YearMonth.of(year, month), today, demo)
    private fun MonthCalendar.on(day: Int) = days[day - 1]
    private fun MonthCalendar.paymentDays() = days.filter { it.payments.isNotEmpty() }.map { it.date.dayOfMonth }

    private val book = Ledger(emptyList(), listOf(
        Expense("rent", "월세", 500_000, 31, fixed = true), Expense("netflix", "넷플릭스", 13_500, 15),
        Expense("usd", "Claude", 2_000, 15, currency = Currency.USD), Expense("early", "통신비", 42_000, 3, fixed = true),
        Expense("gone", "해지", 9_900, 20, excludedFrom = YearMonth.of(2027, 1)), Expense("bundle", "포함", 0, 1),
        Expense("year", "연간", 120_000, 14, every = 12, first = date(2026, 2, 14)),
        Expense("quarter", "분기", 30_000, 31, every = 3, first = date(2026, 8, 31)),
        Expense("trial", "체험", 10_900, 9, first = date(2027, 1, 9), trial = true),
    ))

    @Test
    fun everyMonthMatchesTheScheduleScreen() {
        for (ahead in 0..CALENDAR_MONTHS) {
            val month = now.plusMonths(ahead)
            val schedule = MonthSchedule(book.expenses, if (ahead == 0L) today else month.atDay(1))
            val calendar = MonthCalendar(book, month, today)
            assertEquals(schedule.billed.size, calendar.days.sumOf { it.payments.size }, "$month")
            assertEquals(schedule.billed.size, calendar.payments)
            assertEquals(schedule.total to schedule.foreign, calendar.total to calendar.foreign)
            assertEquals(schedule.total, calendar.days.sumOf { it.payments.wonTotal() })
            assertEquals(schedule.billed.sortedBy { it.day }.map { it.id }, calendar.days.flatMap { it.payments }.map { it.id })
            assertTrue(calendar.days.all { day -> day.payments.all { it.day == day.date.dayOfMonth } })
        }
    }

    @Test
    fun chargesAppearOnlyInTheMonthsTheyAreBilled() {
        // 31일은 짧은 달의 말일로 모이고, 연간과 분기는 제 달에만, 무료 체험은 첫 결제일부터, 제외한 항목은 그달 앞까지만 보인다.
        assertEquals(listOf(3, 15, 20, 31), calendar(book).paymentDays())
        assertEquals(listOf(3, 9, 15, 31), calendar(book, 2027, 1).paymentDays())
        val february = calendar(book, 2027, 2)
        assertEquals(listOf(3, 9, 14, 15, 28), february.paymentDays())
        assertEquals(listOf("rent", "quarter"), february.on(28).payments.map { it.id })
        assertEquals(listOf("rent"), calendar(book, 2027, 4).on(30).payments.map { it.id })
        assertTrue(calendar(book).days.none { day -> day.payments.any { it.id == "bundle" } })
    }

    @Test
    fun weeksStartOnSundayAndCoverTheWholeMonth() {
        fun shape(year: Int, month: Int) = calendar(book, year, month).let { shown ->
            assertTrue(shown.weeks.all { it.size == 7 })
            assertEquals(shown.days, shown.weeks.flatten().filterNotNull())
            Triple(shown.weeks.first().indexOfFirst { it != null }, shown.days.size, shown.weeks.size)
        }
        assertEquals(Triple(2, 31, 5), shape(2026, 12))
        // 1일이 일요일인 달, 네 주에 꼭 맞는 달, 여섯 주에 걸치는 달, 윤년 2월.
        assertEquals(Triple(0, 31, 5), shape(2027, 8))
        assertEquals(Triple(0, 28, 4), shape(2026, 2))
        assertEquals(Triple(5, 31, 6), shape(2027, 1))
        assertEquals(Triple(2, 29, 5), shape(2028, 2))
        assertEquals(listOf("rent", "quarter"), calendar(book, 2028, 2).on(29).payments.map { it.id })
        assertEquals(Triple(4, 31, 5), shape(1970, 1))
        for (ahead in 0..CALENDAR_MONTHS) MonthCalendar(book, now.plusMonths(ahead), today).run {
            assertEquals(weeks.first().indexOfFirst { it != null }, lead, "$month")
        }
    }

    @Test
    fun theDayBeforeTodayIsPastButTodayIsNotExceptInTheExample() {
        val mine = calendar(book)
        assertEquals(listOf(true, false, false), listOf(14, 15, 16).map { mine.on(it).past })
        assertEquals(42_000L to 523_400L, mine.passed to mine.left)
        val example = calendar(book, demo = true)
        assertEquals(listOf(true, true, false), listOf(14, 15, 16).map { example.on(it).past })
        assertEquals(55_500L to 509_900L, example.passed to example.left)
        val next = calendar(book, 2027, 1)
        assertTrue(next.days.none { it.past || it.isToday })
        assertEquals(0L to next.total, next.passed to next.left)
        assertEquals(listOf(15), mine.days.filter { it.isToday }.map { it.date.dayOfMonth })
    }

    @Test
    fun incomeTransfersAndMaturitiesNeverEnterTheTotal() {
        val full = book.copy(
            bankPlans = listOf(plan("월급", BankKind.SALARY, 25, 3_000_000), plan("환급", BankKind.DEPOSIT, 31), plan("적금", BankKind.SAVINGS, 31),
                plan("이체", BankKind.TRANSFER, 25), plan("CMA", BankKind.CMA, 25), plan("출금", BankKind.WITHDRAWAL, 25)),
            holdings = listOf(asset("예금", date(2027, 2, 28)), asset("비운 예금", date(2027, 2, 28), amount = 0), asset("통장", null)),
        )
        val february = calendar(full, 2027, 2)
        assertEquals(calendar(book, 2027, 2).total, february.total)
        assertEquals(listOf("월급") to listOf("이체", "CMA", "출금"), february.on(25).let { day -> day.income.map { it.id } to day.transfers.map { it.id } })
        assertEquals(listOf("환급") to listOf("적금"), february.on(28).let { day -> day.income.map { it.id } to day.transfers.map { it.id } })
        assertEquals(listOf("예금"), february.on(28).maturing.map { it.id })
        assertTrue(calendar(full).days.all { it.maturing.isEmpty() })
        assertEquals(DayMark.entries, february.marks)
        assertEquals(listOf(DayMark.PAYMENT), calendar(book).marks)
    }

    @Test
    fun fourDotsAtMostAndEveryKindIsKept() {
        fun day(payments: Int, vararg plans: BankPlan) = calendar(Ledger(emptyList(),
            List(payments) { Expense("e$it", "e$it", 1_000, 20) }, bankPlans = plans.toList())).on(20)
        val pay = DayMark.PAYMENT
        assertEquals(emptyList<DayMark>() to 0, day(0).run { marks to more })
        assertEquals(List(4) { pay } to 0, day(4).run { marks to more })
        assertEquals(List(3) { pay } to 2, day(5).run { marks to more })
        val salary = plan("월급", BankKind.SALARY, 20)
        assertEquals(listOf(pay, pay, DayMark.INCOME) to 9, day(11, salary).run { marks to more })
        val transfers = Array(4) { plan("t$it", BankKind.TRANSFER, 20) }
        assertEquals(listOf(pay, DayMark.INCOME, DayMark.SAVING) to 3, day(1, *transfers, salary).run { marks to more })
        assertEquals(listOf(pay, DayMark.SAVING, DayMark.SAVING) to 2, day(1, *transfers).run { marks to more })
    }

    @Test
    fun saysWhatEachDayHasWithoutClaimingItWasPaid() {
        val full = book.copy(bankPlans = listOf(plan("월급", BankKind.SALARY, 25, 3_000_000), plan("적금", BankKind.SAVINGS, 3)),
            holdings = listOf(asset("예금", date(2026, 12, 25))))
        val shown = calendar(full)
        assertEquals(listOf("12월 3일 결제 일정이 1건 있었어요", "12월 4일은 나갈 돈이 없었어요", "오늘 결제가 2건 있어요", "12월 16일은 나갈 돈이 없어요",
            "12월 20일 결제가 1건 있어요", "12월 25일 일정이 2건 있어요"), listOf(3, 4, 15, 16, 20, 25).map { shown.on(it).title })
        assertEquals("오늘은 나갈 돈이 없어요", calendar(Ledger(emptyList(), emptyList()), demo = true).on(15).title)
        // 예시에서는 지난 결제가 실제로 나간 것으로 되어 있다.
        assertEquals("12월 3일 결제가 1건 있었어요", calendar(full, demo = true).on(3).title)
        assertEquals(listOf("12월 3일, 결제 1건, 42,000원, 저축·이체 1건, 100,000원", "12월 4일, 일정 없음",
            "오늘 12월 15일, 결제 2건, 13,500원 + USD 20.00", "12월 25일, 들어올 돈 1건, 3,000,000원, 만기 1건, 5,000,000원"),
            listOf(3, 4, 15, 25).map { shown.on(it).spoken })
    }

    @Test
    fun theTotalSaysWhichMonthItIsAndHowMuchIsLeft() {
        fun said(shown: MonthCalendar) = Triple(shown.name, shown.heading, shown.summary)
        assertEquals(Triple("12월", "이번 달 정기지출", listOf("지난 일정 42,000원", "오늘부터 523,400원")), said(calendar(book)))
        assertEquals(listOf("결제 55,500원", "예정 509,900원"), calendar(book, demo = true).summary)
        // 다른 달은 지난 것과 남은 것을 나누지 않고 건수만 말한다. 연도는 해가 다를 때만 적는다.
        assertEquals(Triple("2027년 1월", "1월 정기지출", listOf("결제 5건 예정")), said(calendar(book, 2027, 1)))
        assertEquals("11월", calendar(book, month = 11).name)
        val none = Ledger(emptyList(), emptyList())
        for (month in listOf(11, 12)) assertEquals(listOf("예정된 결제가 없어요"), calendar(none, month = month).summary)
    }

    @Test
    fun rowsOfAPickedDaySayTheKindAndTheStatus() {
        val salary = plan("월급", BankKind.SALARY, 14, 3_000_000).copy(checkedMonth = now.toString())
        val power = Expense("power", "전기요금", 30_000, 22, fixed = true, autoDebit = Bank.HANA)
        val full = book.copy(expenses = book.expenses + power, bankPlans = listOf(salary, plan("여행 적금", BankKind.SAVINGS, 14, 500_000),
            plan("비상금", BankKind.CMA, 15), plan("환급", BankKind.DEPOSIT, 16)), holdings = listOf(asset("정기예금", date(2026, 12, 15))))
        fun payments(shown: MonthCalendar, vararg days: Int) = days.map { day -> shown.on(day).run { note(payments.first()) } }
        fun plans(shown: MonthCalendar) = (14..16).flatMap { day -> shown.on(day).run { (income + transfers).map { note(it) to price(it) } } }
        val mine = calendar(full)
        assertEquals(listOf("고정비 · 일정 지남", "구독료 · 예정", "고정비 · 예정"), payments(mine, 3, 15, 22))
        assertEquals(listOf("고정비 · 결제", "구독료 · 결제", "하나은행 자동이체 · 예정"), payments(calendar(full, demo = true), 3, 15, 22))
        // 이름이 종류와 같으면 되풀이하지 않고, 들어올 돈에만 +를 붙인다.
        assertEquals(listOf("확인 완료" to "+3,000,000원", "적금 · 미확인" to "500,000원", "CMA · 오늘" to "100,000원", "기타 입금 · 예정" to "+100,000원"), plans(mine))
        // 이번 달에 지났거나 확인한 날짜도 다음 달에는 아직 오지 않았다.
        val next = calendar(full, 2027, 1)
        assertEquals(listOf("고정비 · 예정", "구독료 · 예정"), payments(next, 3, 15))
        assertEquals(listOf("예정", "적금 · 예정", "CMA · 예정", "기타 입금 · 예정"), plans(next).map { it.first })
        assertEquals("예금 만기", mine.on(15).run { note(maturing.single()) })
        assertEquals(listOf(null, "합계 13,500원 + USD 20.00"), listOf(3, 15).map { mine.on(it).sumNote })
    }

    @Test
    fun anotherMonthOpensOnItsFirstPayment() {
        assertEquals(15, calendar(book).opening.date.dayOfMonth)
        assertEquals(3, calendar(book, 2027, 1).opening.date.dayOfMonth)
        val salary = Ledger(emptyList(), emptyList(), bankPlans = listOf(plan("월급", BankKind.SALARY, 25)))
        assertEquals(listOf(15, 25), listOf(calendar(salary), calendar(salary, 2027, 1)).map { it.opening.date.dayOfMonth })
        assertEquals(1, calendar(Ledger(emptyList(), emptyList()), 2027, 1).opening.date.dayOfMonth)
    }

    @Test
    fun theNextPaymentMayBeInAnotherMonth() {
        fun next(from: LocalDate) = book.nextPayment(from)?.let { "${it.date}" to it.items.map(Expense::id) }
        assertEquals("2026-12-15" to listOf("netflix", "usd"), next(today))
        assertEquals("2026-12-20" to listOf("gone"), next(today.plusDays(1)))
        assertEquals("2026-12-31" to listOf("rent"), next(LocalDate.of(2026, 12, 21)))
        assertEquals("2027-02-28" to listOf("rent", "quarter"), next(LocalDate.of(2027, 2, 16)))
        assertNull(Ledger(emptyList(), listOf(Expense("bundle", "포함", 0, 1))).nextPayment(today))
        // 같은 날 여러 건이면 이름 대신 건수를 적고, 달력을 넘겨 볼 수 없는 날은 글로만 알린다.
        assertEquals(listOf("12월 15일 2건 13,500원 + USD 20.00", "12월 31일 월세 500,000원", "2027년 2월 28일 2건 530,000원"),
            listOf(today, LocalDate.of(2026, 12, 21), LocalDate.of(2027, 2, 16)).map { book.nextPayment(it)?.text(today) })
        assertEquals(listOf(true, false), listOf(LocalDate.of(2027, 12, 31), LocalDate.of(2028, 1, 1)).map { NextPayment(it, book.expenses).reachable(today) })
    }

    @Test
    fun theCalendarNeedsAtLeastOneScheduleItCanShow() {
        val none = Ledger(emptyList(), emptyList())
        assertFalse(none.hasCalendar(today))
        assertFalse(none.copy(holdings = listOf(asset("통장", null), asset("비움", date(2026, 12, 20), amount = 0),
            asset("지난 만기", date(2026, 11, 30)), asset("먼 만기", date(2028, 1, 1)))).hasCalendar(today))
        assertFalse(none.copy(expenses = listOf(Expense("gone", "해지", 9_900, 20, excludedFrom = now))).hasCalendar(today))
        assertTrue(none.copy(bankPlans = listOf(plan("월급", BankKind.SALARY, 25))).hasCalendar(today))
        assertTrue(none.copy(holdings = listOf(asset("예금", date(2027, 12, 31)))).hasCalendar(today))
        assertTrue(book.hasCalendar(today))
    }
}
