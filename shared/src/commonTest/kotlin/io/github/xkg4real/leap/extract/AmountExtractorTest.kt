package io.github.xkg4real.leap.extract

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 본문은 형식을 흉내 낸 예시다. 실제 카드사 알림 형식은 수집 시험에서 모은 기록으로 채운다.
 */
class AmountExtractorTest {

    private fun amounts(text: String): List<Long> =
        AmountExtractor.candidates(text).map { it.amountWon }

    private fun spans(text: String): List<String> =
        AmountExtractor.candidates(text).map { text.substring(it.start, it.end) }

    @Test
    fun findsAmountWithCommasAndWon() {
        val text = "OO카드 승인 12,300원 일시불"
        assertEquals(listOf(12_300L), amounts(text))
        assertEquals(listOf("12,300원"), spans(text))
    }

    @Test
    fun findsAmountWithoutCommas() {
        assertEquals(listOf(5_000L), amounts("5000원 결제"))
    }

    @Test
    fun allowsOneSpaceBeforeWon() {
        val text = "결제 12,300 원 완료"
        assertEquals(listOf(12_300L), amounts(text))
        assertEquals(listOf("12,300 원"), spans(text))
    }

    @Test
    fun findsAmountWithCurrencyPrefix() {
        assertEquals(listOf("₩12,300"), spans("₩12,300 결제"))
        assertEquals(listOf("￦12,300"), spans("￦12,300 결제"))
        assertEquals(listOf("KRW 12,300"), spans("승인 KRW 12,300"))
        assertEquals(listOf(12_300L), amounts("승인 KRW 12,300"))
    }

    @Test
    fun keepsPrefixAndSuffixAsOneCandidate() {
        val text = "₩12,300원"
        assertEquals(listOf(12_300L), amounts(text))
        assertEquals(listOf("₩12,300원"), spans(text))
    }

    @Test
    fun returnsEveryCandidateInOrder() {
        val text = "OO카드 승인 12,300원 일시불 누적 345,600원"
        assertEquals(listOf(12_300L, 345_600L), amounts(text))
    }

    @Test
    fun ignoresNumbersThatAreNotAmounts() {
        assertTrue(amounts("12/16 14:30 카드(1234) 3개월").isEmpty())
        assertTrue(amounts("금액 12,300, 잔액 확인").isEmpty())
    }

    @Test
    fun ignoresWrongCommaGrouping() {
        assertTrue(amounts("12,30원").isEmpty())
        assertTrue(amounts("1,2345원").isEmpty())
        assertTrue(amounts("0,300원").isEmpty())
    }

    @Test
    fun ignoresDecimals() {
        assertTrue(amounts("1.5원").isEmpty())
        assertTrue(amounts("₩1.5").isEmpty())
    }

    @Test
    fun ignoresKoreanUnitAmounts() {
        assertTrue(amounts("3만원 결제").isEmpty())
    }

    @Test
    fun readsLargeAndZeroAmounts() {
        assertEquals(listOf(1_234_567_890L), amounts("1,234,567,890원"))
        assertEquals(listOf(0L), amounts("0원"))
    }

    @Test
    fun ignoresNumbersTooLongToBeAmounts() {
        assertTrue(amounts("12345678901234원").isEmpty())
    }

    @Test
    fun handlesEmptyText() {
        assertTrue(amounts("").isEmpty())
    }
}
