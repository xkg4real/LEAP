package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.math.abs

/** 기기 안의 승인 내역에서 확인할 후보만 만든다. 해지 여부나 실제 청구를 확정하지 않는다. */
object PaymentDetector {
    private const val MIRROR_MS = 2 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L
    private const val SMALL_CHANGE_PERCENT = 5L
    private val merchants = subscriptionServices.map { it.id }.toSet() + setOf("mobile", "power", "insurance")
    // 전기요금은 사용량에 따라 달마다 달라진다. 늘어난 금액을 요금 인상으로 부르지 않는다.
    private val metered = setOf("power")
    private val chronological = compareBy<Payment>(Payment::atMillis, Payment::cancelled, Payment::id)

    fun detect(payments: List<Payment>, records: List<FollowUp>, today: Long): List<Signal> {
        val groups = payments.filter {
            it.merchantId in merchants && it.id.isNotBlank() && it.amount in 1..100_000_000 &&
                it.day in today - 89..today && it.atMillis >= 0
        }.sortedWith(chronological)
            .distinctBy { it.id to it.cancelled }
            .groupBy { it.merchantId }

        val signals = groups.flatMap { (merchant, receipts) ->
            val charges = outstanding(receipts)
            val latest = charges.lastOrNull() ?: return@flatMap emptyList()
            val recent = charges.filter { it.day >= today - 13 }
            val reviews = records.filter { it.serviceId == merchant }
            // 이후 회차가 취소됐다면 지난달의 정기 후보를 다시 권하지 않는다.
            val laterCycle = receipts.any { !it.cancelled && it.day - latest.day >= 27 }
            listOfNotNull(
                recharge(recent, reviews),
                duplicate(charges, today),
                if (laterCycle) null else monthly(charges, today),
            ).distinctBy { it.payment.id }
        }
        return signals.sortedWith(compareBy<Signal> { it.kind }.thenByDescending { it.payment.atMillis }.thenBy { it.id })
    }

    private fun outstanding(receipts: List<Payment>): List<Payment> {
        val lastSeen = mutableMapOf<Int, Payment>()
        val charges = mutableListOf<Payment>()
        for (item in receipts) {
            // 같은 상태가 연이어 온 경우만 복제다. 승인 → 취소 → 승인은 2분 안이라도 새 승인이다.
            val prior = lastSeen.put(item.amount, item)
            if (prior != null && prior.cancelled == item.cancelled && item.atMillis - prior.atMillis <= MIRROR_MS) continue
            if (item.cancelled) {
                val index = charges.indexOfLast { it.amount == item.amount }
                if (index >= 0) charges.removeAt(index)
            } else {
                charges.add(item)
            }
        }
        return charges
    }

    private fun recharge(recent: List<Payment>, reviews: List<FollowUp>): Signal? {
        for (charge in recent.asReversed()) {
            val review = reviews.filter {
                charge.day - it.dueDay in -2L..7L && when (it.outcome) {
                    // 신청 시각을 모르는 미확인 기록은 신청 당일 승인을 제외한다.
                    Outcome.WAITING -> charge.day > it.requestedDay
                    // 확인 전 승인은 다시 권하지 않는다. 시각 없는 구버전은 다음 날부터 판정한다.
                    Outcome.NO_CHARGE -> if (it.checkedAtMillis != null) charge.atMillis > it.checkedAtMillis
                        else charge.day > requireNotNull(it.checkedDay)
                    Outcome.CHARGED, Outcome.RESOLVED -> false
                }
            }.minWithOrNull(compareBy<FollowUp> { abs(charge.day - it.dueDay) }
                .thenByDescending { it.requestedDay }.thenBy { it.id }) ?: continue
            return Signal(SignalKind.RECHARGE, charge, reviewId = review.id)
        }
        return null
    }

    private fun duplicate(charges: List<Payment>, today: Long): Signal? {
        val previous = mutableMapOf<Int, Payment>()
        var signal: Signal? = null
        for (charge in charges) {
            val prior = previous.put(charge.amount, charge) ?: continue
            if (charge.day >= today - 13 && charge.atMillis - prior.atMillis in MIRROR_MS + 1..DAY_MS) {
                signal = Signal(SignalKind.DUPLICATE, charge, count = 2, earlierMillis = prior.atMillis)
            }
        }
        return signal
    }

    private fun monthly(charges: List<Payment>, today: Long): Signal? {
        if (charges.size < 2 || charges.last().day < today - 33) return null
        // 최신 승인부터 연속한 간격만 센다. 월말과 2월은 날짜 숫자가 달라질 수 있다.
        var first = charges.lastIndex
        while (first > 0 && charges[first].day - charges[first - 1].day in 27L..34L) first--
        val count = charges.size - first
        if (count < 2) return null
        val latest = charges.last()
        val previous = charges[charges.lastIndex - 1]
        if (latest.amount <= previous.amount) return Signal(SignalKind.RECURRING, latest, count = count)
        if (latest.merchantId !in metered && raised(previous.amount, latest.amount)) {
            return Signal(SignalKind.INCREASE, latest, previous.amount, count, earlierMillis = previous.atMillis)
        }
        // 차이를 숨기지 않는다. 정기결제 후보에 직전 금액을 함께 남긴다.
        return Signal(SignalKind.RECURRING, latest, previous.amount, count, earlierMillis = previous.atMillis)
    }

    // 원화로 환산한 해외 결제는 요금이 그대로여도 환율에 따라 조금씩 달라진다.
    private fun raised(before: Int, after: Int) = (after - before) * 100L > before * SMALL_CHANGE_PERCENT
}
