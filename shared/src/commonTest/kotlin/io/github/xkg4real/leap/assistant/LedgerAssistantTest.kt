package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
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
            assertTrue(assistant.suggestions.size in 2..5 && assistant.suggestions.distinct() == assistant.suggestions)
            for (question in assistant.suggestions) {
                val answer = assistant.ask(question, null)
                assertTrue(answer.understood, question)
                for (next in answer.related) {
                    assertTrue(assistant.ask(next, answer.topic).understood, "$question → $next")
                }
            }
        }
    }

    @Test
    fun saysWhatThisAppCannotDo() {
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask("중복 결제 있어?").title)
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask(COMPARE_QUESTION).title)
        assertNull(full.ask("어디서 결제했어?").screen)
        for (question in listOf("목표 달성하려면 매월 얼마 저축해야 해?", "다음 점검 예약해 줘")) {
            assertEquals("목표와 점검 일정은 아직 없어요", full.ask(question).title)
            assertNull(full.ask(question).screen)
        }
    }

    @Test
    fun followUpQuestionsKeepTheirSubject() {
        val assistant = LedgerAssistant(full, today)
        val first = assistant.ask("넷플릭스 구독료 얼마야?", null)
        assertNotNull(first.topic)
        assertEquals(assistant.ask("넷플릭스 다음 결제일은 언제야?", null).detail, assistant.ask("언제야?", first.topic).detail)
        assertNotNull(full.ask("재결제 문의 문구 써줘").draft)
    }
}
