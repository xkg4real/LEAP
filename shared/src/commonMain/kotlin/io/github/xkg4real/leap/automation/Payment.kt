package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.subscriptionServices

/** A normalized local receipt. No original text, sender, notification key or card number. */
data class Payment(
    val id: String,
    val merchantId: String,
    val amount: Int,
    val day: Long, // local epoch day at notification time
    val atMillis: Long,
    val cancelled: Boolean = false,
)

enum class SignalKind { RECHARGE, DUPLICATE, INCREASE, RECURRING }

/** One hypothesis for review. Amounts are in KRW. A signal cannot change a manual record. */
data class Signal(
    val kind: SignalKind,
    val payment: Payment,
    val previousAmount: Int? = null,
    val count: Int = 1,
    val reviewId: String? = null,
    val earlierMillis: Long? = null,
) {
    val id get() = "${kind.name}:${payment.id}:${reviewId.orEmpty()}"
    val merchantId get() = payment.merchantId
}

fun merchantName(id: String): String = when (id) {
    "mobile" -> "통신비"
    "power" -> "전기요금"
    "insurance" -> "보험료"
    else -> subscriptionServices.firstOrNull { it.id == id }?.name ?: "결제처"
}
