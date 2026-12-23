package io.github.xkg4real.leap.automation

/**
 * 금액은 통화의 가장 작은 단위를 정수로 저장한다. 원과 엔은 그대로, 달러는 센트다.
 * 앱은 환율을 조회하지 않으므로 서로 다른 통화를 환산하거나 더하지 않는다.
 */
enum class Currency(val label: String, val digits: Int) {
    KRW("원", 0), USD("미국 달러", 2), EUR("유로", 2), JPY("일본 엔", 0), GBP("영국 파운드", 2), CNY("중국 위안", 2);

    fun format(amount: Long): String {
        val sign = if (amount < 0) "-" else ""
        val text = amount.toString().removePrefix("-").padStart(digits + 1, '0')
        val whole = text.dropLast(digits).reversed().chunked(3).joinToString(",").reversed()
        val number = if (digits == 0) whole else "$whole.${text.takeLast(digits)}"
        return if (this == KRW) "$sign${number}원" else "$name $sign$number"
    }

    /** 직접 입력한 금액. 자릿수가 통화와 맞지 않으면 짐작하지 않고 null을 돌려준다. */
    fun parse(input: String): Long? {
        val match = number.matchEntire(input.trim()) ?: return null
        val fraction = match.groupValues[2]
        if (fraction.length > digits) return null
        return (match.groupValues[1].replace(",", "") + fraction.padEnd(digits, '0')).toLongOrNull()
    }

    /** 입력란에 다시 넣을 값. */
    fun plain(amount: Long): String {
        if (digits == 0) return amount.toString()
        val text = amount.toString().padStart(digits + 1, '0')
        return "${text.dropLast(digits)}.${text.takeLast(digits)}"
    }

    private companion object {
        val number = Regex("([0-9]{1,12}|[0-9]{1,3}(?:,[0-9]{3})+)(?:[.]([0-9]{1,2}))?")
    }
}

/** 통화별 합계. 원화를 앞에 두고 "29,900원 + USD 20.00"처럼 나란히 적는다. */
fun Map<Currency, Long>.text(): String {
    val shown = filterValues { it != 0L }.entries.sortedBy { it.key }
    return if (shown.isEmpty()) Currency.KRW.format(0) else shown.joinToString(" + ") { (currency, sum) -> currency.format(sum) }
}

inline fun <T> Iterable<T>.sumByCurrency(currency: (T) -> Currency, amount: (T) -> Long): Map<Currency, Long> {
    val sums = mutableMapOf<Currency, Long>()
    for (item in this) sums[currency(item)] = (sums[currency(item)] ?: 0L) + amount(item)
    return sums
}
