package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerReviewTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val month = YearMonth.from(today)
    private val plan = BankPlan("s", BankKind.SAVINGS, "여행 적금", 500_000, 27)
    private val goal = Goal("g", "여행", GoalKind.SAVINGS, 2_400_000, month, month.plusMonths(6))
    private val ledger = Ledger(emptyList(), emptyList(), listOf(plan), listOf(goal))
    private val both = "여행 적금을 70만 원으로 올리고 다음 납입일에 확인할 일도 챙겨 줘"
    private fun Ledger.ask(text: String) = LedgerAssistant(this, today).ask(text, null)
    private fun Ledger.save(answer: LedgerAnswer) = recording(answer.reply.cards.map { it.entry }, today.toEpochDay(), true) { "t" }

    @Test fun distinguishesAPlanAndAnExplicitGoal() {
        val planChange = ledger.ask("여행 적금 70만 원으로 바꿔줘").editable as Entry.Plan
        assertEquals(plan.id, planChange.id)
        assertEquals(700_000L, planChange.amount)
        val goalChange = ledger.ask("여행 목표액 300만 원으로 바꿔줘").reply.cards.single().entry as Entry.Goal
        assertEquals(goal.id, goalChange.id)
        assertEquals(3_000_000L, goalChange.target)
        assertTrue(ledger.ask("여행 적금 지워줘").reply.cards.single().entry == Entry.Remove(Shelf.PLAN, plan.id))
    }

    @Test fun correctionKeepsOnlyTheTwoRequestedChanges() {
        for (ids in listOf(emptySet(), setOf(plan.id))) {
            val book = ledger.copy(goals = listOf(goal.copy(planIds = ids)))
            val assistant = LedgerAssistant(book, today)
            val first = assistant.ask(both, null)
            assertEquals(2, first.reply.cards.size)
            assertNull(first.editable)
            assertEquals(700_000L, (first.reply.cards.first().entry as Entry.Plan).amount)
            val revised = assistant.ask("아니 62만 원", first.topic)
            assertEquals(Act.REVISE, revised.act)
            assertEquals(2, revised.reply.cards.size)
            assertEquals(620_000L, (revised.reply.cards.first().entry as Entry.Plan).amount)
            val task = revised.reply.cards.last().entry as Entry.Task
            assertEquals(plan.id, task.planId)
            assertNull(task.goalId)
            assertEquals(today.toEpochDay() + 7, task.due)
            assertEquals(false, task.monthly)
            assertEquals(Act.DECLINE, assistant.ask("아니", revised.topic).act)
            assertEquals(Act.ACCEPT, assistant.ask("응", revised.topic).act)
            val saved = book.save(revised)
            assertEquals(book.goals, saved.goals)
            assertEquals(620_000L, saved.bankPlans.single().amount)
            assertEquals(plan.reviewKey, saved.tasks.single().ideaKey)
            assertTrue(saved.ask(both).reply.cards.isEmpty())
            assertFailsWith<LedgerProblem> { book.copy(tasks = saved.tasks).save(revised) }
        }
    }

    @Test fun crossingAMonthDoesNotCreateARepeatingReview() {
        val end = LocalDate.of(2027, 1, 31)
        val assistant = LedgerAssistant(ledger.copy(bankPlans = listOf(plan.copy(day = 31, checkedMonth = "2027-01"))), end)
        val task = assistant.ask(both, null).reply.cards.last().entry as Entry.Task
        assertEquals(LocalDate.of(2027, 2, 28).toEpochDay(), task.due)
        assertEquals(false, task.monthly)
    }

    @Test fun tripSavingsReviewUsesTheNewAmountAndKeepsTheAssetBalance() {
        val trip = Examples.ledger(Scenario.TRIP)
        val assistant = LedgerAssistant(trip, today, demo = true)
        assertTrue(trip.ask("여행 적금 70만 원으로 바꿔줘").reply.cards.isEmpty())
        assertEquals("savings", (trip.ask("여행 적금 매달 70만 원으로 바꿔줘").editable as Entry.Plan).id)
        assertEquals("여행 적금", (trip.ask("여행 적금 잔액 70만 원으로 바꿔줘").editable as Entry.Asset).before)
        val revised = assistant.ask("아니 62만 원", assistant.ask(both, null).topic)
        assertEquals(2, revised.reply.cards.size)
        assertTrue(revised.reply.cards.last().rows.any { it.first == "확인할 일정" && "620,000원" in it.second })
        assertEquals(trip.holdings, trip.save(revised).holdings)
        assertEquals(AnswerScreen.ADD_TASK, assistant.ask("다음 점검 일정 예약해줘", null).screen)
    }

    @Test fun noPartialProposalOrAmbiguousPlan() {
        val ambiguous = ledger.copy(bankPlans = listOf(plan, plan.copy(id = "other")))
        assertTrue(ambiguous.ask(both).reply.cards.isEmpty())
        for (text in listOf("$both 그리고 목표도 연결해", both.replace("다음", "매달"), "여행 적금과 다른 적금 70만 원으로 바꾸고 다음 납입일에 점검 예약해 줘")) {
            assertTrue(ledger.ask(text).reply.cards.isEmpty(), text)
        }
    }

    @Test fun neverMarksADifferentMonthsDepositAsThisMonth() {
        for (time in listOf("지난달", "내년 12월에", "1월에", "다음 달", "저번달에")) {
            val answer = ledger.ask("$time 여행 적금 넣었어")
            assertTrue(answer.reply.cards.isEmpty(), time)
            assertNull(answer.topic)
        }
        assertEquals(Entry.Check(plan.id), ledger.ask("이번 달 여행 적금 넣었어").reply.cards.single().entry)
    }
}
