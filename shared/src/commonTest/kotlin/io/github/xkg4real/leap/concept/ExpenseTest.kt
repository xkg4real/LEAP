package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** 연간·분기 결제, 무료 체험, 다른 요금에 포함된 구독이 언제 결제되는지 정하는 기준. */
class ExpenseTest {
    private fun day(text: String) = text.split("-").map { it.toInt() }.let { (year, month, day) -> LocalDate.of(year, month, day) }
    private fun Expense.months(from: String, count: Int) = List(count) { YearMonth.parse(from).plusMonths(it.toLong()) }
        .filter(::billedIn).map { it.toString() }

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

    /** 월세와 관리비 앞에 전구를 두지 않는다. 요금은 그대로 공과금 그림이다. */
    @Test fun housingCostsShowAHouse() {
        assertEquals(List(3) { PayeeCategory.HOME.mark }, listOf("월세", "우리집 월세", "아파트 관리비").map { Expense("x", it, 1, 1, service = CUSTOM_SERVICE).mark })
        assertEquals(List(2) { PayeeCategory.UTILITY.mark }, listOf("전기요금", "도시가스").map { Expense("x", it, 1, 1, service = CUSTOM_SERVICE).mark })
    }

    @Test fun impossibleSchedulesAreRejected() {
        for (bad in listOf<() -> Expense>({ monthly.copy(every = 5) }, { monthly.copy(every = 12) }, { monthly.copy(trial = true) },
            { yearly.copy(day = 6) }, { bundled.copy(remind = true) }, { bundled.copy(first = 1) }, { monthly.copy(aliases = setOf(" ")) },
            { monthly.copy(aliases = (0..MAX_ALIASES).map { "$it" }.toSet()) })) {
            assertFailsWith<IllegalArgumentException> { bad() }
        }
    }

    @Test fun descriptionsSayHowOftenTheChargeComes() {
        assertEquals(listOf("매월 8일", "매년 3월 5일", "3개월마다 5일", "다른 요금에 포함"),
            listOf(monthly, yearly, yearly.copy(every = 3), bundled).map { it.cycle })
    }

    /** 대화가 읽는 값. 이번 달에 나가지 않는 항목도 다음 결제일과 함께 넘긴다. */
    @Test fun theAssistantSeesWhetherAnItemIsChargedThisMonth() {
        val today = day("2026-12-24")
        assertEquals(listOf(true, false, false, false), listOf(monthly, yearly, trial, bundled).map { it.charge(today).billed })
        assertEquals(listOf("2027-01-08", "2027-03-05", "2027-01-03", null),
            listOf(monthly, yearly, trial, bundled).map { item -> item.charge(today).next?.let { LocalDate.ofEpochDay(it).toString() } })
    }
}
