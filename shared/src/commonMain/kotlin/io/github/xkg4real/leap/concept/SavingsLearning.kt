package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.date.YearMonth

/** 같은 달에 처음 납입하기 전의 마지막 제안과 사용자가 확인한 일정 외 월 누계. */
data class SavingsOutcome(val month: YearMonth, val offer: Long, val paid: Long) {
    init {
        require(offer in 1L..SavingsRule.MAX_AMOUNT)
        require(paid in 1L..SavingsRule.MAX_AMOUNT)
    }
}

/** 동의 후의 월별 결과만 쓴다. 기록이 빠진 달은 0원으로 추정하지 않는다. */
data class SavingsLearning(val outcomes: List<SavingsOutcome> = emptyList()) {
    init {
        require(outcomes.size <= 6 && outcomes.zipWithNext().all { (a, b) -> a.month < b.month })
    }

    /** 지난달 기록이 늦게 들어와도 해당 월에 계산했던 제안과 짝지을 때만 한 번 추가한다. */
    fun advance(current: YearMonth, prior: YearMonth?, offer: Long?, paid: Long): SavingsLearning {
        val recent = outcomes.filter { it.month.monthsUntil(current) in 1L..12L }
        val add = prior != null && prior.monthsUntil(current) in 1L..12L &&
            offer != null && offer in 1L..SavingsRule.MAX_AMOUNT && paid in 1L..SavingsRule.MAX_AMOUNT &&
            (recent.lastOrNull()?.month?.let { it < prior } != false)
        val next = if (add) recent + SavingsOutcome(requireNotNull(prior), requireNotNull(offer), paid) else recent
        return SavingsLearning(next.takeLast(6))
    }

    /** 결과 수정과 제외는 점검용 사본에만 적용한다. 사용자가 확인한 원장은 별도다. */
    fun revise(expected: SavingsOutcome, paid: Long?): SavingsLearning {
        require(expected in outcomes)
        return SavingsLearning(outcomes.mapNotNull {
            if (it != expected) it else paid?.let { amount -> expected.copy(paid = amount) }
        })
    }

    // 지난 제안에 비율을 반복해서 곱하면 같은 납입액에도 매달 기준이 낮아진다. 원 단위 실적을 쓴다.
    val ceiling: Long? get() {
        if (outcomes.size < 3) return null
        val paid = outcomes.map { it.paid }.sorted()
        return (paid[(paid.size - 1) / 2] + paid[paid.size / 2]) / 2L
    }

    /** 기존 계산을 보류하거나 줄이는 것만 허용한다. 월 누계를 뺀 한도를 기존 순서대로 쓴다. */
    fun adjust(review: SavingsReview): SavingsReview {
        val cap = ceiling ?: return review
        val estimate = review.estimate ?: return review
        val extra = minOf(estimate.extra, (cap - review.paid).coerceAtLeast(0L))
        if (extra == estimate.extra) return review
        var remaining = extra
        val shares = review.shares.map {
            val value = minOf(remaining, it.amount)
            remaining -= value
            it.copy(amount = value)
        }
        val basis = "확인한 ${outcomes.size}개월의 추가 납입 중앙값 ${won(cap)}을 적용해 " +
            "이번 달 남은 제안액을 ${won(estimate.extra)}에서 ${won(extra)}으로 낮췄어요."
        return review.copy(note = "$basis ${review.note}", estimate = estimate.copy(extra = extra), shares = shares)
    }
}
