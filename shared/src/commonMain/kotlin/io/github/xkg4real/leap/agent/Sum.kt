package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.percentOf
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.json.JsonObject
import kotlin.math.absoluteValue

internal val calculateSpec = ToolSpec(
    "calculate",
    "사칙연산을 한다. 더하기, 빼기, 곱하기, 나누기, 괄호를 쓴다. 금액은 도구가 준 표기 그대로 통화를 붙여 적고 개월 수나 배수는 숫자만 적는다. " +
        "금액은 조회했거나 사용자가 말한 값만 쓸 수 있다. 직접 정한 금액은 assume에도 적는다. 나누어떨어지지 않으면 내린 값과 올린 값을 함께 준다.",
    """{"type":"object","properties":{"expression":{"type":"string","description":"계산식"},""" +
        """"assume":{"type":["string","null"],"description":"식에 쓴 금액 가운데 직접 정한 것. 여럿이면 쉼표로 나눈다. 없으면 null"}},""" +
        """"required":["expression","assume"],"additionalProperties":false}""",
)

/** 사칙연산 도구. 금액 자리에는 [facts]가 아는 값만 받고 나온 금액과 비율을 [facts]에 적는다. */
internal fun calculate(expression: String, assume: String?, facts: Facts): ToolText = try {
    Sum(expression, assume, facts).run()
} catch (e: IllegalArgumentException) {
    ToolText(e.message ?: "계산할 수 없어요", failed = true)
}

private const val TOO_BIG = "수가 너무 커서 계산할 수 없어요"

private fun times(a: Long, b: Long): Long {
    val product = a * b
    require(a == 0L || product / a == b && product.absoluteValue < Long.MAX_VALUE / 2) { TOO_BIG }
    return product
}

/** 두 수의 최대공약수. */
private tailrec fun divisor(a: Long, b: Long): Long = if (b == 0L) a else divisor(b, a % b)

/** 분수로 적은 값. [currency]가 있으면 금액이고 그 통화의 가장 작은 단위다. [share]는 금액끼리 나눈 비율에서 나온 수다. */
private class Value(top: Long, bottom: Long, val currency: Currency?, val share: Boolean) {
    val top: Long
    val bottom: Long

    init {
        val by = divisor(top.absoluteValue, bottom.absoluteValue).coerceAtLeast(1) * if (bottom < 0) -1 else 1
        this.top = top / by
        this.bottom = bottom / by
    }

    /** 내린 값과 올린 값. 나누어떨어지면 같다. */
    val down get() = top.floorDiv(bottom)
    val up get() = if (top % bottom == 0L) down else down + 1
}

/** 괄호, 곱하기와 나누기, 더하기와 빼기의 차례로 읽는다. */
private class Sum(expression: String, assume: String?, private val facts: Facts) {
    private val reader = Reader(expression)
    private val text = reader.text
    private var at = 0
    private val assumed = assume?.let(::amounts).orEmpty()
    private val used = linkedSetOf<Pair<Long, Currency>>()
    private val unknown = linkedSetOf<String>()

    fun run(): ToolText {
        require(text.length <= 200) { "식이 너무 길어요. 나눠서 계산해 주세요" }
        val value = sum()
        space()
        require(at == text.length) { "식의 ‘${text.drop(at).take(10)}’부터 읽지 못했어요. 숫자, 금액, + - * / 와 괄호만 써 주세요" }
        require(unknown.isEmpty()) { "${unknown.joinToString { "‘$it’" }}: 조회했거나 사용자가 말한 금액이 아니에요. 먼저 조회하고, 직접 정한 금액이면 assume에도 적어 주세요" }
        for ((amount, currency) in used) facts.assume(amount, currency)
        return ToolText(answer(value).toString())
    }

    private fun answer(value: Value): JsonObject {
        val result = JsonObject()
        val even = value.down == value.up
        fun put(text: (Long) -> String, exact: () -> String) {
            result.put("exact", if (even) text(value.down) else exact())
            if (!even) result.put("down", text(value.down)).put("up", text(value.up))
        }
        if (value.currency != null) {
            put(value.currency::format) { value.currency.exact(value) }
            facts.amount(value.down, value.currency)
            facts.amount(value.up, value.currency)
            return result
        }
        put(Long::toString) { decimal(value.top, value.bottom, 4) }
        facts.count(value.down)
        facts.count(value.up)
        if (!value.share) return result.put("note", "금액 없이 계산한 값이에요. 답에 금액이나 비율로 쓸 수 없어요")
        times(value.top, 1_000)
        val percent = (if (value.top < 0) "-" else "") + percentOf(value.top.absoluteValue, value.bottom) + "%"
        facts.rate(percent)
        return result.put("percent", percent)
    }

    private fun space() { while (at < text.length && text[at].isWhitespace()) at++ }

    private fun take(vararg marks: Char): Char? {
        space()
        return text.getOrNull(at)?.takeIf { it in marks }?.also { at++ }
    }

    private fun sum(): Value {
        var left = product()
        while (true) {
            val minus = (take('+', '-') ?: return left) == '-'
            val right = product()
            require(left.currency == right.currency) {
                if (left.currency != null && right.currency != null) "통화가 다른 금액은 더하거나 뺄 수 없어요. 통화마다 따로 계산해 주세요"
                else "금액과 단위 없는 수는 더하거나 뺄 수 없어요. 금액이면 통화를 붙여 주세요"
            }
            val by = divisor(left.bottom, right.bottom)
            val a = times(left.top, right.bottom / by)
            val b = times(right.top, left.bottom / by)
            left = Value(if (minus) a - b else a + b, times(left.bottom, right.bottom / by), left.currency, left.share || right.share)
        }
    }

    private fun product(): Value {
        var left = factor()
        while (true) {
            val mark = take('*', '×', '/', '÷') ?: return left
            val right = factor(scale = true)
            left = if (mark == '*' || mark == '×') {
                require(left.currency == null || right.currency == null) { "금액끼리 곱할 수 없어요" }
                over(left.top, right.bottom, right.top, left.bottom, left.currency ?: right.currency, left.share || right.share)
            } else {
                require(right.top != 0L) { "0으로 나눌 수 없어요" }
                require(right.currency == null || left.currency != null) { "수를 금액으로 나눌 수 없어요" }
                require(right.currency == null || left.currency == right.currency) { "통화가 다른 금액은 나눌 수 없어요" }
                over(left.top, right.top, right.bottom, left.bottom, left.currency.takeIf { right.currency == null }, left.share || right.share || right.currency != null)
            }
        }
    }

    /** a/b × c/d. 먼저 약분해 넘치지 않게 한다. */
    private fun over(a: Long, b: Long, c: Long, d: Long, currency: Currency?, share: Boolean): Value {
        val left = Value(a, b, null, false)
        val right = Value(c, d, null, false)
        return Value(times(left.top, right.top), times(left.bottom, right.bottom), currency, share)
    }

    /** [scale]이면 곱하거나 나눌 차례다. 여기에 단위 없이 적은 1만과 1억은 같은 금액의 기록이 있어도 수다. */
    private fun factor(scale: Boolean = false): Value {
        if (take('-') != null) return factor(scale).let { Value(-it.top, it.bottom, it.currency, it.share) }
        if (take('(') != null) return sum().also { require(take(')') != null) { "괄호가 닫히지 않았어요" } }
        space()
        val start = at
        val term = if (at < text.length) reader.term(at) else null
        requireNotNull(term) { if (at == text.length) "식이 끝나지 않았어요" else "식의 ‘${text.drop(at).take(10)}’부터 읽지 못했어요. 숫자, 금액, + - * / 와 괄호만 써 주세요" }
        require(term.value < Reader.TOO_BIG) { TOO_BIG }
        at = term.end
        val value = if (term.negative) -term.value else term.value
        if (term.rate) return Value(value, 100 * Reader.ONE, null, false)
        val currency = term.currency ?: Currency.KRW.takeIf { term.value > 1_000 * Reader.ONE && (term.value !in plainNumbers || !scale && known(term.value, it)) } ?: return Value(value, Reader.ONE, null, false)
        if (!known(term.value, currency)) unknown += text.substring(start, term.end).trim()
        return Value(times(value, currency.unit), Reader.ONE, currency, false)
    }

    private fun known(value: Long, currency: Currency): Boolean {
        val amount = minor(value, currency) ?: return false
        if (facts.knows(amount, currency)) return true
        return (amount to currency in assumed).also { if (it) used += amount to currency }
    }

    private fun amounts(raw: String): Set<Pair<Long, Currency>> {
        val reader = Reader(raw)
        val found = linkedSetOf<Pair<Long, Currency>>()
        var next = 0
        while (next < reader.text.length) {
            val term = reader.term(next)
            if (term != null && !term.rate) minor(term.value, term.currency ?: Currency.KRW)?.let { found += it to (term.currency ?: Currency.KRW) }
            next = term?.end ?: (next + 1)
        }
        require(found.isNotEmpty() || raw.isBlank()) { "assume에는 직접 정한 금액을 통화를 붙여 적어 주세요. 없으면 null로 두세요" }
        return found
    }

    private fun minor(value: Long, currency: Currency) = times(value, currency.unit).takeIf { it % Reader.ONE == 0L }?.div(Reader.ONE)

    private companion object {
        /** 단위 없이 적어도 금액으로 보지 않는 큰 수. 만 원이나 억 원 단위로 볼 때 쓴다. */
        val plainNumbers = setOf(10_000L * Reader.ONE, 100_000_000L * Reader.ONE)
    }
}

private val Currency.unit get() = if (digits == 2) 100L else 1L

/** 나누어떨어지지 않은 금액. "137,333.33원"처럼 통화의 표기에 두 자리를 더 적는다. */
private fun Currency.exact(value: Value): String {
    val text = decimal(value.top, times(value.bottom, unit), digits + 2)
    val sign = if (text.startsWith('-')) "-" else ""
    val whole = text.removePrefix("-").substringBefore('.').reversed().chunked(3).joinToString(",").reversed()
    val number = "$sign$whole.${text.substringAfter('.', "0")}"
    return if (this == Currency.KRW) "${number}원" else "$name $number"
}

/** 소수점 아래 [places]자리까지. 나머지는 버린다. */
private fun decimal(top: Long, bottom: Long, places: Int): String {
    var rest = top.absoluteValue % bottom
    val part = buildString {
        repeat(places) {
            rest = times(rest, 10)
            append(rest / bottom)
            rest %= bottom
        }
    }.trimEnd('0')
    return (if (top < 0) "-" else "") + top.absoluteValue / bottom + if (part.isEmpty()) "" else ".$part"
}
