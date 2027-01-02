package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.undoingGoals
import io.github.xkg4real.leap.followup.withBankPlan
import io.github.xkg4real.leap.followup.withAdditionalSaving
import io.github.xkg4real.leap.followup.withGoal
import io.github.xkg4real.leap.followup.withHolding
import io.github.xkg4real.leap.followup.withoutGoalForMonth
import io.github.xkg4real.leap.followup.withoutHolding
import io.github.xkg4real.leap.followup.LedgerFormat
import io.github.xkg4real.leap.followup.LedgerProblem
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

    @Test fun expiredPartialOrFutureCashCannotIncreaseAnOfferEvenWithoutAWatchRule() {
        val recent = Holding("w", AssetKind.CASH, "잔액", mapOf(month to 1_500_000L), today)
        val invalid = recent.copy(id = "z", checkedDay = today - 8)
        val fresh = ledger.copy(holdings = listOf(recent))
        // 다음 급여 전 생활비 300,000 × 4 / 31을 올림해 38,710원까지 남긴다.
        assertEquals(11_290L, review(fresh).estimate?.extra)
        assertEquals(61_290L, review(fresh, using = null).estimate?.extra)
        for (cash in listOf(listOf(invalid), listOf(recent, invalid), listOf(invalid.copy(checkedDay = today + 1)),
            listOf(recent.copy(checkedDay = today - 7)), listOf(recent.copy(checkedDay = today - 1)))) {
            val book = ledger.copy(holdings = cash)
            assertNull(review(book).estimate)
            assertNull(review(book, using = null).estimate)
        }
        assertEquals(11_290L, review(ledger.copy(holdings = listOf(invalid.copy(checkedDay = today)))).estimate?.extra)
    }

    @Test fun recentCashCapsTheProposalAfterPendingOutflowsAndUnspentLivingCosts() {
        fun given(held: Long, checked: Boolean = false, billDay: Int = 8): Ledger {
            val cash = Holding("wallet", AssetKind.CASH, "생활비", mapOf(month to held), today)
            val scheduled = if (checked) plan.copy(checkedMonth = month.toString()) else plan
            return ledger.copy(holdings = listOf(cash), bankPlans = listOf(salary, scheduled), expenses = listOf(expense.copy(day = billDay)))
        }
        // 종전 3만 원 여유로는 다음 급여 전 생활비 38,710원을 충당할 수 없다.
        assertEquals(0L, review(given(680_000)).estimate?.extra)
        assertEquals(0L, review(given(180_000, checked = true)).estimate?.extra)
        assertEquals(0L, review(given(1_480_000, billDay = 25)).estimate?.extra)
        assertEquals(30_000L, review(given(718_710)).estimate?.extra)
        assertEquals(30_000L, review(given(218_710, checked = true)).estimate?.extra)
        assertEquals(30_000L, review(given(1_518_710, billDay = 25)).estimate?.extra)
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

    private val emergency = Goal("emergency", "비상금", GoalKind.COMBINED, 120_000, month, month.plusMonths(1))
    private val both = ledger.copy(goals = listOf(goal, emergency))
    private val ordered = rule.copy(following = listOf(emergency.id), monthlyLimit = 250_000L)

    @Test fun distributesOnlyOnePoolInExplicitOrderAndRejectsOverlapOrOmissions() {
        val result = review(both, ordered)
        assertEquals(listOf(200_000L, 50_000L), result.shares.map { it.amount })
        assertEquals(result.estimate?.extra, result.shares.sumOf { it.amount })
        val reversed = ordered.copy(goalId = emergency.id, following = listOf(goal.id))
        val first = both.savingsReview(emergency.id, today, payments, sources, rule = reversed)
        assertEquals(listOf(60_000L, 190_000L), first?.shares?.map { it.amount })
        val full = both.savingsReview(emergency.id, today, payments, sources, rule = reversed.copy(priorityUntilFull = true))
        assertEquals(listOf(120_000L, 130_000L), full?.shares?.map { it.amount })
        val shared = both.copy(goals = listOf(goal, emergency.copy(planIds = goal.planIds)))
        assertNull(review(shared, ordered).estimate)
        assertNull(review(both).estimate)
        assertNull(ledger.savingsReview(goal.id, today, payments, sources, rule = ordered))
        assertFailsWith<IllegalArgumentException> { ordered.copy(following = listOf(goal.id)) }
    }

    @Test fun appliesFloorAndSpendingPauseToSettledCurrentMonthOnly() {
        assertEquals(50_000L, review(using = rule.copy(livingFloor = 600_000L)).estimate?.extra)
        val filtered = rule.copy(pauseAbove = 200_000L, medicalOnly = true)
        val charge = payments.last().copy(id = "clinic", shop = "동네의원", amount = 200_001L)
        fun withCharge(data: List<Payment>, r: SavingsRule = filtered) =
            ledger.savingsReview(goal.id, today, data, sources, rule = r)?.estimate
        assertNotNull(withCharge(payments + charge.copy(amount = 200_000L)))
        assertNull(withCharge(payments + charge))
        assertNotNull(withCharge(payments + charge, filtered.copy(pauseMonth = month.minusMonths(1))))
        assertNotNull(withCharge(payments + charge + charge.copy(id = "void", cancelled = true, atMillis = charge.atMillis + 1_000L)))
        assertNotNull(withCharge(payments, filtered.copy(pauseAbove = 1L)))
        assertNull(withCharge(payments, filtered.copy(pauseAbove = 1L, medicalOnly = false)))
        assertFailsWith<IllegalArgumentException> { rule.copy(livingFloor = -1L) }
        assertFailsWith<IllegalArgumentException> { rule.copy(pauseAbove = -1L) }
    }

    @Test fun actualTotalsRoundTripAndReduceLimitOnceEvenAfterEditingOrRetry() {
        val saved = ledger.withAdditionalSaving(goal, month, 60_000L)
        val updated = saved.goals.single()
        assertEquals(60_000L, updated.progress(month, saved.bankPlans, saved.expenses).value)
        assertEquals(140_000L, review(saved).gap)
        assertEquals(40_000L, review(saved).estimate?.extra)
        assertEquals(saved, saved.withAdditionalSaving(updated, month, 60_000L))
        assertEquals(saved, LedgerFormat.decode(LedgerFormat.encode(saved)))
        assertEquals(saved, saved.withGoal(goal, month))
        assertEquals(ledger, saved.withAdditionalSaving(updated, month, 0L))
        assertFailsWith<LedgerProblem> { saved.withAdditionalSaving(goal, month, 90_000L) }
        assertFailsWith<LedgerProblem> { saved.withAdditionalSaving(updated, month, -1L) }
        val checked = saved.withBankPlan(plan.copy(checkedMonth = month.toString()), month)
        assertEquals(560_000L, checked.goals.single().progress(month, checked.bankPlans, checked.expenses).value)
        assertEquals(40_000L, review(checked).estimate?.extra)
        assertEquals(0L, review(ledger.withAdditionalSaving(goal, month, 110_000L)).estimate?.extra)
    }

    @Test fun undoingDeletionRestoresThePreviousBalanceCheckWithoutRevertingOtherEdits() {
        val paid = both.withAdditionalSaving(goal, month, 10_000L)
        val removed = paid.withoutGoalForMonth(goal.id, month)
        val restored = assertNotNull(removed.undoingGoals(paid, removed))
        assertEquals(paid, restored)
        assertEquals(review(paid).estimate, review(restored).estimate)
        val edited = removed.copy(expenses = emptyList())
        assertEquals(paid.copy(expenses = emptyList()), edited.undoingGoals(paid, removed))
        assertNull(removed.withoutGoalForMonth(emergency.id, month).undoingGoals(paid, removed))
        assertNull(removed.copy(savingsGuard = null).undoingGoals(paid, removed))
    }

    @Test fun undoingDeletionCannotReinstateAnObsoleteCashBalanceCheck() {
        val cash = Holding("wallet", AssetKind.CASH, "생활비", mapOf(month to 600_000L), today - 1)
        val paid = both.withHolding(cash).withAdditionalSaving(goal, month, 10_000L)
        val removed = paid.withoutGoalForMonth(goal.id, month)
        assertEquals(paid, removed.undoingGoals(paid, removed))
        val fresh = cash.copy(checkedDay = today, history = mapOf(month to 590_000L))
        assertNull(removed.withHolding(fresh).undoingGoals(paid, removed))
        assertNull(removed.withoutHolding(cash.id).undoingGoals(paid, removed))

        // 납입이 없는 목표의 삭제를 되돌릴 때는 이후에 확인한 잔액과 확인 상태를 그대로 둔다.
        val other = paid.withoutGoalForMonth(emergency.id, month)
        assertEquals(paid.withHolding(fresh), other.withHolding(fresh).undoingGoals(paid, other))
    }

    @Test fun aCompletedFirstGoalReleasesOnlyUnusedLimitAndSalaryForTheNext() {
        val saved = both.withAdditionalSaving(goal, month, 200_000L)
            .withBankPlan(plan.copy(checkedMonth = month.toString()), month)
        assertEquals(listOf(0L, 50_000L), review(saved, ordered).shares.map { it.amount })
        assertEquals(10_000L, review(saved, ordered.copy(reserve = 190_000L)).estimate?.extra)
        val stale = Holding("wallet", AssetKind.CASH, "생활비", mapOf(month to 600_000L), today - 1)
        val paid = ledger.withHolding(stale).withAdditionalSaving(goal, month, 10_000L)
        assertNull(review(paid).estimate)
        assertEquals(paid, LedgerFormat.decode(LedgerFormat.encode(paid)))
        // 다음 월급 전에 적금 50만 원과 전기요금 80만 원이 나가므로 현금 90만 원은 부족하다.
        val low = paid.withHolding(stale.copy(checkedDay = today, history = mapOf(month to 900_000L)))
        assertNull(low.savingsGuard)
        assertNull(review(low).estimate)
        val fresh = paid.withHolding(stale.copy(checkedDay = today, history = mapOf(month to 1_800_000L)))
        assertNotNull(review(fresh).estimate)
        // 하루가 지나면 직전 잔액을 재사용하지 않는다. 당일 확인 뒤에만 다시 제안한다.
        assertNull(fresh.savingsReview(goal.id, today + 1, payments, sources, rule = rule)?.estimate)
        val updated = fresh.withHolding(fresh.holdings.single().copy(checkedDay = today + 1))
        assertNotNull(updated.savingsReview(goal.id, today + 1, payments, sources, rule = rule)?.estimate)
        val more = fresh.withAdditionalSaving(fresh.goals.single(), month, 15_000L)
        assertNull(review(more).estimate)
        val deleted = saved.withoutGoalForMonth(goal.id, month)
        assertEquals(deleted, LedgerFormat.decode(LedgerFormat.encode(deleted)))
        assertNull(deleted.savingsReview(emergency.id, today, payments, sources, rule = rule.copy(goalId = emergency.id))?.estimate)
    }
}
