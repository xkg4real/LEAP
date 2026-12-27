package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 가린 날짜 하나. 셋 다 비어 있으면 날짜처럼 말했지만 없는 날이다. */
internal data class Moment(val day: Int? = null, val date: LocalDate? = null, val month: YearMonth? = null)

/**
 * 금액과 날짜, 직접 붙인 이름을 번호로 바꾼 문장. 밖으로 나가는 것은 [text]뿐이고 나머지는 이 휴대폰에만 있다.
 * 서비스나 가게의 이름은 가리지 않으므로 보내기 전에 [text]를 그대로 보여 준다.
 */
class MaskedSentence internal constructor(
    val text: String,
    internal val said: String, internal val read: String,
    internal val amounts: List<Money>, internal val days: List<Moment>, internal val every: List<Int>,
    private val hidden: Map<String, String>,
) {
    /** 금액이나 날짜가 있어 기록하려는 말일 수 있다. */
    val hasFigures: Boolean get() = amounts.isNotEmpty() || days.isNotEmpty()

    /** 번호로 바꾼 것이나 "3개월마다"처럼 말로 바꾼 숫자가 하나라도 있다. */
    internal val hides: Boolean get() = hasFigures || hidden.isNotEmpty() || read.any { it.isDigit() }

    /** 바깥에서 고른 이름을 말한 그대로 되돌린다. 문장에 없는 이름이면 null이다. */
    internal fun nameIn(picked: String): String? {
        val name = hidden.entries.fold(picked.trim()) { rest, (mark, word) -> rest.replace(mark, word) }
        fun String.bare() = lowercase().filterNot { it.isWhitespace() }
        return name.takeIf { '[' !in it && it.bare() in read.bare() }
    }
}

/** 바깥에서 고른 기록 하나. 금액과 날짜는 값이 아니라 가린 번호(1부터)로만 온다. */
@ConsistentCopyVisibility
data class RecordCode private constructor(
    val act: String, val kind: String, val name: String,
    val amount: Int?, val change: Int, val date: Int?, val every: Int?, val trial: Boolean,
) {
    companion object {
        val acts = setOf("add", "change", "stop", "paid", "remove")
        val kinds = setOf("subscription", "bill", "salary", "income", "savings", "cma", "transfer",
            "have_deposit", "have_savings", "have_cma", "have_cash", "have_invest", "owe", "goal")
        val changes = mapOf("set" to 0, "up" to 1, "down" to -1)
        val cycles = mapOf("none" to null, "month" to 1, "two_months" to 2, "quarter" to 3, "half_year" to 6, "year" to 12)
        /** 한 문장에서 가릴 수 있는 금액과 날짜의 수, 한 번에 적을 수 있는 기록의 수. */
        const val MAX = 6

        /** 목록에 있는 말로만 만든다. 하나라도 다르면 null이다. 같은 목록이 ml/recording.py에 있다. */
        fun of(act: String, kind: String, name: String, amount: String, change: String, date: String, every: String, trial: Boolean): RecordCode? {
            fun mark(text: String, prefix: String): Int? = (1..MAX).firstOrNull { text == prefix + it }
            val known = act in acts && kind in kinds && change in changes && every in cycles &&
                (amount == "none" || mark(amount, "금액") != null) && (date == "none" || mark(date, "날짜") != null)
            return if (!known) null else RecordCode(act, kind, name, mark(amount, "금액"), changes.getValue(change), mark(date, "날짜"), cycles.getValue(every), trial)
        }
    }
}

internal val cycleWords = mapOf(1 to "매달", 2 to "두 달마다", 3 to "세 달마다", 6 to "여섯 달마다", 12 to "매년")
/** "3개월 20만원에"처럼 기간만 말했을 때. "마다"라고 하지 않았으므로 되풀이한다는 말을 보태지 않는다. */
internal val spanWords = mapOf(1 to "한 달", 2 to "두 달", 3 to "세 달", 6 to "여섯 달", 12 to "일 년")

/** "육만 아니다 육만육천원"처럼 말하다 만 금액. 금액으로 읽지 못했어도 숫자이므로 가린다. */
internal val brokenAmount = Regex("(?<![가-힣])[일이삼사오육칠팔구](십|백|천|만|억)(?![가-힣])")

private val gluedCycle = Regex("(매달|매월|다달이|한달에)(?=[0-9일이삼사오육칠팔구십말])")
private val spokenDay = Regex("(매달|매월|다달이)\\s*([일이삼사오육칠팔구])일(?=에|날|이|마다|부터|\\s|$)")

/** "매달칠일에"를 "매달 7일에"로 바꾼다. 띄어 쓰지 않은 말에서도 날짜를 찾아 가린다. */
internal fun daysApart(text: String) = spokenDay.replace(gluedCycle.replace(text, "$1 ")) { "${it.groupValues[1]} ${"일이삼사오육칠팔구".indexOf(it.groupValues[2]) + 1}일" }

/** 한글로 읽은 번호나 금액. 가리지 못한 채 남았으면 보내지 않는다. */
internal val spokenNumber = Regex("[공영일이삼사오육칠팔구]{4,}|([일이삼사오육칠팔구]?[십백천만억]){2,}|[일이삼사오육칠팔구][십백천만억]\\s?원")
