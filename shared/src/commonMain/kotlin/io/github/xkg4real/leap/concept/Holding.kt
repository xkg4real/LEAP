package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetBalance
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.STALE_DAYS
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import kotlin.math.abs

const val MAX_ASSET = 999_999_999_999L
const val MAX_HOLDINGS = 100
private const val KEPT_MONTHS = 120
/** Days before a maturity date the app starts to mention it. */
const val MATURITY_LEAD = 7L

/**
 * One balance the user keeps up to date by hand. Nothing here comes from a bank or a notification.
 * [history] keeps the last amount entered in each month, so an old month is never recalculated.
 */
data class Holding(
    val id: String,
    val kind: AssetKind,
    val name: String,
    val history: Map<YearMonth, Long>,
    /** Epoch day the latest amount was entered or confirmed. */
    val checkedDay: Long,
    val maturity: Long? = null,
    val remind: Boolean = false,
) {
    init {
        require(id.isNotBlank() && Expense.validName(name, 24))
        require(history.size in 1..KEPT_MONTHS && history.values.all { it in 0..MAX_ASSET })
        require(history.keys.max() == YearMonth.from(LocalDate.ofEpochDay(checkedDay)))
        require(maturity == null || kind.matures && LocalDate.ofEpochDay(maturity).year in 2000..2199)
        require(!remind || maturity != null)
    }

    val amount get() = history.getValue(history.keys.max())

    /** The amount at the end of [month]. Null before the first record. */
    fun at(month: YearMonth): Long? = history.keys.filter { it <= month }.maxOrNull()?.let(history::getValue)

    fun record(amount: Long, today: Long): Holding {
        val month = YearMonth.from(LocalDate.ofEpochDay(today))
        val kept = (history.filterKeys { it < month } + (month to amount)).entries.sortedBy { it.key }.takeLast(KEPT_MONTHS)
        return copy(history = kept.associate { it.key to it.value }, checkedDay = today)
    }

    fun stale(today: Long) = amount > 0 && today - checkedDay >= STALE_DAYS

    /** The product ended and the amount has not been confirmed since. */
    fun ended(today: Long) = amount > 0 && maturity != null && maturity < today && checkedDay < maturity
    fun endsSoon(today: Long) = amount > 0 && maturity != null && maturity - today in 0..MATURITY_LEAD

    /** 목록에서 이름 아래에 적는 설명. 언제 확인한 금액인지 늘 함께 보여 준다. */
    fun summary(today: Long): String {
        val end = maturity?.takeIf { amount > 0 }?.let { if (it < today) "만기 지남" else "만기 ${shortDate(it, today)}" }
        val checked = shortDate(checkedDay, today) + if (stale(today)) " 뒤로 확인 안 함" else " 확인"
        return listOfNotNull(kind.label.takeIf { it != name }, end, checked).joinToString(" · ")
    }

    fun balance(today: LocalDate) = AssetBalance(name, kind, amount, checkedDay, at(YearMonth.from(today).minusMonths(1)), maturity)
}

/** 답변이 읽어도 되는 잔액. 이번 달에 비운 항목도 달라진 까닭을 설명하므로 남긴다. */
fun List<Holding>.balances(today: LocalDate): List<AssetBalance> =
    map { it.balance(today) }.filter { it.amount > 0 || (it.before ?: 0) > 0 }

private fun Holding.signed(value: Long) = if (kind.debt) -value else value

/** Assets minus loans at the end of [month]. Null if nothing was recorded by then. */
fun List<Holding>.net(month: YearMonth): Long? =
    mapNotNull { item -> item.at(month)?.let(item::signed) }.takeIf { it.isNotEmpty() }?.sum()

data class NetChange(val amount: Long, /** Items first recorded this month. They are not part of [amount]. */ val added: Int)

/** Compares only what was recorded in both months. A newly typed account is not a gain. */
fun List<Holding>.change(month: YearMonth): NetChange? {
    val (known, added) = partition { it.at(month.minusMonths(1)) != null }
    if (known.isEmpty()) return null
    return NetChange(known.sumOf { it.signed(it.at(month)!!) - it.signed(it.at(month.minusMonths(1))!!) }, added.size)
}

/** 달라진 금액. 늘었으면 +, 줄었으면 −를 붙인다. */
fun signedWon(amount: Long) = (if (amount > 0) "+" else if (amount < 0) "−" else "") + won(abs(amount))

/** 자산 목록 맨 위에 보여 주는 합계. [change]는 견줄 지난달 금액이 있을 때만 있다. */
data class HoldingTotal(val title: String, val amount: String, val change: String?)

fun List<Holding>.overview(month: YearMonth): HoldingTotal {
    val before = "${month.minusMonths(1).monthValue}월 말"
    return HoldingTotal(
        if (any { it.kind.debt && it.amount > 0 }) "순자산" else "자산 합계", won(net(month) ?: 0L),
        change(month)?.amount?.let { if (it == 0L) "${before}과 같아요" else "${before}보다 ${signedWon(it)}" },
    )
}

/** 자산 종류 하나의 합계와 비율. 대출은 넣지 않는다. */
data class AssetShare(val kind: AssetKind, val amount: Long, val share: String)

/** 금액이 있는 종류만 정해진 순서로 돌려준다. 다른 자산이 남아 있으면 반올림해도 100%라고 쓰지 않는다. */
fun List<Holding>.shares(): List<AssetShare> {
    val parts = AssetKind.entries.filterNot { it.debt }
        .map { kind -> kind to filter { it.kind == kind }.sumOf { it.amount } }.filter { it.second > 0 }
    val total = parts.sumOf { it.second }
    return parts.map { (kind, amount) ->
        val share = ((amount * 1000 + total / 2) / total).coerceAtMost(if (amount < total) 999 else 1000)
        AssetShare(kind, amount, if (share == 0L) "0.1% 미만" else "${share / 10}.${share % 10}%")
    }
}

/** Net worth of up to [count] months ending in [month], oldest first. Months without any record are left out. */
fun List<Holding>.months(month: YearMonth, count: Int): List<Pair<YearMonth, Long>> =
    (count - 1 downTo 0).map { month.minusMonths(it.toLong()) }.mapNotNull { m -> net(m)?.let { m to it } }

fun validAssetName(text: String) = Expense.validName(text, 24) && !PrivateInput.mayContainSecret(text)
