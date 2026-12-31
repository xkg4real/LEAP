package io.github.xkg4real.leap.assistant.ui

import io.github.xkg4real.leap.concept.SavingsRule

// 단위가 명시된 원화만 읽는다. 금액 안에서 쉼표와 숫자 사이의 잘못된 공백을 없애지 않는다.
internal const val WON = "(0|[1-9][0-9]{0,9}|[1-9][0-9]{0,2}(?:,[0-9]{3}){1,3}) *+(만 *+)?원"
private val watchSentence = Regex(
    "(?:매달|매월) *+(?:생활비를 *+분석해서 *+)?(?:(?:여유 *+자금|여윳돈|비상금) *+)?" +
        "$WON *+(?:은|을)? *+남기고 *+,? *+최대 *+$WON *+까지 *+추가 *+저축" +
        "(?:을? *+제안)? *+해 *+(?:줘|주세요)[.!]?",
)

/** 문장 전체가 두 조건을 지정한 요청일 때만 남길 돈과 월 한도를 반환한다. */
internal fun savingsWatchDraft(question: String): Pair<Long, Long>? {
    val fields = watchSentence.matchEntire(question)?.groupValues ?: return null
    fun amount(at: Int) = fields.readWon(at)
    val reserve = amount(1) ?: return null
    val limit = amount(3)?.takeIf { it > 0L } ?: return null
    return reserve to limit
}

internal fun List<String>.readWon(at: Int): Long? {
    val value = get(at).replace(",", "").toLongOrNull() ?: return null
    val unit = if (get(at + 1).isEmpty()) 1L else 10_000L
    if (value == 0L && unit != 1L || value > SavingsRule.MAX_AMOUNT / unit) return null
    return value * unit
}

data class CompoundWatchDraft(
    val living: Long, val first: String, val target: Long, val second: String,
    val threshold: Long, val medical: Boolean, val thisMonth: Boolean,
)

private const val GOAL_NAME = "([가-힣A-Za-z0-9][가-힣A-Za-z0-9 ]{0,23}?)"
private val conditional = Regex(
    "월급이? *+들어오면 *+생활비 *+$WON *+(?:을|를)? *+확보하고 *+,? *+" +
        "$GOAL_NAME(?:이|가) *+$WON *+(?:이|가) *+될 *+때까지 *+" +
        "$GOAL_NAME *+보다 *+$GOAL_NAME(?:을|를) *+우선해(?: *+줘| *+주세요)?[.]? *+" +
        "(이번 *+달에?|매달|매월) *+(병원비|결제액)(?:이|가) *+$WON *+(?:을|를)? *+넘으면 *+" +
        "저축(?:은|을)? *+쉬어(?: *+줘| *+주세요)?[.!]?",
)

// 이름과 금액을 모두 대조할 수 있는 초안만 만든다. 지정하지 않은 월 한도는 사용자가 채운다.
internal fun compoundWatchDraft(question: String): CompoundWatchDraft? {
    val fields = conditional.matchEntire(question)?.groupValues ?: return null
    val first = fields[3].trim()
    val second = fields[6].trim()
    if (first == second || first != fields[7].trim()) return null
    return CompoundWatchDraft(fields.readWon(1) ?: return null, first,
        fields.readWon(4)?.takeIf { it > 0L } ?: return null, second,
        fields.readWon(10) ?: return null, fields[9] == "병원비", fields[8].startsWith("이번"))
}
