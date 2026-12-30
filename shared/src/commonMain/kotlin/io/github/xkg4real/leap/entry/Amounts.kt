package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate

/** 붙여 넣은 쉼표와 띄어쓰기, 단위는 뺀다. 다른 글자는 그대로 두어 잘못 적었다고 알린다. */
fun typedAmount(text: String) = text.filterNot { it == ',' || it.isWhitespace() }.removePrefix("₩").removeSuffix("원")

/** 앞에서 이어지는 숫자에 세 자리마다 쉼표를 넣는다. 소수점 아래와 다른 글자는 그대로 둔다. */
fun groupedAmount(text: String): String {
    val digits = text.takeWhile { it in '0'..'9' }.length
    return buildString {
        text.forEachIndexed { index, char ->
            if (index in 1..<digits && (digits - index) % 3 == 0) append(',')
            append(char)
        }
    }
}

/** 만 원이 넘는 금액은 0을 세지 않아도 되게 "300만 원"으로 한 번 더 적는다. */
fun amountReading(amount: Long?): String? = amount?.takeIf { it >= 10_000 }?.let(::koreanAmount)

/** 금액에 바로 더하는 단추. [spoken]은 화면 읽기로 읽는 말이고 [size]는 그 통화의 가장 작은 단위로 센 금액이다. */
class AmountChip(val label: String, val spoken: String, val size: Long)

fun wonChips(sizes: List<Long>) = sizes.map { AmountChip("+${short(it)}", "${short(it)} 원 더하기", it) }

private fun short(amount: Long): String {
    val (size, name) = when {
        amount % 100_000_000 == 0L -> 100_000_000L to "억"
        amount % 10_000 == 0L -> 10_000L to "만"
        else -> 1_000L to "천"
    }
    return Currency.KRW.format(amount / size).removeSuffix("원") + name
}

/** 정기지출에 더하는 단추. 집에 드는 돈은 천 원씩 더해서 닿지 않아 원화를 열 배씩 더한다. */
fun Currency.chips(housing: Boolean): List<AmountChip> {
    if (this == Currency.KRW) return wonChips(listOf(1_000L, 5_000L, 10_000L).map { if (housing) it * 10 else it })
    return listOf(100L, 500L, 1_000L).map { size ->
        val shown = if (digits == 0) "$size" else "${size / 100}"
        AmountChip("+$shown", "$shown $label 더하기", size)
    }
}

/** 지금 적힌 글자에 더한다. 숫자로 읽지 못하면 0부터 더한다. */
fun Currency.added(text: String, size: Long): String =
    plain(((if (this == Currency.KRW) text.toLongOrNull() else parse(text)) ?: 0) + size)

/** 고른 날에서 몇 달 뒤로 옮기는 단추. */
class TermChip(val months: Int, val label: String, val spoken: String)

fun termChips(months: List<Int>) = months.map { count ->
    val name = if (count % 12 == 0) "${count / 12}년" else "${count}개월"
    TermChip(count, "+$name", "$name 뒤로")
}

/** 아직 고르지 않았으면 오늘부터 센다. */
fun later(day: Long?, today: Long, months: Int) = LocalDate.ofEpochDay(day ?: today).plusMonths(months.toLong()).toEpochDay()
