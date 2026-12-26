package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.date.shortDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MonthScheduleTest {
    private val today = LocalDate.of(2027, 2, 10)
    private val expenses = listOf(
        Expense("rent", "월세", 500_000, 31, fixed = true), Expense("usd", "Claude", 2_000, 5, currency = Currency.USD),
        Expense("gone", "해지", 9_900, 5, excludedFrom = YearMonth.of(2027, 2)), Expense("bundle", "포함", 0, 1),
        Expense("year", "연간", 120_000, 14, every = 12, first = LocalDate.of(2026, 8, 14).toEpochDay()),
        Expense("trial", "체험", 9_900, 12, first = LocalDate.of(2027, 3, 12).toEpochDay(), trial = true),
    )

    @Test
    fun splitsWhatIsBilledThisMonth() {
        val month = MonthSchedule(expenses, today)
        assertEquals(listOf("rent" to 28, "usd" to 5), month.billed.map { it.id to it.day })
        assertEquals(500_000L, month.total)
        assertEquals(mapOf(Currency.USD to 2_000L), month.foreign)
        assertEquals(listOf("bundle", "year", "trial"), month.absent.map { it.id })
        assertEquals(31, expenses.first().day)
    }

    @Test
    fun saysWhyAnItemIsMissingFromTheTotal() {
        val now = today.toEpochDay()
        assertEquals(listOf("다른 요금에 포함", "매년 · 다음 결제 8월 14일", "무료 체험 중 · 3월 12일부터 결제"), MonthSchedule(expenses, today).absent.map { it.absence(now) })
        assertEquals("예정된 결제 없음", expenses[2].absence(now))
    }

    @Test
    fun leavesOutTheYearOnlyWithinTheSameYear() {
        val now = today.toEpochDay()
        assertEquals("12월 31일", shortDate(LocalDate.of(2027, 12, 31).toEpochDay(), now))
        assertEquals("2028년 1월 1일", shortDate(LocalDate.of(2028, 1, 1).toEpochDay(), now))
        assertEquals("2027년 2월 10일", fullDate(now))
    }
}
