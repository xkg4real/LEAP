package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanInputsTest {
    private val today = LocalDate.of(2027, 2, 10)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private fun goal(kind: GoalKind = GoalKind.SAVINGS, title: String = "여행", amount: String = "1200000", months: String = "12", existing: Goal? = null) =
        GoalInput(kind, title, amount, months, existing, month)

    @Test
    fun goalsNeedAPlausibleTargetAndPeriod() {
        val input = goal()
        assertEquals("2028년 1월 말까지", input.until)
        assertEquals(month.plusMonths(11), input.goal("g", setOf("p"))?.deadline)
        for (bad in listOf(goal(amount = ""), goal(amount = "0"), goal(amount = "1,000"), goal(months = "0"), goal(months = "121"),
            goal(title = " "), goal(title = "가".repeat(25)), goal(title = "a@b.com"), goal(GoalKind.SUBSCRIPTION_CAP, amount = "100"))) {
            assertFalse(bad.ready)
            assertNull(bad.goal("g", emptySet()))
        }
        assertNull(goal(amount = "").amountProblem)
        val cap = goal(GoalKind.SUBSCRIPTION_CAP, amount = "5", months = "")
        assertNull(cap.until)
        assertEquals(emptySet(), cap.goal("g", setOf("p"))?.planIds)
    }

    @Test
    fun editingAGoalKeepsWhenItStarted() {
        val old = Goal("g", "여행", GoalKind.SAVINGS, 100, month.minusMonths(6), month.plusMonths(2))
        assertEquals("3", GoalInput.shownMonths(old.deadline, month))
        assertEquals("12", GoalInput.shownMonths(null, month))
        assertEquals("0", GoalInput.shownMonths(old.deadline, month.plusMonths(9)))
        assertEquals(old, goal(amount = "100", months = "3", existing = old).goal("other", emptySet()))
        // 시작한 때부터 120개월까지만 늘릴 수 있다.
        assertEquals("1~114개월로 입력하세요.", goal(months = "115", existing = old).monthsProblem)
    }

    @Test
    fun checksKeepTheLastDayOfTheMonth() {
        val old = CheckTask("t", "점검", LocalDate.of(2027, 1, 31).toEpochDay(), monthly = true)
        val shown = old.nextDue(LocalDate.of(2027, 2, 28).toEpochDay())
        val input = TaskInput("점검", shown, true, old, LocalDate.of(2027, 2, 28).toEpochDay())
        assertEquals(31, input.task("x", false, null, null)?.anchorDay)
        assertEquals("매월 31일에 확인해요. 해당 날짜가 없으면 말일로 조정해요.", input.frequency)
        assertNotNull(TaskInput("점검", now - 1, false, null, now).dateProblem)
        // 이미 지난 점검은 이름만 고쳐 저장할 수 있다.
        assertTrue(TaskInput("새 이름", now - 1, false, CheckTask("t", "점검", now - 1), now).ready)
        assertFalse(TaskInput("010-1234-5678", now, false, null, now).ready)
        assertEquals(LocalDate.of(2027, 3, 5).toEpochDay(), TaskInput.firstDay(forGoal = true, forIdea = false, now))
        assertEquals(now + 1, TaskInput.firstDay(forGoal = false, forIdea = true, now))
    }

    @Test
    fun spaceNamesAreUnique() {
        val book = Ledger(emptyList(), emptyList(), spaces = listOf(CustomSpace("s", "이사")))
        assertEquals("이미 사용 중인 공간 이름이에요.", SpaceInput(" 이사 ", null, book).problem)
        assertTrue(SpaceInput("이사", "s", book).ready)
        assertFalse(SpaceInput("", null, book).ready)
        assertNotNull(SpaceInput("110-123-456789", null, book).problem)
        assertEquals("여행", SpaceInput(" 여행 ", null, book).space("n", null, emptySet(), emptySet())?.title)
    }
}
