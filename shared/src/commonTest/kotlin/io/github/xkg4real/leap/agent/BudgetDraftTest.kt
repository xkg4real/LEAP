package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import kotlin.test.*

class BudgetDraftTest {
    private val raw = """{"views":["forecast","purchase","watch"],"amounts":[{"field":"price","source":"20만 원"},{"field":"living","source":"800,000원"},{"field":"limit","source":"10만원"}],"months":"6"}"""
    private val question = "월 생활비 80만 원, 구매 20만원, 저축 상한 10만 원으로 반년 예측과 구매, 저축 초안"
    private fun read(text: String = question, input: String = raw) = readBudget(text, parseJson(input) as JsonObject)
    private fun refused(text: String = question, input: String = raw) {
        assertFailsWith<IllegalArgumentException> { read(text, input) }
    }

    @Test fun oneRequestCanPrepareThreeSeparateForms() {
        val draft = read()
        assertEquals(BudgetView.entries, draft.views)
        assertEquals(6, draft.months)
        assertEquals(200_000L, draft.price)
        assertEquals(800_000L, draft.living)
        assertEquals(100_000L, draft.limit)
        assertNull(draft.cash)
        assertNull(draft.income)
        assertTrue("월 생활비 800,000원" in draft.summary)
    }

    @Test fun rejectMissingExtraAndOutOfRangeAmounts() {
        refused(text = "$question 잔액 10만 원")
        refused(input = raw.replace("20만", "21만"))
        refused(input = raw.replace("800,000", "10만"))
        refused(question.replace("10만", "1000000만"), raw.replace("10만", "1000000만"))
        refused(question.replace("20만", "0"), raw.replace("20만", "0"))
        refused(question.replace("10만", "0"), raw.replace("10만", "0"))
    }

    @Test fun rejectUnsupportedTermsAndAmbiguousFormats() {
        for (term in listOf("4개월", "16개월", "12개월", "2년", "3개월과 6개월", "")) refused(question.replace("반년", term))
        for (amount in listOf("-20만원", "- 20만 원", "12.20만 원", "2,20만 원", "020만원", "20달러", "20만 원 말고")) {
            refused(question.replace("20만원", amount))
        }
        refused(question + " 병원비가 크면 중단")
        refused(question + " 자동이체하지 마")
    }

    @Test fun aCorrectSumDoesNotPermitSwappingExplicitLabels() {
        refused(input = raw.replace("price", "other").replace("living", "price").replace("other", "living"))
        refused(input = raw.replace("living", "other").replace("limit", "living").replace("other", "limit"))
        refused(question + " 다만 큰돈이 들면 쉬어")
    }

    @Test fun rejectUnexpectedActionsAndHiddenDuplicates() {
        refused(input = raw.replace("\"months\"", "\"approved\":true,\"months\""))
        refused(input = raw.replace("living", "price"))
        refused(input = raw.replace("forecast", "transfer"))
        refused(input = raw.replace("forecast", "purchase"))
        refused(input = raw.replace("price", "automate"))
        refused(input = raw.replace("living", "living\",\"save\":\"yes"))
        refused(input = raw.replace(",\"watch\"", ""))
    }

    @Test fun differentViewsShareValuesOnlyWhenBothWereRequested() {
        val single = """{"views":["forecast"],"amounts":[{"field":"price","source":"20만원"}],"months":"6"}"""
        val both = single.replace("[\"forecast\"]", "[\"forecast\",\"purchase\"]")
        val request = "가전 구매 20만 원으로 6개월 예측 초안"
        assertEquals(200000L, read(request, single).price)
        refused(request, both)
        refused("$request 및 구매 점검 입력 화면", single)
        assertEquals(2, read("$request 및 구매 점검 입력 화면", both).views.size)
    }

    @Test fun bindAmountsOnEitherSideOfTheirRolesWithoutConsumingTheNextLabel() {
        val swapped = raw.replace("living", "temp").replace("limit", "living").replace("temp", "limit")
        for (values in listOf(
            "생활비 80만 원 구매 금액 20만 원 저축 한도 10만 원",
            "80만 원은 생활비 20만 원은 구매 금액 10만 원은 저축 한도",
            "80만 원 생활비, 가격 20만 원, 10만 원은 저축 상한",
        )) {
            val text = "$values. 6개월 예측·구매·저축 초안"
            assertEquals(800_000L, read(text).living)
            refused(text, swapped)
        }
    }

    @Test fun purchaseAsAnInputDoesNotRequestAViewButPurchaseInAListDoes() {
        val pair = raw.replace(",\"purchase\"", "")
        for (forms in listOf("예측, 구매 및 저축", "예측과 저축 및 구매", "예측·구매·저축", "예측, 구매, 저축")) {
            val text = "생활비 80만 원, 가격 20만 원, 저축 상한 10만 원으로 6개월 $forms 초안"
            assertEquals(BudgetView.entries, read(text).views)
            refused(text, pair)
        }
        for (item in listOf("가전 구매", "가전 구매도", "가전 구매 금액은")) {
            val text = "6개월 예측과 저축 초안에 생활비 80만 원, $item 20만 원, 저축 한도 10만 원을 반영해 줘"
            assertEquals(listOf(BudgetView.FORECAST, BudgetView.WATCH), read(text, pair).views)
            refused(text)
        }
    }

    @Test fun cancellingTheRequestStopsItOnDeviceAndAtTheToolBoundary() {
        assertFalse(declinesBudgetDraft("$question 만들어 줘"))
        assertFalse(declinesBudgetDraft("현재 저축 조건을 알려줘. 송금하지 마."))
        for (refusal in listOf("만들지 마", "만들지마세요", "작성하지 말아 줘", "안 만들래", "필요 없어", "취소")) {
            val text = "$question $refusal"
            assertTrue(declinesBudgetDraft(text))
            refused(text)
        }
    }

    @Test fun noDefaultsForAmountsThatWereNotRequested() {
        val input = """{"views":["watch"],"amounts":[{"field":"limit","source":"120000원"}],"months":"unset"}"""
        val draft = read("저축 상한 12만 원 초안", input)
        assertEquals(120000L, draft.limit)
        assertNull(draft.reserve)
        assertNull(draft.months)
        assertNull(draft.living)
        refused("저축 상한 12만 원 초안",input.replace("limit","income"))
        refused("저축 상한 12만 원 초안",input.replace("unset","12"))
    }
}
