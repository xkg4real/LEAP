package io.github.xkg4real.leap.assistant.ui

/** 빈 값은 사용자가 지정하지 않은 항목이다. 원장이나 설정을 직접 바꾸지 않는다. */
data class FlexibleWatchDraft(
    val reserve: Long? = null, val limit: Long? = null, val living: Long? = null,
    val first: String? = null, val second: String? = null,
)

private const val MONTH = "(?:매달|매월|월마다|한 *+달에|월(?:에)?(?= *+(?:[0-9]|저축|최대|생활비|여유|잔액)))"
private const val PLEASE = "(?: *+(?:줘|주세요))?"
private const val SET = "(?:하고|해$PLEASE|하세요)"
private const val SAVE = "(?:추가 *+)?저축(?:은|을)?"
private const val CEILING = "(?:최대 *+$WON(?: *+까지만?)?|$WON *+까지만?)"
private const val NAME = "([가-힣A-Za-z]{1,24}?(?: [가-힣A-Za-z]{1,18}?)?)"
private val period = Regex(MONTH)
private val separators = Regex("(?:[ ,.!\\n]+(?:그리고 +)?|그리고 +)")
private val keep = Regex(
    "(?:(?:여유 *+자금|여윳돈|잔액)(?:은|을)? *+)?$WON *+(?:은|을|만)? *+" +
        "(?:남기고|남겨 *+(?:두고|둬$PLEASE|두세요|주세요|줘)?)",
)
private val livingFloor = Regex("생활비(?:는|를|로)? *+(?:최소 *+)?$WON *+(?:은|을)? *+(?:확보|보장)$SET")
private val limitBeforeSaving = Regex("$CEILING *+$SAVE *+(?:제안 *+)?$SET")
private val savingBeforeLimit = Regex("$SAVE *+($MONTH)? *+$CEILING(?: *+(?:제안 *+)?$SET)?")
private val namedLimit = Regex("(?:추가 *+)?저축 *+한도(?:는|를)? *+($MONTH)? *+$WON(?: *+으로 *+설정$SET)?")
private val ordering = Regex("$NAME *+보다 *+$NAME(?:을|를)? *+(?:먼저|우선)(?: *+$SET)?")
private val clauses = listOf(livingFloor, keep, namedLimit, savingBeforeLimit, limitBeforeSaving, ordering)
private val ending = Regex("[.!]?")
private val unsafeName = Regex(
    "안(?: |$)|않|아니|못|마(?:라|세요|요|$)|말고|말아|싫|취소|중단|보류|그만|대신|제외|빼고|없|만약|면|경우|때|후에|전에|" +
        "이상|이하|초과|미만|넘|또는|혹은|거나|그리고|달러|유로|엔화|위안|송금|이체|결제|저축|할부|다음|이번|내일|어제|보다|원짜리|" +
        "(?i:usd|eur|jpy|gbp|cny)|매월|매달|매주|매년|정기|대출|할인|무이자|조건|나눠|나누|보너스|아직|하지|안돼|절대",
)
private fun String.validLabel() = length in 1..24 && !unsafeName.containsMatchIn(this)

/** 어순은 바꿔도 각 절을 처음부터 끝까지 읽는다. 불명확한 조건 하나라도 남으면 전체 초안을 거절한다. */
internal fun flexibleWatchDraft(question: String): FlexibleWatchDraft? {
    if (question.length !in 1..300 || "저축" !in question) return null
    var monthly = false
    var at = 0
    var draft = FlexibleWatchDraft()
    while (at < question.length) {
        val whenDue = period.matchAt(question, at)
        if (whenDue != null) {
            monthly = true
            at = whenDue.range.last + 1
            while (question.getOrNull(at) == ' ') at++
        }
        val (clause, match) = clauses.firstNotNullOfOrNull { pattern ->
            pattern.matchAt(question, at)?.let { pattern to it }
        } ?: return null
        val fields = match.groupValues
        when (clause) {
            livingFloor -> {
                if (draft.living != null) return null
                draft = draft.copy(living = fields.readWon(1) ?: return null)
            }
            keep -> {
                if (draft.reserve != null) return null
                draft = draft.copy(reserve = fields.readWon(1) ?: return null)
            }
            ordering -> {
                val second = fields[1]
                val first = fields[2]
                if (draft.first != null || first == second || !first.validLabel() || !second.validLabel()) return null
                draft = draft.copy(first = first, second = second)
            }
            else -> {
                if (draft.limit != null) return null
                val after = clause != limitBeforeSaving
                if (after && fields[1].isNotEmpty()) monthly = true
                val start = if (after) 2 else 1
                val amount = fields.readWon(if (fields[start].isEmpty()) start + 2 else start) ?: return null
                if (amount == 0L) return null
                draft = draft.copy(limit = amount)
            }
        }
        at = match.range.last + 1
        if (ending.matches(question.substring(at))) {
            if (match.value.endsWith("고")) return null
            break
        }
        val join = separators.matchAt(question, at)
        if (join == null && !match.value.endsWith("고")) return null
        if (join != null) at = join.range.last + 1
        if (at == question.length) return null
    }
    return draft.takeIf { monthly && it.limit != null }
}

private const val TIMING = "(?:(?:지금|오늘) *+)?"
private const val BUY = "(?:사도|구매해도|구입해도|결제해도|써도) *+(?:돼요?|되나요|될까요?|괜찮(?:아요?|을까요?))[?.!]?"
private val priceFirst = Regex("$TIMING$WON(?: *+(?:짜리|으로|에|을))? *+(?:$NAME(?:을|를)? *+)?$TIMING$BUY")
private val itemFirst = Regex("$TIMING$NAME(?:을|를)? *+$TIMING$WON(?: *+(?:으로|에))? *+$TIMING$BUY")

/** 질문에서 가격 하나만 넘긴다. 상품명과 원문은 입력 화면에 보관하지 않는다. */
internal fun purchaseDraft(question: String): Long? {
    if (question.length !in 1..150) return null
    priceFirst.matchEntire(question)?.groupValues?.let {
        if (it[3].isNotBlank() && !it[3].validLabel()) return null
        return it.readWon(1)?.takeIf { price -> price > 0L }
    }
    val fields = itemFirst.matchEntire(question)?.groupValues ?: return null
    if (!fields[1].validLabel()) return null
    return fields.readWon(2)?.takeIf { it > 0L }
}

internal enum class DraftProblem { WATCH, PURCHASE }

private val purchaseIntent = Regex("사도|사면|구매해도|구입해도|결제해도|써도")
private val watchIntent = Regex("남기|남겨|생활비.*확보|보다.*(?:먼저|우선)|저축.*(?:쉬어|중단|하지|해 *+(?:줘|주세요|둬|놔)|설정)|까지.*저축")

/** 해석에 실패한 위임은 연결된 비서에게 자동으로 넘기지 않고 기기 안에서 다시 묻는다. */
internal fun draftProblem(question: String): DraftProblem? = when {
    purchaseIntent.containsMatchIn(question) &&
        (question.any { it.isDigit() } || "원" in question) -> DraftProblem.PURCHASE
    "저축" in question && (watchIntent.containsMatchIn(question) ||
        question.any { it.isDigit() } && ("한도" in question || "까지" in question)) ->
        DraftProblem.WATCH
    else -> null
}
