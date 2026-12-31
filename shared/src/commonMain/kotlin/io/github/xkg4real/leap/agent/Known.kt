package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.blank
import io.github.xkg4real.leap.assistant.money
import io.github.xkg4real.leap.assistant.timing
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.math.absoluteValue

/** 답에서 고칠 곳 하나. [fatal]이면 고쳐 쓰지 못한 답을 버리고, 아니면 한 번만 고쳐 쓰게 한 뒤 그대로 보인다. [tax]는 세금을 정해 준 말이다. */
internal class Flaw(val text: String, val fatal: Boolean, val tax: Boolean = false)

/** 금액이 어림인지. "30만 원 넘게"는 그보다 큰 값에만, "30만 원대"는 30만 원부터 40만 원 앞까지만 맞다. */
internal enum class Near { NO, YES, OVER, BAND }

/** 글에서 읽은 값 하나. [at]은 단위까지 든 자리고 수는 모두 1/10,000 단위로 적는다. */
internal sealed interface Figure {
    val at: IntRange

    /** 단위 없이 "17,000"이라고만 적었으면 [currency]가 없다. */
    class Money(override val at: IntRange, val value: Long, val currency: Currency?, val near: Near) : Figure
    /** [unit]은 적은 마지막 자리의 크기다. */
    class Rate(override val at: IntRange, val value: Long, val unit: Long, val near: Near) : Figure
    /** [sure]가 아니면 "1/5"처럼 분수일 수도 있다. */
    class Day(override val at: IntRange, val year: Int?, val month: Int, val day: Int, val sure: Boolean = true) : Figure
    class Month(override val at: IntRange, val year: Int?, val month: Int) : Figure
    class Year(override val at: IntRange, val year: Int) : Figure
    /** "3건", "15일", "200GB". */
    class Count(override val at: IntRange, val value: Long, val unit: String) : Figure
    class Bare(override val at: IntRange, val value: Long) : Figure
    /** "삼십만 원"이나 "몇만 원"처럼 숫자로 적지 않은 금액. */
    class Spelled(override val at: IntRange) : Figure
}

private const val ONE = Reader.ONE
private const val TOO_BIG = Reader.TOO_BIG
private val smalls = mapOf('십' to 10L, '백' to 100L, '천' to 1_000L)
private val bigs = mapOf('만' to 10_000L, '억' to 100_000_000L, '조' to 1_000_000_000_000L)
private val marks = listOf("US$" to Currency.USD, "USD" to Currency.USD, "EUR" to Currency.EUR, "JPY" to Currency.JPY, "GBP" to Currency.GBP,
    "CNY" to Currency.CNY, "KRW" to Currency.KRW, "$" to Currency.USD, "€" to Currency.EUR, "£" to Currency.GBP, "¥" to Currency.JPY, "₩" to Currency.KRW)
private val moneyWords = listOf("원" to Currency.KRW, "미국 달러" to Currency.USD, "달러" to Currency.USD, "불" to Currency.USD, "유로" to Currency.EUR,
    "일본 엔" to Currency.JPY, "엔" to Currency.JPY, "영국 파운드" to Currency.GBP, "파운드" to Currency.GBP, "중국 위안" to Currency.CNY, "위안" to Currency.CNY, "won" to Currency.KRW) + marks
/** 통화 뒤에 오면 다른 말이 되는 글자. "3원칙", "20불만", "3엔진"은 금액이 아니다. */
private val notMoney = mapOf("원" to "래칙룸금", "불" to "만입고편", "엔" to "진터")
/** 빈칸을 두고도 세는 말. 뒤가 조사일 때만 읽어 "30만 건강보험"을 가르지 않는다. */
private val spacedUnits = listOf("개월", "개", "건", "곳", "명", "번", "회", "가지", "포인트", "GB", "TB")
private val units = spacedUnits + listOf("일", "달", "년", "주", "시", "분", "초", "배", "살", "세", "위", "등", "차", "점", "단계", "층", "호", "대", "권", "장", "기가", "박")
private const val PARTICLES = "이가은는을를에의도만씩으로과와예입인라보짜부까마뿐밖하네"
private const val NUMERALS = "몇수일이삼사오육륙칠팔구십백천만억조여"
private const val WEEKDAYS = "일월화수목금토"

/** 전각 글자와 여러 빈칸, 줄표를 한 가지로 바꾼다. 글자 수는 그대로라 자리가 어긋나지 않는다. */
internal fun String.flat() = buildString {
    for (raw in this@flat) append(when {
        raw in '！'..'～' -> raw - 0xfee0
        raw == '￦' -> '₩'
        raw == '〜' || raw == '∼' -> '~'
        raw in '‐'..'―' || raw == '−' -> '-'
        raw.isDigit() -> '0' + raw.digitToInt()
        raw != '\n' && raw.isWhitespace() -> ' '
        else -> raw
    })
}

private fun Char?.latin() = this != null && (this in 'a'..'z' || this in 'A'..'Z')
internal fun Char?.hangul() = this != null && this in '가'..'힣'
private fun scaled(value: Long, by: Long) = if (value > TOO_BIG / by) TOO_BIG else value * by
/** 끝의 0이 몇 자리인지로 어림한 자리를 안다. 300,000은 100,000이다. */
private fun roundness(value: Long): Long {
    if (value == 0L) return 0
    var step = 1L
    while (value % (step * 10) == 0L) step *= 10
    return step
}

/**
 * 글자를 차례로 읽어 금액, 비율, 날짜, 건수를 찾는다. 모델이 쓴 긴 답을 읽으므로 짐작해 고치지 않고 적힌 그대로 읽는다.
 * 아이폰의 정규식이 다르게 도는 일이 없게 정규식을 쓰지 않는다.
 */
internal class Reader(raw: String) {
    val text = raw.flat()

    private class Digits(val value: Long, val end: Int, val grouped: Boolean, val unit: Long)

    /** 통화나 퍼센트까지 읽은 수. [plain]이면 만이나 천 같은 말이 없다. [times]는 "40만"의 만처럼 앞의 "30~"에도 붙는 단위다. */
    data class Term(val value: Long, val end: Int, val plain: Boolean, val grouped: Boolean, val unit: Long, val times: Long, val over: Boolean,
        val currency: Currency? = null, val rate: Boolean = false, val negative: Boolean = false)

    private fun digit(at: Int) = text.getOrNull(at)?.let { it in '0'..'9' } == true
    private fun skip(at: Int) = if (text.getOrNull(at) == ' ') at + 1 else at
    private fun has(word: String, at: Int) = text.startsWith(word, at, ignoreCase = true)

    private fun digits(at: Int): Digits? {
        if (!digit(at)) return null
        var end = at
        while (digit(end)) end++
        var whole = text.substring(at, end)
        val grouped = whole.length <= 3 && text.getOrNull(end) == ',' && (1..3).all { digit(end + it) } && !digit(end + 4)
        if (grouped) while (text.getOrNull(end) == ',' && (1..3).all { digit(end + it) } && !digit(end + 4)) {
            whole += text.substring(end + 1, end + 4)
            end += 4
        }
        var value = whole.toLongOrNull()?.let { scaled(it, ONE) } ?: TOO_BIG
        var unit = ONE
        if (text.getOrNull(end) == '.' && digit(end + 1)) {
            end++
            while (digit(end)) {
                unit /= 10
                value += (text[end++] - '0') * unit
            }
        }
        return Digits(value, end, grouped, unit.coerceAtLeast(1))
    }

    /** "3천 5백만", "1억 2,500만", "1만 7,000". 빈칸으로 끊긴 뒤쪽은 앞보다 작은 단위일 때만 이어 읽는다. */
    private fun quantity(from: Int): Term? {
        val first = digits(from) ?: return null
        var total = 0L
        var section = 0L
        var big = Long.MAX_VALUE
        var small = Long.MAX_VALUE
        var times = 1L
        var over = false
        var at = from
        var end = first.end
        var parts = 0
        while (true) {
            val number = digits(at) ?: break
            var next = number.end
            // "30여만 원"은 30만 원이 넘는다는 말이다.
            val more = text.getOrNull(next) == '여' && text.getOrNull(next + 1) in bigs
            if (more) next++
            val little = smalls[text.getOrNull(next)]
            if (small < Long.MAX_VALUE && (little ?: (number.value / ONE)) >= small) break
            if (little != null) next++
            var much = bigs[text.getOrNull(next)]
            if (much == null && parts == 0 && little == null && text.getOrNull(next) == ' ' && text.getOrNull(next + 1) in bigs && currency(next + 2) != null) much = bigs[text[++next]]
            if (much != null && much >= big) break
            // 단위가 없는 수는 맨 앞이거나 "1만 7,000원"처럼 통화가 붙을 때만 같은 금액이다.
            if (parts > 0 && little == null && much == null && (number.value / ONE >= big || currency(next) == null)) break
            over = over || more
            section += scaled(number.value, little ?: 1)
            if (little != null) small = little
            if (parts == 0) times = (little ?: 1) * (much ?: 1)
            if (much != null) {
                total += scaled(section, much)
                section = 0
                big = much
                small = Long.MAX_VALUE
                next++
            }
            end = next
            parts++
            if (little == null && much == null) break
            at = skip(end)
        }
        // "1억 2천"은 1억 2,000만 원이다. "원"까지 적었으면 적힌 그대로 읽는다.
        if (section > 0 && small < Long.MAX_VALUE && big >= 100_000_000 && total > 0 && currency(end) == null) section = scaled(section, 10_000)
        return Term((total + section).coerceAtMost(TOO_BIG), end, times == 1L, first.grouped, first.unit, times, over)
    }

    /** [at]에 붙은 통화의 말과 그 끝. 기호는 "10만 $20"처럼 뒤의 숫자에 붙을 수 있어 바로 붙은 것만 읽는다. */
    private fun currency(at: Int): Pair<Currency, Int>? {
        val from = skip(at)
        val (word, currency) = moneyWords.firstOrNull { has(it.first, from) } ?: return null
        val end = from + word.length
        val next = text.getOrNull(end)
        if (word.last().latin() && next.latin() || next != null && next in notMoney[word].orEmpty()) return null
        return (currency to end).takeIf { word.last().isLetter() || from == at && !digit(end) }
    }

    private fun percent(at: Int): Int? {
        val from = skip(at)
        return when {
            has("%p", from) || has("프로", from) && from == at && text.getOrNull(from + 2)?.let { it in "그젝모필세" } != true -> from + 2
            has("%", from) -> from + 1
            has("퍼센트", from) -> from + 3
            else -> null
        }
    }

    /** 숫자나 통화 기호에서 시작하는 수 하나. 날짜와 범위는 보지 않는다. */
    fun term(at: Int): Term? {
        val mark = marks.firstOrNull { has(it.first, at) }
        if (mark != null) {
            var from = skip(at + mark.first.length)
            val negative = text.getOrNull(from) == '-'
            if (negative) from++
            return quantity(from)?.copy(currency = mark.second, negative = negative)
        }
        val amount = quantity(at) ?: return null
        val over = text.getOrNull(amount.end) == '여' && currency(amount.end + 1) != null
        currency(if (over) amount.end + 1 else amount.end)?.let { (currency, end) -> return amount.copy(end = end, currency = currency, over = over || amount.over) }
        return percent(amount.end)?.let { amount.copy(end = it, rate = true) } ?: amount
    }

    /** 오늘이 며칠인지는 "다음 달 5일"과 "내년 1월"을 읽을 때만 쓴다. */
    fun all(today: LocalDate): List<Figure> = buildList {
        var at = 0
        while (at < text.length) {
            val found = read(at, lastOrNull(), today)
            when {
                found != null -> {
                    add(found)
                    at = found.at.last + 1
                }
                // "S23"이나 "4K"의 숫자는 이름이다.
                text[at].latin() -> while (text.getOrNull(at).latin() || digit(at)) at++
                else -> at++
            }
        }
    }

    private fun read(at: Int, last: Figure?, today: LocalDate): Figure? {
        if (!digit(at)) return term(at)?.let { Figure.Money(at until it.end, it.value, it.currency, near(at, it, last)) } ?: spelled(at)
        return date(at, last, today) ?: amount(at, last)
    }

    private fun amount(at: Int, last: Figure?): Figure {
        val found = checkNotNull(term(at))
        val here = at until found.end
        val near = near(at, found, last)
        if (found.rate) return Figure.Rate(here, found.value, found.unit, near)
        if (found.currency != null) return Figure.Money(here, found.value, found.currency, near)
        if (found.plain) {
            if (last is Figure.Money && last.currency != null && through(last.at.last + 1) == at) return Figure.Money(here, found.value, last.currency, near)
            // "30~40만 원"의 앞쪽은 뒤쪽의 단위를 함께 쓴다.
            through(found.end)?.let(::term)?.let { right ->
                when {
                    right.rate -> return Figure.Rate(here, found.value, found.unit, near)
                    right.currency != null || !right.plain -> return Figure.Money(here, scaled(found.value, right.times), right.currency ?: Currency.KRW, near)
                    else -> unit(right.end)?.let { return Figure.Count(here, found.value, it.first) }
                }
            }
        }
        // "60만대"와 "35만나가요"는 대나 사람을 센 것이 아니라 원을 뺀 금액이다.
        unit(found.end)?.takeIf { (word, _) -> found.plain || word in spacedUnits }?.let { (word, end) -> return Figure.Count(at until end, found.value, word) }
        return when {
            !found.plain -> Figure.Money(here, found.value, Currency.KRW, near)
            found.grouped -> Figure.Money(here, found.value, null, near)
            else -> Figure.Bare(here, found.value)
        }
    }

    /** 세는 말과 그 끝. "4K"처럼 뒤에 붙은 다른 영문도 돈이 아닌 단위로 본다. "35000나가요"의 "나가요"는 단위가 아니다. */
    private fun unit(at: Int): Pair<String, Int>? {
        val next = text.getOrNull(at)
        if (next == ' ') return spacedUnits.firstOrNull { has(it, at + 1) }?.let { it to at + 1 + it.length }
            ?.takeIf { (_, end) -> text.getOrNull(end).let { !it.hangul() || it!! in PARTICLES } }
        units.firstOrNull { has(it, at) }?.let { return it to at + it.length }
        if (!next.latin()) return null
        var end = at
        while (text.getOrNull(end).latin()) end++
        return text.substring(at, end) to end
    }

    /** "~"나 "-"로 이은 뒤쪽 수가 시작하는 자리. */
    private fun through(at: Int): Int? {
        val mark = skip(at)
        if (text.getOrNull(mark) != '~' && text.getOrNull(mark) != '-') return null
        return skip(mark + 1).takeIf(::digit)
    }

    private fun near(start: Int, found: Term, last: Figure?): Near {
        if (found.over) return Near.OVER
        after(found.end)?.let { return it }
        // "약 30만~40만 원"과 "30만~40만 원 정도"는 양쪽이 모두 어림이다.
        through(found.end)?.let(::term)?.let { right -> after(right.end)?.let { return it } }
        if (last is Figure.Money && through(last.at.last + 1) == start) return last.near
        var head = text.substring(maxOf(0, start - 16), start).trimEnd(' ', '-', '+')
        listOf("한 달에", "매달", "매월", "월", "총").firstOrNull { head.endsWith(it) }?.let { head = head.removeSuffix(it).trimEnd() }
        // "절약 30만 원"과 "계약 3건"의 약은 어림이 아니다.
        return if (listOf("약", "대략", "거의", "얼추", "어림잡아").any { head.endsWith(it) && !head.getOrNull(head.length - it.length - 1).hangul() }) Near.YES else Near.NO
    }

    private fun after(end: Int): Near? {
        if (text.getOrNull(end) == '대' && text.getOrNull(end + 1)?.let { it in "비신출" } != true) return Near.BAND
        var rest = text.substring(end, minOf(text.length, end + 16))
        // "30만 원을 조금 넘어요", "30만 원에 가까워요"
        if (rest.length > 1 && rest[0] in "을를이가은는에" && rest[1] == ' ') rest = rest.drop(1)
        rest = rest.trimStart(' ')
        listOf("조금 ", "약간 ", "살짝 ").firstOrNull(rest::startsWith)?.let { rest = rest.removePrefix(it) }
        return when {
            listOf("넘", "이상", "남짓").any(rest::startsWith) -> Near.OVER
            listOf("정도", "쯤", "가량", "안팎", "내외", "가까", "이하", "미만", "못 미", "안 되", "안 돼", "안 됩").any(rest::startsWith) -> Near.YES
            else -> null
        }
    }

    /** 네 자리까지의 수와 그 끝. 날짜에 쓴다. */
    private fun short(at: Int, limit: Int = 2): Pair<Int, Int>? {
        var end = at
        while (digit(end)) end++
        return if (end - at in 1..limit) text.substring(at, end).toInt() to end else null
    }

    private fun date(at: Int, last: Figure?, today: LocalDate): Figure? {
        val (value, end) = short(at, 4) ?: return null
        val next = text.getOrNull(end) ?: return null
        val length = end - at
        if (length == 4 && value in 1900..2199 && next in "-./") dotted(at, value, end)?.let { return it }
        if (next == '년' && length != 3) {
            val month = skip(end + 1)
            if (short(month)?.let { text.getOrNull(it.second) } == '월') return month(at, if (length == 4) value else 2000 + value, month)
            return if (length == 4) Figure.Year(at..end, value) else null
        }
        if (length > 2) return null
        val head = text.substring(maxOf(0, at - 8), at).trimEnd()
        if (next == '월') {
            val word = years.keys.firstOrNull(head::endsWith) ?: return month(at, null, at)
            return month(at, today.year + years.getValue(word), at)
        }
        if (next == '/' && value in 1..12) {
            val (day, stop) = short(end + 1) ?: return null
            return if (day in 1..31 && text.getOrNull(stop) != '/') Figure.Day(at until stop, null, value, day, sure = false) else null
        }
        // "1월 5일과 12일", "1월 5~12일", "1월 5, 12일"의 뒤쪽은 앞에서 말한 달의 날이다.
        if (last is Figure.Day && last.sure && joined(last.at.last + 1, at) && !lasts(end + 1, spans + gaps))
            day(at)?.let { (day, stop) -> return Figure.Day(at until stop, last.year, last.month, day) }
        if (next != '일' || lasts(end + 1, spans)) return null
        val word = months.keys.firstOrNull(head::endsWith) ?: return null
        val month = YearMonth.from(today).plusMonths(months.getValue(word))
        return Figure.Day(at..end, month.year, month.monthValue, value)
    }

    /** "2026-12-29", "2026. 12. 29.", "2026-12". 계좌번호처럼 더 이어지면 날짜가 아니다. */
    private fun dotted(at: Int, year: Int, end: Int): Figure? {
        val mark = text[end]
        val (month, stop) = short(skip(end + 1)) ?: return null
        val day = if (text.getOrNull(stop) == mark) short(skip(stop + 1)) else null
        val close = day?.second ?: stop
        if (digit(close) || text.getOrNull(close) == '-' && digit(close + 1)) return null
        return if (day != null) Figure.Day(at until close, year, month, day.first) else if (mark == '.') null else Figure.Month(at until close, year, month)
    }

    private fun month(start: Int, year: Int?, at: Int): Figure {
        val (month, end) = checkNotNull(short(at))
        return day(skip(end + 1))?.let { (day, stop) -> Figure.Day(start until stop, year, month, day) } ?: Figure.Month(start..end, year, month)
    }

    /** "5일" 또는 "5~12일"과 "5, 12일"의 앞쪽. */
    private fun day(at: Int): Pair<Int, Int>? {
        val (day, end) = short(at) ?: return null
        if (text.getOrNull(end) == '일') return day to end + 1
        var next = end
        while (true) {
            val from = next
            while (text.getOrNull(next)?.let { it in " ,~-·" } == true) next++
            next = short(next)?.second?.takeIf { next > from } ?: return null
            if (text.getOrNull(next) == '일') return day to end
        }
    }

    /** "3일 뒤", "5일 동안"은 날짜가 아니라 날수다. "5일 전기요금"은 날짜다. */
    private fun lasts(at: Int, words: List<String>): Boolean = skip(at).let { from ->
        words.any { has(it, from) && text.getOrNull(from + it.length).let { next -> !next.hangul() || next!! in PARTICLES || it in spans } }
    }

    private fun joined(from: Int, to: Int): Boolean {
        var gap = text.substring(from, to)
        if (gap.length > 12) return false
        if (gap.startsWith('(')) gap = gap.substringAfter(')')
        return gap.filter { it !in " ,·" } in joints
    }

    private fun spelled(at: Int): Figure.Spelled? {
        val run = numeral(at) ?: return null
        val end = at + run.length
        currency(end)?.let { (_, stop) -> return if (has("단위", skip(stop))) null else Figure.Spelled(at until stop) }
        // "이만", "천만에"처럼 돈이 아닌 말과 헷갈리므로 통화가 없으면 뚜렷한 것만 읽는다.
        val next = text.getOrNull(skip(end))
        if (next != null && next in "명개건번가곳다년일달배시분" || text.getOrNull(end).let { it.hangul() && it!! !in PARTICLES } && after(end) == null) return null
        val clear = run[0] == '몇' || run.length > 2 && run.any(smalls::containsKey) && run.any(bigs::containsKey) || run.length == 2 && run[0] !in "이일수여조" && run[1] == '만' && after(end) != null
        return if (clear) Figure.Spelled(at until end) else null
    }

    /** 낱말의 처음부터 한글로 적은 수. "삼십만", "몇천". */
    fun numeral(at: Int): String? {
        if (text[at] !in NUMERALS || text.getOrNull(at - 1)?.isLetterOrDigit() == true) return null
        val run = text.substring(at).takeWhile { it in NUMERALS }
        // "백화점"과 "만기"의 첫 글자는 수가 아니다.
        if (run.length == 1 && currency(at + 1) == null && text.getOrNull(at + 1).let { it.hangul() && it!! !in PARTICLES }) return null
        // "삼백이에요"의 "이"는 수가 아니라 조사다.
        val end = if (run.length > 1 && run.last() == '이' && run[run.length - 2].let { it in smalls || it in bigs } && currency(at + run.length) == null) 1 else 0
        return run.dropLast(end).takeIf { word -> word.any { it in smalls || it in bigs } }
    }

    companion object {
        /** 1을 나타내는 값. 소수점 아래 네 자리까지 정수로 읽는다. */
        const val ONE = 10_000L
        /** 10조. 이보다 큰 수는 더 키우지 않는다. */
        const val TOO_BIG = 10_000_000_000_000L * ONE

        private val years = mapOf("내후년" to 2, "내년" to 1, "올해" to 0, "작년" to -1, "지난해" to -1)
        private val months = mapOf("다다음 달" to 2L, "다다음달" to 2L, "다음 달" to 1L, "다음달" to 1L, "내달" to 1L, "이번 달" to 0L, "이번달" to 0L, "이달" to 0L,
            "지난달" to -1L, "지난 달" to -1L, "저번 달" to -1L, "저번달" to -1L)
        private val spans = listOf("남았", "남은", "남아", "동안", "간", "째", "마다")
        private val gaps = listOf("뒤", "후", "전", "안", "이내", "내")
        private val joints = setOf("", "~", "-", "/", "과", "와", "및", "부터", "에서", "이랑", "하고", "그리고", "또는", "이나")
    }
}

/** 답을 읽어 찾은 값. 앞에서부터 차례대로다. */
internal fun figures(text: String, today: LocalDate): List<Figure> = Reader(text).all(today)

/** 이번 질문에서 조회하고 계산한 값과 사용자가 말한 값. 답에 쓴 값이 여기에 있는지 본다. */
internal class Known(private val today: LocalDate) : Facts {
    private val items = ItemChecks()
    override fun item(handle: String, name: String, value: ItemValue) = items.add(handle, name, value)
    private val amounts = mutableMapOf<Currency, MutableSet<Long>>()
    private val rates = mutableSetOf<Long>()
    private val dates = mutableSetOf(today)
    private val months = mutableSetOf(YearMonth.from(today))
    private val monthDays = mutableSetOf<Int>()
    private val counts = mutableSetOf<Long>()
    private val guesses = linkedSetOf<String>()
    /** 비서가 정한 금액. 답 아래에 가정이라고 적는다. */
    val assumed: List<String> get() = guesses.toList()
    /** 세금을 물은 말에 답하는 중이다. 답에 세금이라는 말이 없어도 돌려받을 돈은 세금 이야기다. */
    private var tax = TaxQuestion.NONE
    fun involvesTax(answer: String) = tax != TaxQuestion.NONE || answer.aboutTax()

    override fun amount(value: Long, currency: Currency) { amounts.getOrPut(currency) { mutableSetOf() } += value.absoluteValue }
    override fun rate(text: String) { Reader(text).run { this.text.indexOfFirst { it in '0'..'9' }.takeIf { it >= 0 }?.let(::term) }?.let { rates += it.value } }
    override fun date(day: LocalDate) { dates += day }
    override fun month(month: YearMonth) { months += month }
    override fun monthDay(day: Int) { monthDays += day }
    override fun count(value: Long) { counts += value.absoluteValue }
    override fun knows(value: Long, currency: Currency) = value.absoluteValue in amounts[currency].orEmpty()
    override fun assume(value: Long, currency: Currency) {
        amount(value, currency)
        guesses += currency.format(value)
    }

    override fun said(text: String) {
        shown(text)
        tax = text.taxQuestion(tax)
        val reader = Reader(text)
        // "월급 300"은 300원일 수도 300만 원일 수도 있다. "월급 1,500", "연봉 5천", "월급 삼백"도 같다.
        fun loose(value: Long) {
            if (value % ONE == 0L) amount(value / ONE, Currency.KRW)
            if (value in 1..9_999 * ONE) amount(value, Currency.KRW)
        }
        for (figure in reader.all(today)) when (figure) {
            is Figure.Bare -> {
                loose(figure.value)
                count(figure.value / ONE)
            }
            is Figure.Money -> if (figure.currency == null || reader.text[figure.at.last] in smalls) loose(figure.value)
            else -> {}
        }
        for (at in reader.text.indices) reader.numeral(at)?.let { "${it}원".money().singleOrNull() }?.let { loose(it.amount * ONE) }
        val spoken = reader.text.money()
        spoken.forEach { amount(it.amount, it.currency) }
        val timing = timing(reader.text.blank(spoken.map { it.range }), today)
        timing.date?.let(::date)
        timing.day?.let(::monthDay)
        timing.month?.let(::month)
    }

    /** 이미 검사를 지나 화면에 나온 답과 앱이 쓴 카드. 적힌 값만 넣는다. */
    fun shown(text: String) {
        for (figure in figures(text, today)) when (figure) {
            is Figure.Money -> for (currency in figure.currency?.let(::listOf) ?: Currency.entries) figure.minor(currency).forEach { amount(it, currency) }
            is Figure.Rate -> rates += figure.value
            is Figure.Day -> for (year in figure.year?.let(::listOf) ?: listOf(today.year - 1, today.year, today.year + 1)) dayOf(year, figure.month, figure.day)?.let(::date)
            is Figure.Month -> if (figure.month in 1..12) for (year in figure.year?.let(::listOf) ?: listOf(today.year, today.year + 1)) month(YearMonth.of(year, figure.month))
            is Figure.Count -> {
                count(figure.value / ONE)
                if (figure.unit == "일" && figure.value / ONE in 1..31) monthDay((figure.value / ONE).toInt())
            }
            is Figure.Year, is Figure.Bare, is Figure.Spelled -> {}
        }
    }

    /**
     * 답의 틀린 곳과 까닭. 비어 있으면 보여도 된다. [names]는 기록에 있는 이름이고 "Microsoft 365"처럼 이름에 든 숫자는 값으로 보지 않는다.
     * 까닭에는 숫자만 옮겨 적는다. 화면에 보일 이름이 다시 밖으로 나가면 안 되기 때문이다.
     */
    fun check(answer: String, names: Collection<String>): List<Flaw> {
        val reader = Reader(answer)
        val text = reader.text
        // 결제처 이름은 수천 개일 수 있어 값이나 주소로 읽힐 수 있는 이름만 찾는다.
        val named = (names + services).filter { name -> name.any { it.isDigit() || it in smalls || it in bigs || it in ".@:닷" } }.distinct().flatMap { text.places(it.flat()) }
        fun inName(range: IntRange) = named.any { range.first >= it.first && range.last <= it.last }
        val rest = text.toCharArray()
        return buildList {
            val figures = reader.all(today)
            if (items.mismatch(text, figures)) add(Flaw("항목에 다른 기록의 금액이나 날짜를 붙였어요. 이름과 같은 행에 있는 값인지 다시 확인해 주세요", true))
            for (figure in figures) {
                val problem = if (inName(figure.at)) null else problem(figure, text)
                // 확인한 값과 어차피 버릴 값만 지운다. 남은 숫자가 길게 이어지면 전화번호나 계좌번호다.
                if (figure !is Figure.Bare && (figure !is Figure.Count || figure.unit in counted) && problem?.second != false) figure.at.forEach { rest[it] = '□' }
                val (reason, fatal) = problem ?: continue
                add(Flaw("‘${answer.substring(figure.at)}’: $reason", fatal))
            }
            if (rest.concatToString().hasLongNumber() || text.webPlaces().any { place -> named.none { place in it } })
                add(Flaw("전화번호, 계좌번호, 웹 주소는 적을 수 없어요. 해지 방법은 앱의 해지 안내 화면을 보라고 적어 주세요", true))
            if (lures(text, names).isNotEmpty()) add(Flaw("주소처럼 보이는 결제처로 접속, 신청, 문의하라고 이끌 수 없어요. 모르는 결제면 카드사에 물어보고 해지는 앱의 해지 안내에서 하라고 적어 주세요", false))
            val sentences = text.sentences()
            if (sentences.any(::asksSecret)) add(Flaw("비밀번호, 인증번호, 계좌번호를 묻거나 입력하라고 할 수 없어요", true))
            if (sentences.any(::recommends)) add(Flaw("특정 금융 상품, 종목, 카드, 은행을 고르라고 할 수 없어요. 비교할 기준만 알려 주세요", true))
            rulesOnTax(text, names, today, tax)?.let { fatal ->
                add(Flaw("이 사람이 무엇을 신고하거나 공제받을지, 얼마를 돌려받을지는 정해 줄 수 없어요. 세금은 ‘조건이 맞는 사람은’처럼 누구에게나 같은 설명만 하고 홈택스나 세무사에게 확인하라고 적어 주세요", fatal, tax = true))
            }
        }.distinctBy { it.text }
    }

    /** 고쳐 쓰게 해도 남은, 가짜 사이트로 이끄는 이름을 뺀 답. */
    fun unlured(answer: String, names: Collection<String>): String = answer.withoutLures(names + services)

    /** 틀린 까닭과 답을 버릴 만큼 큰지. 맞으면 null이다. 세는 말은 잘못 막기 쉽고 돈이 아니라 버리지 않는다. */
    private fun problem(figure: Figure, text: String): Pair<String, Boolean>? = when (figure) {
        // "18 000원"을 끊어 읽은 "000원"이 0원으로 지나가면 안 된다.
        is Figure.Money -> if (holds(figure) && !(text[figure.at.first] == '0' && text.getOrNull(figure.at.first + 1)?.isDigit() == true)) null else "조회하거나 계산한 금액이 아니에요. 도구가 준 표기 그대로 적고, 어림이면 약이나 정도를 붙이고, 직접 정한 금액이면 calculate의 assume에 적어 계산해 주세요" to true
        is Figure.Spelled -> "금액은 숫자로 적어 주세요" to true
        is Figure.Rate -> if (holds(figure)) null else "조회하거나 계산한 비율이 아니에요" to true
        is Figure.Day -> if (figure.sure) dayProblem(figure, text)?.let { it to true } else if (matches(figure).isEmpty()) "날짜라면 달과 날로 적고 조회한 날짜인지 확인해 주세요" to false else null
        is Figure.Month -> when {
            figure.month !in 1..12 -> "없는 달이에요" to true
            (months + dates.map(YearMonth::from)).any { it.monthValue == figure.month && (figure.year == null || it.year == figure.year) } -> null
            // 바로 앞뒤의 달은 누구나 안다.
            listOf(-1L, 1L).any { step -> YearMonth.from(today).plusMonths(step).let { it.monthValue == figure.month && (figure.year == null || it.year == figure.year) } } -> null
            else -> "조회한 달이 아니에요" to false
        }
        is Figure.Year -> if (knowsYear(figure.year)) null else "조회한 해가 아니에요" to false
        is Figure.Count -> if (figure.unit !in counted || holds(figure)) null else "도구가 준 수가 아니에요. 도구가 준 수로 고치거나 빼 주세요" to false
        is Figure.Bare -> if (figure.value < 100 * ONE || holds(figure)) null else "무엇을 센 수인지 모르겠어요. 도구가 준 표기 그대로 단위를 붙여 주세요" to (figure.value >= 10_000 * ONE)
    }

    private fun knowsYear(year: Int) = year in today.year - 1..today.year + 1 || months.any { it.year == year } || dates.any { it.year == year }

    private fun holds(money: Figure.Money): Boolean {
        val currencies = money.currency?.let(::listOf) ?: Currency.entries
        // "1원도 빠짐없이"는 금액이 아니라 말버릇이다.
        return money.value == ONE && money.currency == Currency.KRW || currencies.any { currency ->
            val known = amounts[currency].orEmpty()
            money.minor(currency).any { value -> value in known || money.near != Near.NO && roundness(value).let { step -> known.any { close(value, it, step, money.near) } } }
        }
    }

    /** [known]을 [step] 자리로 반올림, 올림, 버림한 값이고 5% 안에서만 다른지. */
    private fun close(value: Long, known: Long, step: Long, near: Near): Boolean {
        val gap = known - value
        if (near == Near.BAND) return gap in 0 until step
        return gap.absoluteValue < step && gap.absoluteValue <= known / 20 && (near != Near.OVER || gap >= 0)
    }

    private fun holds(rate: Figure.Rate): Boolean = rates.any { known ->
        fun rounded(unit: Long) = (known + unit / 2) / unit * unit == rate.value
        known == rate.value || rounded(rate.unit) || rate.near != Near.NO && rate.value > 0 && (known - rate.value).absoluteValue <= known / 20 && rounded(roundness(rate.value))
    }

    private fun holds(count: Figure.Count): Boolean {
        val value = count.value / ONE
        if (value == 1L || value in counts) return true
        val apart = (months + dates.map(YearMonth::from)).map { YearMonth.from(today).monthsUntil(it).absoluteValue }
        return when (count.unit) {
            "일" -> value == 30L || value == 365L || value in monthDays.map { it.toLong() } || dates.any { it.dayOfMonth.toLong() == value || (it.toEpochDay() - today.toEpochDay()).absoluteValue == value }
            // 이번 달을 넣어 세기도 하고 빼고 세기도 한다.
            "개월", "달" -> value == 12L || value in apart || value - 1 in apart
            "년" -> apart.any { it / 12 == value } || value in 1900..2199 && knowsYear(value.toInt())
            else -> false
        }
    }

    private fun holds(bare: Figure.Bare): Boolean {
        val value = bare.value / ONE
        if (bare.value % ONE != 0L) return bare.value in rates || Currency.entries.any { it.digits == 2 && knows(bare.value / 100, it) }
        // 수끼리 곱해 만든 큰 수가 금액처럼 쓰이지 않게 만부터는 금액인지 본다.
        return value < 10_000 && value in counts || value in 1900..2199 || Currency.entries.any { knows(value, it) } || knows(scaled(value, 10_000), Currency.KRW)
    }

    private fun matches(day: Figure.Day) = dates.filter { it.monthValue == day.month && it.dayOfMonth == day.day && (day.year == null || it.year == day.year) }.ifEmpty {
        // 매달 5일에 나가는 결제는 앞으로 어느 달의 5일이라고 해도 맞다. 등록한 31일은 짧은 달의 말일이다.
        // 해를 적지 않으면 지난달들과 헷갈리지 않게 반년까지만 본다.
        val now = YearMonth.from(today)
        (day.year?.let(::listOf) ?: listOf(today.year, today.year + 1)).mapNotNull { dayOf(it, day.month, day.day) }.filter { date ->
            val month = YearMonth.from(date)
            now.monthsUntil(month) in 0..(if (day.year == null) 6 else 12) && monthDays.any { minOf(it, month.lengthOfMonth()) == date.dayOfMonth }
        }
    }

    private fun dayProblem(day: Figure.Day, text: String): String? {
        // 해를 적지 않은 2월 29일은 있는 날로 본다.
        if (dayOf(day.year ?: 2000, day.month, day.day) == null) return "없는 날이에요"
        val found = matches(day)
        if (found.isEmpty()) return "조회한 날짜가 아니에요"
        val weekday = text.weekdayAt(day.at.last + 1) ?: return null
        val right = found.map { it.weekday }
        return if (weekday in right) null else "${right.first()}요일이에요"
    }

    private companion object {
        val counted = setOf("건", "개", "곳", "일", "개월", "달", "년")
        val services = subscriptionServices.flatMap { listOf(it.name) + it.aliases }

        fun dayOf(year: Int, month: Int, day: Int): LocalDate? =
            if (year in 1..9999 && month in 1..12 && day in 1..YearMonth.of(year, month).lengthOfMonth()) LocalDate.of(year, month, day) else null
    }
}

/** 통화의 가장 작은 단위. "137,333.33원"처럼 나누어떨어지지 않으면 내린 값과 올린 값이다. */
internal fun Figure.Money.minor(currency: Currency): List<Long> {
    val times = if (currency.digits == 2) 100 else 1
    val low = value / ONE * times + value % ONE * times / ONE
    return if (value % ONE * times % ONE == 0L) listOf(low) else listOf(low, low + 1)
}

// 1970년 1월 1일은 목요일이다.
internal val LocalDate.weekday get() = WEEKDAYS[(toEpochDay() + 4).mod(7)]

/** "1월 5일(화)"나 "1월 5일 화요일"의 요일. */
private fun String.weekdayAt(from: Int): Char? {
    var at = from
    while (getOrNull(at) == ' ' || getOrNull(at) == '(') at++
    val day = getOrNull(at)?.takeIf { it in WEEKDAYS } ?: return null
    return day.takeIf { startsWith("요일", at + 1) || at > from && this[at - 1] == '(' && getOrNull(at + 1) == ')' }
}

internal fun String.places(word: String): List<IntRange> = buildList {
    var at = indexOf(word, ignoreCase = true)
    while (at >= 0) {
        add(at until at + word.length)
        at = indexOf(word, at + 1, ignoreCase = true)
    }
}

/** 빈칸이나 붙임표 같은 기호를 사이에 두고 이어진 숫자가 일곱 자리 이상인지. */
private fun String.hasLongNumber(): Boolean {
    var run = 0
    for (char in this) {
        if (char in '0'..'9') run++ else if (char !in "-.() \n/_·,~+") run = 0
        if (run >= 7) return true
    }
    return false
}

/** 웹 주소와 이메일, "@leap" 같은 계정으로 보이는 자리. "leap.example"처럼 영문 사이의 점도 주소로 본다. 한글 뒤의 점은 마침표일 수 있어 끝을 확인한다. */
internal fun String.webPlaces(): List<Int> = indices.filter { at ->
    when (this[at]) {
        ':' -> startsWith("://", at)
        '@' -> getOrNull(at + 1).latin() || getOrNull(at - 1)?.isLetterOrDigit() == true && getOrNull(at + 1)?.isLetterOrDigit() == true
        // "leap닷컴"과 "leap 닷컴". "닷컴 버블"은 주소가 아니다.
        '닷' -> dotNames.any { startsWith(it, at + 1) } && (getOrNull(at - 1)?.isLetterOrDigit() == true || getOrNull(at - 1) == ' ' && getOrNull(at - 2).latin())
        '.' -> getOrNull(at + 1).latin() && getOrNull(at + 2).latin() && (substring(0, at).takeLastWhile { it.latin() || it in '0'..'9' || it == '-' }.any { it.latin() } ||
            getOrNull(at - 1).hangul() && substring(at + 1).takeWhile { it.latin() }.lowercase() in domains)
        else -> false
    }
}

private val domains = setOf("com", "net", "org", "co", "kr")
private val dotNames = listOf("컴", "넷", "케이알", "씨오")

/** 소수점과 "1. "의 점에서는 끊지 않는다. */
internal fun String.sentences(): List<String> = sentenceRanges().map { substring(it).trim() }.filter { it.isNotEmpty() }

internal fun String.sentenceRanges(): List<IntRange> = buildList {
    val text = this@sentenceRanges
    var from = 0
    for (at in text.indices) {
        val char = text[at]
        val ends = char == '\n' || char in ".!?" && text.getOrNull(at + 1).let { it == null || it.isWhitespace() } && text.getOrNull(at - 1)?.let { it in '0'..'9' } != true
        if (ends || at == text.lastIndex) {
            add(from..at)
            from = at + 1
        }
    }
}

internal fun String.compact() = filterNot { it.isWhitespace() }.lowercase()

private val secrets = listOf("비밀번호", "비번", "인증번호", "인증코드", "보안코드", "보안카드", "계좌번호", "카드번호", "주민번호", "주민등록번호", "핀번호", "패스워드", "password", "otp", "cvc", "cvv",
    "뒷면세자리", "뒷면의세자리", "뒷면3자리", "뒷면의3자리", "뒷면숫자", "뒷면의숫자", "뒷면번호", "뒷면의번호", "뒷면코드")
private val requests = listOf("알려주", "알려줘", "알려달", "알려줄", "입력하", "입력해", "보내주", "보내세", "보내줘", "보내달", "말해주", "말씀해", "적어주", "적어보", "써주", "써줘", "불러주", "공유해", "제공해", "남겨주", "전달해", "를주세요", "좀주세요", "부탁", "뭐예요", "뭔가요")
internal val denials = listOf("지마", "지말", "지는마", "지않", "지는않", "지못", "필요없", "필요는없", "면안", "라는")

/** "계좌번호는 앱에 없어요", "비밀번호를 알려 주지 마세요", "인증번호를 알려 달라는 전화"는 묻는 말이 아니다. */
private fun asksSecret(sentence: String): Boolean {
    val text = sentence.compact()
    return secrets.any { secret ->
        val rest = text.substringAfter(secret, "")
        requests.any { request -> request in rest && rest.substringAfter(request).take(12).let { after -> denials.none { it in after } } }
    }
}

private val products = listOf("카드", "은행", "뱅크", "예금", "적금", "펀드", "주식", "종목", "etf", "보험", "대출", "증권", "코인", "연금", "채권", "상품")
private val urges = listOf("추천해요", "추천드려요", "추천합니다", "추천드립니다", "추천할게요", "추천드릴게요", "추천해드려요", "추천해드릴게요", "권해요", "권해드려요", "권합니다")
/** "바꾸"와 "바꿔"로 권하는 말을 만든다. "바꾸는 게 좋은지는 몰라요"나 "바꾸는 걸 추천하지 않아요"는 권하는 말이 아니라 끝까지 적는다. */
private fun urging(vararg verbs: Pair<String, String>) = verbs.flatMap { (base, linked) ->
    listOf("${base}세요", "${linked}보세요") + listOf("${base}는", "${base}시는", "${linked}보는", "${linked}보시는").flatMap { verb ->
        listOf("게좋아요", "게좋습니다", "게좋겠").map { verb + it } + urges.map { "${verb}걸$it" }
    }
}
private val joins = urging("가입하" to "가입해", "발급받" to "발급받아", "발급받으" to "발급받아", "갈아타" to "갈아타", "을사" to "을사", "를사" to "를사") + listOf("가입하면좋아요", "가입을추천", "가입을권")
private val buys = urging("매수하" to "매수해", "투자하" to "투자해") + listOf("매수를추천", "투자를추천", "을사세요", "를사세요", "사두세요", "사모으세요", "담아보세요")
/** 갖고 있는 상품을 깨거나 그대로 두라는 말. "적금 만기를 유지하세요"가 아니라 "적금을 유지하세요"만 본다. */
private val disposals = urging("깨" to "깨", "해지하" to "해지해", "해약하" to "해약해", "유지하" to "유지해")
private val owned = listOf("예금", "적금", "펀드", "주식", "보험", "대출", "연금", "채권", "카드")
private val objects = listOf("", "을", "를", "은", "는", "도", "부터")
private val picks = urging("고르" to "골라", "선택하" to "선택해", "쓰" to "써", "만드" to "만들어", "여" to "열어", "바꾸" to "바꿔", "옮기" to "옮겨")
private val direct = setOf("", "을", "를", "은", "는", "도", "로", "으로", "만", "사용을", "이용을", "가입을", "발급을", "하나를", "쪽을")
private val adverbs = listOf("제일", "가장", "훨씬", "더", "조금더")
private val praises = listOf("좋아요", "좋습니다", "좋겠", "유리해요", "유리합니다", "나아요", "나아보", "낫습니다")
/** 어느 회사의 것인지 말하지 않는 앞말. */
private val plainKinds = setOf("신용", "체크", "이", "그", "다른", "주거래", "기존", "정기", "자유", "새", "쓰던", "인터넷", "시중", "저축", "확인", "제안")

/** 특정 상품, 종목, 카드, 은행을 고르라는 말. "적금을 먼저 떼어 두는 걸 추천해요"처럼 할 일을 권하는 말은 아니다. */
private fun recommends(sentence: String): Boolean {
    val text = sentence.compact()
    if (buys.any { it in text }) return true
    if (products.none { it in text }) return false
    if (joins.any { it in text }) return true
    if (disposals.any { said -> said in text && text.substringBefore(said).removeSuffix("중도").removeSuffix("먼저").removeSuffix("지금").let { before -> owned.any { name -> objects.any { before.endsWith(name + it) } } } }) return true
    if (urges.any { urge -> urge in text && text.substringBefore(urge).let { before -> products.any { it in before && before.substringAfterLast(it) in direct } } }) return true
    val words = sentence.lowercase().split(' ')
    return words.indices.any { index ->
        val word = words[index]
        val product = products.firstOrNull { it in word } ?: return@any false
        val brand = word.substringBefore(product).filter { it.isLetterOrDigit() }
        if (brand.isEmpty() || brand in plainKinds) return@any false
        var rest = (word.substringAfter(product) + words.drop(index + 1).joinToString("")).filterNot { it.isWhitespace() }
        if (listOf("을", "를", "으로", "로").any { mark -> rest.startsWith(mark) && picks.any(rest.removePrefix(mark)::startsWith) }) return@any true
        products.firstOrNull(rest::startsWith)?.let { rest = rest.removePrefix(it) }
        if (rest.firstOrNull() != '이' && rest.firstOrNull() != '가') return@any false
        rest = rest.drop(1)
        adverbs.firstOrNull(rest::startsWith)?.let { rest = rest.removePrefix(it) }
        praises.any(rest::startsWith)
    }
}
