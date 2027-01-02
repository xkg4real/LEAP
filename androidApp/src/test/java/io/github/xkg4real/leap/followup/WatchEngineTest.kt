package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.Miss
import io.github.xkg4real.leap.automation.MissReason
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.PlanReviewStatus
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.concept.liveState
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Test

/** 합성 원장으로만 계산한다. 기기의 시각, 암호화 파일, 실제 알림 발송에는 의존하지 않는다. */
class WatchEngineTest {
    private val month = YearMonth.of(2026, 12)
    private val today = month.atDay(14)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_500_000, 1, checkedMonth = month.toString())
    private val plan = BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 14)
    private val goal = Goal("trip", "여행 자금", GoalKind.SAVINGS, 2_250_000, month, month.plusMonths(2), setOf(plan.id))
    private val rent = Expense("rent", "월세", 850_000, 5, fixed = true, service = CUSTOM_SERVICE)
    private val book = Ledger(emptyList(), listOf(rent), listOf(salary, plan), listOf(goal))
    private val rule = SavingsRule(goal.id, reserve = 300_000, monthlyLimit = 200_000)
    private val initial = WatchState(WatchRules(savings = rule, alerts = true))
    private val source = "com.kbcard.cxh.appcard"
    private val other = "com.shcard.smartpay"

    private fun receipt(date: LocalDate, amount: Long = 690_000, app: String = source): Payment {
        val day = date.toEpochDay()
        return Payment("$app-$day", SHOP, amount, day, day * 86_400_000L, source = paymentSources.getValue(app), shop = "예시 마트")
    }

    private val data = DetectionState(enabled = true, sources = setOf(source), includeShops = true,
        payments = listOf(receipt(month.minusMonths(1).atDay(1)), receipt(month.atDay(1))))

    private fun evaluate(
        old: WatchState = initial, journal: DetectionState = data, date: LocalDate = today,
        ledger: Ledger = book, missed: Boolean = false,
    ) = liveState(ledger, date.toEpochDay()).evaluateWatch(old, journal, missed)

    // 발송 성공 뒤에만 다음 검사에 전달한 키를 보관한다.
    private fun WatchResult.delivered() = next.copy(delivered = pending)
    private fun WatchResult.unsent() = pending - next.delivered

    @Test fun reorderingNeedsPermissionAndNeverOverridesAFullPriorityOrRetainsAnExpiredGoal() {
        val urgent = goal.copy(id = "b", title = "비상금", deadline = month, target = 80_000, planIds = emptySet())
        val both = book.copy(goals = listOf(goal, urgent))
        val rules = initial.rules.copy(savings = rule.copy(following = listOf("b")))
        val fixed = evaluate(WatchState(rules), ledger = both)
        assertEquals(listOf(160_000L, 0L), fixed.review!!.shares.map { it.amount })
        val auto = rules.copy(adaptive = true, preference = PlanPreference.LOWER, attention = true)
        val revised = evaluate(WatchState(auto), ledger = both)
        assertEquals(listOf("b", "trip"), revised.review!!.shares.map { it.goalId })
        assertEquals(listOf(80_000L, 80_000L), revised.review.shares.map { it.amount })
        val locked = auto.copy(savings = rules.savings!!.copy(priorityUntilFull = true))
        assertFalse(evaluate(WatchState(locked), ledger = both).next.rules.adaptive)
        assertFalse(evaluate(WatchState(auto), ledger = book).next.rules.adaptive)
        val empty = evaluate(WatchState(auto), ledger = book.copy(goals = emptyList())).next.rules
        assertTrue(empty.attention && empty.alerts)
        assertNull(empty.preference)
    }

    @Test fun twoReductionsAndWithdrawalEachNotifyOnceAcrossRepeatedEvaluations() {
        val original = evaluate()
        assertEquals(160_000L, original.next.lastExtra)
        assertTrue(original.pending.isEmpty())
        val step1 = data.copy(payments = data.payments + receipt(today, 30_000))
        val lower = evaluate(original.next, step1)
        assertEquals(130_000L, lower.review?.estimate?.extra)
        assertEquals(SavingsChange.LOWER, lower.next.change)
        val firstNotice = lower.unsent().single()
        val retry = evaluate(lower.next, step1)
        assertEquals(setOf(firstNotice), retry.unsent())
        val silent = evaluate(lower.delivered(), step1, today.plusDays(1))
        assertTrue(silent.unsent().isEmpty())

        val step2 = data.copy(payments = step1.payments + receipt(today.plusDays(1), 50_000))
        val again = evaluate(silent.next, step2, today.plusDays(1))
        assertEquals(80_000L, again.next.lastExtra)
        assertEquals(SavingsChange.LOWER, again.next.change)
        val secondNotice = again.unsent().single()
        assertNotEquals(firstNotice, secondNotice)
        assertTrue(evaluate(again.delivered(), step2, today.plusDays(1)).unsent().isEmpty())

        val step3 = data.copy(payments = step2.payments + receipt(today.plusDays(2), 80_000))
        val empty = evaluate(again.delivered(), step3, today.plusDays(2))
        assertEquals(0L, empty.next.lastExtra)
        assertEquals(SavingsChange.WITHDRAWN, empty.next.change)
        assertNotEquals(secondNotice, empty.unsent().single())
        assertTrue(evaluate(empty.delivered(), step3, today.plusDays(3)).unsent().isEmpty())
        val restored = evaluate(empty.delivered(), data, today.plusDays(4))
        assertEquals(160_000L, restored.next.lastExtra)
        assertNull(restored.next.change)
        assertTrue(restored.pending.isEmpty())
    }

    @Test fun firstRunOnTheLastDayCanNotifyOnceEvenInFebruary() {
        val february = YearMonth.of(2027, 2)
        val ledger = book.copy(bankPlans = listOf(salary.copy(checkedMonth = february.toString()), plan))
        val journal = data.copy(payments = listOf(receipt(february.minusMonths(1).atDay(1)), receipt(february.atDay(1))))
        val end = february.atEndOfMonth()
        assertTrue(evaluate(initial, journal, end.minusDays(1), ledger).pending.isEmpty())
        val result = evaluate(initial, journal, end, ledger)
        assertEquals(160_000L, result.next.lastExtra)
        assertNull(result.next.change)
        assertEquals(setOf("final:${goal.id}:$february"), result.unsent())
        assertTrue(evaluate(result.delivered(), journal, end, ledger).unsent().isEmpty())
        assertTrue(evaluate(initial, journal, end, ledger, missed = true).pending.isEmpty())
    }

    @Test fun closingTheMonthStopsSuggestionsAndReopensOnFreshDataInJanuary() {
        val closing = evaluate().next.copy(rules = initial.rules.copy(closedMonth = month.toString()))
        val closed = evaluate(closing, date = month.atEndOfMonth())
        assertNull(closed.review)
        assertNull(closed.next.lastExtra)
        assertTrue(closed.pending.isEmpty())
        val january = month.plusMonths(1)
        val day = january.atDay(1)
        val journal = data.copy(payments = data.payments + receipt(day))
        val noPay = evaluate(closed.next, journal, day)
        assertNull(noPay.next.rules.closedMonth)
        assertNull(noPay.review?.estimate)
        assertTrue(noPay.pending.isEmpty())
        val renewed = book.copy(bankPlans = listOf(salary.copy(checkedMonth = january.toString()), plan))
        val result = evaluate(noPay.next, journal, day, renewed)
        assertEquals(rule, result.next.rules.savings)
        assertEquals(160_000L, result.next.lastExtra)
        assertNull(result.next.change)
        assertTrue(result.pending.isEmpty())
    }

    @Test fun previousMonthAmountChangeAndDeliveryCannotLeakAcrossTheBoundary() {
        val stale = WatchState(initial.rules, month.minusMonths(1).toString(), 200_000, SavingsChange.LOWER, setOf("prior"))
        val reset = evaluate(stale)
        assertEquals(month.toString(), reset.next.month)
        assertEquals(160_000L, reset.next.lastExtra)
        assertNull(reset.next.change)
        assertTrue(reset.pending.isEmpty())
        assertTrue(reset.next.delivered.isEmpty())
    }

    @Test fun revokedOrPausedMonitoringForgetsAmountAndDoesNotEmitAWithdrawal() {
        val old = evaluate().next.copy(change = SavingsChange.LOWER, delivered = setOf("prior"))
        for (journal in listOf(DetectionState(), data.copy(enabled = false), data.copy(sources = emptySet()),
            data.copy(includeShops = false))) {
            val blocked = evaluate(old, journal, month.atEndOfMonth())
            assertNull(blocked.review?.estimate)
            assertNull(blocked.next.lastExtra)
            assertNull(blocked.next.change)
            assertTrue(blocked.pending.isEmpty() && blocked.next.delivered.isEmpty())
        }
    }

    @Test fun onlySelectedSourcesWithCoverageAndNoRecentMissesCanSupplyAnEstimate() {
        val old = evaluate().next
        fun miss(app: String, period: YearMonth) = Miss(period.toString(), app, MissReason.AMOUNT, 1)
        val irrelevant = data.copy(payments = data.payments + receipt(today, 600_000, other),
            misses = listOf(miss(other, month), miss(source, month.minusMonths(2))))
        assertEquals(160_000L, evaluate(old, irrelevant).next.lastExtra)
        val disjoint = data.copy(sources = setOf(other))
        assertNull(evaluate(journal = disjoint).review?.estimate)
        assertNull(evaluate(journal = data.copy(sources = setOf(source, other))).review?.estimate)
        for (bad in listOf(data.copy(misses = listOf(miss(source, month.minusMonths(1)))),
            data.copy(misses = listOf(miss(source, month))))) {
            val blocked = evaluate(old, bad)
            assertNull(blocked.review?.estimate)
            assertEquals(SavingsChange.WITHDRAWN, blocked.next.change)
            assertEquals(1, blocked.unsent().size)
            assertTrue(evaluate(blocked.delivered(), bad).unsent().isEmpty())
        }
        assertNull(evaluate(old, missed = true).review?.estimate)
    }

    @Test fun anExpiredOrDeletedGoalCannotKeepTheSavingsWatcherOrItsAlertsAlive() {
        val old = evaluate().next
        val expired = goal.copy(start = month.minusMonths(2), deadline = month.minusMonths(1))
        for (ledger in listOf(book.copy(goals = emptyList()), book.copy(goals = listOf(expired)))) {
            val result = evaluate(old, ledger = ledger)
            assertEquals(WatchRules(), result.next.rules)
            assertNull(result.review)
            assertTrue(result.pending.isEmpty())
            val withBank = evaluate(old.copy(rules = old.rules.copy(transfers = true)), ledger = ledger)
            assertEquals(WatchRules(transfers = true, alerts = true), withBank.next.rules)
        }
    }

    @Test fun aBankExceptionPausesTheEstimateUntilTheExpectedAmountIsSeen() {
        val bank = "com.kbstar.kbbank"
        fun notice(id: String, date: LocalDate, amount: Long) = BankEvent(id, bank, plan.kind, amount, date.toEpochDay(),
            date.toEpochDay() * 86_400_000L, incoming = false)
        val basis = notice("prior", today.minusMonths(1), 300_000)
        val wrong = notice("again", today, basis.amount)
        val linked = book.copy(bankPlans = listOf(salary, plan.copy(eventId = basis.id)))
        val check = initial.copy(rules = initial.rules.copy(transfers = true))
        val journal = data.copy(bankApps = setOf(bank), bankEvents = listOf(basis, wrong))
        val issue = evaluate(check, journal, ledger = linked)
        assertEquals(PlanReviewStatus.PREVIOUS_AMOUNT, issue.exceptions.getValue(plan.id).status)
        assertNull(issue.review?.estimate)
        assertEquals(1, issue.unsent().size)
        assertTrue(evaluate(issue.delivered(), journal, ledger = linked).unsent().isEmpty())
        val corrected = journal.copy(bankEvents = listOf(basis, wrong.copy(amount = plan.amount)))
        val clear = evaluate(issue.delivered(), corrected, ledger = linked)
        assertTrue(clear.exceptions.isEmpty() && clear.pending.isEmpty())
        assertEquals(160_000L, clear.next.lastExtra)
        assertNull(linked.bankPlans.last().checkedMonth)
    }

    @Test fun normalPaymentDoesNotTriggerAReductionOrResetTheMonthlyLimit() {
        val first = evaluate()
        val paid = book.copy(goals = listOf(goal.copy(additional = mapOf(month to 60_000L))))
        val updated = evaluate(first.next, ledger = paid)
        assertEquals(100_000L, updated.next.lastExtra)
        assertEquals(60_000L, updated.next.lastPaid)
        assertNull(updated.next.change)
        assertTrue(updated.pending.isEmpty())
        val later = evaluate(updated.next, data.copy(payments = data.payments + receipt(today, 30_000L)), ledger = paid)
        assertEquals(SavingsChange.LOWER, later.next.change)
    }

    @Test fun checkingThisPaymentKeepsLastMonthsWarningAndSavingsHoldUntilTheTaskIsReviewed() {
        val bank = "com.kbstar.kbbank"
        fun notice(id: String, date: LocalDate, amount: Long) = BankEvent(id, bank, plan.kind, amount,
            date.toEpochDay(), date.toEpochDay() * 86_400_000L, incoming = false)
        val basis = notice("basis", today.minusMonths(2), 300_000)
        val prior = notice("prior", today.minusMonths(1), basis.amount)
        val journal = data.copy(bankApps = setOf(bank), bankEvents = listOf(basis, prior, notice("now", today, plan.amount)))
        val task = CheckTask("check", "출금 확인", prior.day, ideaKey = plan.reviewKey)
        val linked = book.copy(bankPlans = listOf(salary, plan.copy(eventId = basis.id)), tasks = listOf(task))
        val enabled = initial.copy(rules = initial.rules.copy(transfers = true))
        val issue = evaluate(enabled, journal, ledger = linked)
        assertEquals(listOf(prior), issue.exceptions.getValue(plan.id).notices)

        val day = today.toEpochDay()
        val checked = linked.recording(listOf(Entry.Check(plan.id, linked)), day, false) { error("추가 기록 없음") }
        assertFalse(checked.canReviewPayment(checked.bankPlans.last(), task, day))
        val waiting = evaluate(issue.delivered(), journal, ledger = checked)
        assertEquals(issue.exceptions, waiting.exceptions)
        assertNull(waiting.review?.estimate)
        assertTrue(waiting.unsent().isEmpty())

        val done = checked.recording(listOf(Entry.Finish(task.id, checked)), day, false) { error("추가 기록 없음") }
        val cleared = evaluate(waiting.next, journal, ledger = done)
        assertTrue(cleared.exceptions.isEmpty() && cleared.pending.isEmpty())
        assertEquals(160_000L, cleared.next.lastExtra)
        assertEquals(checked.bankPlans, done.bankPlans)
    }

    @Test fun retirementPreservesTheRemainingLimitAndExpiresOneMonthExceptions() {
        val old = rule.copy(goalId = "ended", following = listOf(goal.id), priorityUntilFull = true,
            pauseAbove = 100_000L, medicalOnly = true, pauseMonth = month.minusMonths(1))
        val result = evaluate(WatchState(initial.rules.copy(savings = old)))
        assertEquals(rule, result.next.rules.savings)
        assertEquals(160_000L, result.next.lastExtra)
    }
}
