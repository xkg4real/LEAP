package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.YearMonth

class GoalTest {
    private val start = YearMonth.of(2026, 12)
    private val january = start.plusMonths(1)
    private val plan = BankPlan("cma", BankKind.CMA, "여행 CMA", 300_000, 20, checkedMonth = start.toString())
    private val goal = Goal("trip", "여행", GoalKind.COMBINED, 1_000_001, start, january, setOf(plan.id))
    private fun state(month: YearMonth, vararg plans: BankPlan) = ConceptUiState(
        today = month.atEndOfMonth().toEpochDay(), expenses = emptyList(), records = emptyList(),
        candidate = null, bankPlans = plans.toList(), demo = false,
    )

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
        assertEquals(450_000L, state(january, later).goalProgress(second).value)
        assertEquals(300_000L, state(january).goalProgress(removed).value)
        assertEquals(0L, state(january, plan).goalProgress(goal).value)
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

    @Test fun pairedBankNotificationsMustNotCountTwiceAcrossIndividualAndCombinedGoals() {
        val model = ConceptModel().apply { reset(Scenario.BANK) }
        val row = model.bankRows.first { it.event.kind == BankKind.CMA && it.opposite != null }
        val linked = plan.copy(eventId = row.event.id, checkedMonth = null)
        model.saveBankPlan(linked) {}
        model.saveBankPlan(plan.copy(id = "opposite", eventId = requireNotNull(row.opposite).id)) {
            throw AssertionError("Paired transfer was linked twice")
        }
        model.saveGoal(goal) {}
        model.saveGoal(goal.copy(id = "other", kind = GoalKind.CMA)) {}
        assertTrue(model.state.goals.all { model.state.goalProgress(it).value == 0L })
        model.saveBankPlan(linked.copy(checkedMonth = start.toString())) {}
        assertTrue(model.state.goals.all { model.state.goalProgress(it).value == 300_000L })
        assertEquals(96_000, model.state.total)
        model.saveGoal(goal.copy(title = "수정", target = 200_000)) {}
        assertEquals(2, model.state.goals.size)
        val (title, result) = requireNotNull(model.state.goalContext(goal.id))
        assertEquals("수정", title)
        assertTrue(result.contains("300,000원") && result.contains("달성"))
        assertFalse(result.contains(plan.label) || result.contains(row.event.id))
        model.deleteGoal(goal.id) {}
        assertNull(model.state.goalContext(goal.id))
        assertEquals(1, model.state.bankPlans.size)
        model.deleteBankPlan(plan.id) {}
        assertTrue(model.state.goals.single().planIds.isEmpty())
        model.reset(Scenario.FIRST)
        assertTrue(model.state.goals.isEmpty())
    }

    @Test fun undoRestoresGoalAndHistoryButCannotCrossWritesOrDemoBoundaries() {
        val model = ConceptModel()
        model.saveBankPlan(plan) {}
        model.saveGoal(goal) {}
        val before = model.state.goals
        lateinit var undo: () -> Unit
        model.saveGoal(goal.copy(title = "이름 변경")) { undo = it }
        undo()
        assertEquals(before, model.state.goals)
        model.deleteGoal(goal.id) { undo = it }
        undo()
        assertEquals(before, model.state.goals)
        model.deleteGoal(goal.id) { undo = it }
        model.saveGoal(goal.copy(id = "other")) {}
        undo()
        assertEquals("other", model.state.goals.single().id)
        model.deleteGoal("other") { undo = it }
        model.reset(Scenario.FIRST)
        undo()
        assertTrue(model.state.goals.isEmpty())
    }

    @Test fun requiredMonthlyRoundsUpAndNeverDividesByZero() {
        val progress = state(start, plan).goalProgress(goal)
        assertEquals(500_001L, progress.monthly)
        assertEquals(2L, progress.months)
        assertEquals(700_001L, progress.remaining)
        val expired = state(january.plusMonths(1)).goalProgress(goal)
        assertNull(expired.monthly)
        assertEquals(0L, expired.months)
        val small = goal.copy(target = 20_000L)
        val complete = state(start, plan).goalProgress(small)
        assertEquals(100, complete.percent(small))
        assertNull(complete.monthly)
    }

    @Test fun capsUseRegisteredExpensesRatherThanBankEventsOrPassedDates() {
        val cap = Goal("cap", "지출 관리", GoalKind.EXPENSE_CAP, 50_000, start)
        val count = cap.copy(kind = GoalKind.SUBSCRIPTION_CAP, target = 1)
        val now = state(start, plan).copy(expenses = listOf(
            Expense("a", "구독", 30_000, 1, excludedFrom = january),
            Expense("b", "통신비", 40_000, 25, fixed = true),
        ))
        val next = now.copy(today = january.atDay(1).toEpochDay())
        assertEquals(70_000L, now.goalProgress(cap).value)
        assertEquals(40_000L, next.goalProgress(cap).value)
        assertEquals(1L, now.goalProgress(count).value)
        assertEquals(0L, next.goalProgress(count).value)
        assertThrows(IllegalArgumentException::class.java) { cap.copy(planIds = setOf(plan.id)) }
        assertThrows(IllegalArgumentException::class.java) { cap.copy(title = "계좌번호") }
        assertThrows(IllegalArgumentException::class.java) { goal.copy(deadline = start.minusMonths(1)) }
        assertThrows(IllegalArgumentException::class.java) { goal.copy(target = 0L) }
    }
}
