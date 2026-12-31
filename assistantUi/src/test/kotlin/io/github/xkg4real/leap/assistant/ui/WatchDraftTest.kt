package io.github.xkg4real.leap.assistant.ui

import io.github.xkg4real.leap.assistant.holdsSecret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class WatchDraftTest {
    private val full = "매달 생활비를 분석해서 여유자금 30만 원은 남기고, 최대 20만 원까지 추가 저축해 줘."

    @Test fun explicitReserveAndLimitAreKeptInThatOrder() {
        for (sentence in listOf(full, "매달 여유자금 30만 원은 남기고 최대 20만 원까지 추가 저축해 줘",
            "매월 여윳돈 300,000원을 남기고 최대 200000원까지 추가 저축을 제안해 주세요!",
            "매달30만원남기고최대20만원까지추가저축해줘")) {
            assertFalse(sentence, holdsSecret(sentence, null))
            assertEquals(sentence, 300_000L to 200_000L, savingsWatchDraft(sentence))
        }
        assertEquals(0L to 1L, savingsWatchDraft("매달 0원 남기고 최대 1원까지 추가 저축해 줘"))
        assertEquals(9_999_999_999L to 9_999_990_000L,
            savingsWatchDraft("매달 9,999,999,999원 남기고 최대 999999만 원까지 추가 저축해 줘"))
    }

    @Test fun unrelatedQuestionsNegationOtherInstructionsAndExtraValuesAreNotCommands() {
        for (message in listOf("만약 $full", "안 해도 돼 $full", "$full 송금도 해 줘", "$full 14일에",
            full.replace("해 줘.", "하지 마."), full.replace("해 줘.", "해 줘?"), full.replace("매달", "이번 달"),
            full.replace("최대", "최소"), full.replace("최대", ""), full.replace("추가 저축", "송금"),
            full.replace("30만", "30만 원 혹은 20만"), full.replace("남기고", "쓰고"), "계좌번호 123456 $full")) {
            assertNull(message, savingsWatchDraft(message))
        }
    }

    @Test fun rejectUnsupportedUnitsAmbiguousDigitsAndAmountsOutsideThePermittedRange() {
        for (amount in listOf("-1원", "0만 원", "00원", "01원", "20만", "20달러", "20", "20.5만 원",
            "2 0만 원", "2,00원", "1,0000원", "10,000,000,000원", "1000000만 원", "99999999999999999999999원")) {
            assertNull(amount, savingsWatchDraft(full.replace("30만 원", amount)))
            assertNull(amount, savingsWatchDraft(full.replace("20만 원", amount)))
        }
        assertNull(savingsWatchDraft(full.replace("20만 원", "0원")))
    }
}
