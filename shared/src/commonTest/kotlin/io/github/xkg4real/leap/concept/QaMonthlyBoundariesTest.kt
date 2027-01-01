package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerFormat
import io.github.xkg4real.leap.followup.recording
import io.github.xkg4real.leap.followup.reviewPayment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class QaMonthlyBoundariesTest {
    private val december = YearMonth.of(2026, 12)
    private val november = december.minusMonths(1)
    private val source = "카드 앱"
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_000_000, 5, checkedMonth = december.toString())
    private val bill = Expense("power", "전기요금", 800_000, 4, fixed = true)
    private val goal = Goal("trip", "여행", GoalKind.SAVINGS, 2_000_000, december)
    private val rule = SavingsRule(goal.id, 0, 2_000_000)
    private val book = Ledger(emptyList(), listOf(bill), listOf(salary), listOf(goal))

    private fun charge(id: String, date: LocalDate, amount: Long, merchant: String = SHOP): Payment {
        val day = date.toEpochDay()
        return Payment(id, merchant, amount, day, day * 86_400_000L, source = source, shop = "식비".takeIf { merchant == SHOP })
    }

    private val regular = Expense("netflix", "넷플릭스", 15_000, 20)
    private val receipts = listOf(
        charge("food1", november.atDay(1), 200_000),
        charge("stream", november.atDay(20), regular.amount, regular.service),
        charge("food2", december.atDay(10), 200_000),
    )
    private fun saving(item: Expense, payments: List<Payment> = receipts): SavingsEstimate {
        val ledger = book.copy(expenses = listOf(bill, item))
        val review = ledger.savingsReview(goal.id, december.atDay(14).toEpochDay(), payments, setOf(source), rule = rule)
        return assertNotNull(review?.estimate)
    }

    @Test fun aSubscriptionEndingThisMonthWasStillRecurringLastMonth() {
        val active = saving(regular)
        assertEquals(200_000L, active.living)
        val ended = regular.copy(excludedFrom = december)
        assertEquals(true, ended.billedIn(november))
        assertEquals(false, ended.billedIn(december))
        val result = saving(ended)
        assertEquals(800_000L, result.recurring)
        assertEquals(active.living, result.living, "11월 정기 결제는 12월부터 제외해도 11월 생활비로 바뀌지 않아요.")
        assertEquals(active.extra + regular.amount, result.extra)
    }

    @Test fun onlyOneActualBillPerMonthIsDeductedAndRechargesRemainInLivingCosts() {
        val ended = regular.copy(excludedFrom = december)
        val duplicate = charge("second", november.atDay(24), regular.amount, regular.service)
        val recharged = charge("after-end", december.atDay(12), regular.amount, regular.service)
        assertEquals(215_000L, saving(ended, receipts + duplicate).living)
        assertEquals(215_000L, saving(ended, receipts + recharged).living)
        assertEquals(230_000L, saving(ended, receipts + duplicate + recharged).living)
    }

    @Test fun anOffCycleOrDifferentCurrencyScheduleCannotHideALivingExpense() {
        val ended = regular.copy(excludedFrom = december)
        val offCycle = ended.copy(every = 2, first = november.minusMonths(1).atDay(20).toEpochDay())
        assertEquals(215_000L, saving(offCycle).living)
        assertEquals(215_000L, saving(ended.copy(currency = Currency.USD)).living)
        assertEquals(215_000L, saving(regular.copy(excludedFrom = november)).living)
    }

    @Test fun anEarlierOneTimeReviewIsNotCompletedByConfirmingAnotherMonth() {
        val due = december.atDay(14)
        val today = LocalDate.of(2027, 1, 16)
        val plan = BankPlan("trip", BankKind.TRANSFER, "여행", 700_000, 14, eventId = "basis")
        val check = CheckTask("check", "출금 확인", due.toEpochDay(), ideaKey = plan.reviewKey)
        fun notice(id: String, day: LocalDate, amount: Long) =
            BankEvent(id, "bank", BankKind.TRANSFER, amount, day.toEpochDay(), day.toEpochDay() * 86_400_000L, false)
        val notices = listOf(notice("basis", november.atDay(14), 500_000), notice("december", due, 500_000),
            notice("january", LocalDate.of(2027, 1, 14), plan.amount))
        fun result(confirmed: String?): PlanReview? {
            val schedules = listOf(plan.copy(checkedMonth = confirmed))
            return transferReviews(bankHistory(notices, schedules), schedules, today, listOf(check))[plan.id]
        }
        val expected = assertNotNull(result(null))
        assertEquals(PlanReviewStatus.PREVIOUS_AMOUNT, expected.status)
        assertEquals(listOf("december"), expected.notices.map { it.id })
        assertNull(result("2026-12"))
        assertEquals(expected, result("2027-01"), "1월의 확인으로 12월 미완료 점검이 사라졌어요.")
    }

    @Test fun aMonthlyCheckUsesItsOwnClampedDueDayUntilTheNextOccurrence() {
        val due = LocalDate.of(2028, 2, 29).toEpochDay()
        val plan = BankPlan("month-end", BankKind.CMA, "비상금", 50_000, 31, checkedMonth = "2028-03")
        val task = CheckTask("check", "입출금 확인", due, monthly = true, anchorDay = 31, ideaKey = plan.reviewKey)
        fun review(day: Int, check: CheckTask = task) =
            transferReviews(emptyList(), listOf(plan), LocalDate.of(2028, 3, day), listOf(check))[plan.id]
        assertNull(review(2)) // 이틀 유예
        assertEquals(PlanReview(emptyList(), PlanReviewStatus.NO_MATCH, due), review(3))
        assertNull(review(4, task.complete(due)))
        assertNull(review(31)) // 3월 회차는 확인했다.
    }

    @Test fun aNewConfirmationCannotReopenACompletedReviewAfterReloadingTheLedger() {
        val due = december.atEndOfMonth().toEpochDay()
        val next = december.plusMonths(1).atEndOfMonth()
        val plan = BankPlan("month-end", BankKind.SAVINGS, "적금", 100_000, 31)
        for (monthly in listOf(false, true)) {
            val task = CheckTask("check", "출금 확인", due, monthly = monthly, ideaKey = plan.reviewKey)
            val initial = book.copy(bankPlans = listOf(plan), tasks = listOf(task))
            val completed = initial.reviewPayment(plan, task, due)
            assertEquals("2026-12", completed.bankPlans.single().checkedMonth)
            val updated = completed.recording(listOf(Entry.Check(plan.id, completed)), next.toEpochDay(), false) {
                error("새 기록 없음")
            }
            val saved = LedgerFormat.decode(LedgerFormat.encode(updated))
            assertEquals("2027-01", saved.bankPlans.single().checkedMonth)
            assertEquals(listOf(due), saved.tasks.single().completedDays)
            assertEquals(!monthly, saved.tasks.single().done)
            if (monthly) assertEquals(next.toEpochDay(), saved.tasks.single().dueDay)
            assertNull(transferReviews(emptyList(), saved.bankPlans, next, saved.tasks)[plan.id])
        }
    }
}
