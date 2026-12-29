package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.subscriptionServices

/** A normalized local receipt. Only an allowlisted app label and optional merchant field, never a full message or card number. */
data class Payment(
    val id: String,
    val merchantId: String,
    val amount: Long, // smallest unit of [currency]
    val day: Long, // local epoch day at notification time
    val atMillis: Long,
    val cancelled: Boolean = false,
    val channel: PaymentChannel? = null,
    val source: String? = null,
    val shop: String? = null,
    val currency: Currency = Currency.KRW,
    /** 결제의 일부만 돌려받은 취소. 원래 결제는 줄어든 금액으로 남는다. */
    val partial: Boolean = false,
) {
    init { require(!partial || cancelled) }
    val displayMerchant: String get() = shop ?: merchantName(merchantId)
    val price: String get() = currency.format(amount)
    /** 이름 앞에 보여 줄 그림. */
    val mark: String get() = payeeMark(displayMerchant)
}

/**
 * 사용자가 직접 등록한 결제. 같은 서비스를 두 계정으로 쓰면 둘로 넘긴다.
 * 제외한 일정은 [active]가 false다. 이미 등록했다는 근거로는 쓰지 않는다.
 */
data class Contract(
    val id: String,
    val merchantId: String,
    val amount: Long,
    val day: Int,
    val currency: Currency = Currency.KRW,
    val active: Boolean = true,
    /** 목록에 없는 결제처. 이때 [merchantId]는 [SHOP]이다. */
    val shop: String? = null,
    /** 몇 달에 한 번 결제하는지. */
    val every: Int = 1,
    /** 사용자가 이 결제로 연결한 다른 상점 이름. */
    val aliases: Set<String> = emptySet(),
    /** 합계에서 제외하기 시작한 달. 제외한 적이 없으면 null. */
    val excludedFrom: YearMonth? = null,
) {
    /** 통신 요금처럼 다른 결제에 포함돼 따로 내지 않는 구독. */
    val included get() = amount == 0L
}

/** 사용자가 연결한 상점 이름을 등록한 결제의 이름으로 바꾼다. 감지, 합계와 답변이 모두 이 결과를 쓴다. */
fun List<Payment>.resolved(contracts: List<Contract>): List<Payment> {
    val linked = contracts.filter { it.aliases.isNotEmpty() }
    if (linked.isEmpty()) return this
    return map { payment ->
        if (payment.merchantId != SHOP || payment.shop == null) return@map payment
        val owner = linked.firstOrNull { contract -> contract.aliases.any { sameShop(it, payment.shop) } } ?: return@map payment
        payment.copy(merchantId = owner.merchantId, shop = owner.shop)
    }
}

const val SHOP = "shop"

/** 띄어쓰기와 기호, 회사 표시가 달라도 같은 상점으로 본다. */
fun shopKey(name: String): String =
    name.uppercase().replace("(주)", "").replace("㈜", "").replace("주식회사", "").filter { it.isLetterOrDigit() }

private val branchName = Regex("[가-힣A-Z0-9]{0,11}점")

/** "한빛헬스장"과 "한빛헬스장 강남점"은 같고 "한빛헬스장PT"는 다르다. */
fun sameShop(name: String, other: String?): Boolean {
    if (other == null) return false
    val (short, long) = listOf(shopKey(name), shopKey(other)).sortedBy { it.length }
    if (short.isEmpty()) return false
    return short == long || short.length >= 3 && long.startsWith(short) && branchName.matches(long.removePrefix(short))
}

/** 지점 이름을 뺀 상호. 여러 지점에서 쓴 돈을 한곳으로 묶을 때 쓴다. */
fun shopBrand(name: String): String = MerchantName.brandOf(name)

/** 알림에서 읽은 가맹점의 이름. 기기 밖으로 보낼 문장에서 가릴 때 쓴다. */
fun List<Payment>.shopNames(): List<String> = mapNotNull { it.shop }.flatMap { listOf(it, shopBrand(it)) }.distinct()

enum class PaymentChannel(val label: String, vararg val aliases: String) {
    PLAY("Google Play", "GOOGLE PLAY", "GOOGLEPLAY", "구글 플레이", "구글플레이", "GOOGLE*PLAY"),
    APPLE("Apple 결제", "APPLE.COM/BILL", "ITUNES.COM/BILL", "APP STORE", "앱스토어", "APPLE 결제"),
    NAVER("네이버페이", "네이버페이", "NAVER PAY", "NAVERPAY", "N PAY", "NPAY", "NPAY 머니", "N PAY 머니", "네이버파이낸셜", "네이버페이머니", "네이버페이 포인트", "네이버페이포인트"),
    KAKAO("카카오페이", "카카오페이", "KAKAOPAY", "KAKAO PAY", "카카오페이머니"),
    TOSS("토스페이", "토스페이", "TOSSPAY", "TOSS PAY", "비바리퍼블리카", "토스페이머니"),
    SAMSUNG("삼성페이", "삼성페이", "SAMSUNG PAY"),
    INICIS("KG이니시스", "KG이니시스", "KG INICIS", "이니시스", "케이지이니시스"),
    KCP("NHN KCP", "NHN KCP", "KCP", "엔에이치엔케이씨피", "한국사이버결제"),
    TOSS_PG("토스페이먼츠", "토스페이먼츠", "TOSS PAYMENTS"),
    NICE("나이스페이먼츠", "나이스페이먼츠", "NICE페이먼츠", "나이스페이", "NICEPAY"),
    PAYCO("페이코", "페이코", "PAYCO"),
    COUPANG("쿠팡페이", "쿠팡페이"),
    DANAL("다날", "다날"),
    MOBILIANS("KG모빌리언스", "KG모빌리언스", "모빌리언스"),
}

/**
 * Why a completed payment could not be read. Only counts per app, month and reason are kept,
 * never the merchant, the amount or any part of the message.
 */
enum class MissReason(val label: String) {
    FOREIGN("외화 금액이 불분명"),
    SEVERAL("여러 건을 묶은 알림"),
    INSTALLMENT("할부나 부분 결제"),
    BENEFIT("할인·적립 문구가 섞인 알림"),
    STATUS("승인·취소가 불분명"),
    AMOUNT("금액이 불분명"),
    SHOP("결제처가 불분명"),
}

enum class SignalKind { RECHARGE, DUPLICATE, SEPARATE, INCREASE, RECURRING }

/**
 * One hypothesis for review. Amounts are in the currency of [payment]. A signal cannot change a manual record.
 * An increase without [earlierMillis] compares a yearly or quarterly charge with the registered amount, because
 * the earlier notification is no longer kept. [SignalKind.SEPARATE] is a charge for a subscription registered as
 * included in another bill.
 * A recurring signal keeps [previousAmount] when a rise is too small, or too usual for the bill, to suggest a new price. [contractId] is the registered charge it most likely belongs to.
 */
data class Signal(
    val kind: SignalKind,
    val payment: Payment,
    val previousAmount: Long? = null,
    val count: Int = 1,
    val reviewId: String? = null,
    val earlierMillis: Long? = null,
    val contractId: String? = null,
) {
    val id get() = "${kind.name}:${payment.id}:${reviewId.orEmpty()}"
    val merchantId get() = payment.merchantId
    val name get() = payment.displayMerchant
}

fun merchantName(id: String): String = when (id) {
    SHOP -> "가맹점 미확인"
    "mobile" -> "통신비"
    "power" -> "전기요금"
    "insurance" -> "보험료"
    else -> subscriptionServices.firstOrNull { it.id == id }?.name ?: "결제처"
}
