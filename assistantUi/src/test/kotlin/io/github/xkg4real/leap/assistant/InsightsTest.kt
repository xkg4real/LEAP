package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class InsightsTest {
    private val today = LocalDate.of(2026, 12, 20).toEpochDay()
    private val charges = listOf(SampleCharge("claude", "Claude", 9_000, 25, false, 9_000))
    private val recharge = Signal(SignalKind.RECHARGE, Payment("a", "chatgpt", 29_000, today - 1, 10), reviewId = "r")
    private val duplicate = Signal(SignalKind.DUPLICATE, Payment("b", "netflix", 17_000, today, 20), count = 2)
    private val increase = Signal(SignalKind.INCREASE, Payment("c", "mobile", 35_000, today, 30), 32_000, 2)
    private val recurring = Signal(SignalKind.RECURRING, Payment("d", "youtube", 14_900, today, 40), count = 3)
    private val signals = listOf(recurring, increase, duplicate, recharge)
    private val assistant = Assistant(emptyList(), today, charges, demo = false, signals = signals)

    @Test fun homeAdvicePrioritizesOneActionAndNeverSumsSuspectedCharges() {
        val advice = savingsAdvice(signals, charges)
        assertTrue(advice.contains("해지 신청 뒤 ChatGPT 29,000원"))
        assertFalse(advice.contains("넷플릭스"))
        assertEquals(advice, savingsAdvice(signals.reversed(), charges))
        val cancelled = recharge.copy(payment = recharge.payment.copy(cancelled = true))
        assertTrue(savingsAdvice(listOf(cancelled, duplicate), charges).contains("넷플릭스 17,000원"))
        assertTrue(savingsAdvice(listOf(increase), charges).contains("3,000원 높아요"))
        assertTrue(savingsAdvice(emptyList(), charges).contains("Claude 월 9,000원 예정"))
        assertTrue(savingsAdvice(emptyList(), emptyList()).contains("등록"))
    }

    @Test fun savingsUsesTheSamePriorityWithinTheRequestedScope() {
        val general = assistant.answer("지출을 줄이려면?")
        assertEquals(AssistantLink.Insights, general.link)
        assertTrue(general.detail.contains("2026년 12월 19일"))
        assertTrue(general.detail.contains(savingsAdvice(signals, charges)))
        val fixed = assistant.answer("고정비 절약 방법").detail
        assertTrue(fixed.contains("통신비"))
        assertTrue(fixed.contains("12개월 이어지면 비용이 36,000원"))
        assertFalse(general.detail.contains("12개월"))
        assertTrue(assistant.answer("유튜브 절약 방법").detail.contains("1년에 178,800원"))
        assertTrue(assistant.answer("넷플릭스 절약 방법").detail.contains("넷플릭스 17,000원"))
        val manual = assistant.answer("클로드 절약 방법")
        assertEquals(AssistantLink.Subscriptions, manual.link)
        assertFalse(manual.detail.contains("ChatGPT"))
    }

    @Test fun detectionQuestionsReturnOnlyRelevantCandidatesWithNoDraft() {
        val cases = mapOf(
            "가격 인상" to "통신비 · 32,000원 → 35,000원",
            "중복 결제 있어?" to "넷플릭스 · 17,000원",
            "해지 후 재청구" to "ChatGPT · 29,000원",
            "유튜브 정기결제 감지 내역 보여줘" to "YouTube Premium · 14,900원 · 알림 3회",
        )
        for ((question, evidence) in cases) {
            val reply = assistant.answer(question)
            assertEquals(question, AssistantLink.Insights, reply.link)
            assertTrue(question, reply.title.endsWith("1건"))
            assertTrue(question, reply.detail.contains(evidence))
            assertTrue(question, reply.detail.contains("명세서"))
            assertNull(question, reply.draft)
        }
        assertNull(assistant.answer("해지 후 재청구 문의 초안").draft)
        assertEquals(AssistantLink.Records, assistant.answer("재청구 문의 문구").link)
        assertNull(assistant.answer("중복 결제 환불해줘").link)
    }

    @Test fun emptyAndFilteredResultsDoNotAssertAbsenceOfActualCharges() {
        for (question in listOf("유튜브 중복 결제", "오늘 재청구된 구독 있어?", "가격 인상된 구독 있어?")) {
            val reply = assistant.answer(question)
            assertEquals(question, "해당하는 감지 내역이 없어요", reply.title)
            assertTrue(reply.detail.contains("실제 청구가 있을 수 있으니"))
            assertEquals(AssistantLink.Insights, reply.link)
        }
        val empty = Assistant(emptyList(), today, emptyList(), demo = false)
        assertEquals("해당하는 감지 내역이 없어요", empty.answer("감지 내역").title)
        assertEquals("12월 정기지출 예정 9,000원", assistant.answer("이번 달 정기지출 얼마야?").title)
    }

    @Test fun ordinaryDemoHasNoDetectionData() {
        val demo = Assistant(emptyList(), today, charges, demo = true)
        assertEquals(AssistantLink.Subscriptions, demo.answer("절약 방법").link)
        assertEquals(AssistantLink.Records, demo.answer("중복 결제").link)
        val detection = demo.answer("정기결제 감지")
        assertNull(detection.link)
        assertFalse(detection.detail.contains("14,900원"))
    }

    @Test fun detectionDemoIncludesRecurringPriceIncreasesWithoutCountingUnrelatedSignals() {
        val single = increase.copy(payment = increase.payment.copy(id = "e", merchantId = "power"), count = 1)
        val demo = Assistant(emptyList(), today, charges, demo = true, signals = signals + single)
        val detection = demo.answer("정기결제 감지 내역 보여줘")
        assertEquals("정기결제 후보 2건", detection.title)
        assertTrue(detection.detail.contains("통신비 · 32,000원 → 35,000원"))
        assertTrue(detection.detail.contains("YouTube Premium · 14,900원 · 알림 3회"))
        assertFalse(detection.detail.contains("전기요금"))
        assertEquals(AssistantLink.Insights, detection.link)
        assertEquals(AssistantLink.Insights, demo.answer("지출을 줄이려면?").link)
        assertEquals("12월 정기지출 9,000원", demo.answer("이번 달 정기지출 얼마야?").title)
    }
}
