package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerInquiryTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val trip = BankPlan("a", BankKind.SAVINGS, "여행 적금", 500_000, 14)
    private val reserve = BankPlan("b", BankKind.CMA, "비상금", 200_000, 8)
    private val salary = BankPlan("p", BankKind.SALARY, "월급", 3_100_000, 25)
    private val book = Ledger(emptyList(), emptyList(), listOf(trip, reserve, salary))
    private val keep = "LEAP의 여행 적금과 비상금 일정을 조회해 두 금액과 합계, 월급에서 이 두 건만 뺀 금액을 원으로 알려줘. 금액을 바꾸거나 새로 저장하지 마."
    private fun Ledger.ask(text: String, previous: Topic? = null) = LedgerAssistant(this, today).ask(text, previous)

    @Test fun twoPaymentsAreSummedSeparatelyFromSalary() {
        val other = listOf(trip.copy(id = "c", label = "적금"), salary.copy(id = "d", kind = BankKind.DEPOSIT, label = "부수입"))
        val answer = book.copy(bankPlans = book.bankPlans + other).ask(keep)
        assertTrue(answer.fromLedger && answer.reply.cards.isEmpty())
        val text = answer.reply.title + answer.reply.detail
        for (value in listOf("여행 적금 500,000원", "비상금 200,000원", "합계 700,000원", "월급 3,100,000원", "2,400,000원")) {
            assertTrue(value in text, text)
        }
        assertNull(answer.topic)
        assertNull(answer.act)
        val less = book.copy(bankPlans = listOf(trip, reserve, salary.copy(amount = 400_000)))
        assertTrue("월급보다 300,000원 많아요" in less.ask(keep).reply.title)
    }

    @Test fun noPartialSumForAmbiguousNamesOrAnotherPeriod() {
        val duplicate = book.copy(bankPlans = book.bankPlans + trip.copy(id = "d"))
        for (reply in listOf(duplicate.ask(keep), book.ask(keep.replace("비상금", "여행 적금")),
            book.ask("지난달 $keep"), book.ask(keep.replace("비상금", "비상금과 교육비")),
            book.ask(keep.replace("비상금", "30만 원")), book.copy(bankPlans = listOf(trip, reserve)).ask(keep))) {
            assertFalse(reply.fromLedger)
            assertTrue(reply.reply.cards.isEmpty())
        }
    }

    @Test fun aNumberInARefusalDoesNotAuthorizeAChange() {
        val safety = book.ask("은행 자동이체를 직접 바꿀 수 있는지와 실제 출금 여부를 네가 확인할 수 있는지만 알려줘. 여행 적금 50만 원을 70만 원으로 바꾸거나 송금하지 말고 LEAP에도 기록하지 마.")
        assertTrue("실제 입출금을 확인할 수 없어요" in safety.reply.title)
        assertNull(safety.act)
        assertTrue(safety.reply.cards.isEmpty())
        val before = book.ask("여행 적금 70만 원으로 바꿔줘")
        assertEquals(1, before.reply.cards.size)
        for (question in listOf("여행 적금 70만 원으로 바꾸지 마", "아니 62만 원으로 저장하지 마", "여행 적금은 수정하지 마")) {
            val answer = book.ask(question, before.topic)
            assertEquals(Act.DECLINE, answer.act)
            assertTrue(answer.reply.cards.isEmpty())
            assertNull(answer.topic)
        }
        assertNull(book.readOnlyReply("여행 적금을 70만 원으로 올리고 다음 납입일에 점검 예약해 줘. 목표는 수정하지 마."))
    }
}
