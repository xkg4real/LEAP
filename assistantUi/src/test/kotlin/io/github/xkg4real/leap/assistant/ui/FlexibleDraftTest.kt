package io.github.xkg4real.leap.assistant.ui

import io.github.xkg4real.leap.assistant.holdsSecret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FlexibleDraftTest {
    private val complete = "저축은 월 25만 원까지만. 생활비는 120만 원 확보하고 40만 원은 남겨 줘. 여행보다 비상금 먼저."
    private val simple = "매월 30만원 남겨 두고 10만원까지 저축해줘"
    private val purchase = "180만 원짜리 노트북 지금 사도 돼?"

    @Test fun followsTheRolesOfAmountsInAnyClauseOrder() {
        val expected = FlexibleWatchDraft(400_000, 250_000, 1_200_000, "비상금", "여행")
        for (sentence in listOf(
            complete,
            "여행보다 비상금을 우선해 줘. 매달 40만 원 남기고 생활비 120만 원 확보하고 25만원까지 저축해 줘!",
            "매월 생활비를 1,200,000원 확보하고, 저축 한도는 250,000원. 여행보다 비상금 먼저. 400000원은 남겨주세요.",
            "생활비로 최소 120만 원을 확보해. 월 최대 25만원 추가 저축해 줘.\n40만 원 남겨 둬. 여행보다 비상금 먼저",
        )) {
            assertFalse(sentence, holdsSecret(sentence, null))
            assertEquals(sentence, expected, flexibleWatchDraft(sentence))
        }
        assertEquals(expected.copy(second = "여행 적금"), flexibleWatchDraft(complete.replace("여행", "여행 적금")))
    }

    @Test fun missingFieldsStayUnsetAndExplicitZeroIsKept() {
        assertEquals(FlexibleWatchDraft(300_000, 100_000), flexibleWatchDraft(simple))
        assertEquals(FlexibleWatchDraft(0L, 1L), flexibleWatchDraft("매월 0원 남겨두고 1원까지 저축해줘"))
        assertEquals(FlexibleWatchDraft(limit = 100_000L), flexibleWatchDraft("매달 10만원까지 저축해 주세요"))
        assertEquals(FlexibleWatchDraft(limit = 100_000L), flexibleWatchDraft("저축 한도는 월 10만원"))
        assertEquals(FlexibleWatchDraft(limit = 100_000L, living = 0L), flexibleWatchDraft("월 10만 원까지 저축하고 생활비 0원 확보해"))
        assertNull(flexibleWatchDraft("이번 달 30만원 남기고 10만원까지 저축해 줘"))
    }

    @Test fun acceptsOnePositiveUpfrontPriceAndDoesNotNeedAnItem() {
        for (sentence in listOf(purchase, "오늘 1,800,000원짜리 노트북을 사도 될까요?",
            "노트북 180만 원에 구매해도 돼?", "지금 180만원 써도 될까?", "180만 원으로 노트북 사도 괜찮아?")) {
            assertFalse(sentence, holdsSecret(sentence, null))
            assertEquals(sentence, 1_800_000L, purchaseDraft(sentence))
        }
    }

    @Test fun refusesMisplacedDigitsCurrencyAndZeroLimitOrPrice() {
        for (amount in listOf("-1원", "0만 원", "01원", "30만", "30 달러", "30", "3.5만 원",
            "3 0만 원", "3,00원", "30,0000원", "10,000,000,000원", "1000000만 원", "0원")) {
            val ask = purchase.replace("180만 원", amount)
            val watch = simple.replace("10만원", amount)
            assertNull(ask, purchaseDraft(ask))
            assertNull(watch, flexibleWatchDraft(watch))
            assertEquals(ask, DraftProblem.PURCHASE, draftProblem(ask))
            assertEquals(watch, DraftProblem.WATCH, draftProblem(watch))
        }
    }

    @Test fun unknownOrConflictingConditionsNeverProduceAPartialWatch() {
        for (sentence in listOf(
            "만약 $simple", "$simple. 15만원까지 저축해 줘", "$simple. 20만원은 남겨 줘.",
            "$complete 여행보다 집 먼저.", complete.replace("여행", "비상금"),
            "$simple. 단 병원비가 20만원 넘으면 쉬어", "$simple. 송금도 해줘",
            complete.replace("확보하고", "쓰고"), complete.replace("남겨 줘", "남기지 마"),
            complete.replace("여행보다", "월급이 오면 여행보다"), simple.replace("10만원까지", "최소 10만원"),
            simple.replace("저축해줘", "저축하지 마"), simple.replace("저축해줘", "저축해 줘?"),
            simple.replace("10만원", "10만원 혹은 20만원"),
        )) {
            assertNull(sentence, flexibleWatchDraft(sentence))
            assertEquals(sentence, DraftProblem.WATCH, draftProblem(sentence))
        }
    }

    @Test fun ambiguousPurchaseIsHeldLocallyButUnrelatedQuestionsKeepTheirRoute() {
        for (sentence in listOf(
            "할인하면 $purchase", "180만원짜리 노트북 안 사도 돼?", "180만원짜리 노트북 내일 사도 돼?",
            "매달 180만원 써도 돼?", "180만원 USD 사도 돼?", "노트북 할부로 180만원에 사도 돼?",
            "180만 원짜리 노트북 12개월 할부로 사도 돼?", "180만원 또는 130만원 써도 될까요?",
            "$purchase 잔액도 알려줘", "180만 원짜리 노트북 사도 되면 바로 송금해",
        )) {
            assertNull(sentence, purchaseDraft(sentence))
            assertEquals(sentence, DraftProblem.PURCHASE, draftProblem(sentence))
        }
        for (sentence in listOf("구독을 좀 정리하고 싶어", "이번 달 저축액은 얼마야?", "얼마나 저축해야 할까?", "월급 300만원 등록해 줘")) {
            assertNull(sentence, draftProblem(sentence))
        }
    }
}
