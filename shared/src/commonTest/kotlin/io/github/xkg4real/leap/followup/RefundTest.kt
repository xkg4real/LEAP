package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.Contract
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentChannel
import io.github.xkg4real.leap.automation.PaymentParser
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefundTest {
    private val today = LocalDate.of(2028, 2, 28).toEpochDay()
    private val pending = FollowUp("review", "watcha", BillingChannel.WEB, today - 9, today - 1, true)
    private val charged = pending.recordResult(Outcome.CHARGED, today, 1_000L)
    private val waiting = charged.expectRefund(10_000, Currency.KRW, today + 1, today, 2_000L)
    private val part = Payment("private-id", "watcha", 3_000L, today, 3_000L,
        cancelled = true, partial = true, source = "카드 앱")
    private val rest = part.copy(id = "another", day = today + 1, atMillis = 6_000L, amount = 7_000)
    private val full = rest.copy(amount = 10_000L, partial = false)
    private val contract = Contract("my-account", "watcha", 10_000, 28)

    private fun FollowUp.evidence(
        vararg receipts: Payment, records: List<FollowUp> = listOf(this), contracts: List<Contract> = listOf(contract),
        sources: Set<String> = setOf("카드 앱"), hidden: Set<String> = emptySet(),
    ) = refundEvidence(receipts.toList(), records, contracts, sources, hidden, today + 1, 7_000L)

    private fun book(record: FollowUp) = Ledger(listOf(record), emptyList())

    @Test fun completedPartialCancellationIsEvidenceButAPromiseIsNotAReceipt() {
        val raw = RawNotification(platform = Platform.ANDROID, sourceApp = "example.card",
            postedAtEpochMillis = 3_000L, key = "synthetic", text = "넷플릭스 3,500원 부분취소")
        assertNull(PaymentParser.parse(raw.copy(text = "넷플릭스 3,500원 부분취소 예정"), "future", today))
        val parsed = requireNotNull(PaymentParser.parse(raw, "done", today)).copy(source = "카드 앱")
        val record = waiting.copy(serviceId = "netflix")
        val result = requireNotNull(record.evidence(parsed))
        assertEquals(3_500L, result.total)
        val partial = record.confirmRefund(3_500L, today, 4_000L)
        assertEquals("넷플릭스 · 환불 누계 확인", recordEvent(record, partial))
        assertEquals("넷플릭스 · 환불 확인 완료", recordEvent(partial, partial.confirmRefund(10_000L, today, 5_000L)))
    }

    @Test fun onePromiseMovesTheConsentedReminderUntilExplicitFullConfirmation() {
        fun events(item: FollowUp) = book(item).reminderEvents(LocalDate.ofEpochDay(today))
        assertEquals(today + 1, events(waiting).single().day)
        assertEquals(waiting.id, events(waiting).single().target)
        assertTrue(events(waiting.copy(remind = false)).isEmpty())
        assertTrue(events(waiting.copy(inquiryDueDay = null)).isEmpty())
        assertEquals(today, events(charged.expectRefund(1, Currency.KRW, today, today, 2_000)).single().day)
        val evidence = requireNotNull(waiting.evidence(full))
        assertEquals(10_000L, evidence.suggestedTotal(requireNotNull(waiting.refund)))
        assertEquals(Outcome.CHARGED, waiting.outcome)
        assertNull(waiting.reviewed(Outcome.RESOLVED, today, 6_000L))
        val resolved = waiting.confirmRefund(10_000L, today + 1, 8_000L)
        assertEquals(Outcome.RESOLVED, resolved.outcome)
        assertEquals(0L, resolved.refund?.remaining)
        assertTrue(events(resolved).isEmpty())
        assertNull(resolved.evidence(full))
        assertFailsWith<IllegalArgumentException> { resolved.confirmRefund(10_000, today + 2, 9_000L) }
        assertNull(resolved.recordResult(Outcome.WAITING, today + 1).refund)
        assertNull(resolved.recordResult(Outcome.CHARGED, today + 2).refund)
    }

    @Test fun compareCumulativeAmountsWithoutCountingTheFirstNotificationTwice() {
        val first = requireNotNull(waiting.evidence(part, part))
        assertEquals(1, first.count)
        assertEquals(3_000L, first.total)
        val partial = waiting.confirmRefund(requireNotNull(first.total), today, 4_000L)
        assertEquals(7_000L, partial.refund?.remaining)
        assertEquals(Outcome.CHARGED, partial.outcome)
        assertEquals(today + 1, partial.inquiryDueDay)
        assertEquals(today + 4, partial.recheckInquiry(today + 1).inquiryDueDay)
        assertNull(partial.evidence(part))
        assertFailsWith<IllegalArgumentException> { partial.confirmRefund(3_000, today, 5_000L) }
        assertFailsWith<IllegalArgumentException> { partial.confirmRefund(2_000, today, 5_000L) }
        assertFailsWith<IllegalArgumentException> { partial.confirmRefund(10_001, today, 5_000L) }
        val both = requireNotNull(partial.evidence(rest, part, part))
        assertEquals(10_000L, both.total)
        assertEquals(today + 1, both.latestDay)
        assertEquals(2, both.count)
        assertEquals(Outcome.RESOLVED, partial.confirmRefund(requireNotNull(both.total), today + 1, 7_000L).outcome)
        // 이전 누계를 증명하는 알림이 삭제됐어도 명세서를 보고 누계로 입력할 수 있다.
        assertNull(requireNotNull(partial.evidence(rest)).total)
        assertEquals(Outcome.RESOLVED, partial.confirmRefund(10_000, today + 1, 7_000L).outcome)
    }

    @Test fun conflictingNotificationsAreNeverAddedAndOverpaymentRequiresManualReview() {
        val over = requireNotNull(waiting.evidence(full.copy(amount = 11_000)))
        assertEquals(11_000L, over.total)
        assertNull(over.suggestedTotal(requireNotNull(waiting.refund)))
        assertNull(requireNotNull(waiting.evidence(part, full)).total)
        assertNull(requireNotNull(waiting.evidence(part, rest.copy(id = part.id))).total)
        assertNull(requireNotNull(waiting.evidence(part, rest.copy(amount = part.amount))).total)
        assertNull(requireNotNull(waiting.evidence(part, rest.copy(source = "간편 결제"),
            sources = setOf("카드 앱", "간편 결제"))).total)
        val manual = waiting.confirmRefund(3_500L, today, 4_000L)
        assertNull(requireNotNull(manual.evidence(part, rest)).total)
    }

    @Test fun consentTimeCurrencyServiceAndChannelMustAllMatch() {
        assertNull(waiting.evidence(part, sources = emptySet()))
        assertNull(waiting.evidence(part, sources = setOf("다른 앱")))
        assertNull(waiting.evidence(part, hidden = setOf("RECHARGE:private-id:review")))
        assertNull(waiting.evidence(part, records = listOf(charged)))
        assertNull(waiting.evidence(part, records = listOf(waiting, charged.copy(id = "second"))))
        assertNull(waiting.evidence(part, contracts = listOf(contract, contract.copy(id = "second"))))
        assertNull(waiting.evidence(part.copy(source = null)))
        assertNull(waiting.evidence(part.copy(atMillis = 2_000L)))
        assertNull(waiting.evidence(part.copy(atMillis = 7_001L)))
        assertNull(waiting.evidence(part.copy(day = today - 1)))
        assertNull(waiting.evidence(part.copy(day = today + 2)))
        assertNull(waiting.evidence(part.copy(merchantId = "other")))
        assertNull(waiting.evidence(part.copy(channel = PaymentChannel.PLAY)))
        assertNull(waiting.evidence(part.copy(channel = PaymentChannel.APPLE)))
        assertNull(waiting.evidence(part.copy(currency = Currency.USD)))
        assertNull(waiting.evidence(part.copy(cancelled = false, partial = false)))
        val dollar = charged.expectRefund(3_000L, Currency.USD, today, today, 2_000L)
        assertEquals(3_000L, dollar.evidence(part.copy(currency = Currency.USD))?.total)
    }

    @Test fun onlyTheAgreementAndManuallyConfirmedCumulativeAmountSurviveRestart() {
        val partial = waiting.confirmRefund(3_000L, today, 4_000L)
        for (item in listOf(waiting, partial, partial.confirmRefund(10_000L, today + 1, 7_000L))) {
            val raw = LedgerFormat.encode(book(item))
            assertEquals(book(item), LedgerFormat.decode(raw))
            assertFalse("private-id" in raw || "카드 앱" in raw || "another" in raw)
        }
        val raw = LedgerFormat.encode(book(partial))
        assertFailsWith<IllegalArgumentException> { LedgerFormat.decode(raw.replace("\"confirmed\":3000", "\"confirmed\":10001")) }
        assertFalse("refund" in LedgerFormat.encode(book(charged)))
        assertFailsWith<IllegalArgumentException> { pending.expectRefund(1, Currency.KRW, today, today, 2_000L) }
        assertFailsWith<IllegalArgumentException> { charged.expectRefund(0, Currency.KRW, today, today, 2_000L) }
        assertFailsWith<IllegalArgumentException> { charged.expectRefund(1, Currency.KRW, today - 1, today, 2_000L) }
        assertFailsWith<IllegalArgumentException> { charged.expectRefund(1, Currency.KRW, today, today, 999L) }
        assertFailsWith<IllegalArgumentException> { waiting.expectRefund(1, Currency.KRW, today, today, 3_000L) }
        assertFailsWith<IllegalArgumentException> { partial.confirmRefund(4_000L, today, 2_000L) }
        assertFailsWith<IllegalArgumentException> { waiting.copy(outcome = Outcome.RESOLVED, inquiryDueDay = null) }
    }
}
