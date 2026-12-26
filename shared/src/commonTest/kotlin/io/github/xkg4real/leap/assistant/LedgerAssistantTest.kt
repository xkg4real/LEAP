package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerAssistantTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val now = today.toEpochDay()
    private val empty = Ledger(emptyList(), emptyList())
    private val full = Ledger(
        listOf(FollowUp("r", "tving", BillingChannel.WEB, now - 9, now - 1, false).recordResult(Outcome.CHARGED, now)),
        listOf(Expense("netflix", "넷플릭스", 17_000, 28), Expense("mobile", "통신비", 55_000, 27, fixed = true)),
        listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)),
        holdings = listOf(Holding("h", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.from(today) to 10_000_000), now, now + 30)),
    )

    private fun Ledger.ask(question: String) = LedgerAssistant(this, today).ask(question, null)

    @Test
    fun answersFromTheLedger() {
        assertEquals("12월 정기지출 예정 72,000원", full.ask("이번 달 정기지출 얼마야?").title)
        assertEquals("정기지출을 빼면 2,928,000원 남아요", full.ask(PAY_QUESTION).title)
        assertEquals(AnswerScreen.ADD_EXPENSE, empty.ask("이번 달 정기지출 얼마야?").screen)
        assertEquals(AnswerScreen.GUIDE to "netflix", full.ask("넷플릭스 해지 방법 알려줘").let { it.screen to it.target })
        assertEquals(AnswerScreen.RECORD to "r", full.ask("재결제 문의 문구 써줘").let { it.screen to it.target })
    }

    @Test
    fun everySuggestedQuestionHasAnAnswer() {
        for (ledger in listOf(empty, full, full.copy(records = emptyList()), empty.copy(holdings = full.holdings), empty.copy(bankPlans = full.bankPlans))) {
            val assistant = LedgerAssistant(ledger, today)
            val questions = assistant.welcome(null).asks.map { it.question }
            assertTrue(questions.size >= 3 && questions.distinct() == questions)
            for (question in questions) {
                val answer = assistant.ask(question, null)
                assertTrue(answer.understood, question)
                // 권하는 질문이 못 하는 일을 설명하는 답으로 끝나지 않게 한다.
                assertNotEquals("아직 결제 알림을 읽지 않아요", answer.title, question)
                for (next in answer.related) {
                    val follow = assistant.ask(next, answer.topic)
                    assertTrue(follow.understood, "$question → $next")
                    assertNotEquals("아직 결제 알림을 읽지 않아요", follow.title, "$question → $next")
                }
            }
        }
    }

    @Test
    fun saysWhatThisAppCannotDo() {
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask("중복 결제 있어?").title)
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask(COMPARE_QUESTION).title)
        assertNull(full.ask("어디서 결제했어?").screen)
        for (scenario in listOf(Scenario.FIRST, Scenario.NORMAL)) {
            val example = LedgerAssistant(Examples.ledger(scenario), LocalDate.ofEpochDay(Examples.today), demo = true)
            assertEquals("아직 결제 알림을 읽지 않아요", example.ask("가격 인상된 구독 있어?", null).title)
            assertTrue("후보" !in example.ask("이번 달 정기지출 얼마야?", null).detail)
        }
    }

    @Test
    fun aChargeAfterCancellingIsAnsweredFromTheRecords() {
        assertEquals(AnswerScreen.RECORDS, empty.ask("해지했는데 또 결제됐어").screen)
        val charged = full.ask("해지했는데 또 결제됐어")
        assertEquals(AnswerScreen.RECORD to "r", charged.screen to charged.target)
        assertNotNull(charged.draft)
        // 해지 기록이 없는 고정비를 다른 구독의 문의 초안으로 답하지 않는다.
        assertNull(full.ask("통신비 해지했는데 또 결제됐어").draft)
    }

    @Test
    fun goalsAndChecksOpenTheirOwnScreens() {
        assertEquals(AnswerScreen.GOALS, full.ask("목표 달성하려면 매월 얼마 저축해야 해?").screen)
        assertEquals(AnswerScreen.ADD_TASK to null, full.ask("다음 점검 예약해 줘").let { it.screen to it.target })
        val plan = assertNotNull(full.ask(PLAN_QUESTION).plan)
        assertEquals(2_928_000, plan.unallocated)
    }

    @Test
    fun aScopedAnswerSeesOnlyThatScope() {
        val month = YearMonth.from(today)
        val goal = Goal("trip", "가족 여행", GoalKind.SAVINGS, 1_200_000, month, month.plusMonths(3))
        val ledger = full.copy(goals = listOf(goal))
        val assistant = LedgerAssistant(ledger, today, "goal:trip")
        assertEquals("목표 · 가족 여행", assistant.label)
        for (ask in assistant.welcome(null).asks) assertTrue(assistant.ask(ask.question, null).understood, ask.question)
        assertTrue("1,200,000원" in assistant.ask("목표 진행 상황 보여줘", null).detail)
        // 예약한 점검이 없으면 새로 정하고, 있으면 그 점검을 연다.
        assertEquals(AnswerScreen.ADD_TASK to "trip", assistant.ask("다음 점검 예약해 줘", null).let { it.screen to it.target })
        val booked = LedgerAssistant(ledger.copy(tasks = listOf(CheckTask("t", "여행 점검", now + 9, goalId = "trip"))), today, "goal:trip")
        assertEquals(AnswerScreen.TASK to "t", booked.ask("다음 점검 예약해 줘", null).let { it.screen to it.target })
        // 다른 공간의 금액은 답하지 않는다.
        val savings = LedgerAssistant(ledger, today, "savings")
        assertEquals("예·적금 공간", savings.label)
        assertTrue("72,000" !in savings.ask("이번 달 정기지출 얼마야?", null).let { it.title + it.detail })
        assertEquals("목표를 찾을 수 없어요", LedgerAssistant(full, today, "goal:gone").ask("목표 진행 상황 보여줘", null).title)
    }

    @Test
    fun followUpQuestionsKeepTheirSubject() {
        val assistant = LedgerAssistant(full, today)
        val first = assistant.ask("넷플릭스 구독료 얼마야?", null)
        assertNotNull(first.topic)
        assertEquals(assistant.ask("넷플릭스 다음 결제일은 언제야?", null).detail, assistant.ask("언제야?", first.topic).detail)
        assertNotNull(full.ask("재결제 문의 문구 써줘").draft)
        // 다른 화면에 다녀와도 묻던 주제부터 이어서 권한다.
        val again = assistant.welcome(first.topic)
        assertEquals("이어서 묻기" to first.topic?.suggestions?.toList(), again.title to again.asks.map { it.question })
    }
}
