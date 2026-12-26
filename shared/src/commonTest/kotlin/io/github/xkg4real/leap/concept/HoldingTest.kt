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

    @Test fun aRowSaysWhenItsAmountWasLastChecked() {
        val loan = Holding("l", AssetKind.LOAN, "전세대출", mapOf(dec to 5_000L), today, LocalDate.of(2027, 3, 1).toEpochDay())
        assertEquals("대출 · 만기 2027년 3월 1일 · 12월 24일 확인", loan.summary(today))
        assertEquals("대출 · 만기 지남 · 2026년 12월 24일 뒤로 확인 안 함", loan.summary(LocalDate.of(2027, 6, 1).toEpochDay()))
        assertEquals("대출 · 12월 24일 확인", loan.copy(history = mapOf(dec to 0L)).summary(today))
        assertEquals("12월 24일 확인", loan.copy(name = AssetKind.LOAN.label, maturity = null).summary(today))
    }

    @Test fun theTotalComparesOnlyWithAMonthThatHasAnAmount() {
        val saved = item("예금", AssetKind.DEPOSIT, 100, 300)
        assertEquals(HoldingTotal("자산 합계", "300원", "11월 말보다 200원 늘었어요"), listOf(saved).overview(dec))
        val loan = item("대출", AssetKind.LOAN, 100, 350)
        assertEquals(HoldingTotal("순자산", "-50원", "11월 말보다 50원 줄었어요"), listOf(saved, loan).overview(dec))
        assertEquals("11월 말과 같아요", listOf(item("예금", AssetKind.DEPOSIT, 100, 100)).overview(dec).change)
        assertNull(listOf(item("예금", AssetKind.DEPOSIT, 300)).overview(dec).change)
        assertEquals("0원", emptyList<Holding>().overview(dec).amount)
    }

    @Test fun sharesFollowTheKindOrderAndNeverRoundUpToTheWhole() {
        val items = listOf(item("주식", AssetKind.INVEST, 1), item("예금", AssetKind.DEPOSIT, 9_999), item("비상금", AssetKind.DEPOSIT, 1),
            item("현금", AssetKind.CASH, 0), item("대출", AssetKind.LOAN, 5_000))
        assertEquals(listOf(AssetShare(AssetKind.DEPOSIT, 10_000, "99.9%"), AssetShare(AssetKind.INVEST, 1, "0.1% 미만")), items.shares())
        assertEquals(listOf(AssetShare(AssetKind.INVEST, 1, "100.0%")), items.take(1).shares())
        assertEquals(emptyList(), items.takeLast(2).shares())
    }
}
