package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.date.LocalDate
import kotlin.math.abs

enum class SpendKind(val label: String) { SUBSCRIPTION("구독"), FIXED("고정비"), SHOP("일반 결제") }

/** 기간 안의 승인에서 취소를 뺀 결제. 통화는 섞지 않는다. */
class SpendPeriod internal constructor(val from: LocalDate, val to: LocalDate, private val items: List<Pair<SpendKind, Payment>>) {
    val count get() = items.size
    fun of(kind: SpendKind) = of(setOf(kind))
    internal fun of(kinds: Set<SpendKind>) = SpendPeriod(from, to, items.filter { it.first in kinds })
    internal fun where(match: (Payment) -> Boolean) = SpendPeriod(from, to, items.filter { match(it.second) })
    val sums: Map<Currency, Long> get() = items.sumByCurrency({ it.second.currency }, { it.second.amount })
    val won: Long get() = sums[Currency.KRW] ?: 0L
    val label: String get() = "${from.monthValue}월 ${from.dayOfMonth}" + if (from == to) "일" else "~${to.dayOfMonth}일"

    /** 결제한 날과 금액. 최근 것부터 다섯 건만 보여 준다. */
    internal fun dates(): List<String> = items.map { it.second }.sortedByDescending { it.atMillis }.let { all ->
        all.take(5).map { payment -> LocalDate.ofEpochDay(payment.day).let { "${it.monthValue}월 ${it.dayOfMonth}일 · ${payment.price}" } } +
            listOfNotNull("외 ${all.size - 5}건".takeIf { all.size > 5 }) }

    internal fun payments(): List<Payment> = items.map { it.second }

    /** 많이 쓴 곳부터. 외화는 원화와 견줄 수 없으므로 뒤에 둔다. */
    fun places(): List<SpendPlace> = items.groupBy { (_, payment) -> shopBrand(payment.displayMerchant) to payment.currency }
        .map { (key, group) -> SpendPlace(key.first, group.first().first, key.second, group.sumOf { it.second.amount }, group.size,
            group.first().second.mark) }
        .sortedWith(compareBy<SpendPlace> { it.currency }.thenByDescending { it.amount }.thenBy { it.name })
}

class SpendPlace(val name: String, val kind: SpendKind, val currency: Currency, val amount: Long, val count: Int, val icon: String)

/**
 * 이번 달과 지난달의 결제 알림 비교. 달이 끝나지 않았으므로 지난달도 같은 날짜까지만 더한다.
 * 알림이 없거나 읽지 못한 결제는 들어 있지 않다. 실제 청구액이라고 부르지 않는다.
 */
class SpendingReport(payments: List<Payment>, charges: List<SampleCharge>, today: LocalDate) {
    private val start = today.withDayOfMonth(1)
    private val before = start.minusMonths(1)
    private val settled = PaymentDetector.settled(payments).map { spendKind(it, charges) to it }
    private fun period(from: LocalDate, to: LocalDate) =
        SpendPeriod(from, to, settled.filter { it.second.day in from.toEpochDay()..to.toEpochDay() })

    val current = period(start, today)
    val previous = period(before, start.minusDays(1))
    val same = period(before, before.withDayOfMonth(minOf(today.dayOfMonth, before.lengthOfMonth())))

    /** 두 날 사이에 쓴 돈. "지난주"나 "최근 7일"처럼 달과 맞지 않는 기간에 쓴다. */
    internal fun within(from: LocalDate, to: LocalDate) = period(from, to)

    /** 저장된 첫 결제가 지난달 1일보다 늦으면 그 전 결제를 놓쳤을 수 있다. */
    val since: LocalDate? = payments.minOfOrNull { it.day }?.let { LocalDate.ofEpochDay(it) }
    val partial get() = since != null && since > before && since <= previous.to

    /** 기록이 지난달 같은 기간이 끝난 뒤에 시작됐으면 0원끼리 견주게 되므로 비교하지 않는다. */
    val comparable get() = previous.count > 0 && since!! <= same.to
}

/** 직접 등록한 결제처는 등록한 분류를 따른다. 나머지 상점은 일반 결제다. */
fun spendKind(payment: Payment, charges: List<SampleCharge>): SpendKind = when (payment.merchantId) {
    in fixedBills.values -> SpendKind.FIXED
    "shop" -> charges.firstOrNull { it.service == CUSTOM_SERVICE && sameShop(it.merchant.ifEmpty { it.name }, payment.shop) }
        ?.let { if (it.fixed) SpendKind.FIXED else SpendKind.SUBSCRIPTION } ?: SpendKind.SHOP
    else -> SpendKind.SUBSCRIPTION
}

/** "12,300원 늘었어요". 통화마다 따로 적는다. */
fun changeText(now: Map<Currency, Long>, before: Map<Currency, Long>): String =
    (now.keys + before.keys).sorted().map { currency ->
        val change = (now[currency] ?: 0L) - (before[currency] ?: 0L)
        currency to change
    }.filter { it.second != 0L }.let { changes ->
        if (changes.isEmpty()) "같아요"
        else changes.joinToString(", ") { (currency, change) -> currency.format(abs(change)) + if (change > 0) " 늘었어요" else " 줄었어요" }
    }
