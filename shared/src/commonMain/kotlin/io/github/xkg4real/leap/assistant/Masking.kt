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

private const val ONES = "일이삼사오육칠팔구"
/** 앞말에 붙은 "일"은 "모바일천국"처럼 낱말의 끝일 때가 많다. */
private const val OVER_ONE = "이삼사오육칠팔구"

/**
 * "육만 아니다", "대출이 이억이야", "보증금 천에"처럼 돈이라고 확신할 수 없어 금액으로 읽지 않은 한글 숫자. 아라비아 숫자와 똑같이 가린다.
 * 앞말에 붙은 "만"은 "친구만"과 구별되게 뒤에 내거나 받았다는 말이 붙을 때만 숫자로 본다.
 */
internal val brokenAmount = Regex(
    "(?<![가-힣])(?!이만(큼|치|저만|하|한|해|했|합)|오만(상|\\s?가지)|삼천(리|포)|[이사]천시|십일조)([$ONES]십[$ONES]?|[$ONES][백천만억]|십[$ONES])|" +
        "(?<![가-힣])[십백천억](?=에(?!서)|씩|짜리|이야|이래|이고|이면|인데|으로|정도|쯤|밖에|년)|(?<![가-힣])만(?=\\s?[$ONES][천백십])|" +
        "(?<=[가-힣])([$OVER_ONE]십[$ONES]?|[$OVER_ONE][백천억]|일억|[$ONES]만(?=[줬냈내나썼씀보받빠넣쯤씩]|들어|정도|짜리|이야|이래|인데))|(?<![가-힣])[$ONES](?=달러|유로)")

/**
 * 글자와 숫자만 견주어 이름이 있는 자리를 찾는다. "헬스장(강남)"을 "헬스장 강남"이라고 해도 같은 이름이다.
 * [names]는 [IntentModel.compactQuery]를 거친 이름이고, 찾은 자리도 그 순서다.
 */
internal fun String.places(names: List<String>): List<IntRange> {
    val at = mutableListOf<Int>()
    val letters = buildString { this@places.forEachIndexed { index, char -> IntentModel.compactQuery(char.toString()).forEach { append(it); at += index } } }
    // 한 글자 이름은 "솔이 용돈"처럼 낱말일 때만 이름으로 본다. "솔직히"의 "솔"은 이름이 아니다.
    fun whole(at: Int) = getOrNull(at - 1)?.isLetterOrDigit() != true && wordEnd.matchesAt(this, at + 1)
    return names.flatMap { name ->
        generateSequence(letters.indexOf(name)) { letters.indexOf(name, it + name.length) }.takeWhile { it >= 0 }.map { from ->
            var last = at[from + name.length - 1]
            while (getOrNull(last + 1) in closing && substring(at[from], last + 1).any { it in OPENING }) last++
            at[from]..last
        }.filter { name.length > 1 || whole(it.first) }.toList()
    }
}
/** [names]가 낱말로 놓인 자리. 뒤에는 조사나 묻는 말만 이어지고, 세 글자까지는 앞에 다른 글자가 붙어 있어도 다른 낱말로 본다. */
internal fun String.words(names: List<String>): List<IntRange> = names.groupBy { it.length > 3 }.flatMap { (long, some) ->
    places(some).filter { (long || getOrNull(it.first - 1)?.isLetterOrDigit() != true) && askedEnd.matchesAt(this, it.last + 1) }
}
private val askedEnd = Regex("(이|가|은|는|을|를|도|의|에|에서|랑|이랑|하고|한테|에게|네)?(?![가-힣a-z0-9])|(에|에서|이|가|은|는)?(얼마|얼만|언제|며칠|몇|결제|이번|지난|매달)")

private const val OPENING = "([{「『《"
private val closing = setOf(')', ']', '}', '」', '』', '》')
private val wordEnd = Regex("(이|가|은|는|을|를|도|의|에|랑|이랑|한테|에게|네)?(?![가-힣a-z0-9])")

private val gluedCycle = Regex("(매달|매월|다달이|한달에)(?=[0-9일이삼사오육칠팔구십말])")
private val spokenDay = Regex("(매달|매월|다달이)\\s*([일이삼사오육칠팔구])일(?=에|날|이|마다|부터|\\s|$)")

/** "매달칠일에"를 "매달 7일에"로 바꾼다. 띄어 쓰지 않은 말에서도 날짜를 찾아 가린다. */
internal fun daysApart(text: String) = spokenDay.replace(gluedCycle.replace(text, "$1 ")) { "${it.groupValues[1]} ${ONES.indexOf(it.groupValues[2]) + 1}일" }

private val spokenMonth = Regex("(?<![가-힣])(십일|십이|[${ONES}유시십])월(?![세급요드된되돼])")
private val dayOfMonth = Regex("(?<=[0-9]월)\\s*([이삼]?십)?([$ONES])?\\s?일")
private const val DAY_ENDS = "에|날|이야|이고|이요|이지|이래|이면|이라|이에요|이예요|인데|부터|까지|마다|쯤|경|\\s?(뒤|후)"
// "오일"은 기름이고 "일일이"는 하나하나라는 말이다. 날짜 뒤에 붙는 말이 있을 때만 날짜로 본다.
private val dayAlone = Regex("(?<![가-힣])(?:([이삼]?십)([$ONES])?\\s일(?=$DAY_ENDS)|([이삼사육칠팔구])일(?=$DAY_ENDS|[^가-힣]|$)|([일오])일(?=$DAY_ENDS))")

/** "십일월에 쓴 돈"을 "11월에 쓴 돈"으로 바꾼다. */
internal fun monthsInDigits(text: String): String = spokenMonth.replace(text) { found ->
    val word = found.groupValues[1]
    "${when (word) { "유" -> 6; "시", "십" -> 10; "십일" -> 11; "십이" -> 12; else -> ONES.indexOf(word) + 1 }}월"
}

private val askedDay = Regex("(?<![가-힣])[이삼]?십[$ONES]?\\s?일(?=(에|날|은|까지|부터|마다|자|쯤)|[^가-힣]|$)")

/** "이십일에 뭐 나가"를 "20일에 뭐 나가"로 바꾼다. 묻는 말을 읽을 때 쓴다. "십일조"처럼 다른 말이 이어지면 그대로 둔다. */
internal fun daysInDigits(text: String): String = askedDay.replace(text) { found ->
    val said = found.value.dropLast(1).trim()
    val day = (if (said.startsWith("이")) 20 else if (said.startsWith("삼")) 30 else 10) + if (said.endsWith("십")) 0 else ONES.indexOf(said.last()) + 1
    if (day > 31) found.value else "${day}일"
}

/** "유월 육일"과 "칠일에"를 "6월 6일"과 "7일에"로 바꾼다. 가릴 때만 쓴다. */
internal fun datesInDigits(text: String): String {
    fun number(tens: String, ones: String) = (when (tens) { "" -> 0; "십" -> 10; "이십" -> 20; else -> 30 }) + ONES.indexOf(ones.ifEmpty { " " }) + 1
    return dayAlone.replace(dayOfMonth.replace(monthsInDigits(text)) { found ->
        val (tens, ones) = found.destructured
        if (tens.isEmpty() && ones.isEmpty()) found.value else " ${number(tens, ones)}일"
    }) { found ->
        val (tens, ones, one, strict) = found.destructured
        "${number(tens, ones + one + strict)}일"
    }
}

/** 한글로 길게 읽은 번호나 금액. 금액으로 읽지 못했으면 보내지 않는다. */
internal val spokenNumber = Regex("[공영일이삼사오육칠팔구]{4,}|(?!천천히|만만[하한해치])([일이삼사오육칠팔구]?[십백천만억]){2,}|[일이삼사오육칠팔구][십백천만억]\\s?원")
