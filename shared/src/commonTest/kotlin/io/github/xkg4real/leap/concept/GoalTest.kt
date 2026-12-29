package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GoalTest {
    private val start = YearMonth.of(2026, 12)
    private val january = start.plusMonths(1)
    private val plan = BankPlan("cma", BankKind.CMA, "여행 CMA", 300_000, 20, checkedMonth = start.toString())
    private val goal = Goal("trip", "여행", GoalKind.COMBINED, 1_000_001, start, january, setOf(plan.id))
    private fun Goal.progress(month: YearMonth, vararg plans: BankPlan) = progress(month, plans.toList(), emptyList())

    @Test fun onlyExplicitChecksCountAndRepeatedSavesDoNotAccumulate() {
        val first = goal.reconcile(start, listOf(plan))
        assertEquals(mapOf(start to plan.amount), first.history)
        assertEquals(first, first.reconcile(start, listOf(plan, plan)))
        val later = plan.copy(checkedMonth = january.toString(), amount = 150_000)
        val second = first.reconcile(january, listOf(later))
        assertEquals(mapOf(start to plan.amount, january to later.amount), second.history)
        assertEquals(first, second.reconcile(january, listOf(later.copy(checkedMonth = null))))
        val removed = second.reconcile(january, emptyList())
        assertTrue(removed.planIds.isEmpty())
        assertEquals(first.history, removed.history)
        assertEquals(450_000L, second.progress(january, later).value)
        assertEquals(300_000L, removed.progress(january).value)
        assertEquals(0L, goal.progress(january, plan).value)
    }

    @Test fun combinedGoalCountsEachLinkedTransferOnceWithoutInferringFromTheAmount() {
        val cma = plan.copy(eventId = "single-event")
        val saving = plan.copy(id = "saving", kind = BankKind.SAVINGS)
        val plans = listOf(cma, cma.copy(id = "duplicate"), saving, plan.copy(id = "salary", kind = BankKind.SALARY),
            plan.copy(id = "pending", checkedMonth = null))
        val combined = goal.copy(planIds = plans.map { it.id }.toSet()).reconcile(start, plans)
        assertFalse("salary" in combined.planIds)
        assertEquals(600_000L, combined.history[start])
        assertEquals(300_000L, combined.copy(kind = GoalKind.CMA).reconcile(start, plans).history[start])
        assertEquals(300_000L, combined.copy(kind = GoalKind.SAVINGS).reconcile(start, plans).history[start])
    }

    @Test fun requiredMonthlyRoundsUpAndNeverDividesByZero() {
        val progress = goal.progress(start, plan)
        assertEquals(500_001L, progress.monthly)
        assertEquals(2L, progress.months)
        assertEquals(700_001L, progress.remaining)
        assertEquals("남은 700,001원 · 이번 달 포함 2개월\n월초 기준 월 목표 500,001원", progress.status)
        val expired = goal.progress(january.plusMonths(1))
        assertNull(expired.monthly)
        assertEquals(0L, expired.months)
        val small = goal.copy(target = 20_000L)
        val complete = small.progress(start, plan)
        assertEquals(100, complete.percent(small))
        assertNull(complete.monthly)
    }

    @Test fun capsUseRegisteredExpensesRatherThanBankEventsOrPassedDates() {
        val cap = Goal("cap", "지출 관리", GoalKind.EXPENSE_CAP, 50_000, start)
        val count = cap.copy(kind = GoalKind.SUBSCRIPTION_CAP, target = 1)
        val expenses = listOf(Expense("a", "구독", 30_000, 1, excludedFrom = january), Expense("b", "통신비", 40_000, 25, fixed = true))
        fun Goal.value(month: YearMonth) = progress(month, listOf(plan), expenses).value
        assertEquals(70_000L, cap.value(start))
        assertEquals(40_000L, cap.value(january))
        assertEquals(1L, count.value(start))
        assertEquals(0L, count.value(january))
        for (bad in listOf<() -> Goal>({ cap.copy(planIds = setOf(plan.id)) }, { cap.copy(title = "계좌번호") },
            { goal.copy(deadline = start.minusMonths(1)) }, { goal.copy(target = 0L) })) assertFailsWith<IllegalArgumentException> { bad() }
    }

    @Test fun theAnswerSaysWhatTheAmountIsBasedOn() {
        assertEquals("여행" to "통합 저축 · 2027-01까지 직접 확인한 일정 기준\n300,000원 / 1,000,001원\n남은 700,001원 · 이번 달 포함 2개월\n월초 기준 월 목표 500,001원",
            goal.context(start, listOf(plan), emptyList()))
        val cap = Goal("cap", "지출 관리", GoalKind.EXPENSE_CAP, 50_000, start)
        val dollars = Expense("claude", "Claude", 2_000, 25, currency = Currency.USD)
        assertEquals("정기지출 상한 · 12월 등록 기준 · 외화 제외\n0원 / 50,000원\n상한까지 50,000원 남았어요", cap.context(start, emptyList(), listOf(dollars)).second)
        assertEquals("구독 개수 상한 · 12월 등록 기준\n1개 / 3개\n상한까지 2개 남았어요",
            cap.copy(kind = GoalKind.SUBSCRIPTION_CAP, target = 3).context(start, emptyList(), listOf(dollars)).second)
        // 대화는 포함된 구독도 함께 세므로 숫자가 다른 까닭을 적는다.
        assertEquals("구독 개수 상한 · 12월 등록 기준 · 다른 요금에 포함된 1개 제외\n1개 / 3개\n상한까지 2개 남았어요",
            cap.copy(kind = GoalKind.SUBSCRIPTION_CAP, target = 3).context(start, emptyList(), listOf(dollars, Expense("tving", "티빙", 0, 1))).second)
    }
}
