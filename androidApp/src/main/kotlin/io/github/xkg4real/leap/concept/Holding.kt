package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetBalance
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.STALE_DAYS
import java.time.LocalDate
import java.time.YearMonth

internal const val MAX_ASSET = 999_999_999_999L
internal const val MAX_HOLDINGS = 100
private const val KEPT_MONTHS = 120
/** Days before a maturity date the app starts to mention it. */
internal const val MATURITY_LEAD = 7L

/**
 * One balance the user keeps up to date by hand. Nothing here comes from a bank or a notification.
 * [history] keeps the last amount entered in each month, so an old month is never recalculated.
 */
internal data class Holding(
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
        val kept = (history.filterKeys { it < month } + (month to amount)).toSortedMap().entries.toList().takeLast(KEPT_MONTHS)
        return copy(history = kept.associate { it.key to it.value }, checkedDay = today)
    }

    fun stale(today: Long) = amount > 0 && today - checkedDay >= STALE_DAYS

    /** The product ended and the amount has not been confirmed since. */
    fun ended(today: Long) = amount > 0 && maturity != null && maturity < today && checkedDay < maturity
    fun endsSoon(today: Long) = amount > 0 && maturity != null && maturity - today in 0..MATURITY_LEAD

    fun balance(today: LocalDate) = AssetBalance(name, kind, amount, checkedDay, at(YearMonth.from(today).minusMonths(1)), maturity)
}

private fun Holding.signed(value: Long) = if (kind.debt) -value else value

/** Assets minus loans at the end of [month]. Null if nothing was recorded by then. */
internal fun List<Holding>.net(month: YearMonth): Long? =
    mapNotNull { item -> item.at(month)?.let(item::signed) }.takeIf { it.isNotEmpty() }?.sum()

internal data class NetChange(val amount: Long, /** Items first recorded this month. They are not part of [amount]. */ val added: Int)

/** Compares only what was recorded in both months. A newly typed account is not a gain. */
internal fun List<Holding>.change(month: YearMonth): NetChange? {
    val (known, added) = partition { it.at(month.minusMonths(1)) != null }
    if (known.isEmpty()) return null
    return NetChange(known.sumOf { it.signed(it.at(month)!!) - it.signed(it.at(month.minusMonths(1))!!) }, added.size)
}

/** Net worth of up to [count] months ending in [month], oldest first. Months without any record are left out. */
internal fun List<Holding>.months(month: YearMonth, count: Int): List<Pair<YearMonth, Long>> =
    (count - 1 downTo 0).map { month.minusMonths(it.toLong()) }.mapNotNull { m -> net(m)?.let { m to it } }

internal fun validAssetName(text: String) = Expense.validName(text, 24) && !PrivateInput.mayContainSecret(text)
