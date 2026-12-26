package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HoldingTest {
    private val dec = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 24).toEpochDay()
    private fun item(name: String, kind: AssetKind = AssetKind.DEPOSIT, vararg amounts: Long, maturity: Long? = null) =
        Holding(name, kind, name, amounts.reversed().mapIndexed { i, v -> dec.minusMonths(i.toLong()) to v }.toMap(), today, maturity)

    @Test fun aMonthKeepsItsLastAmountAndOldMonthsNeverChange() {
        val saved = item("예금", AssetKind.DEPOSIT, 100, 200).record(250, today).record(300, today)
        assertEquals(mapOf(YearMonth.of(2026, 11) to 100L, dec to 300L), saved.history)
        val later = saved.record(900, LocalDate.of(2027, 3, 1).toEpochDay())
        assertEquals(300L, later.at(YearMonth.of(2027, 2)))
        assertEquals(900L, later.amount)
        assertNull(later.at(YearMonth.of(2026, 10)))
        // A phone clock set back does not leave an amount in the future.
        assertEquals(50L, later.record(50, today).amount)
        val long = (0L..200L).fold(saved) { old, i -> old.record(i, LocalDate.of(2027, 1, 1).plusMonths(i).toEpochDay()) }
        assertEquals(120, long.history.size)
    }

    @Test fun netWorthSubtractsLoansAndNeverCountsANewAccountAsAGain() {
        val items = listOf(item("예금", AssetKind.DEPOSIT, 1_000, 1_500), item("대출", AssetKind.LOAN, 700, 600), item("현금", AssetKind.CASH, 9_000))
        assertEquals(9_900L, items.net(dec))
        assertEquals(300L, items.net(dec.minusMonths(1)))
        assertNull(items.net(dec.minusMonths(2)))
        assertEquals(NetChange(600, 1), items.change(dec))
        assertNull(listOf(items.last()).change(dec))
        assertEquals(listOf(dec.minusMonths(1) to 300L, dec to 9_900L), items.months(dec, 6))
    }

    @Test fun invalidBalancesAreRejected() {
        val good = item("예금", AssetKind.DEPOSIT, 1)
        for (bad in listOf<() -> Holding>(
            { good.copy(name = "110-123-456789") }, { good.copy(history = emptyMap()) }, { good.copy(history = mapOf(dec to -1L)) },
            { good.copy(history = mapOf(dec to MAX_ASSET + 1)) }, { good.copy(checkedDay = today + 40) }, { good.copy(remind = true) },
            { good.copy(kind = AssetKind.CASH, maturity = today) },
        )) assertFailsWith<IllegalArgumentException> { bad() }
    }
}
