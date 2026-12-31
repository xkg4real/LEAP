package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.date.YearMonth
import kotlin.math.abs

const val FORECAST_MAX = 999_999_999_999L

/** 기기 안에 남기는 숫자는 매월 변동 생활비의 원래 예상액, 당시 보정한 예상액, 확인한 실적뿐이다. */
data class LivingSample(val month: YearMonth, val planned: Long, val predicted: Long, val actual: Long? = null) {
    init {
        require(planned in 0L..FORECAST_MAX)
        require(predicted in 0L..FORECAST_MAX && abs(predicted - planned) <= planned / 5)
        require(actual == null || actual in 0L..FORECAST_MAX)
    }
    val error get() = actual?.minus(predicted)
}

data class LivingEstimate(val amount: Long, val correction: Long, val count: Int, val meanAbsoluteError: Long?)

/** 한 달 한 건. 뒤에 있는 달이 더 최근이다. 예정액 저장과 실제 금액 입력을 구분한다. */
data class ForecastHistory(val samples: List<LivingSample> = emptyList()) {
    init {
        require(samples.size <= 24 && samples.zipWithNext().all { (a, b) -> a.month < b.month })
    }

    fun sample(month: YearMonth) = samples.singleOrNull { it.month == month }

    private fun put(sample: LivingSample) =
        ForecastHistory((samples.filterNot { it.month == sample.month } + sample).sortedBy { it.month }.takeLast(24))

    /** 지난 1년 중 확인이 끝난 최근 여섯 달. 원래 예상과 실제의 차이를 사용해 같은 보정을 다시 학습하지 않는다. */
    fun estimate(current: YearMonth, planned: Long): LivingEstimate {
        require(planned in 0L..FORECAST_MAX)
        val complete = samples.filter { it.actual != null && it.month.monthsUntil(current) in 1L..12L }.takeLast(6)
        val count = complete.size
        val errors = complete.map { requireNotNull(it.actual) - it.planned }.sorted()
        val median = if (count < 3) 0L else (errors[(count - 1) / 2] + errors[count / 2]) / 2L
        val cap = planned / 5L
        val correction = median.coerceIn(-cap, minOf(cap, FORECAST_MAX - planned))
        val mae = if (complete.isEmpty()) null else complete.sumOf { abs(requireNotNull(it.error)) } / count
        return LivingEstimate(planned + correction, correction, count, mae)
    }

    /** 다음 달이 오기 전까지는 예측을 바꿀 수 있다. 이미 확인한 실적은 덮어쓰지 않는다. */
    fun predictNext(current: YearMonth, planned: Long): ForecastHistory {
        val month = current.plusMonths(1)
        require(sample(month)?.actual == null)
        return put(LivingSample(month, planned, estimate(current, planned).amount))
    }

    /** 과거 자료를 직접 보충하는 경우에만 기존 예상액도 입력한다. 저장된 예측은 실적 입력으로 고치지 않는다. */
    fun recordActual(current: YearMonth, month: YearMonth, actual: Long, priorPrediction: Long? = null): ForecastHistory {
        require(month.monthsUntil(current) in 1L..12L)
        val old = sample(month)
        require(old == null || priorPrediction == null)
        val prior = old ?: requireNotNull(priorPrediction).let { LivingSample(month, it, it) }
        return put(prior.copy(actual = actual))
    }
}
