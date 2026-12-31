package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.*

class ReplanTest {
    private val month = YearMonth.of(2026, 12)
    private val plan = BankPlan("p", BankKind.SAVINGS, "적금", 500_000, 20)
    private val trip = Goal("a", "여행", GoalKind.SAVINGS, 2_250_000, month, month.plusMonths(2), setOf("p"))
    private val urgent = Goal("b", "기숙사", GoalKind.COMBINED, 80_000, month)
    private val book = Ledger(emptyList(), emptyList(), listOf(plan), listOf(trip))
    private val rule = SavingsRule("a", 300_000, 200_000)
    private val estimate = SavingsEstimate(160_000, 2_500_000, 850_000, 500_000, 690_000)
    private val review = SavingsReview(250_000, "", estimate, listOf(GoalShare("a", 250_000, 160_000)))

    @Test fun onlyTheApprovedOrderCanBeChangedAndTheTotalIsConserved() {
        val both = rule.copy(following = listOf("b"))
        val before = review.copy(gap = 330_000, shares = review.shares + GoalShare("b", 80_000))
        val goals = listOf(trip, urgent)
        val after = before.deadlineFirst(both, goals)
        assertEquals(listOf(GoalShare("b", 80_000, 80_000), GoalShare("a", 250_000, 80_000)), after.shares)
        assertEquals(estimate.extra, after.shares.sumOf { it.amount })
        assertEquals(before, before.deadlineFirst(both.copy(priorityUntilFull = true), goals))
        assertEquals(before, before.deadlineFirst(rule, goals))
        assertEquals(before, before.deadlineFirst(both, listOf(trip, urgent.copy(deadline = trip.deadline))))
        assertNull(before.copy(estimate = null).deadlineFirst(both, goals).estimate)
    }

    @Test fun countsScheduledMoneyOnceAndOnlyPreparesADeadlineDraft() {
        val result = book.catchUp(month, review, rule).single()
        assertEquals(90_000L, result.missing)
        assertEquals(295_000L, result.monthly)
        assertEquals(30_000L, result.laterMonthly)
        assertEquals(month.plusMonths(3), result.later)
        val paid = book.copy(bankPlans = listOf(plan.copy(checkedMonth = month.toString())))
        assertEquals(listOf(result), paid.catchUp(month, review, rule))
        assertEquals(month.plusMonths(2), trip.deadline)
        assertTrue(book.catchUp(month, review.copy(estimate = null), rule).isEmpty())
    }

    @Test fun extensionMustShareTheCapAndRespectTheMaximumDuration() {
        val b = urgent.copy(target = 600_000, deadline = month.plusMonths(2))
        val both = book.copy(goals = listOf(trip, b))
        val partial = review.copy(gap = 450_000, shares = review.shares + GoalShare("b", 200_000))
        val limits = rule.copy(following = listOf("b"))
        val options = both.catchUp(month, partial, limits)
        assertEquals(300_000L, options.first().otherMonthly)
        assertTrue(options.all { it.later == null })
        val last = book.copy(goals = listOf(trip.copy(start = month.minusMonths(117))))
        assertNull(last.catchUp(month, review, rule).single().later)
    }

    @Test fun anAcceleratedGoalThatMetItsMonthlyTargetHasNoCatchUpDeficit() {
        val first = trip.copy(target = 1_200_000, deadline = month.plusMonths(11), planIds = emptySet())
        val both = book.copy(goals = listOf(first, urgent))
        val paid = review.copy(gap = 1_280_000, shares = listOf(GoalShare("a", 1_200_000, 160_000), GoalShare("b", 80_000)))
        val options = both.catchUp(month, paid, rule.copy(following = listOf("b"), priorityUntilFull = true))
        assertEquals("b", options.single().goalId)
    }

    @Test fun dueThisMonthIsNotDividedByZeroOrSilentlyDeferred() {
        val current = book.copy(goals = listOf(trip.copy(deadline = month)))
        val option = current.catchUp(month, review, rule).single()
        assertNull(option.monthly)
        assertEquals(month.plusMonths(3), option.later)
        assertEquals(30_000L, option.laterMonthly)
    }
}
