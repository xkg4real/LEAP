package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.SavingsGuard
import kotlin.test.*

class PurchasePlanTest {
    private val june = YearMonth.of(2026, 6)
    private val today = june.atDay(1).toEpochDay()
    private val rent = Expense("rent", "월세", 800_000, 5, fixed = true)
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 25)
    private val ledger = Ledger(emptyList(), listOf(rent), bankPlans = listOf(salary))
    private val inputs = PurchaseInputs(1_000_000, 0L, 600_000L)

    @Test fun monthlySurplusDoesNotHideAnEarlyDeficitAndPayIsUsableTheFollowingDay() {
        val result = ledger.purchasePlan(today, inputs)
        assertEquals(200_000L, result.availableToday)
        assertEquals(june.atDay(5), result.firstDeficitIfBoughtToday?.date)
        assertNull(result.firstDeficit)
        assertEquals(june.atDay(26), result.earliest)
        assertEquals(200_000L, result.days[24].low)
        assertEquals(3_200_000L, result.days[24].close)
        assertEquals(2_600_000L, result.lowAfterPurchase(result.days[25]))
        assertEquals(june.atDay(29), ledger.purchasePlan(today, inputs.copy(salaryDelay = 3)).earliest)
        assertEquals(june.atDay(1), ledger.purchasePlan(today, inputs.copy(price = 100_000, reserve = 100_000)).earliest)
    }

    @Test fun laterIncomeCannotCureAnEarlierShortageOrReserveBreach() {
        val result = ledger.purchasePlan(today, inputs.copy(living = 1_000_000L))
        assertEquals(june.atDay(7), result.firstDeficit?.date)
        assertNull(result.earliest)
        assertNull(result.availableToday)
        val buffer = ledger.purchasePlan(today, inputs.copy(reserve = 200_001))
        assertNull(buffer.firstDeficit)
        assertNull(buffer.earliest)
        assertNull(buffer.availableToday)
    }

    @Test fun neverUsesAnUnconfirmedPastSalaryOrDepositsAndReservesMissedTransfersOnce() {
        val past = june.atDay(26).toEpochDay()
        val saving = BankPlan("saving", BankKind.SAVINGS, "저축", 50_000, 4)
        val deposit = BankPlan("other", BankKind.DEPOSIT, "입금", 600_000, 29)
        val paid = saving.copy(id = "paid", day = 30, checkedMonth = june.toString())
        val result = ledger.copy(bankPlans = listOf(salary, saving, paid, deposit)).purchasePlan(past, inputs)
        assertEquals(950_000L, result.days.first().low)
        assertEquals(950_000L, result.days[4].close)
        assertEquals(0L, result.days[4].salary)
        assertEquals(100_000L, result.availableToday)
        assertEquals(june.plusMonths(1).atDay(26), result.earliest)
        val confirmed = ledger.copy(bankPlans = listOf(salary.copy(checkedMonth = june.toString())))
        assertEquals(0L, confirmed.purchasePlan(today, inputs).days[24].salary)
    }

    @Test fun clampsToLeapDayProratesLivingAndHonorsCyclesAndLaterBills() {
        val january = YearMonth.of(2028, 1)
        val first = january.atDay(31)
        val fee = rent.copy(day = 31, first = first.toEpochDay(), every = 2)
        val base = ledger.copy(expenses = listOf(fee), bankPlans = listOf(salary.copy(day = 31)))
        val plan = base.purchasePlan(first.toEpochDay(), inputs.copy(living = 10_000L, monthlyExtra = 20_000L))
        val feb = plan.days.filter { it.date.monthValue == 2 }
        assertEquals(29, feb.size)
        assertEquals(3_000_000L, feb.last().salary)
        assertEquals(10_000L, feb.sumOf { it.living })
        assertEquals(20_000L, feb.sumOf { it.extra })
        assertEquals(0L, feb.sumOf { it.bills })
        assertEquals(800_000L, plan.days.last().bills)
        assertEquals(LocalDate.of(2028, 2, 29), plan.lastCandidate)
        assertNull(plan.earliest)
    }

    @Test fun refusesFxAndWillNotPrefillStaleOrUnreconciledCash() {
        val fx = ledger.copy(expenses = listOf(rent.copy(currency = Currency.USD)))
        assertNull(fx.purchasePlan(today, inputs).availableToday)
        assertNull(fx.purchasePlan(today, inputs).earliest)
        val money = Holding("cash", AssetKind.CASH, "현금", mapOf(june to 500_000L), today)
        val saved = ledger.copy(holdings = listOf(money))
        assertEquals(500_000L, saved.purchaseCash(today))
        assertNull(saved.purchaseCash(today + 1))
        assertNull(saved.copy(savingsGuard = SavingsGuard(june, false, setOf("cash"))).purchaseCash(today))
        assertFailsWith<IllegalArgumentException> { inputs.copy(cash = -1) }
        assertFailsWith<IllegalArgumentException> { inputs.copy(price = FORECAST_MAX + 1) }
    }

    @Test fun noDateAfterNextMonthAndNoShorteningTheReviewWindowForLatePurchases() {
        val late = ledger.copy(bankPlans = listOf(salary.copy(day = 31)))
        val plan = late.purchasePlan(today, inputs.copy(price = 2_600_000L))
        assertNull(plan.earliest)
        assertTrue(plan.days.last().close > plan.inputs.price)
        val heavy = ledger.copy(expenses = listOf(rent.copy(first = june.plusMonths(2).atDay(5).toEpochDay(), amount = 6_500_000L)))
        val waiting = heavy.purchasePlan(today, inputs)
        assertNull(waiting.earliest)
        assertEquals(500_000L, waiting.availableToday)
    }

    @Test fun delayedDecemberPayRollsIntoJanuaryAfterThatDaysWithdrawals() {
        val yearEnd = LocalDate.of(2026, 12, 30)
        val modified = ledger.copy(expenses = listOf(rent.copy(day = 3)), bankPlans = listOf(salary.copy(day = 31)))
        val plan = modified.purchasePlan(yearEnd.toEpochDay(), inputs.copy(salaryDelay = 3))
        val pay = plan.days.single { it.date == LocalDate.of(2027, 1, 3) }
        assertEquals(200_000L, pay.low)
        assertEquals(3_200_000L, pay.close)
        assertEquals(LocalDate.of(2027, 1, 4), plan.earliest)
        assertEquals(LocalDate.of(2027, 2, 28), plan.days.last().date)
    }
}
