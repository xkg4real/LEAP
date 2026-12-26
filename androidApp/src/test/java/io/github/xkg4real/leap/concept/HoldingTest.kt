package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.entry.koreanAmount
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class HoldingTest {
    private val dec = YearMonth.of(2026, 12)
    private val today = LocalDate.of(2026, 12, 24).toEpochDay()
    private fun item(name: String, kind: AssetKind = AssetKind.DEPOSIT, vararg amounts: Long, maturity: Long? = null) =
        Holding(name, kind, name, amounts.reversed().mapIndexed { i, v -> dec.minusMonths(i.toLong()) to v }.toMap(), today, maturity)

    private fun state(vararg items: Holding, day: Long = today) =
        ConceptUiState(today = day, expenses = emptyList(), records = emptyList(), candidate = null, demo = false, holdings = items.toList())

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
        assertEquals("정기예금 만기" to IdeaPage.ASSET_FORM, idea.title to idea.page)
        val after = state(soon, day = today + 6).ideas(emptyList(), emptyList()).single()
        assertTrue(after.reason, after.reason.startsWith("만기가 지났어요"))
        // Confirming the amount after the end date closes the suggestion.
        assertTrue(state(soon.record(1_010, today + 6), day = today + 6).ideas(emptyList(), emptyList()).isEmpty())
        val stale = state(item("주식", AssetKind.INVEST, 1_000), day = today + 31).ideas(emptyList(), emptyList()).single()
        assertEquals("자산 금액 확인" to IdeaPage.SPACE_DETAIL, stale.title to stale.page)
        assertTrue(state(item("주식", AssetKind.INVEST, 1_000), day = today + 30).ideas(emptyList(), emptyList()).isEmpty())
    }

    @Test fun koreanUnitsHelpToSpotAMissingDigit() {
        assertEquals("1억 2,000만 원", koreanAmount(120_000_000))
        assertEquals("3만 5,000원", koreanAmount(35_000))
        assertEquals("9,999억 9,999만 9,999원", koreanAmount(MAX_ASSET))
        assertEquals("500원", koreanAmount(500))
    }
}
