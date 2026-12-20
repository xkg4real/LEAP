package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AssistantTest {
    private val today = LocalDate.of(2026, 12, 20).toEpochDay()
    private val due = FollowUp("review-1", "chatgpt", BillingChannel.GOOGLE_PLAY, today - 5, today, true)
    private val later = FollowUp("review-2", "netflix", BillingChannel.WEB, today - 3, today + 2, false)
    private val charged = due.recordResult(Outcome.CHARGED, today)
    private val samples = listOf(
        SampleCharge("phone", "통신비", 24_000, 5, true, 26_000),
        SampleCharge("claude", "Claude", 9_000, 25, false, 9_000),
        SampleCharge("youtube", "YouTube Premium", 18_000, 8, false, 18_000),
        SampleCharge("power", "전기요금", 30_000, 22, true, 24_000),
        SampleCharge("insurance", "보험료", 15_000, 20, true, 15_000),
    )
    private val demo = Assistant(emptyList(), today, samples)

    @Test fun monthTotalReconcilesWithBothBreakdowns() {
        val reply = demo.answer("이번 달 정기지출 얼마야?")
        assertEquals("12월 정기지출 96,000원", reply.title)
        assertTrue(reply.detail.contains("결제 완료 57,000원 · 예정 39,000원"))
        assertTrue(reply.detail.contains("구독료 27,000원 · 고정비 69,000원"))
        assertEquals(AssistantLink.Monthly, reply.link)
        assertEquals("12월 구독료 9,000원", demo.answer("클로드 구독료 얼마야?").title)
    }

    @Test fun todayIsPaidAndFutureChargesAreOrderedByDay() {
        val paid = demo.answer("이미 낸 돈은?")
        assertEquals("12월 결제 완료 57,000원", paid.title)
        assertTrue(paid.detail.contains("보험료"))
        assertFalse(paid.detail.contains("전기요금"))
        val upcoming = demo.answer("다음 결제는 언제야?")
        assertEquals("12월 남은 결제 39,000원", upcoming.title)
        assertEquals("22일  전기요금 · 30,000원\n25일  Claude · 9,000원", upcoming.detail)
        assertEquals(AssistantLink.Monthly, upcoming.link)
    }

    @Test fun fixedCostsCompareOnlySelectedBillsToTheirPreviousAmounts() {
        val fixed = demo.answer("고정비가 왜 늘었어?")
        assertEquals("12월 고정비 69,000원", fixed.title)
        assertTrue(fixed.detail.contains("지난달보다 4,000원 늘었어요"))
        assertTrue(fixed.detail.contains("전기요금  24,000원 → 30,000원"))
        assertFalse(fixed.detail.contains("보험료"))
        assertEquals(AssistantLink.Fixed, fixed.link)
        val phone = demo.answer("통신비 얼마 내")
        assertEquals("12월 통신비 24,000원", phone.title)
        assertTrue(phone.detail.contains("2,000원 줄었어요"))
        assertFalse(phone.detail.contains("전기요금"))
    }

    @Test fun unavailableAmountsAndEmptyTrackedListHaveDifferentDestinations() {
        val question = "이번 달 정기지출 얼마야?"
        val unavailable = Assistant(listOf(due), today, null).answer(question)
        assertEquals(AssistantLink.Records, unavailable.link)
        assertFalse(unavailable.title.contains("0원"))
        val empty = Assistant(listOf(due), today, emptyList()).answer(question)
        assertEquals(AssistantLink.Subscriptions, empty.link)
        assertEquals("추적 중인 지출이 없어요", empty.title)
    }

    @Test fun upcomingWithoutSampleChargesUsesOnlyPendingReviews() {
        val reply = Assistant(listOf(charged, later), today, null).answer("다음 결제는 언제야?")
        assertEquals(AssistantLink.Review(later.id), reply.link)
        assertTrue(reply.detail.contains("2026년 12월 22일 · 확인 예정"))
        assertFalse(reply.detail.contains("ChatGPT"))
    }

    @Test fun singleDueReviewLinksToItsRecord() {
        val reply = Assistant(listOf(due), today, null).answer("오늘 확인할 구독은?")
        assertEquals("명세서를 확인할 구독 1건", reply.title)
        assertEquals("ChatGPT · 2026년 12월 20일 · 확인 필요", reply.detail)
        assertEquals(AssistantLink.Review(due.id), reply.link)
        assertNull(reply.draft)
    }

    @Test fun todayExcludesFutureAndAlreadyReviewedRecords() {
        val question = "오늘 확인할 구독은?"
        val assistant = Assistant(listOf(later, due), today, null)
        assertEquals(AssistantLink.Review(due.id), assistant.answer(question).link)
        assertFalse(assistant.answer(question).detail.contains("넷플릭스"))
        assertEquals("구독 기록 2건", assistant.answer("내 해지 기록 보여줘").title)
        val done = Assistant(listOf(later, charged), today, samples)
        assertEquals("오늘 확인할 구독이 없어요", done.answer(question).title)
    }

    @Test fun onlyAnUnresolvedChargeProducesAnInquiry() {
        val question = "재결제 문의 문구 써줘"
        for (record in listOf(due, due.recordResult(Outcome.NO_CHARGE, today), charged.recordResult(Outcome.RESOLVED, today))) {
            val reply = Assistant(listOf(record), today, null).answer(question)
            assertNull(record.outcome.name, reply.draft)
        }
        val assistant = Assistant(listOf(charged, later), today, null)
        val reply = assistant.answer(question)
        assertEquals(AssistantLink.Review(charged.id), reply.link)
        assertEquals(charged.inquiry { "2026년 12월 ${LocalDate.ofEpochDay(it).dayOfMonth}일" }, reply.draft)
        assertNull(assistant.answer("넷플릭스 재결제 문의 문구 써줘").draft)
    }

    @Test fun multipleChargesNeedASelectionBeforeDrafting() {
        val other = later.recordResult(Outcome.CHARGED, today)
        val assistant = Assistant(listOf(charged, other), today, null)
        val reply = assistant.answer("이중 결제가 됐어")
        assertEquals(AssistantLink.Records, reply.link)
        assertNull(reply.draft)
        assertEquals(AssistantLink.Review(other.id), assistant.answer("넷플릭스 재결제 문의").link)
    }

    @Test fun guidesUseTheNamedServiceAndItsOwnBillingChannel() {
        val assistant = Assistant(listOf(due), today, null)
        val guide = assistant.answer("챗GPT 취소하려면?")
        assertEquals(AssistantLink.Guide("chatgpt"), guide.link)
        assertTrue(guide.detail.contains("Google Play"))
        val other = assistant.answer("NETFLIX 해지 방법 알려줘")
        assertEquals(AssistantLink.Guide("netflix"), other.link)
        assertFalse(other.detail.contains("Google Play"))
        assertEquals(AssistantLink.Services, assistant.answer("해지 방법 알려줘").link)
        assertNull(assistant.answer("넷플릭스랑 챗GPT 해지 방법 알려줘").link)
    }

    @Test fun actionsAndUnsupportedQuestionsOfferNoLinkOrDraft() {
        val assistant = Assistant(listOf(charged), today, samples)
        for (question in listOf(
            "챗GPT 취소해 주세요", "재결제 문의 문구 보내줘", "정기지출을 대신 결제해줘",
            "이번 달 정기지출 투자 종목", "계좌 이체 부탁해", "내일 비 올까",
        )) {
            val reply = assistant.answer(question)
            assertNull(question, reply.link)
            assertNull(question, reply.draft)
            assertEquals(question, "그 질문은 답하기 어려워요", reply.title)
        }
    }
}
