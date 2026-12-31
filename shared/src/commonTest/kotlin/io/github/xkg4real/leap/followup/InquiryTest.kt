package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentChannel
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InquiryTest {
    private val today = LocalDate.of(2027, 1, 31).toEpochDay()
    private val pending = FollowUp("review", "watcha", BillingChannel.WEB, today - 12, today - 1, true)
    private val charged = pending.recordResult(Outcome.CHARGED, today, 4_000_000L)
    private val receipt = Payment("private-id", "watcha", 12_900, today - 2, 1_000_000L, source = "카드 앱")

    @Test fun theScheduleSurvivesRestartButDoesNotMeanAMessageWasSent() {
        val ledger = Ledger(listOf(charged), emptyList())
        val raw = LedgerFormat.encode(ledger)
        assertEquals(ledger, LedgerFormat.decode(raw))
        assertFalse("12,900" in raw || "private-id" in raw || "cs@watcha.com" in raw)
        assertEquals(LocalDate.of(2027, 2, 3).toEpochDay(), charged.inquiryDueDay)
        val stopped = charged.copy(inquiryDueDay = null)
        assertEquals(Outcome.CHARGED, stopped.outcome)
        val old = LedgerFormat.encode(Ledger(listOf(stopped), emptyList()))
        assertFalse("inquiryDueDay" in old)
        assertEquals(stopped, LedgerFormat.decode(old).records.single())
        val later = stopped.recheckInquiry(today + 4)
        assertEquals(today + 7, later.inquiryDueDay)
        assertEquals(charged.checkedAtMillis, later.checkedAtMillis)
        assertNull(later.recordResult(Outcome.RESOLVED, today + 6).inquiryDueDay)
        assertNull(charged.recordResult(Outcome.WAITING, today).inquiryDueDay)
        assertNull(charged.recordResult(Outcome.NO_CHARGE, today).inquiryDueDay)
        assertFailsWith<IllegalArgumentException> { charged.copy(inquiryDueDay = today) }
        assertFailsWith<IllegalArgumentException> { pending.copy(inquiryDueDay = today + 1) }
        assertFailsWith<IllegalArgumentException> { pending.recheckInquiry(today) }
    }

    @Test fun emailIsOnlyForDirectBillingAfterConfirmation() {
        assertEquals("cs@watcha.com", charged.inquiryEmail)
        assertNull(pending.inquiryEmail)
        assertNull(charged.copy(channel = BillingChannel.GOOGLE_PLAY).inquiryEmail)
        assertNull(charged.copy(channel = BillingChannel.APPLE).inquiryEmail)
        assertNull(charged.copy(serviceId = "netflix").inquiryEmail)
        assertNull(charged.recordResult(Outcome.RESOLVED, today).inquiryEmail)
    }

    private fun candidate(
        vararg receipts: Payment, hidden: Set<String> = emptySet(), sources: Set<String> = setOf("카드 앱"),
        records: List<FollowUp> = listOf(charged),
    ) = charged.inquiryCandidate(receipts.toList(), records, emptyList(), sources, hidden, today)

    @Test fun aCandidateDoesNotEnterTheDraftUntilMatchedByThePerson() {
        assertEquals(receipt, candidate(receipt))
        assertFalse("12,900원" in charged.inquiry(::fullDate))
        val text = charged.inquiryWith(receipt, ::fullDate)
        assertTrue("2027년 1월 29일" in text && "12,900원" in text)
        assertFalse("카드 앱" in text || receipt.id in text)
        assertTrue("USD 129.00" in charged.inquiryWith(receipt.copy(currency = Currency.USD), ::fullDate))
        assertFailsWith<IllegalArgumentException> { charged.inquiryWith(receipt.copy(merchantId = "other"), ::fullDate) }
        assertFailsWith<IllegalArgumentException> { pending.inquiryWith(receipt, ::fullDate) }
    }

    @Test fun uncertainOrRevokedReceiptsAreNotSuggested() {
        assertNull(candidate(receipt, hidden = setOf("RECHARGE:private-id:review")))
        assertNull(candidate(receipt, sources = emptySet()))
        assertNull(candidate(receipt, sources = setOf("다른 앱")))
        assertNull(candidate(receipt, records = listOf(pending)))
        assertNull(candidate(receipt.copy(channel = PaymentChannel.PLAY)))
        assertNull(candidate(receipt.copy(channel = PaymentChannel.APPLE)))
        assertNull(candidate(receipt.copy(atMillis = 4_000_001L)))
        assertNull(candidate(receipt.copy(day = today - 10)))
        assertNull(candidate(receipt, receipt.copy(id = "second", amount = 10_000, atMillis = 2_000_000L)))
        val cancelled = receipt.copy(id = "cancelled", cancelled = true, atMillis = 2_000_000L)
        assertNull(candidate(receipt, cancelled))
        assertNull(candidate(receipt, cancelled.copy(partial = true, amount = 100)))
    }
}
