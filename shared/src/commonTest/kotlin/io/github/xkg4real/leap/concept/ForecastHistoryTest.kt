package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.*

class ForecastHistoryTest {
    private val now = YearMonth.of(2027, 1)
    private val last = now.minusMonths(1)
    private val next = now.plusMonths(1)

    private fun history(vararg errors: Long) = ForecastHistory(errors.mapIndexed { index, error ->
        LivingSample(now.minusMonths((errors.size - index).toLong()), 500_000, 500_000, 500_000 + error)
    })

    @Test fun requiresThreeCompleteMonthsAndIgnoresOutliersWithAMedian() {
        assertEquals(LivingEstimate(500_000, 0, 0, null), history().estimate(now, 500_000))
        assertEquals(LivingEstimate(500_000, 0, 2, 20_000), history(10_000, 30_000).estimate(now, 500_000))
        val actual = history(20_000, 40_000, 900_000).estimate(now, 500_000)
        assertEquals(LivingEstimate(540_000, 40_000, 3, 320_000), actual)
        assertEquals(30_000L, history(-100_000, 20_000, 40_000, 900_000).estimate(now, 500_000).correction)
    }

    @Test fun boundedCorrectionWorksInBothDirectionsIncludingZero() {
        val overspent = history(200_000, 200_000, 300_000)
        assertEquals(600_000L, overspent.estimate(now, 500_000).amount)
        assertEquals(400_000L, history(-200_000, -500_000, -200_000).estimate(now, 500_000).amount)
        assertEquals(0L, overspent.estimate(now, 0).amount)
        assertEquals(FORECAST_MAX, overspent.estimate(now, FORECAST_MAX).amount)
    }

    @Test fun predictionsFreezeBeforeTheMeasuredMonthAndActualsAreNotDoubleCounted() {
        val saved = history(50_000, 50_000, 50_000).predictNext(now, 500_000)
        assertEquals(LivingSample(next, 500_000, 550_000), saved.sample(next))
        assertEquals(3, saved.estimate(now, 500_000).count)
        assertFailsWith<IllegalArgumentException> { saved.recordActual(now, next, 500_000) }
        assertFailsWith<IllegalArgumentException> { saved.recordActual(next, next, 500_000) }
        val date = next.plusMonths(1)
        val measured = saved.recordActual(date, next, 570_000)
        assertEquals(20_000L, measured.sample(next)?.error)
        assertEquals(42_500L, measured.estimate(date, 500_000).meanAbsoluteError)
        val revised = measured.recordActual(date, next, 550_000)
        assertEquals(4, revised.samples.size)
        assertEquals(0L, revised.sample(next)?.error)
        assertEquals(50_000L, revised.estimate(date, 500_000).correction)
        assertFailsWith<IllegalArgumentException> { revised.recordActual(date, next, 550_000, 200_000) }
        assertFailsWith<IllegalArgumentException> { revised.predictNext(now, 1) }
    }

    @Test fun useSixMostRecentPairsWithinAYearAndKeepAtMostTwentyFourMonths() {
        var data = ForecastHistory()
        for (i in 30L downTo 1L) {
            val month = now.minusMonths(i)
            data = data.recordActual(month.plusMonths(1), month, if (i <= 6) 200_000 else 10_000, 180_000)
        }
        assertEquals(24, data.samples.size)
        assertEquals(LivingEstimate(200_000, 20_000, 6, 20_000), data.estimate(now, 180_000))
        assertEquals(0, data.estimate(now.plusMonths(12), 180_000).count)
        assertEquals(2, data.estimate(now.plusMonths(10), 180_000).count)
    }

    @Test fun rejectsInvalidOrDuplicatePairsAndUnanchoredActuals() {
        val data = ForecastHistory()
        assertFailsWith<IllegalArgumentException> { data.recordActual(now, last, 400_000) }
        assertFailsWith<IllegalArgumentException> { data.recordActual(now, last, -1L, 400_000) }
        assertFailsWith<IllegalArgumentException> { data.recordActual(now, now.minusMonths(13), 300_000, 400_000) }
        assertFailsWith<IllegalArgumentException> { data.predictNext(now, Long.MAX_VALUE) }
        val sample = LivingSample(last, 500_000, 500_000)
        assertFailsWith<IllegalArgumentException> { ForecastHistory(listOf(sample, sample)) }
        assertFailsWith<IllegalArgumentException> { sample.copy(predicted = 700_000) }
    }
}
