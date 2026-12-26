package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.withTask
import io.github.xkg4real.leap.followup.withoutGoal
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CustomSpaceTest {
    private val day = LocalDate.of(2026, 12, 20).toEpochDay()
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 25)
    private val savings = BankPlan("saving", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val cma = BankPlan("cma", BankKind.CMA, "여행 CMA", 300_000, 12, eventId = "event")
    private val state = ConceptUiState(
        today = day, expenses = listOf(Expense("monthly", "정기지출", 96_000, 11)),
        records = emptyList(), candidate = null, bankPlans = listOf(salary, savings, cma),
    )

    @Test fun savesOnlyFullMonthlyTotalsAndKeepsMissingCategoriesDistinctFromZero() {
        val plan = requireNotNull(state.planSnapshot())
        assertEquals(PlanSnapshot(day, 3_000_000, 96_000, 500_000, 300_000), plan)
        assertEquals(2_104_000L, plan.unallocated)
        val duplicate = state.copy(
            bankPlans = state.bankPlans + cma.copy(id = "same-event") + savings,
            expenses = state.expenses + state.expenses,
        )
        assertEquals(plan, duplicate.planSnapshot())
        val onlySalary = requireNotNull(state.copy(bankPlans = listOf(salary)).planSnapshot())
        assertNull(onlySalary.cma)
        assertNull(onlySalary.savings)
        assertNull(state.copy(expenses = emptyList()).planSnapshot())
        assertNull(state.copy(bankPlans = listOf(savings)).planSnapshot())
    }

    @Test fun oneResultPerDayPreservesEarlierValuesAndFlagsChangedTotalsOrMonth() {
        val original = requireNotNull(state.planSnapshot())
        val next = original.copy(day = day + 1)
        assertTrue(original.matches(next))
        assertFalse(original.matches(null))
        assertFalse(original.matches(original.copy(day = day + 31)))
        assertFalse(original.matches(original.copy(savings = null)))
        val space = CustomSpace("home", "이사 준비").withSnapshot(original).withSnapshot(next)
        assertEquals(space, space.withSnapshot(next))
        val edited = next.copy(salary = 100_000)
        assertEquals(-796_000L, edited.unallocated)
        assertEquals(listOf(edited, original), space.withSnapshot(edited).snapshots)
        assertEquals(2_104_000L, original.unallocated)
        assertThrows(IllegalArgumentException::class.java) { space.copy(snapshots = listOf(next, edited)) }
    }

    @Test fun linkingAndRemovingACollectionNeverChangesTheLedgerAmounts() {
        val model = ConceptModel()
        model.saveBankPlan(savings) {}
        val before = model.state
        val space = CustomSpace("home", "이사 준비", planIds = setOf(savings.id))
        model.saveSpace(space) {}
        assertEquals(listOf(space), model.state.spaces)
        model.saveSpace(space.copy(id = "two", title = "다른 계획")) {}
        assertEquals(2, model.state.spaces.size)
        model.deleteSpace(space.id) {}
        assertEquals(before.total, model.state.total)
        assertEquals(before.bankPlans, model.state.bankPlans)
        assertEquals(before.goals, model.state.goals)
        model.deleteBankPlan(savings.id) {}
        assertTrue(model.state.spaces.single().planIds.isEmpty())
        model.reset(Scenario.FIRST)
        assertTrue(model.state.spaces.isEmpty())
    }

    @Test fun taskSaveRequiresOptInAndNeverClaimsAnUnrelatedSpaceWithTheSameName() {
        val goal = Goal("journey", "여행12345", GoalKind.SAVINGS, 800_000, state.currentMonth,
            planIds = setOf(savings.id))
        val unrelated = CustomSpace("other", goal.title)
        val before = Ledger(emptyList(), state.expenses, state.bankPlans, listOf(goal), spaces = listOf(unrelated))
        val task = CheckTask("check", "저축 점검", day, goalId = goal.id)
        assertEquals(before.spaces, before.withTask(task, savePlan = false, day, "new").spaces)
        val after = before.withTask(task, savePlan = true, day, "new")
        assertTrue(unrelated in after.spaces)
        val linked = after.spaces.single { goal.id in it.goalIds }
        assertNotEquals(unrelated.title, linked.title)
        assertEquals(goal.planIds, linked.planIds)
        assertEquals(before.planSnapshot(day), linked.snapshots.single())
        assertEquals(after, after.withTask(task, savePlan = true, day, "another"))
        val removed = after.withoutGoal(goal.id)
        assertNull(removed.tasks.single().goalId)
        assertEquals(linked.copy(goalIds = emptySet()), removed.spaces.single { it.id == linked.id })
    }

    @Test fun rejectsSecretLabelsAndMalformedResults() {
        listOf(" ", "이름\n", "계좌번호", "목표123456", "아이디@example.com", "가".repeat(25)).forEach {
            assertThrows(IllegalArgumentException::class.java) { CustomSpace("space", it) }
        }
        val value = requireNotNull(state.planSnapshot())
        assertThrows(IllegalArgumentException::class.java) { value.copy(cma = -1L) }
        assertThrows(IllegalArgumentException::class.java) { value.copy(savings = 0L) }
        assertThrows(IllegalArgumentException::class.java) { value.copy(salary = 0L) }
    }
}
