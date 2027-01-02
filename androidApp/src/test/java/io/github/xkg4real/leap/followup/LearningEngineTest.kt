package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Test

class LearningEngineTest {
    private val first = YearMonth.of(2026, 11)
    private val goal = Goal("trip", "여행", GoalKind.SAVINGS, 8_000_000, first, first.plusMonths(11))
    private val rent = Expense("rent", "월세", 850_000, 5, fixed = true, service = CUSTOM_SERVICE)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_500_000, 1)
    private val rule = SavingsRule(goal.id, reserve = 300_000, monthlyLimit = 200_000)
    private val original = WatchState(WatchRules(savings = rule, learning = SavingsLearning()))
    private val source = "com.kbcard.cxh.appcard"

    private fun checkMonth(
        old: WatchState, step: Long, confirmed: Map<YearMonth, Long> = emptyMap(),
        enabled: Boolean = true, missed: Boolean = false, guard: Boolean = false,
    ): WatchResult {
        val month = first.plusMonths(step)
        val ledger = Ledger(emptyList(), listOf(rent), listOf(salary.copy(checkedMonth = month.toString())),
            listOf(goal.copy(additional = confirmed)), savingsGuard = if (guard) SavingsGuard(month, true, emptySet()) else null)
        val receipts = listOf(month.minusMonths(1), month).map {
            val day = it.atDay(1).toEpochDay()
            Payment("receipt-$day", SHOP, 690_000, day, day * 86_400_000L, source = paymentSources.getValue(source), shop = "예시")
        }
        val journal = if (!enabled) DetectionState() else DetectionState(enabled = true, sources = setOf(source),
            includeShops = true, payments = receipts)
        return liveState(ledger, month.atDay(14).toEpochDay()).evaluateWatch(old, journal, missed)
    }

    @Test fun optInPrecedesTheOfferAndRepeatedChecksDoNotCreateSamples() {
        val disabled = original.copy(rules = original.rules.copy(learning = null))
        val prior = checkMonth(disabled, 0)
        assertNull(prior.next.offer)
        val paid = mapOf(first to 70_000L)
        val late = checkMonth(original, 0, paid)
        assertNull(late.next.offer)
        assertEquals(SavingsLearning(), checkMonth(late.next, 1, paid).next.rules.learning)
        val open = checkMonth(original, 0)
        assertEquals(200_000L, open.next.offer)
        val confirmed = checkMonth(open.next, 0, paid)
        assertEquals(200_000L, confirmed.next.offer)
        assertEquals(130_000L, confirmed.next.lastExtra)
        assertEquals(confirmed.next, checkMonth(confirmed.next, 0, paid).next)
        val closed = confirmed.next.copy(rules = confirmed.next.rules.copy(closedMonth = first.toString()))
        val done = checkMonth(closed, 0, paid)
        assertNull(done.next.lastExtra)
        val january = checkMonth(done.next, 1, paid)
        assertEquals(listOf(SavingsOutcome(first, 200_000L, 70_000L)), january.next.rules.learning?.outcomes)
        assertEquals(january.next, checkMonth(january.next, 1, paid).next)
    }

    @Test fun threeOutcomesAcrossTheYearAutomaticallyLowerTheFourthWithoutBypassingHolds() {
        var state = original
        val paid = mutableMapOf<YearMonth, Long>()
        for ((i, amount) in listOf(40_000L, 100_000L, 65_000L).withIndex()) {
            val opened = checkMonth(state, i.toLong(), paid)
            assertEquals(200_000L, opened.next.offer)
            paid[first.plusMonths(i.toLong())] = amount
            state = checkMonth(opened.next, i.toLong(), paid).next
        }
        val fourth = checkMonth(state, 3, paid)
        assertEquals(65_000L, fourth.next.lastExtra)
        assertEquals(3, fourth.next.rules.learning?.outcomes?.size)
        assertEquals(listOf(65_000L), fourth.review!!.shares.map { it.amount })
        assertNull(checkMonth(fourth.next, 3, paid, enabled = false).next.offer)
        assertNull(checkMonth(fourth.next, 3, paid, missed = true).review?.estimate)
        assertNull(checkMonth(fourth.next, 3, paid, guard = true).review?.estimate)
        paid[first.plusMonths(3)] = 30_000L
        assertEquals(35_000L, checkMonth(fourth.next, 3, paid).next.lastExtra)
    }

    @Test fun withdrawnOfferOrUndonePaymentNeverTurnsIntoAConfirmedOutcome() {
        val open = checkMonth(original, 0)
        val withdrawn = checkMonth(open.next, 0, missed = true)
        assertNull(withdrawn.next.offer)
        val paid = mapOf(first to 40_000L)
        val later = checkMonth(withdrawn.next, 0, paid)
        assertEquals(SavingsLearning(), checkMonth(later.next, 1, paid).next.rules.learning)
        val confirmed = checkMonth(open.next, 0, paid)
        assertEquals(SavingsLearning(), checkMonth(confirmed.next, 1).next.rules.learning)
    }
}
