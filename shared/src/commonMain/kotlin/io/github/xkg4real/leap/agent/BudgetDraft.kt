package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.concept.FORECAST_MAX
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.json.JsonObject

enum class BudgetView(val label: String, internal val fields: Set<String>) {
    FORECAST("예측 조건 검토", setOf("income", "living", "price", "extra")),
    PURCHASE("구매 조건 검토", setOf("cash", "living", "price", "extra", "reserve")),
    WATCH("저축 조건 검토", setOf("limit", "living", "reserve")),
}

/** 대화에서 검토할 값만 전달한다. 저장·이체·자동 점검 동의는 담지 않는다. */
class BudgetDraft internal constructor(
    val views: List<BudgetView>, private val values: Map<String, Long>, val months: Int?,
) {
    val income get() = values["income"]
    val living get() = values["living"]
    val price get() = values["price"]
    val extra get() = values["extra"]
    val cash get() = values["cash"]
    val reserve get() = values["reserve"]
    val limit get() = values["limit"]
    val summary get() = listOfNotNull(
        months?.let { "예측 기간 ${it}개월" }, income?.let { "월 입금 " + won(it) },
        cash?.let { "현재 잔액 " + won(it) }, living?.let { "월 생활비 " + won(it) },
        price?.let { "일회성 구매 " + won(it) }, extra?.let { "매월 추가 지출 " + won(it) },
        limit?.let { "월 저축 상한 " + won(it) }, reserve?.let { "남길 돈 " + won(it) },
    ).joinToString("\n")
}

private val krw = Regex("""(?<![\d,.\-−+~])([1-9]\d{0,2}(?:,\d{3}){1,3}|0|[1-9]\d{0,11}) *(만 *)?원""")
private val period = Regex("""(?<!\d)(?:(3|6|12) *개월|반년|1 *년|여섯 *달|세 *달|열두 *달)""")
// "예측 초안에 가전 구매 20만 원"의 구매는 입력값이다. 별도 화면이나 화면 목록을 지정했는지 본다.
private const val VIEW_LINK = """(?:과|와|랑|및|하고|그리고|[,·/])"""
private const val OTHER_VIEW = """(?:예측|시뮬레이션|저축(?:\s*(?:자동\s*)?점검)?)"""
private val requestedPurchase = Regex(
    """구매(?:도|를|만)?\s*(?:가능|시점|점검|검토|판단|조건|비교|초안|화면|입력|준비)""" +
        """|구매\s*$VIEW_LINK\s*(?:(?:3|6|12)\s*개월\s*)?$OTHER_VIEW""" +
        """|$OTHER_VIEW\s*$VIEW_LINK\s*구매(?=\s*(?:$|[.!?]|를|는|만|도|둘|모두|준비))""",
)
private val unclear = Regex("""말고|아니|취소|마세요|하지 *마|빼고|제외|중단|멈추|보류|경우|이라면|쉬어|우선|먼저|늘면|넘으면|넘을|초과|이상일|병원비|의료비|말아|(?:^|\s)안 *해|이체|송금|달러|유로|엔화|[~−±$%]|[-+]\s*\d""")
private val refusesDraft = Regex(
    """(?:만들|생성하|작성하|준비하|정리하|보내|열|띄우|입력하|채우|제안하|초안\s*하)\s*지\s*(?:마|말|않)""" +
        """|(?:^|\s)안\s*(?:만들|준비|작성|생성|보내|열|채워|해)|(?:초안|입력\s*화면)(?:은|을)?\s*(?:취소|필요\s*없)""",
)

/** 질문만 보내는 데 동의해도 초안을 거부한 문장은 기기에서 끝낸다. */
fun declinesBudgetDraft(question: String): Boolean =
    listOf("예측", "시뮬레이션", "구매", "저축").any { it in question } &&
        listOf("초안", "입력 화면", "입력화면", "조건").any { it in question } && refusesDraft.containsMatchIn(question)

private fun MatchResult.wonValue() = groupValues[1].replace(",", "").toLong() *
    (if (groupValues[2].isBlank()) 1L else 10_000L)

private class Role(term: String) {
    val mentioned = Regex(term)
    val before = Regex("""(?:$term)(?:\s*(?:은|는|을|를|이|가|에|도|으로|로|:|=))?(?:\s*(?:월|매달|매월|최대|최소))?\s*$""")
    val after = Regex("""^(?:\s*(?:은|는|을|를|이|가|:|=))?(?:\s*(?:월|매달|매월|최대|최소))?\s*(?:$term)""")
}

private val roles = mapOf(
    "income" to "월급|수입|소득|월 *입금(?: *합계)?|들어오는 *돈",
    "living" to "생활비|먹고 *쓰는 *돈",
    "cash" to "잔액|보유 *현금|수중에",
    "price" to "구매(?: *금액|가)?|가격|제품값|물건값|일시불",
    "extra" to "추가 *지출|매달 *추가|매월 *추가",
    "limit" to "저축 *(?:상한|한도)|월 *한도",
    "reserve" to "남길 *돈|남겨 *둘 *돈|예비비|유보금",
).mapValues { (_, term) -> Role(term) }

private fun labelledAmounts(question: String): List<Pair<String, String>> = buildList {
    var start = 0
    for (match in krw.findAll(question)) {
        // "생활비 80만 원 구매 20만 원"과 "80만 원은 생활비 20만 원은 구매"를 모두 허용한다.
        val before = question.substring(start, match.range.first)
        start = match.range.last + 1
        val prefix = roles.entries.firstOrNull { it.value.before.containsMatchIn(before) }
        val after = question.substring(start)
        val field = prefix?.key ?: roles.entries.firstNotNullOfOrNull { (field, role) ->
            role.after.find(after)?.let {
                start += it.value.length // 뒤에 붙은 용도를 다음 금액의 앞말로 다시 읽지 않는다.
                field
            }
        } ?: continue
        add(field to match.value)
    }
}

private fun requestedViews(question: String) = listOfNotNull(
    BudgetView.FORECAST.takeIf { "예측" in question || "시뮬레이션" in question },
    BudgetView.PURCHASE.takeIf { "구매" in question && (requestedPurchase.containsMatchIn(question) ||
        "예측" !in question && "시뮬레이션" !in question && "저축" !in question) },
    BudgetView.WATCH.takeIf { "저축" in question },
)

private fun terms(question: String) = period.findAll(question).map {
    when (val word = it.value.replace(" ", "")) {
        "세달" -> 3
        "반년", "여섯달" -> 6
        "1년", "열두달" -> 12
        else -> word.removeSuffix("개월").toInt()
    }
}.distinct().toList()

private val draftRequest = Regex("""초안|입력\s*화면|조건.{0,12}(?:준비|정리|채워|열어)|(?:예측|구매|저축)\s*화면""")
private val otherAction = Regex("""저장|기록|지워|삭제|수정|바꿔|바꾸|변경|예약|실행|해지|결제|구매\s*해|사\s*줘|보내\s*줘|활성화|켜\s*줘|등록|신청|시작""")
private val otherTerm = Regex("""(?:한|두|네|다섯|일곱|여덟|아홉|열|몇|여러)\s*(?:달|개월|년)|분기|주간|년간|내년|작년|내일|어제|지난\s*달|이번\s*달부터""")

/** 조건을 말한 것과 조건을 넣을 화면을 요청한 것을 구분한다. */
internal fun asksForBudgetDraft(question: String) =
    draftRequest.containsMatchIn(question) && requestedViews(question).isNotEmpty()

/** 기기에서 직접 읽을 때도 원문 검증을 모두 거친다. 용도가 없는 금액은 추정하지 않는다. */
internal fun localBudgetDraft(question: String): BudgetDraft? {
    if (otherAction.containsMatchIn(question) || otherTerm.containsMatchIn(period.replace(question, " "))) return null
    val amounts = labelledAmounts(question)
    // ‘생활비 95만 원과 월급으로’처럼 금액이 빠진 조건을 버린 채 나머지만 넘기지 않는다.
    if (roles.any { (field, role) -> role.mentioned.containsMatchIn(question) && amounts.none { it.first == field } }) return null
    return try {
        validateBudget(question, requestedViews(question), terms(question).singleOrNull(), amounts)
    } catch (_: IllegalArgumentException) {
        null
    }
}

private const val retry = "이번 질문에 있는 금액을 원 단위로 빠짐없이 하나씩 정리해 주세요. 모호하면 사용자에게 다시 물어보세요."

/** 매번 마지막 사용자 문장에 있는 금액과 기간을 대조한다. 모델이 만든 숫자는 쓰지 않는다. */
internal fun readBudget(question: String, input: JsonObject): BudgetDraft {
    require(input.keys == setOf("views", "amounts", "months")) { retry }
    val views = input.list("views").strings().map { BudgetView.valueOf(it.uppercase()) }
    val months = when (val raw = input.string("months")) {
        "unset" -> null
        "3", "6", "12" -> raw.toInt()
        else -> throw IllegalArgumentException("예측 기간을 확인해 주세요.")
    }
    val amounts = input.list("amounts").objects().map { item ->
        require(item.keys == setOf("field", "source")) { retry }
        item.string("field") to item.string("source")
    }
    return validateBudget(question, views, months, amounts)
}

private fun validateBudget(question: String, views: List<BudgetView>, months: Int?, amounts: List<Pair<String, String>>): BudgetDraft {
    require(!unclear.containsMatchIn(question) && !refusesDraft.containsMatchIn(question)) { retry }
    require(views.isNotEmpty() && views.distinct() == views) { retry }
    require(views.toSet() == requestedViews(question).toSet()) { "사용자가 요청한 화면만 하나의 초안에 모두 담아 주세요." }
    require(terms(question) == listOfNotNull(months) && (months == null || BudgetView.FORECAST in views)) { "예측 기간은 3·6·12개월 중 질문에 나온 한 가지만 쓰세요." }
    val mentioned = krw.findAll(question).map { it.wonValue() }.sorted().toList()
    require(period.replace(krw.replace(question, " "), " ").none { it.isDigit() }) { retry }
    val values = mutableMapOf<String, Long>()
    for ((field, source) in amounts) {
        require(field !in values && views.any { field in it.fields }) { retry }
        val value = requireNotNull(krw.matchEntire(source.trim())) { retry }.wonValue()
        val watch = BudgetView.WATCH in views && field in BudgetView.WATCH.fields
        require(value in 0L..(if (watch) SavingsRule.MAX_AMOUNT else FORECAST_MAX)) { retry }
        values[field] = value
    }
    require(values.values.sorted() == mentioned && views.all { view -> view.fields.any { it in values } }) { retry }
    require(BudgetView.WATCH !in views || (values["limit"] ?: 0L) > 0) { "저축 상한을 물어보세요." }
    require(BudgetView.PURCHASE !in views || (values["price"] ?: 0L) > 0) { "구매 금액을 물어보세요." }
    val used = mutableSetOf<String>()
    for ((field, source) in labelledAmounts(question)) {
        require(used.add(field) && values[field] == requireNotNull(krw.matchEntire(source)).wonValue()) { retry }
    }
    return BudgetDraft(views, values, months)
}
