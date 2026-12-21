package io.github.xkg4real.leap.followup

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FollowUpTest {
    private val record = FollowUp("sample", "chatgpt", BillingChannel.WEB, 10, 20, true)

    @Test
    fun dueDayDoesNotProveCancellation() {
        assertEquals(Stage.UPCOMING, record.stage(19))
        assertEquals(Stage.DUE, record.stage(20))
        assertEquals(Stage.DUE, record.stage(365))
        assertNull(record.checkedDay)
    }

    @Test
    fun noChargeRequiresUserReviewOnOrAfterDueDay() {
        assertFailsWith<IllegalArgumentException> { record.recordResult(Outcome.NO_CHARGE, 19) }
        val result = record.recordResult(Outcome.NO_CHARGE, 20, 1_760_400_000L)
        assertEquals(20L, result.checkedDay)
        assertEquals(1_760_400_000L, result.checkedAtMillis)
        assertEquals(Stage.NO_CHARGE, result.stage(30))
        assertEquals(record, result.recordResult(Outcome.WAITING, 40, 3_456_000_000L))
    }

    @Test
    fun earlyChargeAndSubsequentResolution() {
        val charged = record.recordResult(Outcome.CHARGED, 19)
        assertEquals(Stage.CHARGED, charged.stage(19))
        assertEquals(Stage.RESOLVED, charged.recordResult(Outcome.RESOLVED, 23).stage(24))
        assertFailsWith<IllegalArgumentException> { record.recordResult(Outcome.RESOLVED, 21) }
    }

    @Test
    fun lateChargesCanReopenACheckedRecord() {
        val checked = record.recordResult(Outcome.NO_CHARGE, 21)
        val late = checked.recordResult(Outcome.CHARGED, 25)
        assertEquals(25L, late.checkedDay)
        assertEquals(Stage.CHARGED, late.stage(25))
    }

    @Test
    fun draftContainsOnlyKnownFactsAndRequiresCharge() {
        assertFailsWith<IllegalArgumentException> { record.inquiry { it.toString() } }
        val message = record.recordResult(Outcome.CHARGED, 30).inquiry { "날짜 $it" }
        assertTrue(listOf("날짜 10", "날짜 20", record.service.name).all { it in message })
        assertTrue("sample" !in message && "날짜 30" !in message)
    }

    @Test
    fun bothTemplatesPreserveDatesAndServiceAndAskConditionallyForRefunds() {
        for (service in subscriptionServices) {
            val charged = record.copy(serviceId = service.id).recordResult(Outcome.CHARGED, 30)
            val draft = charged.inquiryDraft { "날짜 $it" }
            val facts = "안녕하세요. 날짜 10에 ${service.name} 구독 해지를 신청했습니다. " +
                "다음 결제 예정일은 날짜 20입니다. 명세서에 추가 결제 내역이 보입니다. "
            assertEquals(facts + "해지 처리 상태와 이번 결제의 이용 기간을 확인해 주세요. " +
                "취소나 환불이 가능하다면 절차도 안내 부탁드립니다.", draft.original)
            assertEquals(facts + "구독 해지 처리 상태와 이번 결제에 해당하는 이용 기간을 확인해 주시겠어요? " +
                "취소 또는 환불이 가능한 경우 절차도 안내해 주시면 감사하겠습니다.", draft.polished)
            val resolved = charged.recordResult(Outcome.RESOLVED, 31)
            assertFailsWith<IllegalArgumentException> { resolved.inquiryDraft { it.toString() } }
        }
    }

    @Test
    fun invalidRecordsCannotBeRestoredAsCompleted() {
        assertFailsWith<IllegalArgumentException> { record.copy(channel = BillingChannel.UNKNOWN) }
        assertFailsWith<IllegalArgumentException> { record.copy(channel = BillingChannel.PARTNER) }
        assertFailsWith<IllegalArgumentException> { record.copy(dueDay = 9) }
        assertFailsWith<IllegalArgumentException> { record.copy(checkedDay = 20) }
        assertFailsWith<IllegalArgumentException> { record.copy(checkedAtMillis = 10) }
        assertFailsWith<IllegalArgumentException> { record.recordResult(Outcome.NO_CHARGE, 20, -1) }
        assertFailsWith<IllegalArgumentException> { record.copy(outcome = Outcome.NO_CHARGE) }
        assertFailsWith<IllegalArgumentException> { record.recordResult(Outcome.CHARGED, 9) }
        assertFailsWith<IllegalArgumentException> { record.copy(serviceId = "missing") }
    }

    @Test
    fun outstandingItemsFirstThenNearestUpcoming() {
        val items = listOf(
            record.recordResult(Outcome.NO_CHARGE, 20),
            record.copy(dueDay = 35), record.copy(dueDay = 26),
            record.recordResult(Outcome.CHARGED, 21), record,
        )
        val sorted = items.forReview(25)
        assertEquals(listOf(Stage.DUE, Stage.CHARGED, Stage.UPCOMING, Stage.UPCOMING, Stage.NO_CHARGE),
            sorted.map { it.stage(25) })
        assertEquals(26L, sorted[2].dueDay)
    }
}
