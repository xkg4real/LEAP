package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TransferReviewsTest {
    private val due = LocalDate.of(2027, 1, 14)
    private fun notice(id: String, date: LocalDate, amount: Long = 500_000L) =
        BankEvent(id, "bank", BankKind.TRANSFER, amount, date.toEpochDay(), date.toEpochDay() * 86_400_000, false)

    private val basis = notice("old", due.minusMonths(1))
    private val plan = BankPlan("trip", BankKind.TRANSFER, "여행", 700_000L, 14, eventId = basis.id)
    private val task = CheckTask("check", "확인", due.toEpochDay(), ideaKey = plan.reviewKey)
    private val old = notice("old-again", due)
    private val expected = notice("new", due, plan.amount)

    private fun result(
        vararg events: BankEvent, now: LocalDate = due, schedule: BankPlan = plan,
        other: List<BankPlan> = emptyList(), tasks: List<CheckTask> = emptyList(), hidden: Set<String> = emptySet(),
    ): PlanReview? {
        val plans = other + schedule
        return transferReviews(bankHistory(events.toList(), plans, hidden), plans, now, tasks)[schedule.id]
    }

    @Test fun compareEitherAmountWithoutCertifyingPaymentOrReusingAnOldConfirmation() {
        val prior = requireNotNull(result(basis, old))
        assertEquals(PlanReviewStatus.PREVIOUS_AMOUNT, prior.status)
        assertEquals(listOf(old), prior.notices)
        assertTrue(prior.needsAttention)
        val same = requireNotNull(result(basis, expected))
        assertEquals(PlanReviewStatus.EXPECTED_AMOUNT, same.status)
        assertFalse(same.needsAttention)
        assertEquals(due.toEpochDay(), same.dueDay)
        assertNull(plan.checkedMonth)
        assertFalse(task.done)
        assertNull(result(basis, expected, schedule = plan.copy(checkedMonth = "2027-01")))
        assertEquals(PlanReviewStatus.PREVIOUS_AMOUNT, result(basis, old, schedule = plan.copy(amount = 300_000L))?.status)
    }

    @Test fun multipleNoticesRequireReviewButClashingIdsAndPlansAreNeverAttributed() {
        val both = requireNotNull(result(basis, old, expected))
        assertEquals(PlanReviewStatus.MULTIPLE, both.status)
        assertEquals(setOf(old, expected), both.notices.toSet())
        assertTrue(both.needsAttention)
        assertEquals(PlanReviewStatus.EXPECTED_AMOUNT, result(basis, expected, expected)?.status)
        val competing = plan.copy(id = "other", eventId = null, amount = old.amount)
        for (review in listOf(result(basis, old, expected, other = listOf(competing)),
            result(basis, old, expected.copy(id = old.id)))) {
            val uncertain = requireNotNull(review)
            assertEquals(PlanReviewStatus.UNCLEAR, uncertain.status)
            assertTrue(uncertain.notices.isEmpty())
        }
        assertNull(result(basis, basis.copy(source = "duplicate"), old))
    }

    @Test fun anAbsentNoticeHasAGracePeriodAndCanBeReplacedByALateImport() {
        assertNull(result(basis, now = due.plusDays(2)))
        val late = due.plusDays(3)
        val review = requireNotNull(result(basis, now = late))
        assertEquals(PlanReviewStatus.NO_MATCH, review.status)
        assertTrue(review.needsAttention)
        assertTrue(review.notices.isEmpty())
        assertEquals(PlanReviewStatus.EXPECTED_AMOUNT, result(basis, expected, now = late)?.status)
        assertEquals(PlanReviewStatus.PREVIOUS_AMOUNT, result(basis, old, now = late)?.status)
        assertNull(result(basis, now = late, schedule = plan.copy(amount = basis.amount)))
        assertNull(result(basis, now = late, schedule = plan.copy(checkedMonth = "2027-01")))
    }

    @Test fun unrelatedUnavailableOrHiddenEvidenceDoesNotRevealAmounts() {
        val late = due.plusDays(8)
        for (unrelated in listOf(old.copy(source = "anotherBank"), old.copy(incoming = true),
            old.copy(kind = BankKind.CMA), old.copy(amount = 100_000), notice("far", due.plusDays(4)))) {
            val r = requireNotNull(result(basis, unrelated, now = late))
            assertEquals(PlanReviewStatus.NO_MATCH, r.status)
            assertTrue(r.notices.isEmpty())
        }
        assertNull(result(basis, old, now = late, hidden = setOf("bank:old"), tasks = listOf(task)))
        assertNull(result(old, now = late, tasks = listOf(task)))
        assertEquals(emptyList(), result(basis, old, now = late, hidden = setOf("bank:old-again"))?.notices)
        assertNull(result(basis.copy(incoming = true), old, now = late))
    }

    @Test fun noManualAmountMatchingAndOnlyAnExplicitDueCheckCanRaiseAMissingNotice() {
        val manual = plan.copy(eventId = null)
        val later = due.plusDays(4)
        assertNull(result(expected, now = later, schedule = manual))
        val review = requireNotNull(result(expected, now = later, schedule = manual, tasks = listOf(task)))
        assertEquals(PlanReviewStatus.NO_MATCH, review.status)
        assertTrue(review.notices.isEmpty())
        for (inactive in listOf(task.copy(dueDay = due.minusDays(1).toEpochDay()), task.copy(ideaKey = null),
            task.copy(dueDay = due.plusMonths(1).toEpochDay()), task.complete(later.toEpochDay()))) {
            assertNull(result(now = later, schedule = manual, tasks = listOf(inactive)))
        }
        assertNull(result(now = later, schedule = manual, tasks = listOf(task, task.copy(id = "other"))))
        assertNull(result(now = later, schedule = manual.copy(kind = BankKind.SALARY), tasks = listOf(task)))
    }

    @Test fun unresolvedMonthEndCheckKeepsItsOwnPeriodAcrossTheYearAndIgnoresJanuaryPayments() {
        val end = LocalDate.of(2026, 12, 31)
        val prior = notice("old", end.minusMonths(1))
        val last = notice("last", end)
        val thisMonth = notice("late", end.plusDays(1), plan.amount)
        val schedule = plan.copy(day = 31)
        val later = end.plusDays(3)
        val check = task.copy(dueDay = end.toEpochDay(), anchorDay = 31)
        for (monthly in listOf(true, false)) {
            val checks = listOf(check.copy(monthly = monthly))
            val review = requireNotNull(result(prior, last, thisMonth, schedule = schedule, now = later, tasks = checks))
            assertEquals(end.toEpochDay(), review.dueDay)
            assertEquals(listOf(last), review.notices)
            assertEquals(PlanReviewStatus.NO_MATCH,
                result(prior, thisMonth, schedule = schedule, now = later, tasks = checks)?.status)
            assertNull(result(prior, last, schedule = schedule.copy(checkedMonth = "2026-12"), now = later, tasks = checks))
        }
        assertNull(result(prior, last, schedule = schedule, now = later))
        assertNull(result(prior, last, schedule = schedule, now = later, tasks = listOf(check.complete(later.toEpochDay()))))
    }

    @Test fun anOlderSourceNeverWidensTheMatchingWindowEvenWithAMonthlyCheck() {
        val monthly = task.copy(monthly = true)
        val next = due.plusMonths(1)
        val future = notice("other", next, plan.amount)
        val review = requireNotNull(result(basis, old, future, tasks = listOf(monthly), now = next.plusDays(3)))
        assertEquals(PlanReviewStatus.NO_MATCH, review.status)
        assertEquals(next.toEpochDay(), review.dueDay)
        assertTrue(review.notices.isEmpty())
    }
}
