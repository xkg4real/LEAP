package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 말에서 찾은 금액 하나. [sure]는 "원"이나 "만"처럼 돈이라는 표시가 있었는지다. */
internal data class Money(val amount: Long, val currency: Currency, val range: IntRange, val sure: Boolean)

/**
 * 말에서 찾은 날짜와 주기. 찾은 글자는 [rest]에서 빈칸으로 지워져 있다.
 * [day]는 매달의 날짜, [date]는 달까지 말한 날짜다. 말하지 않은 값은 채우지 않는다.
 */
internal data class Timing(
    val every: Int?, val day: Int?, val date: LocalDate?, /** "6월까지"처럼 날짜 없이 말한 달 */ val month: YearMonth?, val rest: String,
    /** 주기, 날짜, 달을 찾은 자리. */
    val everyAt: IntRange? = null, val dayAt: IntRange? = null, val monthAt: IntRange? = null,
)

private const val KOREAN = "일이삼사오육칠팔구"
private val small = mapOf('십' to 10L, '백' to 100L, '천' to 1_000L)
private val big = mapOf('만' to 10_000L, '억' to 100_000_000L)
private val signs = mapOf('₩' to Currency.KRW, '￦' to Currency.KRW, '$' to Currency.USD, '€' to Currency.EUR, '£' to Currency.GBP, '¥' to Currency.JPY)
private val suffix = Regex("\\s*(원(?!룸)|won|krw|달러|불(?!만|입|고)|usd|유로|eur|엔(?![가-힣])|jpy|파운드|gbp|위안|cny|[$₩￦€£¥](?!\\s?[0-9]))")
// 숫자 뒤에 오면 돈이 아닌 말.
private val counter = Regex("\\s*(년|월|일(?!시불)|개|달(?!러)|주(?!식)|시(?!불)|분|초|명|인(?!상)|건|번|회(?!비)|차|층|호|살|세(?!금)|%|퍼센트|프로|배|km|gb|기가)")
private const val LIMIT = 999_999_999_999L
// 소수점 아래 두 자리까지 읽으므로 0.01 단위의 정수로 계산한다. 한도를 넘은 값은 더 키우지 않는다.
private const val ONE = 100L
private const val TOO_MUCH = LIMIT * 1_000
private fun Long.scaled(by: Long) = if (this > TOO_MUCH / by) TOO_MUCH else this * by

private fun currencyOf(mark: String) = when (mark) {
    "달러", "불", "usd" -> Currency.USD
    "유로", "eur" -> Currency.EUR
    "엔", "jpy" -> Currency.JPY
    "파운드", "gbp" -> Currency.GBP
    "위안", "cny" -> Currency.CNY
    else -> signs[mark.first()] ?: Currency.KRW
}

/** "1만 7천원", "17,000원", "3백만", "1.5억", "20달러"와 같은 금액을 앞에서부터 모두 찾는다. */
internal fun String.money(): List<Money> = buildList {
    var at = 0
    while (at < this@money.length) {
        val found = this@money.moneyAt(at)
        if (found == null) {
            // 금액이 아닌 숫자는 뒤의 단위까지 통째로 건너뛴다. "2026년"이나 한도를 넘은 금액의 뒷부분을 금액으로 읽지 않는다.
            if (this@money[at].isDigit()) while (at < this@money.length && this@money[at].let { it.isDigit() || it in small || it in big }) at++ else at++
        } else {
            add(found)
            at = found.range.last + 1
        }
    }
}

private fun String.moneyAt(start: Int): Money? {
    var at = start
    val sign = signs[this[at]]
    if (sign != null) {
        at++
        while (at < length && this[at] == ' ') at++
        if (at == length) return null
    } else if (at > 0 && (this[at - 1].isDigit() || this[at - 1] == '-' || this[at - 1] == '.')) return null

    // "구독료만 9900원"의 "만"은 조사다. "택시비만팔천원"처럼 이어 쓴 금액은 읽는다.
    if (this[at] == '만' && at > 0 && this[at - 1] in '가'..'힣' && (at + 1 == length || this[at + 1] == ' ')) return null

    var total = 0L
    var section = 0L
    var current: Long? = null
    var arabic = 0
    var grouped = false
    var units = 0
    while (at < length) {
        val char = this[at]
        if (char.isDigit()) {
            if (current != null) break
            val match = number.matchAt(this, at) ?: return null
            // 끊기지 않고 이어지는 긴 숫자와 "110-123"은 계좌나 카드번호일 수 있다.
            val after = at + match.value.length
            if (after < length && (this[after].isDigit() || this[after] == '-' && after + 1 < length && this[after + 1].isDigit())) return null
            if (match.value.length > 1 && match.value[0] == '0' && match.value[1] != '.') return null
            current = match.value.replace(",", "").let { it.substringBefore('.').toLong() * ONE + it.substringAfter('.', "").padEnd(2, '0').toLong() }
            grouped = grouped || ',' in match.value
            arabic += match.groupValues[1].count { it.isDigit() }
            at += match.value.length
        } else if (current == null && char in KOREAN && at + 1 < length && (this[at + 1] in small || this[at + 1] in big)) {
            current = (KOREAN.indexOf(char) + 1) * ONE
            at++
        } else if (char in small) {
            section += (current ?: ONE).scaled(small.getValue(char))
            current = null
            units++
            at++
        } else if (char in big) {
            // "만원"은 1만 원이고 "3천만"은 3천 × 1만이다.
            val value = section + (current ?: 0L)
            total += (if (value == 0L) ONE else value).scaled(big.getValue(char))
            section = 0L
            current = null
            units++
            at++
            // "1만 7천원"의 빈칸은 한 금액이다. "5만 5일"의 빈칸은 아니다.
            val next = at + takeSpaces(at)
            if (next > at && moneyContinues(next)) at = next
        } else break
    }
    if (arabic == 0 && units == 0) return null
    val mark = suffix.matchAt(this, at)
    // "1억2천"은 1억 2,000만 원이다. "원"까지 말했으면 말한 그대로 읽는다.
    if (mark == null && current == null && section > 0 && total >= 100_000_000L * ONE && total / ONE % 100_000_000L == 0L) section = section.scaled(10_000L)
    val value = total + section + (current ?: 0L)
    val currency = sign ?: mark?.let { currencyOf(it.groupValues[1]) } ?: Currency.KRW
    if (sign == null && mark == null) {
        if (counter.matchesAt(this, at) || arabic == 0) return null
        if (units == 0 && !grouped && arabic < 3) return null
        // "넷플릭스4k"처럼 낱말에 붙은 숫자는 금액이 아니다.
        if (units == 0 && at < length && this[at].isLetter() && this[at] !in "에으정씩짜이") return null
    }
    val amount = if (currency.digits == 2) value else (value / ONE).takeIf { value % ONE == 0L } ?: return null
    if (amount !in 1..LIMIT) return null
    val end = if (mark != null) mark.range.last else at - 1
    return Money(amount, currency, start..end, sign != null || mark != null || units > 0 || grouped)
}

private fun String.takeSpaces(from: Int): Int = if (from < length && this[from] == ' ') 1 else 0

private val number = Regex("([0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,12})(\\.[0-9]{1,2})?")
private val continued = Regex("[0-9][0-9,]{0,5}\\s?(천|백|십|원)|[$KOREAN]?[천백십][${KOREAN}천백십]*\\s?원")
private fun String.moneyContinues(at: Int) = continued.matchesAt(this, at)

private val cycles = listOf(
    12 to Regex("매년|해마다|연간|(일|1)\\s*년\\s*(에|마다)(\\s*한\\s*번(씩)?)?|년마다|연납|연회비|(?<![가-힣])연(?=\\s*$|\\s{2})"),
    6 to Regex("(반년|6개월|여섯\\s*달|육개월)\\s*(에|마다)(\\s*한\\s*번(씩)?)?|반기(에|마다|별로?)?(\\s*한\\s*번(씩)?)?"),
    3 to Regex("분기(에|마다|별로?)?(\\s*한\\s*번(씩)?)?|(3개월|삼개월|세\\s*달|석\\s*달)\\s*(에|마다)(\\s*한\\s*번(씩)?)?"),
    2 to Regex("격월(로|마다)?|(2개월|이개월|두\\s*달)\\s*(에|마다)(\\s*한\\s*번(씩)?)?"),
    1 to Regex("매달|매월|다달이|달마다|월마다|(한\\s*달|1개월|월)\\s*(에|마다)(\\s*한\\s*번(씩)?)?|(?<![가-힣0-9])월(?=\\s*$|\\s{2})|월\\s*(?=(정기|요금|이용료|구독료|납입))"),
)
private val fullDate = Regex("(?:([0-9]{4}|[0-9]{2})년\\s*|(내년|올해|내후년|그해)\\s*)?([0-9]{1,2})월\\s*([0-9]{1,2})일")
private val near = Regex("(다음|담|이번|요번|지난|저번)\\s*달\\s*([0-9]{1,2})일")
private val offset = Regex("([0-9]{1,2})\\s*(년|개월|달|주일|주|일)\\s*(뒤|후)")
private val nearDay = Regex("(글피|모레|내일|오늘|어제|그제|그저께)")
private val sameYear = Regex("(내년|내후년)(?=.*그해)")
private val monthOnly = Regex("(?:([0-9]{4}|[0-9]{2})년\\s*|(내년|올해|내후년|그해)\\s*)?([0-9]{1,2})월\\s*(말|초|달)?")
private val yearEnd = Regex("(내년|올해|내후년)\\s*(말|연말)|연말")
private val lastDay = Regex("말일(?=[^가-힣]|날|에|마다|이|로|$)|월말(?=[^가-힣]|에|마다|이|로|$)|마지막\\s*날")
private val monthDay = Regex("(?<![0-9])([0-9]{1,2})일(?!\\s*(전|동안|간|치|이내|째|시불))")
/** 되돌아간 묶음의 값이 아이폰에는 남아 있어 묶음이 아니라 찾은 말 전체로 날을 읽는다. */
private val koreanDay = Regex("(?<![가-힣])[이삼]?십[일이삼사오육칠팔구]?일(?![가-힣]*(전|동안|간|치))")

/** 연도를 말하지 않은 날짜는 오늘 이후로 읽는다. 이미 한 일은 결제 내역을 찾을 때처럼 이번 달까지로 읽는다. */
internal fun timing(blanked: String, today: LocalDate, completed: Boolean = false): Timing {
    var text = blanked
    // "내후년이 결혼기념일이라 그해 5월까지"의 그해는 앞에서 말한 해다.
    val thatYear = sameYear.find(blanked)?.groupValues?.get(1)
    var at: IntRange? = null
    fun take(pattern: Regex): MatchResult? = pattern.find(text)?.also { found ->
        text = text.replaceRange(found.range, " ".repeat(found.value.length))
        at = found.range
    }
    fun taken(): IntRange? = at.also { at = null }

    var every: Int? = null
    for ((months, pattern) in cycles) {
        if (take(pattern) != null) {
            every = months
            break
        }
    }
    val everyAt = taken()
    fun year(digits: String, word: String, month: Int, day: Int): Int = when {
        digits.isNotEmpty() -> digits.toInt().let { if (it < 100) 2000 + it else it }
        word == "내년" || word == "그해" && thatYear == "내년" -> today.year + 1
        word == "내후년" || word == "그해" && thatYear == "내후년" -> today.year + 2
        word == "올해" -> today.year
        completed -> if (month > today.monthValue) today.year - 1 else today.year
        else -> if (month < today.monthValue || month == today.monthValue && day < today.dayOfMonth) today.year + 1 else today.year
    }

    var date: LocalDate? = null
    var month: YearMonth? = null
    take(fullDate)?.let { found ->
        val (digits, word, m, d) = found.destructured
        date = runCatching { LocalDate.of(year(digits, word, m.toInt(), d.toInt()), m.toInt(), d.toInt()) }.getOrNull()
    }
    if (date == null) take(near)?.let { found ->
        val base = YearMonth.from(today).plusMonths(when (found.groupValues[1]) { "다음", "담" -> 1L; "지난", "저번" -> -1L; else -> 0L })
        date = found.groupValues[2].toInt().takeIf { it in 1..31 && (!completed || it <= base.lengthOfMonth()) }
            ?.let { base.atDay(minOf(it, base.lengthOfMonth())) }
    }
    if (date == null) take(offset)?.let { found ->
        val count = found.groupValues[1].toLong()
        date = when (found.groupValues[2]) {
            "년" -> today.plusMonths(count * 12)
            "개월", "달" -> today.plusMonths(count)
            "주", "주일" -> today.plusDays(count * 7)
            else -> today.plusDays(count)
        }
    }
    var day: Int? = null
    if (date == null) {
        day = take(monthDay)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 }
            ?: take(koreanDay)?.let { found ->
                val said = found.value.dropLast(1)
                (when (said.first()) { '이' -> 20; '삼' -> 30; else -> 10 } + if (said.endsWith('십')) 0 else KOREAN.indexOf(said.last()) + 1)
                    .takeIf { it in 1..31 }
            }
            ?: take(lastDay)?.let { 31 }
    }
    if (date == null && day == null) take(nearDay)?.let { found ->
        date = today.plusDays(when (found.value) { "글피" -> 3L; "모레" -> 2L; "내일" -> 1L; "어제" -> -1L; "그제", "그저께" -> -2L; else -> 0L })
    }
    val dayAt = taken()
    if (date == null) {
        take(monthOnly)?.let { found ->
            val (digits, word, m) = found.destructured
            month = runCatching { YearMonth.of(year(digits, word, m.toInt(), 31), m.toInt()) }.getOrNull()
        } ?: take(yearEnd)?.let { found ->
            month = YearMonth.of(today.year + when (found.groupValues[1]) { "내년" -> 1; "내후년" -> 2; else -> 0 }, 12)
        }
    }
    return Timing(every, day, date, month, text, everyAt, dayAt, taken())
}

/** 찾은 금액의 자리를 같은 길이의 빈칸으로 바꾼다. 뒤에서 이름의 자리를 원래 문장과 맞춘다. */
internal fun String.blank(ranges: List<IntRange>) = ranges.fold(this) { text, range -> text.replaceRange(range, " ".repeat(range.last - range.first + 1)) }

/**
 * 대화 입력에 번호나 비밀번호가 들어 있는지. 돈과 날짜로 읽은 숫자만 빼고 나머지는 저장하는 이름과 같은 규칙으로 막는다.
 * [expected]는 바로 앞에서 금액을 되물었을 때 참이다. 이때는 숫자만 적은 답도 금액으로 받는다.
 */
internal fun mayHoldSecret(raw: String, expected: Boolean = false): Boolean {
    val text = buildString { for (char in raw) append((if (char in '！'..'～') char - 0xfee0 else char).lowercaseChar()) }
    if (expected && Regex("\\s*[0-9]{1,12}\\s*").matches(text)) return false
    if (raw.tellsSecret()) return true
    val figures = text.money().filter { it.sure || text.substring(it.range).endsWith("00") }
    var rest = text.blank(figures.map { it.range })
    val today = LocalDate.of(2000, 1, 1)
    repeat(4) { rest = timing(rest, today).rest }
    return PrivateInput.mayContainSecret(rest)
}
