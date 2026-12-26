package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.*

class FiguresTest {
    private val now = LocalDate.of(2026, 12, 26)
    private fun won(text: String) = text.money().map { it.amount }

    @Test fun amountsAreReadTheWayPeopleSayThem() {
        for ((text, amount) in listOf("17,000원" to 17_000L, "17000원" to 17_000L, "만칠천원" to 17_000L, "1만 7천원" to 17_000L, "1만7천" to 17_000L,
            "3백만원" to 3_000_000L, "300만" to 3_000_000L, "1.5억" to 150_000_000L, "2억 3천만원" to 230_000_000L, "이백오십만원" to 2_500_000L,
            "만원" to 10_000L, "5천원" to 5_000L, "₩9,900" to 9_900L, "350" to 350L))
            assertEquals(listOf(amount), won(text), text)
        assertEquals(listOf(Currency.USD to 2_000L), "20달러".money().map { it.currency to it.amount })
        assertEquals(listOf(Currency.USD to 999L), "$9.99".money().map { it.currency to it.amount })
        assertEquals(listOf(Currency.JPY to 1_280L), "1280엔".money().map { it.currency to it.amount })
        assertEquals(listOf(17_000L, 9_500L), won("넷플 17000원 5일, 티빙 9500원 12일"))
    }

    @Test fun aSignAfterTheNumberIsReadAndASignAloneDoesNotStopTheApp() {
        for (text in listOf("20$", "20 $", "$20")) assertEquals(listOf(Currency.USD to 2_000L), text.money().map { it.currency to it.amount }, text)
        assertEquals(listOf(Currency.KRW to 9_900L), "9900₩".money().map { it.currency to it.amount })
        assertEquals(listOf(Currency.USD to 2_000L, Currency.USD to 3_000L), "$20 $30".money().map { it.currency to it.amount })
        for (text in listOf("$", "₩ ", "넷플릭스 $", "얼마 €")) assertEquals(emptyList(), text.money(), text)
    }

    @Test fun amountsBeyondTheLimitAreNotRead() {
        assertEquals(listOf(999_999_999_999L), won("999999999999원"))
        for (text in listOf("99999억원", "999999999999억", "99999999999천만원", "1.255만", "0.5원", "$9999999999999")) assertEquals(emptyList(), won(text), text)
    }

    @Test fun datesCountsAndAccountNumbersAreNotAmounts() {
        for (text in listOf("25일", "2026년 12월", "12개월", "3번", "110-123-456789", "1234567890123456", "4k 요금제", "50%", "2명", "01012345678", "원룸", "0원"))
            assertEquals(emptyList<Long>(), won(text), text)
    }

    @Test fun datesAndCyclesAreReadWithoutFillingInWhatWasNotSaid() {
        fun time(text: String) = timing(text, now)
        assertEquals(5, time("매달 5일").day)
        assertEquals(1, time("매달 5일").every)
        assertEquals(31, time("말일").day)
        assertEquals(LocalDate.of(2027, 1, 5), time("다음 달 5일").date)
        assertEquals(LocalDate.of(2027, 3, 5), time("내년 3월 5일").date)
        assertEquals(LocalDate.of(2027, 3, 5), time("3월 5일").date)
        assertEquals(12, time("매년 3월 5일").every)
        assertEquals(3, time("분기마다").every)
        assertEquals(6, time("6개월마다").every)
        assertEquals(YearMonth.of(2027, 6), time("내년 6월까지").month)
        with(time("넷플릭스")) { assertEquals(listOf(null, null, null, null), listOf(every, day, date, month)) }
    }

    @Test fun numbersThatAreNotMoneyOrDatesAreTreatedAsSecrets() {
        for (text in listOf("넷플릭스 17,000원 매달 5일", "월급 300만원 25일", "예금 1억 2천만원 내년 6월 30일 만기", "이번 달 얼마 썼어?", "클로드 20달러"))
            assertFalse(mayHoldSecret(text), text)
        for (text in listOf("계좌 110-123-456789", "비밀번호 1234", "카드번호 1234 5678 1234 5678", "인증번호 123456", "me@example.com", "010-1234-5678"))
            assertTrue(mayHoldSecret(text), text)
        // 금액을 되물은 뒤에는 숫자만 적어도 금액이다.
        assertFalse(mayHoldSecret("170000", expected = true))
    }
}
