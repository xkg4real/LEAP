package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.BudgetView
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerBudgetDraftTest {
    private val assistant = LedgerAssistant(Ledger(emptyList(), emptyList()), LocalDate.of(2026, 12, 20))
    private val request = "현재 잔액 240만 원, 월 입금 310만 원, 생활비 95만 원, 가전 구매 80만 원, 매월 추가 지출 7만 원, 남길 돈 35만 원, 저축 상한 20만 원으로 6개월 예측과 구매 점검, 저축 자동 점검 입력 화면을 세 개 모두 준비해 줘."

    @Test fun preparesThreeViewsWithoutAddingAnythingToTheLedger() {
        val answer = assistant.ask(request, null)
        assertTrue(answer.reply.cards.isEmpty())
        assertNull(answer.act)
        assertNull(answer.topic)
        assertNull(answer.reply.cancel)
        val budget = assertNotNull(answer.budget)
        assertEquals(BudgetView.entries, budget.views)
        assertEquals(6, budget.months)
        assertEquals(2_400_000L, budget.cash)
        assertEquals(3_100_000L, budget.income)
        assertEquals(950_000L, budget.living)
        assertEquals(800_000L, budget.price)
        assertEquals(70_000L, budget.extra)
        assertEquals(350_000L, budget.reserve)
        assertEquals(200_000L, budget.limit)
        assertEquals(budget.summary, answer.reply.detail)
        assertNull(assistant.ask("응", answer.topic).act)
    }

    @Test fun aPurchaseInsideAForecastDoesNotAddAnotherForm() {
        for (request in listOf("생활비 80만 원, 가전 구매 20만 원으로 6개월 예측 초안 준비해 줘",
            "6개월 예측 초안에 80만 원은 생활비, 20만 원은 구매 금액으로 반영해 줘")) {
            val draft = assertNotNull(assistant.ask(request, null).budget)
            assertEquals(listOf(BudgetView.FORECAST), draft.views)
            assertEquals(800_000L, draft.living)
            assertEquals(200_000L, draft.price)
        }
        val watch = assertNotNull(assistant.ask("저축 상한 12만 원 초안", null).budget)
        assertEquals(listOf(BudgetView.WATCH), watch.views)
        assertNull(watch.cash)
        assertNull(watch.months)
        val purchase = assertNotNull(assistant.ask("잔액 60만 원 가격 25만 원으로 구매 점검 입력 화면을 준비해 줘", null).budget)
        assertEquals(listOf(BudgetView.PURCHASE), purchase.views)
        assertNull(purchase.living)
        assertEquals(250_000L, purchase.price)
    }

    @Test fun refusesAnUnclearOrWithdrawnDraftWithoutOfferingToRecordIt() {
        val base = "생활비 80만 원, 가전 구매 20만 원으로 6개월 예측 초안"
        val refusal = assistant.ask("가전 구매 20만 원으로 6개월 예측 초안을 만들지 마", null)
        assertEquals("초안을 만들지 않았어요", refusal.reply.title)
        for (question in listOf("가격 없이 구매 점검 초안", "저축 조건 입력 화면을 준비해 줘",
            "$base 만들지 마", "$base 열고 자동이체 30만 원 변경해 줘", "$base 준비하고 월급 300만 원 저장해",
            "생활비 95만 원과 월급으로 3개월 예측 초안", "$base 준비하고 자동 점검도 시작해 줘",
            "$base 내일부터", "$base 및 실제 결제 해줘",
            "$base, 생활비 10만 원", "$base, 5만 원", "$base 12개월", "$base. 계좌번호 123-456-78901",
            base.replace("6개월", "4개월"), base.replace("6개월", "네 달"), base.replace("20만 원", "20달러"),
            base.replace("20만 원", "-20만 원"), base + " ".repeat(210))) {
            val answer = assistant.ask(question, null)
            assertNull(answer.budget, question)
            assertTrue(answer.reply.cards.isEmpty(), question)
        }
    }
}
