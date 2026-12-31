package io.github.xkg4real.leap.concept

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DocumentOcrTest {
    @Test fun KoreanOcrPrimeSeparatorsAreRecoveredForWonAmounts() {
        val recognized = "이번 달 통신비 48′000원\n점거 결제 구독료17′000원\n합계 65′000원"
        assertFalse(documentAmounts(recognized).found)
        val restored = normalizeOcrWon(recognized)
        assertEquals("이번 달 통신비 48,000원\n점거 결제 구독료17,000원\n합계 65,000원", restored)
        assertEquals(DocumentAmounts(purchase = 65_000), documentAmounts(restored))
        assertEquals(DocumentAmounts(income = 3_100_000L, spending = 90_000L),
            documentAmounts(normalizeOcrWon("입금합계：₩3′100′000 원\r\n총출금액\r\n90′000원")))
    }

    @Test fun ambiguousOrNonWonValuesRemainRejected() {
        for (text in listOf(
            "합계 65′00원", "합계 12′345′67원", "합계 12,345′000원", "합계 10′000.50원",
            "합계 65.000원", "합계 65′000", "합계 -65′000원", "합계 65′000달러", "합계 $65′000원",
            "합계 1234′000원", "합계 1′000′000′000′000원", "합계 65′000원 환불", "합계 0′100원",
        )) {
            assertEquals(text, normalizeOcrWon(text))
            assertFalse(text, documentAmounts(normalizeOcrWon(text)).found)
        }
        for (text in listOf("USD\n합계 65′000원", "합계 65′000원\n합계 85′000원", "취소\n총액 65′000원")) {
            assertFalse(text, documentAmounts(normalizeOcrWon(text)).found)
        }
    }
}
