package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 실제 알림이나 개인 정보가 없는 합성 문구만 사용한다. */
class PaymentParserTest {
    private val raw = RawNotification(
        platform = Platform.ANDROID,
        sourceApp = "example.card",
        postedAtEpochMillis = 86_000_000L,
        key = "synthetic-key",
    )

    private fun parse(text: String) = PaymentParser.parse(raw.copy(text = text), "digest", 1L)

    private fun reject(vararg examples: String) {
        examples.forEach { assertNull(parse(it), it) }
    }

    @Test
    fun normalizesOnlyTheSelectedFieldsAndPreservesLocalDay() {
        val text = "넷플릭스 13,500원 승인"
        val expected = Payment("digest", "netflix", 13_500, 1L, 86_000_000L)
        assertEquals(expected, parse("$text\n잔액 120,000원"))
        val expanded = raw.copy(title = "카드 승인", text = text,
            bigText = "$text\n누적 이용금액 150,000원\n잔액: 120,000원")
        assertEquals(expected, PaymentParser.parse(expanded, "digest", 1L))
    }

    @Test
    fun acceptsClearKoreanReceiptsForSupportedServices() {
        val examples = listOf(
            Triple("ChatGPT 승인 29,000원", "chatgpt", 29_000),
            Triple("[해외승인] KRW 29,000 OPENAI *CHATGPT", "chatgpt", 29_000),
            Triple("Claude Pro 결제 완료 ￦9,000", "claude", 9_000),
            Triple("14,900 원 승인 GOOGLE*YouTube Premium", "youtube", 14_900),
            Triple("netflix.com 13500원 결제되었습니다", "netflix", 13_500),
            Triple("일시불 10,900원 Spotify 승인", "spotify", 10_900),
            Triple("전기요금 자동이체 완료 35,000원", "power", 35_000),
            Triple("승인 전기요금 35,000원", "power", 35_000),
            Triple("통신비 승인 ₩24,000원", "mobile", 24_000),
            Triple("보험료 15,000원 납부 완료", "insurance", 15_000),
        )
        for ((text, merchant, amount) in examples) {
            assertEquals(Payment("digest", merchant, amount, 1L, 86_000_000L), parse(text), text)
        }
    }

    @Test
    fun reversalNeverBecomesAnotherApproval() {
        for (text in listOf(
            "승인취소 넷플릭스 13,500원", "넷플릭스 13,500원 승인 취소",
            "넷플릭스 취소 승인 13500원", "결제 취소 완료\n넷플릭스 KRW 13,500",
            "넷플릭스 13,500원 환불 완료",
        )) {
            assertEquals(Payment("digest", "netflix", 13_500, 1L, 86_000_000L, cancelled = true), parse(text), text)
        }
        reject("넷플릭스 13,500원 구독 취소", "넷플릭스 13,500원 승인 취소 요청",
            "넷플릭스 승인 취소 13,500원 재승인", "넷플릭스 승인 13,500원 취소 가능")
    }

    @Test
    fun ignoresNonReceiptsAndAmbiguousChanges() {
        val receipt = "넷플릭스 13,500원 승인"
        for (extra in listOf(
            "인증 번호", "OTP", "본인 확인", "승인 요청", "거절", "결제 실패", "잔액 부족",
            "미승인", "보류", "예정", "승인되지 않았습니다", "할인 혜택", "광고", "무료 체험",
            "부분취소", "일부 환불", "무이자 할부", "3개월", "USD 10", "수수료 100원",
        )) reject("$receipt\n$extra")
        reject("넷플릭스 13,500원", "넷플릭스 다음 달 결제 13,500원", "넷플릭스 13,500원 승인번호",
            "넷플릭스 100원 가승인", "넷플릭스 1원 임시승인",
            "광고성 승인 시 넷플릭스 13,500원", "넷플릭스 13,500원 출금 예정")
    }

    @Test
    fun ambiguousOrMalformedAmountsAreNotGuessed() {
        reject(
            "넷플릭스 승인 잔액 120,000원", "넷플릭스 승인 누적 120,000원",
            "넷플릭스 승인 120,000원(잔액)", "넷플릭스 승인 총 이용금액 120,000원",
            "넷플릭스 승인 13,500원 12,000원", "넷플릭스 승인 13,500원 13,500원",
            "넷플릭스 13,500원 승인 잔액 120,000원 30,000원",
            "넷플릭스 승인 0원", "넷플릭스 승인 -13,500원", "넷플릭스 승인 1.5원",
            "넷플릭스 승인 1,35원", "넷플릭스 승인 1,,350원", "넷플릭스 승인 ₩1만원",
            "넷플릭스 승인 100,000,001원", "넷플릭스 승인 3,000,000,000원",
        )
    }

    @Test
    fun rejectsUnsupportedAmbiguousAndNonPaymentNotifications() {
        reject("기타상점 13,500원 승인", "OpenAI 승인 29,000원", "ChatGPT API 승인 29,000원",
            "ClaudeShop 9,000원 승인", "MYNETFLIX 13,500원 승인", "넷플릭스 Spotify 승인 13,500원",
            "MYNETFLIX NETFLIX Spotify 13,500원 승인")
        val receipt = raw.copy(title = "승인", text = "스포티파이 10,900원")
        assertEquals("spotify", PaymentParser.parse(receipt, "digest", 1L)?.merchantId)
        assertNull(PaymentParser.parse(receipt.copy(isGroupSummary = true), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(isOngoing = true), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(bigText = "가".repeat(4097)), "digest", 1L))
        assertNull(PaymentParser.parse(receipt, "", 1L))
        assertNull(PaymentParser.parse(raw, "digest", 1L))
    }
}
