package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.pausingIdea
import io.github.xkg4real.leap.followup.undoingGoals
import io.github.xkg4real.leap.followup.withBankPlan
import io.github.xkg4real.leap.followup.withGoal
import io.github.xkg4real.leap.followup.withSpace
import io.github.xkg4real.leap.followup.withTask
import io.github.xkg4real.leap.followup.withoutGoal
import io.github.xkg4real.leap.followup.withoutSpace
import io.github.xkg4real.leap.followup.withoutTask
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanningRulesTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 25, checkedMonth = month.toString())
    private val savings = BankPlan("saving", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val trip = Goal("trip", "가족 여행", GoalKind.SAVINGS, 1_200_000, month, month.plusMonths(2), setOf("saving"))
    private val ledger = Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 17_000, 28)), listOf(salary, savings), listOf(trip))

    private fun Ledger.ideas(day: Long = now) = ideas(day, emptyList(), emptyList(), demo = false, includePaused = false)

    @Test
    fun planPicksOnlyGoalsThatCoverThisMonth() {
        assertEquals("가족 여행 목표 검토", ledger.planGoalLabel(month))
        assertEquals("목표 만들기", ledger.planGoalLabel(month.plusMonths(3)))
        assertEquals("목표 만들기", ledger.copy(goals = listOf(Goal("cap", "상한", GoalKind.EXPENSE_CAP, 90_000, month))).planGoalLabel(month))
        assertEquals("검토할 목표 선택", ledger.copy(goals = listOf(trip, trip.copy(id = "two", title = "이사"))).planGoalLabel(month))
        assertEquals(3_000_000L - 17_000 - 500_000, ledger.planSnapshot(now)?.unallocated)
        assertNull(ledger.copy(expenses = emptyList()).planSnapshot(now))
    }

    @Test
    fun goalEditsKeepHistoryAndCanBeUndone() {
        val paid = ledger.withBankPlan(savings.copy(checkedMonth = month.toString()), month)
        assertEquals(mapOf(month to 500_000L), paid.goals.single().history)
        // 화면이 들고 있던 옛 값으로 저장해도 확인한 납입액은 남는다.
        val renamed = paid.withGoal(trip.copy(title = "제주 여행"), month)
        assertEquals("제주 여행" to mapOf(month to 500_000L), renamed.goals.single().let { it.title to it.history })
        assertFailsWith<LedgerProblem> { paid.withGoal(trip.copy(kind = GoalKind.CMA), month) }
        assertEquals(listOf("new", "trip"), paid.withGoal(Goal("new", "이사", GoalKind.CMA, 1, month), month).goals.map { it.id })

        val linked = paid.withTask(CheckTask("t", "점검", now + 5, goalId = "trip"), savePlan = true, now, "space")
        val removed = linked.withoutGoal("trip")
        assertNull(removed.tasks.single().goalId)
        assertEquals(1, removed.spaces.single().snapshots.size)
        assertEquals(linked, removed.undoingGoals(linked, removed))
        assertNull(removed.withoutTask("t").undoingGoals(linked, removed))
    }

    @Test
    fun aCheckIsBookedOnlyOnce() {
        val task = CheckTask("t", "점검", now, goalId = "trip")
        val booked = ledger.withTask(task, savePlan = false, now, "unused")
        assertEquals(emptyList(), booked.spaces)
        assertEquals("t", booked.nextCheck("trip", now)?.id)
        assertFailsWith<LedgerProblem> { booked.withTask(task.copy(id = "again"), savePlan = false, now, "unused") }
        assertFailsWith<LedgerProblem> { ledger.withTask(task.copy(goalId = "gone"), savePlan = false, now, "unused") }
        assertFailsWith<LedgerProblem> { ledger.copy(expenses = emptyList()).withTask(task, savePlan = true, now, "space") }
        val done = booked.withTask(task.complete(now), savePlan = false, now, "unused")
        assertEquals(emptyList(), done.pendingTasks(now))
        assertNull(done.nextCheck("trip", now))
        assertEquals("오늘 · 한 번", task.whenLabel(now))
        assertEquals("12월 20일 · 미확인 · 매월 20일", task.copy(monthly = true).whenLabel(now + 1))
    }

    @Test
    fun savingAPlanNeverClaimsAnotherSpaceWithTheSameName() {
        val other = CustomSpace("other", "가족 여행")
        val booked = ledger.withSpace(other).withTask(CheckTask("t", "점검", now, goalId = "trip"), savePlan = true, now, "space")
        val created = booked.spaces.single { it.id == "space" }
        assertTrue(other in booked.spaces)
        assertEquals("가족 여행 (2)" to setOf("trip"), created.title to created.goalIds)
        assertFailsWith<LedgerProblem> { booked.withSpace(CustomSpace("third", "가족 여행")) }
        assertEquals(listOf(other), booked.withoutSpace("space").spaces)
        assertEquals("가족 여행 (2)", booked.targetSpaceTitle("trip"))
    }

    @Test
    fun ideasKeepTheirSavedKeys() {
        fun key(page: IdeaPage, priority: Priority, id: String) = Idea(priority, "", "", "", "", page, id).key
        assertEquals("dbb3b94a-cbc7-31b8-966f-30f910d81084", key(IdeaPage.ASSISTANT, Priority.PLAN, OPEN_PLAN))
        assertEquals("07309b29-c03f-3192-a59f-b7aada3f9807", key(IdeaPage.SPACE_DETAIL, Priority.PLAN, "asset"))
        assertEquals("c99e3889-ab41-325c-8fa7-94e8a82fd6ea", key(IdeaPage.EXPENSE, Priority.DUE, "a"))
        assertEquals("76bbfc31-53cb-32ce-b243-4523fcbaa004", key(IdeaPage.BANK_FORM, Priority.DUE, "plan:a"))
        assertEquals("32667bce-0af7-38ea-81da-c54d0d3d2022", key(IdeaPage.GOAL_REVIEW, Priority.PLAN, "trip"))
    }

    @Test
    fun ideasComeFromWrittenRecordsAndCanWaitADay() {
        val ideas = ledger.ideas()
        assertEquals(listOf(IdeaPage.BANK_FORM to "plan:saving", IdeaPage.ASSISTANT to OPEN_PLAN), ideas.map { it.page to it.id })
        assertEquals("20일 500,000원 일정이에요. 넣었으면 확인해 주세요", ideas.first().reason)
        val paused = ledger.pausingIdea(ideas.first().key, now)
        assertEquals(listOf(OPEN_PLAN), paused.ideas().map { it.id })
        assertTrue(paused.hasPausedIdeas(now))
        assertEquals("plan:saving", paused.ideas(now + 1).first().id)
        assertFalse(paused.pausingIdea(null, now).hasPausedIdeas(now))
        val booked = ledger.withTask(CheckTask("t", ideas.last().taskTitle, now + 1, ideaKey = ideas.last().key), savePlan = false, now, "unused")
        assertEquals("t", booked.scheduledFor(ideas.last())?.id)
        assertNull(booked.scheduledFor(ideas.first()))
        // 같은 계산을 이미 보관했으면 다시 권하지 않는다.
        val saved = ledger.withSpace(CustomSpace("s", "계획", snapshots = listOf(ledger.planSnapshot(now)!!)))
        assertEquals(listOf("plan:saving"), saved.ideas().map { it.id })
    }

    @Test
    fun spacesShowWrittenAmountsOnly() {
        assertEquals(SpaceMetric("17,000원", "이번 달 일정 1건"), Space.EXPENSE.metric(ledger, now))
        assertEquals(SpaceMetric("3,000,000원", "입금 예정액 · 전체 1건"), Space.BANK.metric(ledger, now))
        assertEquals(SpaceMetric("0원", "납입 확인 0/1건"), Space.SAVINGS.metric(ledger, now))
        assertEquals(SpaceMetric("0원", "적은 자산이 없어요"), Space.ASSET.metric(ledger, now))
        val held = ledger.copy(holdings = listOf(Holding("h", AssetKind.DEPOSIT, "예금", mapOf(month to 9_000_000L), now)))
        assertEquals(SpaceMetric("9,000,000원", "직접 적은 금액 · 납입 확인 0/1건"), Space.SAVINGS.metric(held, now))
        assertEquals("직접 적은 자산 합계", Space.ASSET.metric(held, now).hint)
        assertNotEquals(Space.SAVINGS.basis(ledger, now), Space.SAVINGS.basis(held, now))
    }

    @Test
    fun spaceOrderSurvivesSavingAndBrokenValues() {
        val layout = SpaceLayout().pin(Space.ASSET).toggle(Space.BANK).moveUp(Space.SAVINGS)
        assertEquals(listOf(Space.ASSET, Space.SAVINGS, Space.EXPENSE), layout.visible)
        assertEquals(layout, SpaceLayout.decode(layout.encode()))
        val last = Space.entries.drop(1).fold(SpaceLayout()) { kept, item -> kept.toggle(item) }
        assertEquals(last, last.toggle(Space.EXPENSE))
        assertNull(layout.toggle(Space.ASSET).pinned)
        for (raw in listOf("", "expense", "expense,expense,bank,asset", "-expense,-bank,-savings,-asset", "expense,bank,savings,여행")) {
            assertEquals(SpaceLayout(), SpaceLayout.decode(raw), raw)
        }
    }

    @Test
    fun examplesStayTheSameOnAnyDay() {
        for (scenario in Scenario.entries) {
            val example = Examples.ledger(scenario)
            assertTrue(example.ideas(Examples.today, emptyList(), emptyList(), demo = true, includePaused = false).all { it.title.isNotBlank() })
        }
        assertEquals("가족 여행 목표 검토", Examples.ledger(Scenario.TRIP).planGoalLabel(month))
    }
}
