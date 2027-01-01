package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 실제 호출 없이 AgentRunner에 모델 응답을 주입한다. 날짜, 이력, 데이터 제공 범위는 모든 시험에서 동일하다. */
class QaBudgetBindingTest {
    private class Script(val args: String) : AgentBrain, AgentChat {
        override fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>, daily: Boolean): AgentChat = this
        override suspend fun say(text: String, millis: Long) =
            AgentStep.Calls(listOf(ToolCall("call1", "draft_budget", args)))
        override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long) =
            AgentStep.Says("조건을 다시 확인해 주세요.")
    }

    private fun draft(question: String, args: String): BudgetDraft? {
        val book = AgentBook(Ledger(emptyList(), emptyList()), LocalDate.of(2026, 12, 29)).questionOnly(true)
        val runner = AgentRunner(Script(args), "", Share(notices = false)) { 0L }
        var answer: Result<AgentOutcome>? = null
        val block: suspend () -> AgentOutcome = { runner.ask(question, emptyList(), book) {} }
        block.startCoroutine(Continuation(EmptyCoroutineContext) { answer = it })
        return (checkNotNull(answer).getOrThrow() as? AgentOutcome.Answered)?.budget
    }

    private val priceOnly = """{"views":["forecast"],"months":"6","amounts":[{"field":"price","source":"20만 원"}]}"""
    private val withLiving = """{"views":["forecast"],"months":"6","amounts":[{"field":"price","source":"20만 원"},{"field":"living","source":"80만 원"}]}"""

    @Test fun controlCorrectlyLabelledForecastStillUsesTheRealTool() {
        val result = draft("생활비 80만 원, 가전 구매 20만 원으로 6개월 예측 초안 준비해 줘", withLiving)
        assertEquals(800_000L, result?.living)
        assertEquals(200_000L, result?.price)
        assertEquals(listOf(BudgetView.FORECAST), result?.views)
    }

    @Test fun postfixLabelsCannotBeSwappedEvenWhenTheNumbersMatch() {
        val question = "80만 원은 생활비, 20만 원은 구매 금액으로 6개월 예측 초안 준비해 줘"
        val swapped = withLiving.replace("price", "swap").replace("living", "price").replace("swap", "living")
        val result = draft(question, swapped)
        assertNull(result, "금액 뒤에 명시한 용도가 뒤바뀌었어요. " + result?.summary)
    }

    @Test fun movingTheForecastWordEarlierDoesNotAddAnUnrequestedPurchaseScreen() {
        val extra = priceOnly.replace("[\"forecast\"]", "[\"forecast\",\"purchase\"]")
        assertNull(draft("가전 구매 20만 원으로 6개월 예측 초안 준비해 줘", extra))
        val result = draft("6개월 예측 초안에 가전 구매 20만 원을 반영해 줘", extra)
        assertNull(result, "구매는 예측 입력값이고 별도 구매 화면은 요청하지 않았어요. " + result?.views)
    }

    @Test fun aThreeViewRequestMustNotLoseTheMiddleView() {
        val two = """{"views":["forecast","watch"],"months":"6","amounts":[{"field":"price","source":"20만 원"},{"field":"limit","source":"10만 원"}]}"""
        val result = draft("가격 20만 원, 저축 한도 10만 원으로 6개월 예측, 구매 및 저축 초안을 모두 준비해 줘", two)
        assertNull(result, "구매 화면이 누락됐어요. " + result?.views)
    }

    @Test fun cancellingTheDraftCannotBeTreatedAsPermission() {
        val result = draft("가전 구매 20만 원으로 6개월 예측 초안을 만들지 마", priceOnly)
        assertNull(result, "부정한 요청에서 초안이 만들어졌어요. " + result?.summary)
    }
}
