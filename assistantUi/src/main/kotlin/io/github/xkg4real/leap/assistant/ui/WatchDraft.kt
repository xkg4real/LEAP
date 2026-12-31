package io.github.xkg4real.leap.assistant.ui

import io.github.xkg4real.leap.concept.SavingsRule

// 단위가 명시된 원화만 읽는다. 금액 안에서 쉼표와 숫자 사이의 잘못된 공백을 없애지 않는다.
private const val WON = "(0|[1-9][0-9]{0,9}|[1-9][0-9]{0,2}(?:,[0-9]{3}){1,3}) *+(만 *+)?원"
private val watchSentence = Regex(
    "(?:매달|매월) *+(?:생활비를 *+분석해서 *+)?(?:(?:여유 *+자금|여윳돈|비상금) *+)?" +
        "$WON *+(?:은|을)? *+남기고 *+,? *+최대 *+$WON *+까지 *+추가 *+저축" +
        "(?:을? *+제안)? *+해 *+(?:줘|주세요)[.!]?",
)

/** 문장 전체가 두 조건을 지정한 요청일 때만 남길 돈과 월 한도를 반환한다. */
internal fun savingsWatchDraft(question: String): Pair<Long, Long>? {
    val fields = watchSentence.matchEntire(question)?.groupValues ?: return null
    fun amount(at: Int): Long? {
        val value = fields[at].replace(",", "").toLongOrNull() ?: return null
        val unit = if (fields[at + 1].isEmpty()) 1L else 10_000L
        if (value == 0L && unit != 1L || value > SavingsRule.MAX_AMOUNT / unit) return null
        return value * unit
    }
    val reserve = amount(1) ?: return null
    val limit = amount(3)?.takeIf { it > 0L } ?: return null
    return reserve to limit
}
