package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val vm = ConceptModel().apply { reset(Scenario.TRIP) }
    private val state = vm.state
    private val trip = state.goals.single()
    private val task = CheckTask("check", "다음 점검", state.today, monthly = true, goalId = trip.id)
    private fun ConceptUiState.planIdea() = ideas(emptyList(), emptyList()).singleOrNull { it.id == OPEN_PLAN }

    @Test fun activeSavingsGoalsOnlyAndNoSilentChoiceAcrossCandidates() {
        val cap = Goal("cap", "생활비", GoalKind.EXPENSE_CAP, 60_000, state.currentMonth)
        val past = Goal("past", "지난 여행", GoalKind.CMA, 60_000, state.currentMonth.minusMonths(1))
        val first = state.copy(goals = listOf(cap, past))
        assertEquals("목표 만들기", first.planGoalLabel())
        assertEquals("가족 여행 목표 검토", state.planGoalLabel())
        val second = trip.copy(id = "school", title = "교육비")
        assertEquals("검토할 목표 선택", state.copy(goals = first.goals + trip + second).planGoalLabel())
        assertEquals(64, state.goalProgress(trip).percent(trip))
    }

    @Test fun suggestionsRespectTheUserAndReevaluateWhenAmountsChange() {
        val idea = requireNotNull(state.planIdea())
        val unconfirmed = state.copy(bankPlans = state.bankPlans.map { it.copy(checkedMonth = null) })
        assertNull(unconfirmed.planIdea())
        vm.pauseIdea(idea.key) {}
        assertNull(vm.state.planIdea())
        assertTrue(idea in vm.state.ideas(emptyList(), emptyList(), includePaused = true))
        assertEquals(idea, vm.state.copy(today = state.today + 1).planIdea())
        vm.pauseIdea(null) {}
        val fromIdea = task.copy(goalId = null, ideaKey = idea.key)
        vm.saveTask(fromIdea) {}
        assertEquals(fromIdea, vm.state.scheduledFor(idea))
        vm.deleteTask(fromIdea.id) {}
        assertNull(vm.state.scheduledFor(idea))
        vm.saveTask(task, savePlan = true) {}
        assertNull(vm.state.planIdea())
        val salary = state.bankPlans.single { it.kind == BankKind.SALARY }
        vm.saveBankPlan(salary.copy(amount = 2_000_000)) {}
        assertTrue(vm.state.planIdea()!!.reason.contains("달라졌어요"))
        vm.saveBankPlan(salary.copy(amount = 800_000)) {}
        val shortage = requireNotNull(vm.state.planIdea())
        assertEquals(Priority.LIMIT, shortage.priority)
        assertTrue(shortage.reason.contains("96,000원"))
        assertEquals(2_104_000L, vm.state.spaces.single().snapshots.single().unallocated)
    }

    @Test fun taskAndSpaceReferencesFollowGoalUndoButDoNotOverwriteNewWork() {
        vm.saveTask(task, savePlan = true) {}
        val saved = vm.state
        var undo: () -> Unit = {}
        vm.deleteGoal(trip.id) { undo = it }
        assertNull(vm.state.tasks.single().goalId)
        assertTrue(vm.state.spaces.single().goalIds.isEmpty())
        undo()
        assertEquals(saved.tasks, vm.state.tasks)
        assertEquals(saved.spaces, vm.state.spaces)
        assertEquals(saved.goals, vm.state.goals)
        vm.deleteGoal(trip.id) { undo = it }
        vm.deleteTask(task.id) {}
        undo()
        assertTrue(vm.state.goals.isEmpty() && vm.state.tasks.isEmpty())
        assertEquals(saved.planSnapshot(), vm.state.spaces.single().snapshots.single())
    }

    @Test fun repeatedCheckDoesNotDoubleCountOrBlockRecordingWhenNextDatesCoincide() {
        vm.saveTask(task) {}
        vm.saveTask(task.copy(id = "duplicate")) { fail("duplicate accepted") }
        assertTrue(vm.state.spaces.isEmpty())
        assertEquals(listOf(task), vm.state.tasks)
        val next = task.copy(id = "one", monthly = false, dueDay = task.nextAfter(state.today))
        vm.saveTask(next) {}
        val reviewed = task.complete(state.today)
        vm.saveTask(reviewed) {}
        assertTrue(reviewed in vm.state.tasks)
        assertEquals(state.goals, vm.state.goals)
        assertEquals(state.bankPlans, vm.state.bankPlans)
        assertEquals(state.total, vm.state.total)
    }

    @Test fun monthlyReviewNeedsOneLinkedPlanAndWillNotDuplicateOrSkipAFebruaryEnd() {
        val today = LocalDate.of(2028, 2, 10).toEpochDay()
        val plan = BankPlan("one", BankKind.SAVINGS, "여행 적금", 500_000, 31)
        val month = io.github.xkg4real.leap.date.YearMonth.from(LocalDate.ofEpochDay(today))
        val goal = Goal("g", "여행", GoalKind.SAVINGS, 3_000_000, month, month.plusMonths(2), setOf(plan.id))
        val s = state.copy(today = today, goals = listOf(goal), bankPlans = listOf(plan), tasks = emptyList())
        val check = requireNotNull(s.monthlySavingCheck(goal))
        assertEquals(31, check.day)
        assertEquals(plan.id, check.planId)
        assertEquals(goal.id, check.goalId)
        assertEquals(LocalDate.of(2028, 2, 29).toEpochDay(), check.due)
        val checked = s.copy(bankPlans = listOf(plan.copy(checkedMonth = month.toString())))
        assertEquals(LocalDate.of(2028, 3, 31).toEpochDay(), checked.monthlySavingCheck(goal)?.due)
        val two = goal.copy(planIds = setOf(plan.id, "two"))
        assertNull(s.copy(goals = listOf(two), bankPlans = listOf(plan, plan.copy(id = "two"))).monthlySavingCheck(two))
        assertNull(s.copy(tasks = listOf(task.copy(ideaKey = plan.reviewKey, goalId = null))).monthlySavingCheck(goal))
        assertNull(s.copy(tasks = listOf(task.copy(goalId = goal.id))).monthlySavingCheck(goal))
    }
}
