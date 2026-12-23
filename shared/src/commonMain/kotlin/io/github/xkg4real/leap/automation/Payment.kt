package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.subscriptionServices

/** A normalized local receipt. Only an allowlisted app label and optional merchant field, never a full message or card number. */
data class Payment(
    val id: String,
    val merchantId: String,
    val amount: Int,
    val day: Long, // local epoch day at notification time
    val atMillis: Long,
    val cancelled: Boolean = false,
    val channel: PaymentChannel? = null,
    val source: String? = null,
    val shop: String? = null,
) {
    val displayMerchant: String get() = shop ?: merchantName(merchantId)
}

enum class PaymentChannel(val label: String, vararg val aliases: String) {
    PLAY("Google Play", "GOOGLE PLAY", "GOOGLEPLAY", "구글 플레이", "구글플레이"),
    APPLE("Apple 결제", "APPLE.COM/BILL", "ITUNES.COM/BILL", "APP STORE", "앱스토어"),
    NAVER("네이버페이", "네이버페이", "NAVER PAY", "NAVERPAY", "N PAY"),
    KAKAO("카카오페이", "카카오페이", "KAKAOPAY", "KAKAO PAY"),
    TOSS("토스페이", "토스페이", "TOSSPAY", "TOSS PAY"),
    SAMSUNG("삼성페이", "삼성페이", "SAMSUNG PAY"),
    INICIS("KG이니시스", "KG이니시스", "KG INICIS", "이니시스"),
    KCP("NHN KCP", "NHN KCP", "KCP"),
    TOSS_PG("토스페이먼츠", "토스페이먼츠", "TOSS PAYMENTS"),
}

/**
 * Why a completed payment could not be read. Only counts per app, month and reason are kept,
 * never the merchant, the amount or any part of the message.
 */
enum class MissReason(val label: String) {
    FOREIGN("외화 결제"),
    SEVERAL("여러 건을 묶은 알림"),
    INSTALLMENT("할부나 부분 결제"),
    BENEFIT("할인·적립 문구가 섞인 알림"),
    STATUS("승인·취소가 불분명"),
    AMOUNT("금액이 불분명"),
    SHOP("결제처가 불분명"),
}

enum class SignalKind { RECHARGE, DUPLICATE, INCREASE, RECURRING }

/**
 * One hypothesis for review. Amounts are in KRW. A signal cannot change a manual record.
 * A recurring signal keeps [previousAmount] when a rise is too small, or too usual for the bill, to suggest a new price.
 */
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
    "shop" -> "가맹점 미확인"
    "mobile" -> "통신비"
    "power" -> "전기요금"
    "insurance" -> "보험료"
    else -> subscriptionServices.firstOrNull { it.id == id }?.name ?: "결제처"
}
