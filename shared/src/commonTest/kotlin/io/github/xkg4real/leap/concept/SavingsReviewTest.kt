package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SavingsReviewTest {
    private val date = LocalDate.of(2026, 12, 14)
    private val day = date.toEpochDay()
    private val month = YearMonth.from(date)
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 2_000_000, 5, checkedMonth = month.toString())
    private val savings = BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val plans = listOf(salary, savings,
        BankPlan("rent", BankKind.TRANSFER, "이체", 100_000, 21),
        BankPlan("cash", BankKind.WITHDRAWAL, "출금", 50_000, 22),
        BankPlan("other", BankKind.DEPOSIT, "입금", 900_000, 25))
    private val goal = Goal("trip", "여행", GoalKind.SAVINGS, 700_000, month, planIds = setOf(savings.id))
    private val bill = Expense("power", "전기요금", 800_000, 4, fixed = true)
    private val ledger = Ledger(emptyList(), listOf(bill), plans, listOf(goal))
    private fun paid(id: String, m: Int, d: Int, amount: Long, merchant: String = SHOP): Payment {
        val whenDay = LocalDate.of(2026, m, d).toEpochDay()
        return Payment(id, merchant, amount, whenDay, whenDay * 86_400_000L, source = "카드 앱", shop = id.takeIf { merchant == SHOP })
    }
    private val payments = listOf(paid("가게", 11, 1, 200_000), paid("마트", 11, 20, 100_000), paid("식비", 12, 10, 400_000))
    private fun review(book: Ledger = ledger, data: List<Payment> = payments, sources: Set<String> = setOf("카드 앱")) =
        assertNotNull(book.savingsReview(goal.id, day, data, sources))

    @Test fun plannedGapAndBudgetRoomAreDifferentAndNeverCountOtherDepositsAsPay() {
        val result = review()
        assertEquals(200_000L, result.gap)
        assertEquals(SavingsEstimate(50_000, 2_000_000, 800_000, 650_000, 500_000), result.estimate)
        val idea = ledger.ideas(day).single { it.goalId == goal.id }
        assertTrue("200,000원" in idea.reason)
        assertFalse("채울 수 있어요" in idea.reason)
        val more = ledger.copy(bankPlans = plans.map { if (it == salary) it.copy(amount = 4_000_000) else it })
        assertEquals(result.gap, review(more).estimate?.extra)
        assertTrue(ledger.tasks.isEmpty() && goal.history.isEmpty() && savings.checkedMonth == null)
    }

    @Test fun checkedContributionsAndRecurringReceiptsAreOnlyCountedOnce() {
        val checked = plans.map { if (it == savings) it.copy(checkedMonth = month.toString()) else it }
        val receipts = payments + paid("정기", 12, 4, bill.amount, "power") + payments.first()
        assertEquals(review(), review(ledger.copy(bankPlans = checked), receipts))
        val duplicate = receipts + paid("정기2", 12, 7, bill.amount, "power")
        assertEquals(0L, review(data = duplicate).estimate?.extra)
        val paidOff = ledger.copy(goals = listOf(goal.copy(target = 500_000)))
        assertEquals(0L, review(paidOff).gap)
        assertNull(review(paidOff).estimate)
    }

    @Test fun refundsAndUnregisteredChargesAffectLivingEstimateOnlyOnce() {
        val extra = paid("새 구독", 12, 11, 30_000, "netflix")
        val cancelled = extra.copy(id = "취소", cancelled = true, atMillis = extra.atMillis + 500_000)
        assertEquals(20_000L, review(data = payments + extra).estimate?.extra)
        assertEquals(review(), review(data = payments + extra + cancelled))
        assertEquals(30_000L, review(data = payments + extra + cancelled.copy(partial = true, amount = 10_000)).estimate?.extra)
        val lower = payments.dropLast(1) + payments.last().copy(amount = 10_000)
        assertEquals(300_000L, review(data = lower).estimate?.living)
    }

    @Test fun monthlyCyclesReserveTheirFullDueOrRoundedUpAverage() {
        fun annual(start: Int) = Expense("annual", "연간", 120_001, 2, first = LocalDate.of(2026, start, 2).toEpochDay(), every = 12)
        assertEquals(920_001L, review(ledger.copy(expenses = listOf(bill, annual(12)))).estimate?.recurring)
        assertEquals(810_001L, review(ledger.copy(expenses = listOf(bill, annual(11)))).estimate?.recurring)
    }

    @Test fun missingOrPartialCoverageNeverMeansZeroLivingCosts() {
        assertNull(review(sources = emptySet()).estimate)
        assertNull(review(sources = setOf("카드 앱", "다른 앱")).estimate)
        assertNull(review(data = payments.drop(1)).estimate)
        assertNull(review(data = payments.dropLast(1)).estimate)
        assertNull(review(data = emptyList()).estimate)
        assertNull(ledger.savingsReview(goal.id, day, payments, setOf("카드 앱"), missed = true)?.estimate)
        assertNull(review(data = payments + paid("외화", 12, 2, 10).copy(currency = Currency.USD)).estimate)
        assertNull(review(ledger.copy(expenses = listOf(bill.copy(currency = Currency.USD)))).estimate)
        assertNull(review(ledger.copy(expenses = emptyList())).estimate)
        assertNull(review(ledger.copy(bankPlans = plans - salary)).estimate)
        assertNull(review(ledger.copy(bankPlans = plans - salary + salary.copy(checkedMonth = "2026-11"))).estimate)
    }

    @Test fun doNotAssignOneBudgetTwiceOrRecommendWhenCashWillRunShort() {
        val multiple = ledger.copy(goals = listOf(goal, goal.copy(id = "another")))
        assertNull(review(multiple).estimate)
        val held = Holding("wallet", AssetKind.CASH, "현금", mapOf(month to 100_000L), day)
        assertNull(review(ledger.copy(holdings = listOf(held))).estimate)
        assertNull(ledger.savingsReview(goal.id, date.plusMonths(1).toEpochDay()))
        assertNull(ledger.savingsReview(goal.id, date.minusMonths(1).toEpochDay()))
        val cap = Goal(goal.id, "경비", GoalKind.EXPENSE_CAP, 10_000, month)
        assertNull(ledger.copy(goals = listOf(cap)).savingsReview(goal.id, day))
    }
}
