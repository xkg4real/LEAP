package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class HoldingTest {
    private val dec = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 24).toEpochDay()
    private fun item(name: String, kind: AssetKind = AssetKind.DEPOSIT, vararg amounts: Long, maturity: Long? = null) =
        Holding(name, kind, name, amounts.reversed().mapIndexed { i, v -> dec.minusMonths(i.toLong()) to v }.toMap(), today, maturity)

    private fun state(vararg items: Holding, day: Long = today) =
        ConceptUiState(today = day, expenses = emptyList(), records = emptyList(), candidate = null, demo = false, holdings = items.toList())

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

    @Test fun aClosedAccountStillExplainsTheDrop() {
        val closed = item("적금", AssetKind.SAVINGS, 5_000, 0)
        val balance = state(closed).balances.single()
        assertEquals(5_000L to 0L, balance.before to balance.amount)
        assertTrue(state(closed.record(0, LocalDate.of(2027, 2, 1).toEpochDay()), day = LocalDate.of(2027, 2, 1).toEpochDay()).balances.isEmpty())
    }

    @Test fun maturityAndOldAmountsBecomeSuggestions() {
        val soon = item("정기예금", AssetKind.DEPOSIT, 1_000, maturity = today + 5)
        val state = state(soon)
        assertEquals(listOf(soon), state.maturing)
        val idea = state.ideas(emptyList(), emptyList()).single()
        assertEquals("정기예금 만기" to Page.ASSET_FORM, idea.title to idea.page)
        val after = state(soon, day = today + 6).ideas(emptyList(), emptyList()).single()
        assertTrue(after.reason, after.reason.startsWith("만기가 지났어요"))
        // Confirming the amount after the end date closes the suggestion.
        assertTrue(state(soon.record(1_010, today + 6), day = today + 6).ideas(emptyList(), emptyList()).isEmpty())
        val stale = state(item("주식", AssetKind.INVEST, 1_000), day = today + 31).ideas(emptyList(), emptyList()).single()
        assertEquals("자산 금액 확인" to Page.SPACE_DETAIL, stale.title to stale.page)
        assertTrue(state(item("주식", AssetKind.INVEST, 1_000), day = today + 30).ideas(emptyList(), emptyList()).isEmpty())
    }

    @Test fun invalidBalancesAreRejected() {
        val good = item("예금", AssetKind.DEPOSIT, 1)
        for (bad in listOf<() -> Holding>(
            { good.copy(name = "110-123-456789") }, { good.copy(history = emptyMap()) }, { good.copy(history = mapOf(dec to -1L)) },
            { good.copy(history = mapOf(dec to MAX_ASSET + 1)) }, { good.copy(checkedDay = today + 40) }, { good.copy(remind = true) },
            { good.copy(kind = AssetKind.CASH, maturity = today) },
        )) assertThrows(IllegalArgumentException::class.java) { bad() }
    }

    @Test fun koreanUnitsHelpToSpotAMissingDigit() {
        assertEquals("1억 2,000만 원", koreanAmount(120_000_000))
        assertEquals("3만 5,000원", koreanAmount(35_000))
        assertEquals("9,999억 9,999만 9,999원", koreanAmount(MAX_ASSET))
        assertEquals("500원", koreanAmount(500))
    }
}
