package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.Contract
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentChannel
import io.github.xkg4real.leap.date.LocalDate

/** 원장에는 직접 정한 약속과 명세서에서 확인한 누계만 저장한다. 금액은 통화의 최소 단위다. */
data class RefundPromise(
    val expected: Long, val currency: Currency, val dueDay: Long,
    val recordedDay: Long, val recordedAtMillis: Long,
    val confirmed: Long = 0, val confirmedAtMillis: Long? = null,
) {
    val remaining get() = expected - confirmed

    init {
        require(expected in 1..MAX_AMOUNT && confirmed in 0..expected)
        require(dueDay >= recordedDay && recordedAtMillis >= 0)
        LocalDate.ofEpochDay(recordedDay)
        LocalDate.ofEpochDay(dueDay)
        require((confirmedAtMillis == null) == (confirmed == 0L))
        require(confirmedAtMillis == null || confirmedAtMillis >= recordedAtMillis)
    }

    companion object { const val MAX_AMOUNT = 999_999_999_999L }
}

fun FollowUp.expectRefund(expected: Long, currency: Currency, due: Long, today: Long, now: Long): FollowUp {
    require(outcome == Outcome.CHARGED && refund == null)
    return copy(refund = RefundPromise(expected, currency, due, today, now), inquiryDueDay = due)
}

/** 누계는 덧셈하지 않는다. 같은 금액을 두 번 눌러도 잔액이 줄지 않는다. */
fun FollowUp.confirmRefund(total: Long, today: Long, now: Long): FollowUp {
    val plan = requireNotNull(refund)
    require(outcome == Outcome.CHARGED && today >= plan.recordedDay)
    require(total > plan.confirmed && total <= plan.expected)
    require(now >= (plan.confirmedAtMillis ?: plan.recordedAtMillis))
    val updated = plan.copy(confirmed = total, confirmedAtMillis = now)
    return if (updated.remaining > 0L) copy(refund = updated)
    else copy(refund = updated, outcome = Outcome.RESOLVED, checkedDay = today, checkedAtMillis = now, inquiryDueDay = null)
}

/** 화면에서만 쓰는 대조 결과. 여러 건을 안전하게 구분할 수 없을 때는 합계를 추정하지 않는다. */
data class RefundEvidence(val latestDay: Long, val count: Int, val total: Long?, val latestPaymentId: String = "") {
    fun suggestedTotal(plan: RefundPromise): Long? = total?.takeIf { it > plan.confirmed && it <= plan.expected }
}

/**
 * 정산 목록에서는 취소 건이 사라지므로 현재 허용된 앱의 취소 알림을 직접 대조한다.
 * 과거 수기 누계까지 알림으로 설명되는 경우에만 전체 누계를 제안한다. 명세서 확인 전에는 기록이 바뀌지 않는다.
 */
fun FollowUp.refundEvidence(
    payments: List<Payment>, records: List<FollowUp>, contracts: List<Contract>,
    sources: Set<String>, hidden: Set<String>, today: Long, now: Long,
): RefundEvidence? {
    val plan = refund ?: return null
    if (outcome != Outcome.CHARGED || this !in records || sources.isEmpty()) return null
    // 같은 서비스의 다른 계정 또는 다른 환불 건에 이 알림을 다시 연결할 수 없다.
    if (contracts.count { it.merchantId == serviceId } > 1 || records.any {
        it.id != id && it.serviceId == serviceId && (it.outcome == Outcome.CHARGED ||
            (it.refund?.confirmedAtMillis ?: -1L) >= plan.recordedAtMillis)
    }) return null
    val visible = payments.filter {
        it.cancelled && it.amount in 1..RefundPromise.MAX_AMOUNT && it.merchantId == serviceId &&
            it.currency == plan.currency && it.source in sources && it.day in plan.recordedDay..today &&
            it.atMillis > plan.recordedAtMillis && it.atMillis <= now &&
            (it.channel != PaymentChannel.PLAY || channel == BillingChannel.GOOGLE_PLAY) &&
            (it.channel != PaymentChannel.APPLE || channel == BillingChannel.APPLE) &&
            "RECHARGE:${it.id}:$id" !in hidden
    }.distinct().sortedBy { it.atMillis }
    val since = plan.confirmedAtMillis ?: plan.recordedAtMillis
    val latest = visible.lastOrNull()?.takeIf { it.atMillis > since } ?: return null
    // 동일 금액 재통지, 카드·지갑의 중복 알림, 전액 취소와 부분 취소의 혼재는 직접 대조한다.
    val ambiguous = visible.size > 1 && (visible.any { !it.partial || it.source != latest.source } ||
        visible.distinctBy { it.id }.size != visible.size || visible.distinctBy { it.amount }.size != visible.size)
    val prior = visible.takeWhile { it.atMillis <= since }.sumOf { it.amount }
    val total = if (ambiguous || prior != plan.confirmed) null else visible.sumOf { it.amount }
    return RefundEvidence(latest.day, visible.size, total, latest.id)
}
