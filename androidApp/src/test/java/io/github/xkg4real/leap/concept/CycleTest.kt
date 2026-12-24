package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

/** 연간·분기 결제, 무료 체험, 다른 요금에 포함된 구독이 이번 달 계산에 들어가는 기준. */
class CycleTest {
    private fun day(text: String) = LocalDate.parse(text)
    private fun Expense.months(from: String, count: Int) = List(count) { YearMonth.parse(from).plusMonths(it.toLong()) }
        .filter(::billedIn).map { it.toString() }
    private fun state(today: String, vararg items: Expense) = ConceptUiState(today = day(today).toEpochDay(), expenses = items.toList(),
        records = emptyList(), candidate = null, demo = false)

    private val monthly = Expense("youtube", "YouTube Premium", 14_900, 8)
    private val yearly = Expense("tving", "티빙", 95_000, 5, every = 12, first = day("2026-03-05").toEpochDay())
    private val trial = Expense("spotify", "Spotify Premium", 10_900, 3, first = day("2027-01-03").toEpochDay(), trial = true)
    private val bundled = Expense("wavve", "웨이브", 0, 1)

    @Test fun aChargeCountsOnlyInItsOwnMonths() {
        assertEquals(listOf("2026-03", "2027-03", "2028-03"), yearly.months("2025-01", 48))
        assertEquals(listOf("2026-11", "2027-02", "2027-05"), yearly.copy(every = 3, first = day("2026-11-05").toEpochDay()).months("2026-08", 12))
        assertEquals(listOf("2027-01", "2027-02"), trial.months("2026-11", 4))
        assertEquals(emptyList<String>(), bundled.months("2026-01", 24))
        assertEquals(listOf("2026-03"), yearly.copy(excludedFrom = YearMonth.of(2026, 4)).months("2026-01", 24))
    }

    @Test fun theNextChargeIsNeverInThePast() {
        assertEquals(day("2027-03-05"), yearly.nextCharge(day("2026-12-24")))
        assertEquals(day("2026-03-05"), yearly.nextCharge(day("2026-03-05")))
        assertEquals(day("2027-03-05"), yearly.nextCharge(day("2026-03-06")))
        assertEquals(day("2027-01-08"), monthly.nextCharge(day("2026-12-24")))
        assertEquals(day("2027-01-03"), trial.nextCharge(day("2026-12-24")))
        assertNull(bundled.nextCharge(day("2026-12-24")))
        assertNull(yearly.copy(excludedFrom = YearMonth.of(2027, 1)).nextCharge(day("2026-12-24")))
        val end = Expense("claude", "Claude", 100, 31, every = 6, first = day("2026-08-31").toEpochDay())
        assertEquals(listOf("2027-02-28", "2027-08-31", "2028-02-29"),
            generateSequence(end.nextCharge(day("2026-09-01"))) { end.nextCharge(it.plusDays(1)) }.take(3).map { it.toString() }.toList())
    }

    @Test fun totalsLeaveOutWhatIsNotChargedThisMonth() {
        val now = state("2026-12-24", monthly, yearly, trial, bundled)
        assertEquals(14_900, now.total)
        assertEquals(setOf("tving", "spotify", "wavve"), now.notThisMonth.map { it.id }.toSet())
        assertEquals(4, now.activeExpenses.size)
        assertEquals(109_900 + 10_900, state("2027-03-01", monthly, yearly, trial, bundled).total)
        // 95,000원을 12로 나눈 7,917원과 두 월 구독료
        assertEquals(14_900L + 10_900 + 7_917, now.activeExpenses.monthlyAverage().values.single())
        val salary = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 10)
        assertEquals(14_900L, now.copy(bankPlans = listOf(salary)).planSnapshot()?.expenses)
        assertNull(state("2026-12-24", yearly).copy(bankPlans = listOf(salary)).planSnapshot())
        val cap = Goal("cap", "구독 상한", GoalKind.SUBSCRIPTION_CAP, 5, YearMonth.of(2026, 12), planIds = emptySet())
        assertEquals("포함된 구독은 돈이 들지 않는다", 3, now.goalProgress(cap).value)
    }

    @Test fun shortMonthsKeepTheScheduleOfALaterFirstCharge() {
        val end = Expense("claude", "Claude", 9_000, 31, every = 12, first = day("2026-01-31").toEpochDay())
        assertEquals(9_000, state("2027-01-31", end).total)
        val half = end.copy(every = 1, first = day("2027-01-31").toEpochDay(), trial = true)
        assertEquals(28, state("2027-02-10", half).thisMonth.single().day)
    }

    @Test fun warningsComeBeforeATrialEndsOrALongSubscriptionRenews() {
        fun warned(date: String, item: Expense) = state(date, item).renewals.map { it.first.id }
        assertEquals(emptyList<String>(), warned("2026-12-31", trial))
        for (date in listOf("2027-01-01", "2027-01-02")) assertEquals(listOf("spotify"), warned(date, trial))
        assertEquals(emptyList<String>(), warned("2027-01-03", trial))
        assertEquals(emptyList<String>(), warned("2027-02-01", trial))
        assertEquals(listOf("tving"), warned("2027-02-26", yearly))
        assertEquals(emptyList<String>(), warned("2027-02-25", yearly))
        assertEquals(emptyList<String>(), warned("2026-12-07", monthly))
        assertTrue(state("2027-02-26", yearly.copy(remind = true)).hasReminder)
        assertTrue(!state("2027-02-26", yearly).hasReminder)
        val idea = state("2027-01-02", trial).ideas(emptyList(), emptyList()).single()
        assertEquals("무료 체험이 끝나고 1월 3일에 10,900원 결제돼요", idea.reason)
        assertEquals("3월 5일에 95,000원 갱신 예정이에요", state("2027-02-26", yearly).ideas(emptyList(), emptyList()).single().reason)
    }

    @Test fun datesShowTheYearOnlyWhenItIsNotTheCurrentOne() {
        assertEquals("1월 3일", date(day("2027-01-03").toEpochDay(), day("2027-12-31").toEpochDay()))
        assertEquals("2026년 12월 31일", date(day("2026-12-31").toEpochDay(), day("2027-01-01").toEpochDay()))
        assertEquals("2027년 1월 3일", date(day("2027-01-03").toEpochDay(), day("2026-12-31").toEpochDay()))
    }

    @Test fun impossibleSchedulesAreRejected() {
        for (bad in listOf<() -> Expense>({ monthly.copy(every = 5) }, { monthly.copy(every = 12) }, { monthly.copy(trial = true) },
            { yearly.copy(day = 6) }, { bundled.copy(remind = true) }, { bundled.copy(first = 1) }, { monthly.copy(aliases = setOf(" ")) },
            { monthly.copy(aliases = (0..MAX_ALIASES).map { "$it" }.toSet()) })) {
            assertThrows(IllegalArgumentException::class.java) { bad() }
        }
    }

    @Test fun descriptionsSayHowOftenTheChargeComes() {
        assertEquals(listOf("매월 8일", "매년 3월 5일", "3개월마다 5일", "다른 요금에 포함"),
            listOf(monthly, yearly, yearly.copy(every = 3), bundled).map { it.cycle })
    }
}
