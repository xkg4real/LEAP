package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.*

class SavingsLearningTest {
    private val month = YearMonth.of(2027, 1)
    private fun sample(age: Long, amount: Long) = SavingsOutcome(month.minusMonths(age), 250_000L, amount)
    private val history = SavingsLearning(listOf(sample(3, 20_000L), sample(2, 90_000L), sample(1, 600_000L)))
    private val review = SavingsReview(300_000L, "기존 주의 문구", SavingsEstimate(200_000, 2_000_000, 0, 0, 0),
        listOf(GoalShare("first", 80_000, 80_000), GoalShare("second", 220_000, 120_000)))

    @Test fun requiresThreeConfirmedMonthsAndNeverInterpretsMissingAsZero() {
        val two = SavingsLearning(history.outcomes.take(2))
        val prior = month.minusMonths(1)
        assertNull(two.ceiling)
        assertEquals(two, two.advance(month, prior, null, 80_000L))
        assertEquals(two, two.advance(month, prior, 90_000, 0L))
        assertEquals(two, two.advance(month, month, 90_000, 50_000L))
        val paired = two.advance(month, prior, 90_000, 50_000L)
        assertEquals(50_000L, paired.ceiling)
        assertEquals(paired, paired.advance(month, prior, 120_000L, 75_000L))
    }

    @Test fun usesAnAbsoluteMedianAndDebitsPaymentsOnceWithoutChangingOrderOrRemovingSafetyNotes() {
        val personalized = history.adjust(review)
        assertEquals(90_000L, personalized.estimate?.extra)
        assertEquals(listOf(80_000L, 10_000L), personalized.shares.map { it.amount })
        assertTrue(personalized.note.contains(review.note))
        assertEquals(personalized, history.adjust(personalized))
        val paid = history.adjust(review.copy(paid = 50_000))
        assertEquals(40_000L, paid.estimate?.extra)
        assertEquals(listOf(40_000L, 0L), paid.shares.map { it.amount })
        assertEquals(0L, history.adjust(review.copy(paid = 200_000L)).estimate?.extra)
        assertEquals(90_000L, history.ceiling)
    }

    @Test fun neverIncreasesALowerSafeAmountOrRecreatesAHeldEstimate() {
        val held = review.copy(estimate = null, shares = emptyList())
        val lower = review.copy(estimate = requireNotNull(review.estimate).copy(extra = 20_000L))
        assertEquals(held, history.adjust(held))
        assertEquals(lower, history.adjust(lower))
    }

    @Test fun correctionsAndDeletionsOnlyAffectTheExpectedCompletedMonth() {
        val second = history.outcomes[1]
        val edited = history.revise(second, 40_000)
        assertEquals(40_000L, edited.ceiling)
        assertFailsWith<IllegalArgumentException> { edited.revise(second, 50_000) }
        assertFailsWith<IllegalArgumentException> { history.revise(second, -1L) }
        assertNull(history.revise(second, null).ceiling)
        assertEquals(90_000L, history.ceiling)
        assertFailsWith<IllegalArgumentException> { SavingsLearning(listOf(second, second)) }
    }

    @Test fun expiresAfterAYearAndKeepsAtMostSixMonthsEvenAfterLongGaps() {
        val six = SavingsLearning((7L downTo 2L).map { sample(it, it * 10_000L) })
        assertEquals(45_000L, six.ceiling)
        val recent = six.advance(month, month.minusMonths(1), 200_000, 1L)
        assertEquals(6, recent.outcomes.size)
        assertEquals(35_000L, recent.ceiling)
        assertEquals(SavingsLearning(), recent.advance(month.plusMonths(12), month.minusMonths(1), 500L, 100L))
        assertEquals(SavingsLearning(), recent.advance(month.minusMonths(7), month, 40L, 20L))
    }
}
