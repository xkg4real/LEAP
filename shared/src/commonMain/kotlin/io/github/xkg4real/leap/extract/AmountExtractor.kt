package io.github.xkg4real.leap.extract

/**
 * 알림 본문에서 찾은 원화 금액 후보 하나.
 *
 * @property amountWon 금액 (원)
 * @property start 본문에서 후보가 시작하는 위치 (포함). 통화 표시가 앞에 붙으면 그 표시부터
 * @property end 후보가 끝나는 위치 (제외). "원"이 뒤에 붙으면 "원"까지
 */
data class AmountCandidate(
    val amountWon: Long,
    val start: Int,
    val end: Int,
)

/**
 * 본문에서 원화 금액으로 읽을 수 있는 자리를 모두 찾는다.
 *
 * 여기서는 후보만 찾는다. 후보 가운데 어느 것이 결제 금액인지 (누적액, 잔액과의 구분)는
 * 다음 단계가 정한다.
 *
 * 찾는 형태: `12,300원`, `12300원`, `12,300 원`, `₩12,300`, `KRW 12,300`
 *
 * 찾지 않는 형태: `3만원`처럼 한글 단위가 섞인 금액, 쉼표 자리가 틀린 숫자 (`12,30원`),
 * 소수 (`1.5원`)
 *
 * 플랫폼마다 정규식 동작이 달라질 수 있어 정규식 없이 글자를 차례로 읽는다.
 */
object AmountExtractor {

    /** 이보다 긴 숫자는 금액으로 보지 않는다 (13자리 = 조 단위). */
    private const val MAX_DIGITS = 13

    private const val WON_SIGN = '₩' // U+20A9
    private const val FULLWIDTH_WON_SIGN = '￦' // U+FFE6, 전각

    fun candidates(text: String): List<AmountCandidate> {
        val found = mutableListOf<AmountCandidate>()
        var i = 0
        while (i < text.length) {
            if (!isDigit(text[i])) {
                i++
                continue
            }
            val numberEnd = endOfNumber(text, i)
            readCandidate(text, i, numberEnd)?.let { found += it }
            i = numberEnd
        }
        return found
    }

    /** 숫자로 시작해 숫자와 "뒤에 숫자가 오는 쉼표"가 이어지는 구간의 끝 (제외). */
    private fun endOfNumber(text: String, start: Int): Int {
        var j = start
        while (j < text.length) {
            val c = text[j]
            val joinsNumber = isDigit(c) ||
                (c == ',' && j + 1 < text.length && isDigit(text[j + 1]))
            if (!joinsNumber) break
            j++
        }
        return j
    }

    private fun readCandidate(text: String, numberStart: Int, numberEnd: Int): AmountCandidate? {
        if (isDecimalPart(text, numberStart) || hasDecimalPart(text, numberEnd)) return null
        val amount = parseGrouped(text.substring(numberStart, numberEnd)) ?: return null

        val prefixStart = currencyPrefixStart(text, numberStart)
        val suffixEnd = wonSuffixEnd(text, numberEnd)
        if (prefixStart == null && suffixEnd == null) return null

        return AmountCandidate(
            amountWon = amount,
            start = prefixStart ?: numberStart,
            end = suffixEnd ?: numberEnd,
        )
    }

    /** `1.5`의 `5`처럼 소수점 아래 자리인가. */
    private fun isDecimalPart(text: String, numberStart: Int): Boolean =
        numberStart >= 2 && text[numberStart - 1] == '.' && isDigit(text[numberStart - 2])

    /** `1.5`의 `1`처럼 뒤에 소수점 아래 자리가 붙는가. */
    private fun hasDecimalPart(text: String, numberEnd: Int): Boolean =
        numberEnd + 1 < text.length && text[numberEnd] == '.' && isDigit(text[numberEnd + 1])

    /** 숫자 뒤에 (공백 하나를 허용하고) "원"이 오면 "원" 다음 위치, 아니면 null. */
    private fun wonSuffixEnd(text: String, numberEnd: Int): Int? {
        var k = numberEnd
        if (k < text.length && text[k] == ' ') k++
        return if (k < text.length && text[k] == '원') k + 1 else null
    }

    /** 숫자 앞에 (공백 하나를 허용하고) `₩`이나 `KRW`가 오면 그 시작 위치, 아니면 null. */
    private fun currencyPrefixStart(text: String, numberStart: Int): Int? {
        var p = numberStart
        if (p > 0 && text[p - 1] == ' ') p--
        if (p >= 1 && (text[p - 1] == WON_SIGN || text[p - 1] == FULLWIDTH_WON_SIGN)) return p - 1
        if (p >= 3 && text[p - 3] == 'K' && text[p - 2] == 'R' && text[p - 1] == 'W') return p - 3
        return null
    }

    /**
     * `12300`이나 `12,300`을 숫자로 바꾼다. 쉼표가 있으면 세 자리씩 끊겨 있어야 한다.
     * 형태가 맞지 않거나 너무 길면 null.
     */
    private fun parseGrouped(token: String): Long? {
        val groups = token.split(',')
        if (groups.size > 1) {
            val first = groups[0]
            if (first.isEmpty() || first.length > 3 || first[0] == '0') return null
            if (groups.drop(1).any { it.length != 3 }) return null
        }
        val digits = groups.joinToString(separator = "")
        if (digits.isEmpty() || digits.length > MAX_DIGITS) return null
        return digits.toLong()
    }

    /** 0-9만 숫자로 본다. 다른 문자 체계의 숫자는 금액으로 읽지 않는다. */
    private fun isDigit(c: Char): Boolean = c in '0'..'9'
}
