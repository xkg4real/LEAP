package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentChannel
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    private val manual = Assistant(listOf(charged), today, samples, demo = false)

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

    @Test fun manualAssistantUsesUpcomingReviewsWhenNoExpenseMatches() {
        val empty = Assistant(listOf(charged, later), today, emptyList(), demo = false)
        val next = empty.answer("다음 결제는 언제야?")
        assertEquals(AssistantLink.Review(later.id), next.link)
        assertTrue(next.title.contains("확인 일정"))
        assertFalse(next.detail.contains("ChatGPT"))
        assertEquals("12월 고정비 예정 69,000원", manual.answer("이번 달 고정비 얼마야?").title)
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
            assertNull(reply.draft, record.outcome.name)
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
            assertNull(reply.link, question)
            assertNull(reply.draft, question)
            assertEquals("그 질문은 답하기 어려워요", reply.title, question)
        }
    }

    @Test fun manualTotalsCoverTheWholeMonthAndIncludeTodayInUpcoming() {
        val total = manual.answer("이번 달 정기지출 얼마야?")
        assertEquals("12월 정기지출 예정 96,000원", total.title)
        assertTrue(total.detail.contains("구독료 27,000원 · 고정비 69,000원"))
        assertTrue(total.detail.contains("오늘부터 말일까지 예정 54,000원"))
        assertEquals(AssistantLink.Monthly, total.link)
        val next = manual.answer("다음 결제는 언제야?")
        assertEquals("12월 남은 결제 예정 54,000원", next.title)
        assertEquals("오늘부터 말일까지\n20일  보험료 · 15,000원\n22일  전기요금 · 30,000원\n25일  Claude · 9,000원", next.detail)
        assertEquals("12월 구독료 예정 9,000원", manual.answer("클로드 구독료는 얼마야?").title)
    }

    @Test fun manualScheduleDoesNotInferDebitsOrUsageFromDates() {
        val paid = manual.answer("이미 낸 돈은?")
        assertEquals("실제 결제 여부는 알 수 없어요", paid.title)
        assertTrue(paid.detail.contains("명세서"))
        assertFalse(paid.detail.any { it.isDigit() })
        val ended = manual.answer("유튜브 다음 결제는 언제야?")
        assertEquals("이번 달에 남은 결제 일정이 없어요", ended.title)
        assertFalse(ended.detail.contains("결제 완료"))
        val savings = manual.answer("구독료 절약하려면 어떻게 해?")
        assertEquals(AssistantLink.Subscriptions, savings.link)
        assertFalse(savings.title.contains("사용 빈도"))
        assertFalse(savings.detail.contains("보험료"))
    }

    @Test fun manualBillsIgnorePreviousValuesAndNeverSubstituteOtherBills() {
        val fixed = manual.answer("고정비가 왜 늘었어?")
        assertEquals("12월 고정비 예정 69,000원", fixed.title)
        assertTrue(fixed.detail.contains("변동 금액은 알 수 없어요"))
        assertFalse(fixed.detail.contains("→"))
        val insurance = manual.answer("보험료 얼마야?")
        assertEquals("12월 보험료 예정 15,000원", insurance.title)
        assertFalse(insurance.detail.contains("전기요금"))
        val missing = Assistant(emptyList(), today, samples.filterNot { it.id == "insurance" }, demo = false)
            .answer("보험료 얼마야?")
        assertEquals(AssistantLink.Fixed, missing.link)
        assertTrue(missing.detail.contains("고정비 → 정기지출 추가"))
    }

    @Test fun manualEmptyScheduleOffersRegistrationWithoutHidingInquiries() {
        val empty = Assistant(listOf(charged), today, emptyList(), demo = false)
        val reply = empty.answer("이번 달 정기지출 얼마야?")
        assertEquals("등록한 정기지출이 없어요", reply.title)
        assertTrue(reply.detail.contains("정기지출 추가"))
        assertEquals(AssistantLink.AddExpense, reply.link)
        assertEquals(AssistantLink.AddExpense, empty.answer("고정비").link)
        assertEquals(manual.answer("재결제 문의 문구 써줘").draft, empty.answer("재결제 문의 문구 써줘").draft)
        assertTrue(empty.answer("재결제 문의 문구 써줘").draft.orEmpty().contains("ChatGPT"))
        assertFalse(empty.answer("안녕").detail.contains("예시"))
    }

    @Test fun savingsWithoutAnyRecordOffersRegistrationInsteadOfADetectionWarning() {
        for (access in DetectionAccess.entries - DetectionAccess.FAILED - DetectionAccess.LOADING - DetectionAccess.NONE) {
            val reply = Assistant(emptyList(), today, emptyList(), demo = false, access = access).answer("지출을 줄이려면?")
            assertEquals("아직 살펴볼 지출이 없어요", reply.title)
            assertTrue(reply.detail.contains("결제 자동 감지"))
            assertEquals(AssistantLink.AddExpense, reply.link)
        }
    }

    @Test fun deviceSelfCheckAndReceiptQueriesAreLocalAndScoped() {
        assertTrue(localAssistantCheck())
        val receipts = listOf(
            Payment("a", "tving", 9900, today, 102, channel = PaymentChannel.PLAY),
            Payment("b", "netflix", 13000, today - 30, 101, cancelled = true),
        )
        val engine = Assistant(emptyList(), today, emptyList(), demo = false, receipts = receipts)
        val reply = engine.respond("최근 어디서 결제했어?", null).reply
        assertEquals(AssistantLink.Insights, reply.link)
        assertTrue(reply.detail.contains("티빙 · 9,900원 승인 · Google Play"))
        assertTrue(reply.detail.contains("넷플릭스 · 13,000원 취소"))
        assertFalse(engine.answer("이번 달 결제 내역").detail.contains("넷플릭스"))
        assertFalse(engine.answer("티빙 결제 경로 알려줘").detail.contains("넷플릭스"))
        assertFalse(engine.answer("모르는상점 결제처 알려줘").detail.contains("9,900"))
        val bank = Assistant(emptyList(), today, null, scope = AssistantScope.BANK, receipts = receipts)
        assertFalse(bank.answer("최근 어디서 결제했어?").detail.contains("9,900"))
    }

    @Test fun onlySupportedScopesCanReturnAmounts() {
        val charges = listOf(
            SampleCharge("netflix", "넷플릭스", 13_500, 23, false, 13_500),
            SampleCharge("claude", "Claude", 9_000, 25, false, 9_000),
        )
        val live = Assistant(listOf(charged), today, charges, demo = false)
        assertEquals("12월 정기지출 예정 22,500원", live.answer("이번 달 정기지출 합계").title)
        assertEquals("12월 구독료 예정 22,500원", live.answer("전체 구독료 합계").title)
        assertEquals("12월 구독료 예정 13,500원", live.answer("넷플릭스 구독료 얼마야?").title)
        assertTrue(live.answer("유튜브 구독료 얼마야?").title.contains("등록한 YouTube Premium 일정이 없어요"))
        for (question in listOf(
            "가상상점 구독료 얼마야?", "넷플릭스랑 티빙 구독료 얼마야?", "Disney Store 구독료 얼마야?", "구독료 얼마야 쿠팡",
            "다음 달 정기지출 얼마야?", "오늘 구독료 얼마야?", "10월 구독료 얼마야?",
            "지난달 재청구 문의 문구", "이번 달과 지난달 정기지출 합계", "통신비랑 전기요금 얼마야?",
        )) {
            val result = live.answer(question)
            assertNull(result.link, question)
            assertNull(result.draft, question)
            assertFalse((result.title + result.detail).any { it.isDigit() }, question)
        }
        assertTrue(live.answer("가상상점 구독료 얼마야?").title.contains("대상"))
        assertTrue(live.answer("티빙 구독료 얼마야?").title.contains("등록한 티빙 일정이 없어요"))
        val more = Assistant(emptyList(), today, charges + SampleCharge("disney", "디즈니+", 9900, 2, false, 9900), demo = false)
        assertEquals("12월 구독료 예정 9,900원", more.answer("Disney+ 구독료 얼마야?").title)
        // 지난달 금액은 저장한 결제 알림에서만 답한다. 등록한 이번 달 금액으로 대신하지 않는다.
        for (question in listOf("지난달 정기지출 합계", "11월 구독료 얼마야?")) {
            val result = live.answer(question)
            assertEquals("지난달 결제 알림이 없어요", result.title, question)
            assertFalse((result.title + result.detail).any { it.isDigit() }, question)
        }
        assertTrue(live.answer("다음 달 정기지출 얼마야?").title.contains("기간"))
        val missing = Assistant(emptyList(), today, samples.filterNot { it.id == "insurance" })
        assertFalse(missing.answer("보험료 얼마야?").detail.contains("전기요금"))
    }

    @Test fun manualEditInstructionsOnlyOpenExistingScreens() {
        assertEquals(AssistantLink.Fixed, manual.answer("고정비 금액 수정 방법 알려줘").link)
        assertEquals(AssistantLink.Subscriptions, manual.answer("클로드 결제일 어떻게 바꿔?").link)
        assertNull(manual.answer("클로드 결제일 바꿔줘").link)
        assertNull(manual.answer("고정비 수정해 줘").link)
        assertNull(manual.answer("수정 방법").link)
        assertNull(manual.answer("정기지출 대신 결제해줘").link)
        assertNull(manual.answer("계좌번호 변경 방법").link)
        assertEquals(AssistantLink.Guide("chatgpt"), manual.answer("챗GPT 해지 방법 알려줘").link)
    }

    @Test fun oneNamedItemIsReadByTheWordThatDecidesTheMeaning() {
        val items = listOf(SampleCharge("disney", "디즈니+", 9_900, 25, false, 9_900), SampleCharge("mobile", "통신비", 42_000, 26, true, 42_000))
        fun ask(text: String) = Assistant(emptyList(), LocalDate.of(2026, 12, 20).toEpochDay(), items, demo = false).respond(text, null).reply
        for (text in listOf("디즈니플러스 요금 알려줘", "디즈니플러스 가격이 얼마야", "디즈니플러스 한 달에 얼마야", "디즈니플러스 요금 얼마야?")) {
            assertEquals("12월 구독료 예정 9,900원", ask(text).title, text)
        }
        for (text in listOf("통신비 요금 얼마야", "통신비 한 달에 얼마야")) assertEquals("12월 통신비 예정 42,000원", ask(text).title, text)
        for (text in listOf("통신비 줄이려면 어떻게 해야 해", "통신비 절약하고 싶어", "통신비 낮추는 방법")) {
            val reply = ask(text)
            assertEquals("예정 금액이 큰 항목부터 살펴보세요", reply.title, text)
            assertTrue(reply.detail.contains("통신비 월 42,000원") && !reply.detail.contains("디즈니"), text)
        }
        for (text in listOf("통신비 결제일 알려줘", "통신비 언제 내야 해", "디즈니플러스 결제일 언제야")) assertTrue(ask(text).title.startsWith("12월 남은 결제 예정"), text)
        for (text in listOf("디즈니플러스 결제됐어", "통신비 이미 나갔어", "통신비 벌써 냈나")) assertEquals("실제 결제 여부는 알 수 없어요", ask(text).title, text)
        assertEquals("디즈니+ 해지 방법", ask("디즈니플러스 어떻게 끊어").title)
        // 모르는 낱말이 섞이면 아는 낱말만 보고 답하지 않는다.
        for (text in listOf("디즈니플러스 4인 요금 얼마야", "통신비 지원금 얼마야", "디즈니플러스 주가 얼마야")) assertFalse(ask(text).title.contains("원"), text)
    }
}
