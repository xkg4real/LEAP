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
        val result = record.recordResult(Outcome.NO_CHARGE, 20)
        assertEquals(20L, result.checkedDay)
        assertEquals(Stage.NO_CHARGE, result.stage(30))
        assertEquals(record, result.recordResult(Outcome.WAITING, 40))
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
    fun invalidRecordsCannotBeRestoredAsCompleted() {
        assertFailsWith<IllegalArgumentException> { record.copy(channel = BillingChannel.UNKNOWN) }
        assertFailsWith<IllegalArgumentException> { record.copy(channel = BillingChannel.PARTNER) }
        assertFailsWith<IllegalArgumentException> { record.copy(dueDay = 9) }
        assertFailsWith<IllegalArgumentException> { record.copy(checkedDay = 20) }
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
