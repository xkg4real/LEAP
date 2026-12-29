package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InsightsTest {
    private val today = LocalDate.of(2026, 12, 20).toEpochDay()
    private val charges = listOf(SampleCharge("claude", "Claude", 9_000, 25, false, 9_000))
    private val recharge = Signal(SignalKind.RECHARGE, Payment("a", "chatgpt", 29_000, today - 1, 10), reviewId = "r")
    private val duplicate = Signal(SignalKind.DUPLICATE, Payment("b", "netflix", 17_000, today, 20), count = 2)
    private val increase = Signal(SignalKind.INCREASE, Payment("c", "mobile", 35_000, today, 30), 32_000, 2)
    private val recurring = Signal(SignalKind.RECURRING, Payment("d", "youtube", 14_900, today, 40), count = 3)
    private val signals = listOf(recurring, increase, duplicate, recharge)
    private val assistant = Assistant(emptyList(), today, charges, demo = false, signals = signals)

    @Test fun anApprovalAfterCheckingReopensTheReviewQuestionWithoutChangingTheRecordedOutcome() {
        val record = FollowUp("r", "chatgpt", BillingChannel.GOOGLE_PLAY, today - 7, today - 2, true)
            .recordResult(Outcome.NO_CHARGE, today - 2)
        val assistant = Assistant(listOf(record), today, charges, demo = false, signals = signals)
        val answer = assistant.answer("오늘 확인할 구독은?")
        assertTrue(answer.detail.contains("확인 시점까지 청구 없음"))
        assertTrue(answer.detail.contains("승인 알림 재확인 필요"))
        assertEquals(AssistantLink.Review(record.id), answer.link)
        assertTrue(answer.usesDetection)
    }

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

    @Test fun aSmallRiseStaysARecurringCandidateAndStillShowsTheDifference() {
        val signal = recurring.copy(previousAmount = 14_500)
        val engine = Assistant(emptyList(), today, charges, demo = false, signals = listOf(signal))
        val reply = engine.answer("유튜브 정기결제 감지 내역 보여줘")
        assertTrue(reply.detail.contains("알림 3회 · 직전보다 400원 많아요"))
        assertFalse(engine.answer("가격 인상된 구독 있어?").title.contains("1건"))
    }

    @Test fun savingsUsesTheSamePriorityWithinTheRequestedScope() {
        val general = assistant.answer("지출을 줄이려면?")
        assertEquals(AssistantLink.SignalDetail(recharge.id, "ChatGPT", SignalKind.RECHARGE), general.link)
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
            assertTrue(reply.link is AssistantLink.SignalDetail, question)
            assertTrue(reply.title.endsWith("1건"), question)
            assertTrue(reply.detail.contains(evidence), question)
            assertTrue(reply.detail.contains("명세서"), question)
            assertNull(reply.draft, question)
        }
        assertNull(assistant.answer("해지 후 재청구 문의 초안").draft)
        assertEquals(AssistantLink.Records, assistant.answer("재청구 문의 문구").link)
        assertNull(assistant.answer("중복 결제 환불해줘").link)
    }

    @Test fun emptyAndFilteredResultsDoNotAssertAbsenceOfActualCharges() {
        for (question in listOf("유튜브 중복 결제", "오늘 재청구된 구독 있어?", "가격 인상된 구독 있어?")) {
            val reply = assistant.answer(question)
            assertEquals("해당하는 감지 내역이 없어요", reply.title, question)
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

    @Test fun duplicateInquiryNeverUsesAnUnrelatedCancellationDraft() {
        val charged = FollowUp("r", "chatgpt", BillingChannel.WEB, today - 7, today, true)
            .recordResult(Outcome.CHARGED, today)
        val youtube = duplicate.copy(payment = duplicate.payment.copy(merchantId = "youtube", amount = 18_000))
        val live = Assistant(listOf(charged), today, charges, demo = false, signals = listOf(youtube, recharge))
        for (question in listOf("중복 결제 문의 문구", "유튜브 이중 결제 문의 문구를 만들어줘")) {
            val answer = live.answer(question)
            assertEquals(AssistantLink.SignalDetail(youtube.id, "YouTube Premium", SignalKind.DUPLICATE), answer.link, question)
            assertTrue(answer.detail.contains("18,000원"))
            assertFalse(answer.detail.contains("ChatGPT"))
            assertNull(answer.draft)
        }
        for (question in listOf("쿠팡 중복 결제 있어?", "쿠팡 재결제 문의 문구 써줘", "결제 문의 문구", "해지 후 재청구와 중복 결제")) {
            val answer = live.answer(question)
            assertNull(answer.draft, question)
            assertNull(answer.link, question)
            assertFalse(answer.detail.contains("18,000원"), question)
            assertFalse(answer.detail.contains("ChatGPT"), question)
        }
        assertTrue(live.answer("재결제 문의 문구 써줘").draft.orEmpty().contains("ChatGPT"))
        assertNull(Assistant(listOf(charged), today, null).answer("중복 결제 문의 문구").draft)
        assertNull(Assistant(listOf(charged), today, charges).answer("중복 결제 문의 문구").draft)
    }

    @Test fun failureLoadingPausedAndMissingPermissionDoNotImplySuccessfulSearch() {
        val question = "중복 결제 있어?"
        fun ask(access: DetectionAccess, visible: List<Signal> = emptyList()) =
            Assistant(emptyList(), today, charges, demo = false, signals = visible, access = access).answer(question)
        val failed = ask(DetectionAccess.FAILED)
        assertEquals(AssistantLink.RetryDetection, failed.link)
        assertTrue(failed.title.contains("열지 못했어요"))
        assertEquals(failed, ask(DetectionAccess.FAILED, signals))
        val loading = ask(DetectionAccess.LOADING)
        assertTrue(loading.title.contains("불러오고"))
        assertTrue(loading.usesDetection)
        val permission = ask(DetectionAccess.PERMISSION)
        assertEquals(AssistantLink.DetectionSettings, permission.link)
        assertTrue(permission.title.contains("권한"))
        val paused = ask(DetectionAccess.PAUSED)
        assertEquals(AssistantLink.DetectionSettings, paused.link)
        assertTrue(paused.title.contains("꺼져"))
        for (reply in listOf(failed, loading, permission, paused)) {
            assertFalse(reply.detail.contains("살펴봤어요"))
            assertFalse(reply.title.contains("내역이 없어요"))
        }
        val retained = ask(DetectionAccess.PERMISSION, signals)
        assertTrue(retained.detail.contains("이전에 저장한 알림"))
        assertEquals(AssistantLink.SignalDetail(duplicate.id, "넷플릭스", duplicate.kind), retained.link)
    }

    @Test fun hiddenAndVisibleResultsAreFilteredByTheSameServiceAndDate() {
        val previous = duplicate.copy(payment = duplicate.payment.copy(id = "previous", day = today - 31))
        val live = Assistant(emptyList(), today, charges, demo = false,
            signals = listOf(previous, recharge), hiddenSignals = listOf(duplicate))
        val hidden = live.answer("이번 달 넷플릭스 중복 결제 있어?")
        assertEquals(AssistantLink.RestoreDetection, hidden.link)
        assertFalse(hidden.detail.contains("17,000원"))
        val visible = live.answer("지난달 넷플릭스 중복 결제 있어?")
        assertEquals(AssistantLink.SignalDetail(previous.id, "넷플릭스", previous.kind), visible.link)
        assertTrue(visible.detail.contains("2026년 11월 19일"))
        val absent = live.answer("유튜브 중복 결제")
        assertEquals(AssistantLink.Insights, absent.link)
        assertFalse(absent.detail.contains("숨"))
    }

    @Test fun stoppedDetectionStillOffersSavingsFromTheSameManualSchedule() {
        for (access in listOf(DetectionAccess.PERMISSION, DetectionAccess.PAUSED)) {
            val live = Assistant(emptyList(), today, charges, demo = false, access = access)
            val advice = live.answer("지출을 줄이려면?")
            assertTrue(advice.detail.contains(savingsAdvice(emptyList(), charges)))
            assertTrue(advice.detail.contains("직접 등록한 일정만"))
            assertTrue(advice.usesDetection)
            assertEquals(AssistantLink.Subscriptions, advice.link)
            assertEquals(AssistantLink.DetectionSettings, live.answer("중복 결제 있어?").link)
            val missing = live.answer("넷플릭스 절약 방법")
            assertFalse(missing.detail.contains("Claude"))
            assertEquals(AssistantLink.DetectionSettings, missing.link)
        }
    }

    @Test fun detectionDemoIncludesRecurringPriceIncreasesWithoutCountingUnrelatedSignals() {
        val single = increase.copy(payment = increase.payment.copy(id = "e", merchantId = "power"), count = 1)
        val demo = Assistant(emptyList(), today, charges, demo = true, signals = signals + single)
        val detection = demo.answer("정기결제 감지 내역 보여줘")
        assertEquals("정기결제로 보이는 결제 2건", detection.title)
        assertTrue(detection.detail.contains("통신비 · 32,000원 → 35,000원"))
        assertTrue(detection.detail.contains("YouTube Premium · 14,900원 · 알림 3회"))
        assertFalse(detection.detail.contains("전기요금"))
        assertEquals(AssistantLink.Insights, detection.link)
        assertEquals(AssistantLink.SignalDetail(recharge.id, "ChatGPT", SignalKind.RECHARGE), demo.answer("지출을 줄이려면?").link)
        assertEquals("12월 정기지출 9,000원", demo.answer("이번 달 정기지출 얼마야?").title)
    }
}
