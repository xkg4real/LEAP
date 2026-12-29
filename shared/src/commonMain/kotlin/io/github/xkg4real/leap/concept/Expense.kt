package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.Contract
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeMark
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

enum class Bank(val id: String, val label: String) {
    HANA("hana", "하나은행"),
}

const val MAX_PRICE = 100_000_000L
const val MAX_EXPENSES = 200
const val MAX_NAME = 30
const val MAX_ALIASES = 10
/** 몇 달에 한 번 내는지. 모두 12의 약수라 1년 금액이 원 단위로 떨어진다. */
val CYCLES = listOf(1, 2, 3, 6, 12)
fun cycleName(every: Int) = when (every) { 1 -> "매월"; 12 -> "매년"; else -> "${every}개월마다" }

/**
 * One recurring charge. A service used by two accounts is two charges with the same [service].
 * An amount of zero is a subscription [included] in another bill, such as a phone plan.
 * The first charge of a catalog service keeps the catalog ID, as every release before 0.9 saved it.
 */
data class Expense(
    val id: String,
    val name: String,
    val amount: Long, // smallest unit of [currency]
    val day: Int,
    val fixed: Boolean = false,
    val previous: Long = amount,
    val autoDebit: Bank? = null,
    val remind: Boolean = false,
    val excludedFrom: YearMonth? = null,
    val service: String = id,
    val label: String = "",
    val currency: Currency = Currency.KRW,
    /** The shop name read from a notification. The user may have given the item another [name]. */
    val merchant: String = "",
    /** Months between two charges. */
    val every: Int = 1,
    /** Epoch day of a known charge. Nothing is counted before it. A plain monthly charge has none. */
    val first: Long? = null,
    /** The user is on a free trial until [first]. */
    val trial: Boolean = false,
    /** Other shop names the user linked to this charge. */
    val aliases: Set<String> = emptySet(),
) {
    init {
        require(every in CYCLES)
        // The day may be earlier than the first charge only while a short month is shown.
        if (first == null) require(every == 1 && !trial) else require(day <= LocalDate.ofEpochDay(first).dayOfMonth)
        if (amount == 0L) require(first == null && !remind)
        require(aliases.size <= MAX_ALIASES && aliases.all { it.isNotBlank() && it.length <= 60 })
        if (custom) require(validName(name, MAX_NAME))
        require(merchant.isEmpty() || custom)
        if (label.isNotEmpty()) require(validName(label, 12))
    }

    val custom get() = service == CUSTOM_SERVICE
    val title get() = if (label.isEmpty()) name else "$name · $label"
    val price get() = currency.format(amount)
    /** 이름 앞에 보여 줄 그림. */
    val mark get() = expenseMark(name, merchant)
    fun activeIn(month: YearMonth) = excludedFrom == null || month < excludedFrom
    val included get() = amount == 0L
    fun inTrial(today: Long) = trial && first != null && today < first
    /** 결제를 이미 등록한 항목과 맞춰 볼 때 쓰는 값. */
    fun contract(month: YearMonth) = Contract(id, if (custom) SHOP else service, amount, day, currency, activeIn(month),
        if (custom) merchant.ifEmpty { name } else null, every, aliases, excludedFrom)

    private fun monthsFrom(month: YearMonth) =
        if (first == null) 0L else YearMonth.from(LocalDate.ofEpochDay(first)).monthsUntil(month)
    fun billedIn(month: YearMonth) = !included && activeIn(month) && monthsFrom(month).let { it >= 0 && it % every == 0L }

    /** The first charge on or after [from]. None for an included or excluded item. */
    fun nextCharge(from: LocalDate): LocalDate? {
        if (included) return null
        var month = YearMonth.from(from)
        val passed = monthsFrom(month)
        if (passed < 0) month = month.minusMonths(passed)
        else if (passed % every != 0L) month = month.plusMonths(every - passed % every)
        fun on(month: YearMonth) = month.atDay(minOf(day, month.lengthOfMonth()))
        if (on(month) < from) month = month.plusMonths(every.toLong())
        return on(month).takeIf { activeIn(month) }
    }

    /** Days of warning before a charge the user may want to stop: the end of a trial, or a half-year or longer. */
    private fun leadDays(charge: LocalDate) = when {
        trial && charge.toEpochDay() == first -> 2L
        every >= 6 -> 7L
        else -> 0L
    }
    /** The day an early reminder is sent for [charge], if it has one. */
    fun warnsOn(charge: LocalDate): LocalDate? = leadDays(charge).takeIf { it > 0 }?.let(charge::minusDays)

    /** "매월 5일", "매년 3월 5일", "3개월마다 5일" */
    val cycle get() = when {
        included -> "다른 요금에 포함"
        every == 12 && first != null -> "매년 ${LocalDate.ofEpochDay(first).monthValue}월 ${day}일"
        else -> "${cycleName(every)} ${day}일"
    }

    fun charge(today: LocalDate): SampleCharge {
        val month = YearMonth.from(today)
        return SampleCharge(id, name, amount, day.coerceAtMost(month.lengthOfMonth()), fixed, previous, service, label, currency, merchant,
            every, billedIn(month), nextCharge(today)?.toEpochDay(), inTrial(today.toEpochDay()), first, excludedFrom, day)
    }

    companion object {
        fun validName(text: String, limit: Int) = text.isNotBlank() && text == text.trim() && text.length <= limit &&
            text.none { it.isISOControl() } && !PrivateInput.mayContainSecret(text)
    }
}

private val housing = listOf("월세", "임대료", "관리비")

/** 정기지출의 그림. 월세와 관리비는 전기요금과 같은 공과금이지만 전구 대신 집을 보여 준다. */
fun expenseMark(vararg names: String): String = payeeMark(*names).let { mark ->
    if (mark == PayeeCategory.UTILITY.mark && names.any { name -> housing.any { it in name } }) PayeeCategory.HOME.mark else mark
}

/** 지난달 금액과 견준 말. */
fun monthChange(amount: Long, previous: Long): String = when {
    amount == previous -> "지난달과 같아요"
    amount > previous -> "지난달보다 ${won(amount - previous)} 늘었어요"
    else -> "지난달보다 ${won(previous - amount)} 줄었어요"
}

/** Won only. The app has no exchange rate, so foreign charges are always shown next to this sum. */
fun List<Expense>.wonTotal(): Long = filter { it.currency == Currency.KRW }.sumOf { it.amount }
fun List<Expense>.foreign() = filter { it.currency != Currency.KRW }.sumByCurrency({ it.currency }, { it.amount })
fun List<Expense>.sums() = sumByCurrency({ it.currency }, { it.amount })
/** What the charges cost in an average month, including yearly ones and trials that will turn into charges. */
fun List<Expense>.monthlyAverage() =
    sumByCurrency({ it.currency }, { it.amount * (12 / it.every) }).mapValues { (it.value + 6) / 12 }
