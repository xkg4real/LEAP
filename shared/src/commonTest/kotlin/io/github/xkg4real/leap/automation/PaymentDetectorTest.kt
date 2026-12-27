package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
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
        id: String, day: Int, amount: Long = 12_000, merchant: String = "chatgpt", minute: Int = 0,
    ): Payment {
        val date = january31 + day
        return Payment(id, merchant, amount, date, date * 86_400_000L + minute * 60_000L)
    }

    private fun detect(vararg items: Payment, today: Int = 30, records: List<FollowUp> = emptyList(),
        contracts: List<Contract> = emptyList()) =
        PaymentDetector.detect(items.toList(), records, january31 + today, contracts)

    // january31 + 5 is February 5th, + 33 is March 5th.
    private fun account(id: String, amount: Long = 17_000, day: Int = 5, active: Boolean = true) =
        Contract(id, "netflix", amount, day, active = active)
    private fun netflix(id: String, day: Int, amount: Long = 17_000, minute: Int = 0) = pay(id, day, amount, "netflix", minute)

    @Test
    fun twoAccountsOnDifferentDaysEachFormTheirOwnSeries() {
        val a = listOf(netflix("a1", 5), netflix("a2", 33), netflix("a3", 64))
        val b = listOf(netflix("b1", 20), netflix("b2", 48), netflix("b3", 79))
        val found = detect(*(a + b).toTypedArray(), today = 80)
        assertEquals(setOf("a3" to 3, "b3" to 3), found.map { it.payment.id to it.count }.toSet())
        assertTrue(found.all { it.kind == SignalKind.RECURRING && it.contractId == null })
        // 한 계정만 등록하면 그 계정은 숨기고 나머지를 새 구독으로 권한다.
        val left = detect(*(a + b).toTypedArray(), today = 80, contracts = listOf(account("mine")))
        assertEquals("b3" to null, left.single().let { it.payment.id to it.contractId })
        assertTrue(detect(*(a + b).toTypedArray(), today = 80,
            contracts = listOf(account("mine"), account("parents", day = 20))).isEmpty())
    }

    @Test
    fun aNewAccountOrFrequentTopUpsAreNotGuessedAsMonthlyWithoutRegistration() {
        val mine = arrayOf(netflix("a1", 5), netflix("a2", 33))
        assertTrue(detect(*mine, netflix("b1", 45), today = 45).isEmpty())
        val weekly = (0..12).map { netflix("w$it", it * 7, 5_000) }.toTypedArray()
        assertTrue(detect(*weekly, today = 84).isEmpty())
    }

    @Test
    fun registeredAccountsExplainSameDayChargesButNotAThirdOne() {
        val pair = arrayOf(netflix("a", 33), netflix("b", 33, minute = 30))
        assertEquals(SignalKind.DUPLICATE, detect(*pair, today = 33).single().kind)
        assertEquals(SignalKind.DUPLICATE, detect(*pair, today = 33, contracts = listOf(account("one"))).single().kind)
        val both = listOf(account("one"), account("two"))
        assertTrue(detect(*pair, today = 33, contracts = both).isEmpty())
        val third = netflix("c", 33, minute = 60)
        assertEquals(third, detect(*pair, third, today = 33, contracts = both).single { it.kind == SignalKind.DUPLICATE }.payment)
        // 다른 날 내는 계정이나 제외한 계정은 같은 날 두 번 결제된 이유가 되지 않는다.
        for (other in listOf(account("two", day = 20), account("two", active = false), account("two", 9_000))) {
            assertEquals(SignalKind.DUPLICATE, detect(*pair, today = 33, contracts = listOf(account("one"), other)).first().kind)
        }
    }

    @Test
    fun aRaisedPricePointsAtTheAccountItBelongsTo() {
        val charges = arrayOf(netflix("a1", 5, 13_500), netflix("b1", 20), netflix("a2", 33, 15_500), netflix("b2", 48))
        val contracts = listOf(account("cheap", 13_500), account("premium", day = 20))
        val signal = detect(*charges, today = 48, contracts = contracts).single()
        assertEquals(SignalKind.INCREASE, signal.kind)
        assertEquals("cheap", signal.contractId)
        assertEquals(13_500, signal.previousAmount)
        // 등록한 금액과 날짜가 모두 달라도 하나뿐이면 그 항목을 검토하게 한다.
        val only = detect(netflix("x", 5), netflix("y", 33), today = 33, contracts = listOf(account("old", 9_500, 25)))
        assertEquals("old", only.single().contractId)
        val paused = detect(netflix("x", 5), netflix("y", 33), today = 33, contracts = listOf(account("old", active = false)))
        assertEquals("old", paused.single().contractId)
    }

    @Test
    fun theRemainingAccountIsNotARechargeOfTheCancelledOne() {
        val review = request.copy(serviceId = "netflix", requestedDay = january31 + 10, dueDay = january31 + 33)
        val contracts = listOf(account("mine", day = 5), account("parents", day = 7))
        val parents = netflix("parents", 35)
        assertEquals(SignalKind.RECHARGE, detect(parents, today = 35, records = listOf(review)).single().kind)
        assertTrue(detect(parents, today = 35, records = listOf(review), contracts = contracts).isEmpty())
        val charged = detect(netflix("mine", 33), parents, today = 35, records = listOf(review), contracts = contracts)
        assertTrue(charged.any { it.kind == SignalKind.RECHARGE && it.reviewId == review.id })
        // 해지한 계정을 제외한 뒤에도 남은 계정의 결제는 재청구가 아니다. 해지를 신청하기 전에 제외한 계정은 해지한 계정이 아니다.
        val month = YearMonth.from(LocalDate.ofEpochDay(review.requestedDay))
        fun excluded(from: YearMonth) = account("mine", day = 7, active = false).copy(excludedFrom = from)
        assertTrue(detect(parents, today = 35, records = listOf(review), contracts = listOf(excluded(month.plusMonths(1)), contracts[1])).isEmpty())
        assertTrue(detect(parents, today = 35, records = listOf(review), contracts = listOf(excluded(month), contracts[1])).any { it.kind == SignalKind.RECHARGE })
        // 금액이 다른 승인은 남은 계정으로 설명되지 않는다.
        assertEquals(SignalKind.RECHARGE, detect(netflix("other", 34, 9_000), today = 35, records = listOf(review),
            contracts = contracts).single().kind)
    }

    @Test
    fun currenciesAreNeverComparedAndForeignPricesHaveNoExchangeRateMargin() {
        fun dollars(id: String, day: Int, cents: Long) = pay(id, day, cents).copy(currency = Currency.USD)
        assertTrue(detect(pay("won", 0, 2_000), dollars("usd", 30, 2_000)).isEmpty())
        assertTrue(detect(pay("won", 30, 2_000), dollars("usd", 30, 2_000).let { it.copy(atMillis = it.atMillis + 600_000) }).isEmpty())
        val same = detect(dollars("a", 0, 2_000), dollars("b", 30, 2_000)).single()
        assertEquals(SignalKind.RECURRING, same.kind)
        val rise = detect(dollars("a", 0, 2_000), dollars("b", 30, 2_050)).single()
        assertEquals(SignalKind.INCREASE to 2_000L, rise.kind to rise.previousAmount)
        val registered = Contract("chatgpt", "chatgpt", 2_000, 2, Currency.USD)
        assertTrue(detect(dollars("a", 0, 2_000), dollars("b", 30, 2_000), contracts = listOf(registered)).isEmpty())
        // 원화로 등록한 항목이 달러 결제를 숨기지 않는다.
        assertEquals(1, detect(dollars("a", 0, 2_000), dollars("b", 30, 2_000),
            contracts = listOf(registered.copy(currency = Currency.KRW))).size)
    }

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
        fun rise(merchant: String, before: Long, after: Long) =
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
        // 2월 12일(설 연휴로 밀림)과 3월 10일은 26일 간격이지만 같은 날짜의 결제다. 1월 5일과 31일은 아니다.
        assertEquals(1, detect(pay("feb", 12), pay("mar", 38), today = 38).size)
        assertTrue(detect(pay("jan5", -26), first, today = 0).isEmpty())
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
