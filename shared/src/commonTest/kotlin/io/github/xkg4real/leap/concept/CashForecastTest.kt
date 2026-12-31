package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.*

class CashForecastTest {
    private val december = YearMonth.of(2026, 12)
    private val january = december.plusMonths(1)
    private val february = december.plusMonths(2)
    private val plans = listOf(
        BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25, checkedMonth = december.toString()),
        BankPlan("in", BankKind.DEPOSIT, "입금", 100_000, 31),
        BankPlan("saving", BankKind.SAVINGS, "적금", 500_000, 31, checkedMonth = december.toString()),
        BankPlan("cma", BankKind.CMA, "CMA", 200_000, 14),
        BankPlan("transfer", BankKind.TRANSFER, "이체", 50_000, 15),
        BankPlan("cash", BankKind.WITHDRAWAL, "출금", 10_000, 1),
    )
    private val book = Ledger(emptyList(), listOf(
        Expense("power", "전기요금", 40_000, 31, fixed = true),
        Expense("annual", "연간", 120_000, 31, first = january.atDay(31).toEpochDay(), every = 12),
        Expense("trial", "체험", 20_000, 28, first = february.atDay(28).toEpochDay(), trial = true),
        Expense("end", "종료", 10_000, 1, excludedFrom = february),
        Expense("free", "포함", 0, 2),
        Expense("usd", "외화", 5_000, 10, currency = Currency.USD, first = february.atDay(10).toEpochDay()),
    ), plans)

    @Test fun nextThreeMonthsUseActualCyclesAcrossYearAndShortMonth() {
        assertEquals(3_100_000L, book.plannedIncome())
        val result = book.cashForecast(december, ForecastInputs(3, 3_100_000, 1_000_000, 1_500_000, 100_000))
        assertEquals(760_000L, result.outgoing)
        assertEquals(setOf(Currency.USD), result.excludedCurrencies)
        assertEquals(listOf(170_000L, 60_000L, 60_000L), result.rows.map { it.bills })
        assertEquals(ForecastMonth(january, 170_000, 1_170_000, -430_000, 1_170_000, -430_000), result.rows.first())
        assertEquals(january, result.firstDeficit)
        assertEquals(3_730_000L, result.rows.last().baselineTotal)
        assertEquals(1_930_000L, result.rows.last().scenarioTotal)
        assertEquals(listOf(-1_600_000L, -1_700_000L, -1_800_000L), result.rows.map { it.impact })
        assertEquals(december.toString(), book.bankPlans.first().checkedMonth)
    }

    @Test fun horizonAndReplacementIncomeNeverDuplicateDepositsOrRecurringAmounts() {
        for (length in listOf(3, 6, 12)) {
            val forecast = book.cashForecast(december, ForecastInputs(length, 2_000_000, 500_000))
            assertEquals(length, forecast.rows.size)
            assertEquals(december.plusMonths(length.toLong()), forecast.rows.last().month)
            assertEquals(570_000L, forecast.rows.first().baseline)
            assertEquals(1, forecast.rows.count { it.bills == 170_000L })
            assertTrue(forecast.rows.all { it.baseline == it.scenario && it.impact == 0L })
            assertNull(forecast.firstDeficit)
        }
    }

    @Test fun incompleteOrInvalidInputsAreNotTurnedIntoARecommendation() {
        val empty = Ledger(emptyList(), emptyList())
        assertNull(empty.plannedIncome())
        val rows = empty.cashForecast(december, ForecastInputs(3, 0, 0, 123_000)).rows
        assertEquals(listOf(-123_000L, 0L, 0L), rows.map { it.scenario })
        assertFailsWith<IllegalArgumentException> { ForecastInputs(4, 0, 0) }
        assertFailsWith<IllegalArgumentException> { ForecastInputs(3, -1L, 0) }
        assertFailsWith<IllegalArgumentException> { ForecastInputs(6, 1L, Long.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { ForecastInputs(12, 0, 0, additional = -1L) }
    }

    @Test fun correctionIsAppliedToBothPathsAndNeverLearntFromTheHypotheticalPurchase() {
        val history = ForecastHistory((3L downTo 1L).map { LivingSample(december.minusMonths(it), 100_000, 100_000, 115_000) })
        val input = ForecastInputs(12, 3_100_000, 500_000, purchase = 500_000, additional = 10_000)
        val raw = book.cashForecast(december, input)
        val corrected = book.cashForecast(december, input, history)
        assertEquals(515_000L, corrected.living.amount)
        assertEquals(raw.rows.last().baselineTotal - 180_000L, corrected.rows.last().baselineTotal)
        assertEquals(raw.rows.last().scenarioTotal - 180_000L, corrected.rows.last().scenarioTotal)
        assertEquals(-620_000L, corrected.rows.last().impact)
        assertEquals(3, history.samples.size)
    }
}
