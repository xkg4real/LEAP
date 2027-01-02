package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.concept.ConceptUiState

internal data class RefundArrival(val record: FollowUp, val evidence: RefundEvidence)

internal data class Attention(
    val refunds: List<RefundArrival> = emptyList(),
    val spending: PersonalSpending = PersonalSpending(false, emptyList()),
    val incomplete: Boolean = false,
)

/** 화면과 수신 시점에 같은 기준을 쓴다. 알림 선택을 철회한 앱의 과거 결제도 계산에서 뺀다. */
internal fun ConceptUiState.attention(journal: DetectionState, missed: Boolean, now: Long): Attention {
    if (demo || !journal.enabled || journal.sources.isEmpty()) return Attention()
    if (missed) return Attention(incomplete = true)
    val sources = journal.sources.mapNotNull(paymentSources::get).toSet()
    val visible = journal.payments.filter {
        it.source in sources && (it.merchantId != SHOP || journal.includeShops)
    }.resolved(contracts)
    val unknown = journal.misses.filter { it.count > 0 && it.source in journal.sources }
        .mapNotNull { paymentSources[it.source] }.toSet()
    val refunds = records.mapNotNull { record ->
        val plan = record.refund ?: return@mapNotNull null
        if (record.inquiryDueDay == null) return@mapNotNull null
        val evidence = record.refundEvidence(visible, records, contracts, sources, journal.dismissed, today, now)
            ?: return@mapNotNull null
        val receipt = visible.singleOrNull { it.id == evidence.latestPaymentId } ?: return@mapNotNull null
        if (evidence.suggestedTotal(plan) == null || receipt.source in unknown ||
            !receipt.partial && receipt.amount != plan.expected) return@mapNotNull null
        RefundArrival(record, evidence)
    }
    val spending = personalSpending(visible, sources - unknown, journal.includeShops, journal.dismissed, today, now)
    return Attention(refunds, spending, unknown.isNotEmpty())
}
