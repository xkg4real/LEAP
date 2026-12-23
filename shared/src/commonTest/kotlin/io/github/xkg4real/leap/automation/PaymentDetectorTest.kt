package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PaymentDetectorTest {
    private val january31 = 20_119L // 2025-01-31
    private val request = FollowUp("review", "chatgpt", BillingChannel.WEB, january31 + 15, january31 + 30, true)

    private fun pay(
        id: String, day: Int, amount: Int = 12_000, merchant: String = "chatgpt", minute: Int = 0,
    ): Payment {
        val date = january31 + day
        return Payment(id, merchant, amount, date, date * 86_400_000L + minute * 60_000L)
    }

    private fun detect(vararg items: Payment, today: Int = 30, records: List<FollowUp> = emptyList()) =
        PaymentDetector.detect(items.toList(), records, january31 + today)

    @Test
    fun january31February28AndMarch31FormOneSeriesIncludingTheLatestIncrease() {
        val jan = pay("jan", 0)
        val feb = pay("feb", 28)
        val mar = pay("mar", 59, 15_000)
        assertEquals(Signal(SignalKind.RECURRING, feb, count = 2), detect(feb, jan).single())
        assertEquals(Signal(SignalKind.INCREASE, mar, 12_000, 3, earlierMillis = feb.atMillis),
            detect(feb, mar, jan, today = 59).single())
        val reduced = mar.copy(amount = 11_000)
        assertEquals(Signal(SignalKind.RECURRING, reduced, count = 3), detect(jan, feb, reduced, today = 59).single())
    }

    @Test
    fun usageAndExchangeRatesAreNotReportedAsPriceIncreases() {
        fun rise(merchant: String, before: Int, after: Int) =
            detect(pay("a", 0, before, merchant), pay("b", 30, after, merchant)).single()
        assertEquals(SignalKind.RECURRING, rise("power", 41_000, 82_000).kind)
        assertEquals(SignalKind.RECURRING, rise("chatgpt", 29_980, 30_410).kind)
        // 정확히 5%까지는 정기결제로 보고, 넘으면 인상 후보로 올린다.
        assertEquals(SignalKind.RECURRING, rise("netflix", 10_000, 10_500).kind)
        assertEquals(SignalKind.INCREASE, rise("netflix", 10_000, 10_501).kind)
        assertEquals(SignalKind.INCREASE, rise("mobile", 50_000, 60_000).kind)
        val small = rise("chatgpt", 29_980, 30_410)
        assertEquals(29_980, small.previousAmount)
        assertEquals(SignalKind.INCREASE, rise("insurance", 90_000_000, 100_000_000).kind)
    }

    @Test
    fun onlyConsecutiveMonthlyIntervalsQualify() {
        val first = pay("a", 0)
        for (gap in listOf(26, 27, 34, 35)) {
            val signals = detect(first, pay("b", gap), today = gap)
            assertEquals(gap in 27..34, signals.isNotEmpty(), "gap = $gap")
        }
        assertTrue(detect(first, pay("intervening", 15), pay("b", 30, 20_000)).isEmpty())
        assertTrue(detect(first, pay("b", 28), pay("c", 30)).isEmpty())
    }

    @Test
    fun historyAndCandidateWindowsIncludeTodayAndExcludeFutureCharges() {
        val history = arrayOf(pay("a", 0), pay("b", 28), pay("c", 59), pay("future", 99))
        assertEquals(3, detect(*history, today = 89).single().count)
        assertEquals(2, detect(*history, today = 90).single().count)
        assertEquals(2, detect(*history, today = 92).single().count)
        assertTrue(detect(*history, today = 93).isEmpty())
    }

    @Test
    fun ignoreInvalidReceiptsAndKeepMerchantGroupsSeparate() {
        val first = pay("a", 0)
        for (id in listOf("chatgpt", "claude", "youtube", "netflix", "spotify", "mobile", "power", "insurance")) {
            val latest = pay("b", 30, merchant = id)
            assertEquals(id, detect(first.copy(merchantId = id), latest).single().merchantId)
        }
        assertTrue(detect(
            first, pay("b", 30, merchant = "power"), pay(" ", 30), pay("c", 30, 0), pay("d", 30, -1),
            pay("e", 30, 100_000_001), pay("f", 0, merchant = "unknown"), pay("g", 30, merchant = "unknown"),
        ).isEmpty())
    }

    @Test
    fun replayAndMirroredNotificationsCannotCreateOrRenameCharges() {
        val first = pay("a", 0)
        val latest = pay("b", 30)
        assertTrue(detect(first, pay("a", 30)).isEmpty())
        val mirrored = detect(pay("c", 30, minute = 2), latest, first, pay("d", 30, minute = 3), latest)
        assertEquals(detect(first, latest), mirrored)
        assertEquals("RECURRING:b:", mirrored.single().id)
    }

    @Test
    fun duplicateNeedsSameMerchantAndAmountAfterTwoMinutesAndWithin24Hours() {
        val first = pay("a", 29)
        val next = pay("b", 30)
        assertTrue(detect(first, next.copy(amount = 12_001)).isEmpty())
        assertTrue(detect(first, next.copy(merchantId = "netflix")).isEmpty())
        assertTrue(detect(first, next.copy(atMillis = next.atMillis + 1)).isEmpty())
        assertEquals(Signal(SignalKind.DUPLICATE, next, count = 2, earlierMillis = first.atMillis), detect(first, next).single())
        assertTrue(detect(first, pay("c", 29, minute = 2)).isEmpty())
        val later = first.copy(id = "later", atMillis = first.atMillis + 120_001)
        assertEquals(later, detect(first, later).single().payment)
        assertEquals(1, detect(first, next, today = 43).size)
        assertTrue(detect(first, next, today = 44).isEmpty())
    }

    @Test
    fun fullReversalRemovesOnlyOneMatchingPriorApprovalAndMirroredReversalDoesNotRemoveTwo() {
        val first = pay("a", 0)
        val second = pay("b", 30)
        val extra = pay("extra", 30, minute = 10)
        val void = pay("void", 30, minute = 11).copy(cancelled = true)
        val mirror = pay("mirror", 30, minute = 12).copy(cancelled = true)
        assertEquals(detect(first, second), detect(extra, void, second, mirror, first))
        assertEquals(detect(first, second), detect(first, second, void.copy(amount = 500)))
        assertTrue(detect(first, second, void, records = listOf(request)).isEmpty())
        val thirdVoided = pay("third-void", 60, minute = 1).copy(cancelled = true)
        assertTrue(detect(first, second, pay("c", 60), thirdVoided, today = 60).isEmpty())
    }

    @Test
    fun interveningReversalBreaksTheMirrorWindowOnlyForTheMatchingAmount() {
        val first = pay("first", 30)
        val cancelled = first.copy(id = "cancel", atMillis = first.atMillis + 30_000, cancelled = true)
        for (seconds in listOf(90, 120, 121)) {
            val next = first.copy(id = "next", atMillis = first.atMillis + seconds * 1000L)
            val review = listOf(request)
            val retry = detect(next, cancelled, first, records = review)
            assertEquals(Signal(SignalKind.RECHARGE, next, reviewId = request.id), retry.single())
            val cancelAgain = cancelled.copy(id = "cancel-again", atMillis = next.atMillis + 1)
            assertTrue(detect(first, cancelled, next, cancelAgain, records = review).isEmpty())

            val mirror = detect(first, next, records = review).single()
            assertEquals(if (seconds <= 120) first else next, mirror.payment)
            assertEquals(listOf(mirror), detect(first, cancelled.copy(amount = 1), next, records = review))
            val duplicates = detect(first, next)
            if (seconds <= 120) assertTrue(duplicates.isEmpty())
            else assertEquals(SignalKind.DUPLICATE, duplicates.single().kind)
        }
    }

    @Test
    fun waitingReviewRequiresApprovalAfterApplicationAndNearTheDueDate() {
        for (offset in listOf(27, 28, 30, 37, 38)) {
            val charge = pay("a", offset)
            val signals = detect(charge, today = offset, records = listOf(request))
            assertEquals(offset in 28..37, signals.isNotEmpty(), "day = $offset")
        }
        val due = pay("due", 30)
        val sameDay = request.copy(requestedDay = due.day)
        assertTrue(detect(due, records = listOf(sameDay)).isEmpty())
        assertTrue(detect(due.copy(merchantId = "claude"), records = listOf(request)).isEmpty())
        assertTrue(detect(due, records = listOf(request.recordResult(Outcome.NO_CHARGE, due.day))).isEmpty())
        assertTrue(detect(due, records = listOf(request.recordResult(Outcome.CHARGED, due.day))).isEmpty())
        assertTrue(detect(due, records = listOf(request), today = 44).isEmpty())
        val farther = request.copy(id = "other", dueDay = due.day + 1)
        val actual = detect(pay("before", 0), due, records = listOf(farther, request), today = 43)
        assertEquals(Signal(SignalKind.RECHARGE, due, reviewId = request.id), actual.single())
        assertEquals(Outcome.WAITING, request.outcome)
    }

    @Test
    fun lateApprovalReopensOnlyTheCandidateThroughDaySevenAndAFullReversalClearsIt() {
        val checked = request.recordResult(Outcome.NO_CHARGE, request.dueDay, pay("morning", 30, minute = 540).atMillis)
        for (offset in listOf(1, 7, 8)) {
            val charge = pay("late", 30 + offset, 29_000)
            val signals = detect(charge, today = 30 + offset, records = listOf(checked))
            if (offset <= 7) assertEquals(Signal(SignalKind.RECHARGE, charge, reviewId = checked.id), signals.single())
            else assertTrue(signals.isEmpty())
            val reversal = charge.copy(id = "void", atMillis = charge.atMillis + 30_000, cancelled = true)
            assertTrue(detect(charge, reversal, today = 30 + offset, records = listOf(checked)).isEmpty())
        }
        assertEquals(Outcome.NO_CHARGE, checked.outcome)
        assertEquals(request.dueDay, checked.checkedDay)
    }

    @Test
    fun onlyApprovalsStrictlyAfterExplicitReviewQualifyAndRecheckingRetiresTheSignal() {
        val morning = pay("morning", 30, minute = 540)
        val later = morning.copy(id = "late", atMillis = morning.atMillis + 1)
        val checked = request.recordResult(Outcome.NO_CHARGE, morning.day, morning.atMillis)
        val legacy = checked.copy(checkedAtMillis = null)
        val rechecked = checked.recordResult(Outcome.NO_CHARGE, later.day, later.atMillis + 1)
        val charged = checked.recordResult(Outcome.CHARGED, later.day, later.atMillis + 1)
        val resolved = charged.recordResult(Outcome.RESOLVED, later.day)
        assertTrue(detect(morning.copy(atMillis = morning.atMillis - 1), records = listOf(checked)).isEmpty())
        assertTrue(detect(morning, records = listOf(checked)).isEmpty())
        assertEquals(later, detect(later, records = listOf(checked)).single().payment)
        assertTrue(detect(later, records = listOf(legacy, rechecked)).isEmpty())
        val tomorrow = pay("tomorrow", 31)
        assertEquals(tomorrow, detect(tomorrow, today = 31, records = listOf(legacy)).single().payment)
        assertTrue(detect(tomorrow, today = 31, records = listOf(charged, resolved)).isEmpty())
    }

    @Test
    fun priorityAndRecencyAreDeterministicAcrossShuffledInputs() {
        val receipts = arrayOf(
            pay("a", 0, merchant = "spotify"), pay("b", 29, merchant = "spotify"),
            pay("c", 0, merchant = "power"), pay("d", 30, merchant = "power"),
            pay("e", 0, merchant = "mobile"), pay("f", 30, 13_000, "mobile"),
            pay("g", 29, merchant = "netflix"), pay("h", 30, merchant = "netflix"),
            pay("i", 28),
        )
        val expected = detect(*receipts, records = listOf(request))
        assertEquals(listOf("RECHARGE:i:review", "DUPLICATE:h:", "INCREASE:f:", "RECURRING:d:", "RECURRING:b:"),
            expected.map { it.id })
        assertEquals(expected, detect(*receipts.reversedArray(), records = listOf(request)))
    }
}
