package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.entry.GoalInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalTest {
    private val start = YearMonth.of(2026, 12)
    private val january = start.plusMonths(1)
    private val plan = BankPlan("cma", BankKind.CMA, "여행 CMA", 300_000, 20, checkedMonth = start.toString())
    private val goal = Goal("trip", "여행", GoalKind.COMBINED, 1_000_001, start, january, setOf(plan.id))

    /** 고치는 화면을 연 채 달이 바뀌어도 손대지 않은 기한은 그대로다. 직접 고친 기간은 고친 대로 둔다. */
    @Test fun theDeadlineStaysWhenTheMonthTurnsWhileEditing() {
        fun deadline(draft: GoalDraft, month: YearMonth) =
            GoalInput(goal.kind, goal.title, "${goal.target}", draft.months.value, goal, month).goal(goal.id, goal.planIds)?.deadline
        val untouched = GoalDraft(goal, null, null, start)
        assertEquals(january, deadline(untouched, start))
        untouched.follow(january)
        assertEquals("1" to january, untouched.months.value to deadline(untouched, january))
        val changed = GoalDraft(goal, null, null, start).apply { months.value = "6" }
        changed.follow(january)
        assertEquals("6", changed.months.value)
        // 새 목표의 처음 값은 달과 상관없다.
        assertEquals("12", GoalDraft(null, null, null, start).apply { follow(january) }.months.value)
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
}
