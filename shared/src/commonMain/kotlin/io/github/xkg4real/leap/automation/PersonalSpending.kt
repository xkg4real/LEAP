package io.github.xkg4real.leap.automation

/** 현재 선택한 앱의 관측 범위에서만 보는 비교다. 부정 사용 여부를 판정하지 않는다. */
data class UnusualPayment(val payment: Payment, val median: Long, val samples: Int, val days: Long)

data class PersonalSpending(val comparable: Boolean, val unusual: List<UnusualPayment>)

private data class SpendingGroup(
    val source: String?, val merchant: String, val shop: String?, val currency: Currency, val channel: PaymentChannel?,
)

/**
 * 90일 보관 범위 안의 과거 5일 이상, 첫날부터 마지막 날까지 최소 28일이 있어야 비교한다.
 * 같은 날 여러 건이면 그날을 기준에서 빼고, 부분 취소로 금액이 달라진 원거래도 기준이나 후보로 삼지 않는다.
 */
fun personalSpending(
    payments: List<Payment>, sources: Set<String>, includeShops: Boolean,
    hidden: Set<String>, today: Long, now: Long,
): PersonalSpending {
    val allowed = payments.filter {
        it.source in sources && it.day in today - 89..today && it.atMillis in 0..now && it.amount > 0
    }
    val hiddenIds = hidden.mapNotNull { key -> key.takeUnless { it.startsWith("bank:") }?.substringAfter(':')?.substringBefore(':') }.toSet()
    val eligible = allowed.filter {
        !it.cancelled && it.id !in hiddenIds && it.id.isNotBlank() &&
            (it.merchantId != SHOP || includeShops && !it.shop?.let(::shopKey).isNullOrBlank())
    }
    // 파서가 서로 다른 앱에서 받은 같은 승인과 취소를 먼저 정리한다.
    val groups = PaymentDetector.settled(allowed).filter { it in eligible }.groupBy {
        SpendingGroup(it.source, it.merchantId, it.shop?.let(::shopKey), it.currency, it.channel)
    }
    var comparable = false
    val unusual = mutableListOf<UnusualPayment>()
    for (group in groups.values) {
        val daily = group.groupBy { it.day }.values.mapNotNull { it.singleOrNull() }.sortedBy { it.day }
        val history = daily.filter { it.day < today }
        if (history.size < 5 || history.last().day - history.first().day < 28) continue
        for (candidate in daily.filter { it.day >= today - 1 }) {
            val baseline = history.filter { it.day < candidate.day }
            if (baseline.size < 5) continue
            val days = baseline.last().day - baseline.first().day
            if (days < 28) continue
            comparable = true
            val values = baseline.map { it.amount }.sorted()
            val middle = values.size / 2
            val low = values[(values.size - 1) / 2]
            val median = low + (values[middle] - low) / 2
            if (candidate.amount / 3 < median || candidate.amount <= values.last()) continue
            // 같은 날 같은 결제를 다른 카드 앱도 알렸다면 어느 한쪽을 임의로 고르지 않는다.
            if (eligible.count {
                    it.day == candidate.day && it.currency == candidate.currency && it.amount == candidate.amount &&
                        it.merchantId == candidate.merchantId && it.shop == candidate.shop
                } != 1) continue
            unusual += UnusualPayment(candidate, median, baseline.size, days)
        }
    }
    return PersonalSpending(comparable, unusual.sortedByDescending { it.payment.atMillis })
}
