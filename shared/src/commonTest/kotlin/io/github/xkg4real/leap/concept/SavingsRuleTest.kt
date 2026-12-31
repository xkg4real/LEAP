package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.withBankPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SavingsRuleTest {
    private val month = YearMonth.of(2026, 12)
    private val today = month.atDay(14).toEpochDay()
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_000_000, 5, checkedMonth = month.toString())
    private val plan = BankPlan("plan", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val goal = Goal("trip", "여행", GoalKind.SAVINGS, 700_000, month, planIds = setOf(plan.id))
    private val expense = Expense("power", "전기요금", 800_000, 4, fixed = true)
    private val ledger = Ledger(emptyList(), listOf(expense), listOf(salary, plan), listOf(goal))
    private val rule = SavingsRule(goal.id, reserve = 50_000, monthlyLimit = 100_000)
    private val sources = setOf("카드 앱")

    private fun paid(date: LocalDate, amount: Long) = Payment(date.toString(), SHOP, amount,
        date.toEpochDay(), date.toEpochDay() * 86_400_000L, source = sources.single(), shop = "식비")
    private val payments = listOf(paid(month.minusMonths(1).atDay(1), 200_000), paid(month.minusMonths(1).atDay(20), 100_000),
        paid(month.atDay(10), 200_000))

    private fun review(book: Ledger = ledger, using: SavingsRule? = rule) =
        assertNotNull(book.savingsReview(goal.id, today, payments, sources, rule = using))

    @Test fun validatesTheMonthlyRuleAtConstructionAndOnCopy() {
        assertFailsWith<IllegalArgumentException> { rule.copy(goalId = "  ") }
        assertFailsWith<IllegalArgumentException> { rule.copy(reserve = -1L) }
        assertFailsWith<IllegalArgumentException> { rule.copy(monthlyLimit = 0L) }
        assertFailsWith<IllegalArgumentException> { rule.copy(monthlyLimit = Long.MAX_VALUE) }
        assertFailsWith<IllegalArgumentException> { rule.copy(reserve = SavingsRule.MAX_AMOUNT + 1L) }
        assertEquals(0L, review(using = rule.copy(reserve = SavingsRule.MAX_AMOUNT)).estimate?.extra)
    }

    @Test fun extraIsCappedByReserveThenMonthlyLimitAndGapWithoutChangingTheGap() {
        // 월급 200만 원에서 정기지출 80만 원, 적금 50만 원, 생활비 30만 원을 뺀 여유는 40만 원이다.
        assertEquals(200_000L, review(using = null).estimate?.extra)
        assertEquals(200_000L, review().gap)
        assertEquals(200_000L, review(using = rule.copy(reserve = 0, monthlyLimit = SavingsRule.MAX_AMOUNT)).estimate?.extra)
        assertEquals(100_000L, review().estimate?.extra)
        assertEquals(1L, review(using = rule.copy(reserve = 399_999)).estimate?.extra)
        assertEquals(0L, review(using = rule.copy(reserve = 400_000)).estimate?.extra)
        assertEquals(0L, review(ledger.copy(bankPlans = listOf(salary.copy(amount = 1_000_000), plan))).estimate?.extra)
    }

    @Test fun confirmedContributionsAreCountedExactlyOnceAndConflictingHistoryBlocksAnOffer() {
        val checked = plan.copy(checkedMonth = month.toString())
        val posted = goal.copy(history = mapOf(month to checked.amount))
        val saved = ledger.copy(bankPlans = listOf(salary, checked), goals = listOf(posted))
        assertEquals(review(), review(saved))
        val increased = checked.copy(amount = 680_000)
        val adjusted = saved.withBankPlan(increased, month)
        assertEquals(20_000L, review(adjusted).estimate?.extra)
        val inconsistent = saved.copy(goals = listOf(posted.copy(history = mapOf(month to 600_000L))))
        assertNull(review(inconsistent).estimate)
        val met = saved.withBankPlan(checked.copy(amount = goal.target), month)
        assertNull(met.savingsReview(goal.id, today, payments, sources, rule = rule))
    }

    @Test fun recentCashCapsTheProposalAfterPendingOutflowsAndUnspentLivingCosts() {
        fun given(held: Long, checked: Boolean = false, billDay: Int = 8): Ledger {
            val cash = Holding("wallet", AssetKind.CASH, "생활비", mapOf(month to held), today)
            val scheduled = if (checked) plan.copy(checkedMonth = month.toString()) else plan
            return ledger.copy(holdings = listOf(cash), bankPlans = listOf(salary, scheduled), expenses = listOf(expense.copy(day = billDay)))
        }
        // 현금 68만 원, 미확인 적금 50만 원, 남은 생활비 10만 원, 남겨 둘 돈 5만 원.
        assertEquals(30_000L, review(given(680_000)).estimate?.extra)
        assertEquals(30_000L, review(given(180_000, checked = true)).estimate?.extra)
        assertEquals(30_000L, review(given(1_480_000, billDay = 25)).estimate?.extra)
        assertEquals(0L, review(given(650_000)).estimate?.extra)
        assertNull(review(given(450_000)).estimate)
        // 다음 달 급여일(5일) 전에 전기요금이 다시 나가면 당장 제안할 수 없다.
        assertNull(review(given(680_000, billDay = 4)).estimate)
        assertEquals(0L, review(given(1_400_000, billDay = 4)).estimate?.extra)
    }

    @Test fun staleOrIneligibleGoalsAndIncompleteDataCannotProduceAnOffer() {
        assertNull(ledger.savingsReview(goal.id, today, payments, sources, rule = rule.copy(goalId = "another")))
        assertNull(ledger.copy(goals = emptyList()).savingsReview(goal.id, today, payments, sources, rule = rule))
        assertNull(ledger.savingsReview(goal.id, today, payments, sources, missed = true, rule = rule)?.estimate)
        assertNull(ledger.savingsReview(goal.id, today, payments, emptySet(), rule = rule)?.estimate)
        assertNull(ledger.savingsReview(goal.id, today, payments.drop(1), sources, rule = rule)?.estimate)
        assertNull(review(ledger.copy(goals = listOf(goal, goal.copy(id = "another")))).estimate)
        assertNull(review(ledger.copy(bankPlans = listOf(salary.copy(checkedMonth = "2026-11"), plan))).estimate)
    }

    @Test fun rolloverRequiresFreshPayAndOnlyCountsLastMonthsContributionTowardsTheOverallGoal() {
        val january = month.plusMonths(1)
        val day = january.atDay(14).toEpochDay()
        val annual = goal.copy(deadline = january, target = 1_250_000, history = mapOf(month to 700_000L))
        val saved = ledger.copy(goals = listOf(annual), bankPlans = listOf(salary, plan.copy(checkedMonth = month.toString())))
        val data = payments + paid(january.atDay(5), 200_000)
        assertNull(saved.savingsReview(goal.id, day, data, sources, rule = rule)?.estimate)
        val renewed = saved.withBankPlan(salary.copy(checkedMonth = january.toString()), january)
        val result = assertNotNull(renewed.savingsReview(goal.id, day, data, sources, rule = rule))
        assertEquals(50_000L, result.gap)
        assertEquals(50_000L, result.estimate?.extra)
    }
}
