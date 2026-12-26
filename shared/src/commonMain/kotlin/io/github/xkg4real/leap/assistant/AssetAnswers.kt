package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.date.LocalDate

/** What the user says a balance is. The order is the order of the chart and the list. */
enum class AssetKind(val label: String) {
    DEPOSIT("예금"), SAVINGS("적금"), CMA("CMA"), INVEST("투자"), CASH("입출금·현금"), OTHER("기타"), LOAN("대출");

    val debt get() = this == LOAN
    /** Products with an end date worth a reminder. */
    val matures get() = this == DEPOSIT || this == SAVINGS || this == LOAN
}

/** A balance the user typed in. The app never reads one from a bank. */
data class AssetBalance(
    val name: String,
    val kind: AssetKind,
    val amount: Long,
    /** Epoch day the user last entered or confirmed [amount]. */
    val checkedDay: Long,
    /** The amount at the end of last month. Null if it was not recorded yet. */
    val before: Long? = null,
    val maturity: Long? = null,
)

const val ASSET_QUESTION = "내 자산 얼마야?"
internal const val ASSET_CHANGE_QUESTION = "지난달보다 자산 늘었어?"
internal const val MATURITY_QUESTION = "만기 언제야?"
/** After this many days the answer says that the amount is old. */
const val STALE_DAYS = 31L

private const val HOW_MUCH = "(얼마(나)?(야|예요|인가요|죠|지)?|알려줘|알려주세요|보여줘|보여주세요)"
private const val HELD = "(얼마(나)?)?(있어|있지|있나요|모았어|모였어|남았어|남았지|남았나요|돼|되나요)"
private val total = Regex("(내|나의|우리|현재|지금|전체)*(총|순|전체)?(자산|재산)(현황|총액|합계|전체|금액)?[은는이가을를]?($HOW_MUCH|$HELD)?")
private val change = Regex("(내|나의|우리)?((이번달|지난달(보다|대비|에비해)?|저번달(보다|대비)?)(에)?)?(내|나의|우리|총|순)*(자산|재산)[은는이가]?" +
    "(이번달|지난달(보다|대비|에비해)?|저번달(보다|대비)?)?(에)?(얼마나|얼마)?(늘었어|늘었나요|줄었어|줄었나요|변했어|변화(는|알려줘|보여줘)?|바뀌었어)")
private val maturity = Regex("(다음|가장빠른)?만기(일|날짜)?[은는이가]?(언제(야|예요|인가요|지)?|알려줘|보여줘|며칠(이야|남았어)?|얼마나남았어)")
private val subjects = listOf(
    AssetKind.DEPOSIT to Regex("(내|나의)?(정기)?예금"),
    AssetKind.SAVINGS to Regex("(내|나의)?적금"),
    AssetKind.CMA to Regex("(내|나의)?cma"),
    AssetKind.INVEST to Regex("(내|나의)?(투자|주식|펀드|etf)"),
    AssetKind.CASH to Regex("(내|나의)?(입출금통장|통장|현금)"),
    AssetKind.LOAN to Regex("(내|나의)?(대출|빚|부채)"),
)
private val balance = Regex("(에|은|는|이|가|의)?(잔액|평가액|원금)[은는이가을를]?$HOW_MUCH?|(에|은|는|이|가)?(지금|현재)?$HELD")
// "적금 얼마야"와 "CMA 얼마야"는 이번 달 이체 금액을 묻는 말로 이미 답하고 있다.
private val plain = Regex("[은는이가]?$HOW_MUCH")

private val AssetBalance.signed get() = if (kind.debt) -amount else amount

/**
 * Complete questions about recorded balances. Null means the text asks something else.
 * [ownItems] are recurring charges named in the question. A bare "대출 얼마야" then means that charge.
 * [reminders] is false in an app that cannot send notifications yet.
 */
internal fun assetReply(
    text: String, assets: List<AssetBalance>, now: LocalDate, ownItems: Boolean = false, reminders: Boolean = true,
): Reply? {
    val today = now.toEpochDay()
    if (total.matches(text) && ("자산" in text || "재산" in text)) return if (assets.isEmpty()) noAssets else totalReply(assets, today)
    if (change.matches(text)) return if (assets.isEmpty()) noAssets else changeReply(assets, now)
    // 사용자가 붙인 이름이 먼저다. 이름 전체가 맞을 때만 그 항목으로 답한다.
    val named = assets.filter { item ->
        val name = IntentModel.compactQuery(item.name)
        name.length >= 2 && !PrivateInput.mayContainSecret(item.name) && text.removePrefix("내").startsWith(name) &&
            text.removePrefix("내").removePrefix(name).let { balance.matches(it) || plain.matches(it) || maturity.matches(it) }
    }.let { found -> found.filter { item -> found.none { it.name.length > item.name.length } } }
    if (named.size == 1 && !ownItems && named.single().name != named.single().kind.label) {
        val item = named.single()
        return if ("만기" in text) maturityReply(listOf(item), today, reminders, item.name)
            else Reply("${item.name} ${won(item.amount)}", listOfNotNull(
                item.kind.label + if (item.kind.debt) " 남은 금액" else "",
                item.maturity?.let { "만기 ${date(it)} · ${days(it, today)}" }, basis(listOf(item), today)).joinToString("\n"), AssistantLink.Assets)
    }
    if (maturity.matches(text)) return maturityReply(assets, today, reminders)
    for ((kind, subject) in subjects) {
        val found = subject.matchAt(text, 0) ?: continue
        val rest = text.removePrefix(found.value)
        val selected = assets.filter { it.kind == kind && it.amount > 0 }
        if (kind.matures && maturity.matches(rest)) return maturityReply(selected, today, reminders, kind.label)
        val asksBalance = balance.matches(rest)
        if (!asksBalance && (!plain.matches(rest) || kind == AssetKind.SAVINGS || kind == AssetKind.CMA)) continue
        // Without a record or an explicit balance word, let the other answers have the question.
        if (!asksBalance && (selected.isEmpty() || ownItems)) continue
        if (selected.isEmpty()) return Reply("기록한 ${kind.label} 금액이 없어요",
            "자산에 금액을 적어 두면 합계와 변화를 알려드려요. 계좌 잔액은 자동으로 읽지 않아요.", AssistantLink.Assets)
        return Reply("${kind.label} ${won(selected.sumOf { it.amount })}", lines(selected) + "\n" + basis(selected, today), AssistantLink.Assets)
    }
    return null
}

private val noAssets = Reply("기록한 자산이 없어요",
    "자산에 예금, 적금, 투자, 대출 금액을 직접 적으면 합계와 변화를 알려드려요. 계좌 잔액은 자동으로 읽지 않아요.", AssistantLink.Assets)

private fun lines(items: List<AssetBalance>) = items.sortedByDescending { it.amount }.let { sorted ->
    sorted.take(5).joinToString("\n") { "${it.name} · ${won(it.amount)}" } + if (sorted.size > 5) "\n외 ${sorted.size - 5}개" else ""
}

/** Every answer says where the numbers come from and how old they are. */
private fun basis(items: List<AssetBalance>, today: Long): String {
    val oldest = items.filter { it.amount > 0 }.minOfOrNull { it.checkedDay } ?: today
    return "직접 적은 금액이에요. " + if (today - oldest >= STALE_DAYS) "${date(oldest)}에 확인한 금액이 있으니 금융사 앱에서 다시 확인해 주세요."
        else "실제 잔액과 평가액은 금융사 앱에서 확인해 주세요."
}

private fun totalReply(assets: List<AssetBalance>, today: Long): Reply {
    val owned = assets.filterNot { it.kind.debt }.sumOf { it.amount }
    val owed = assets.filter { it.kind.debt }.sumOf { it.amount }
    val kinds = AssetKind.entries.filterNot { it.debt }.mapNotNull { kind ->
        assets.filter { it.kind == kind }.sumOf { it.amount }.takeIf { it > 0 }?.let { "${kind.label} · ${won(it)}" }
    }
    val heading = if (owed > 0) "순자산 ${won(owned - owed)}" else "자산 합계 ${won(owned)}"
    val detail = kinds + (if (owed > 0) listOf("자산 ${won(owned)}에서 대출 ${won(owed)}을 뺐어요.") else emptyList()) + basis(assets, today)
    return Reply(heading, detail.joinToString("\n"), AssistantLink.Assets)
}

private fun changeReply(assets: List<AssetBalance>, now: LocalDate): Reply {
    val last = "${now.minusMonths(1).monthValue}월"
    val (known, added) = assets.partition { it.before != null }
    if (known.isEmpty()) return Reply("아직 견줄 기록이 없어요",
        "$last 말에 적어 둔 금액이 없어요. 매달 한 번씩 금액을 확인하면 변화를 알려드려요.", AssistantLink.Assets)
    val delta = known.sumOf { it.signed - (if (it.kind.debt) -it.before!! else it.before!!) }
    val moved = known.map { it to (it.amount - it.before!!) }.filter { it.second != 0L }.sortedByDescending { kotlin.math.abs(it.second) }
    val what = if (assets.any { it.kind.debt }) "순자산" else "자산"
    val heading = when {
        delta > 0 -> "$last 말보다 ${what}이 ${won(delta)} 늘었어요"
        delta < 0 -> "$last 말보다 ${what}이 ${won(-delta)} 줄었어요"
        else -> "$last 말과 ${what}이 같아요"
    }
    val lines = moved.take(4).map { (item, change) -> "${item.name} · ${if (change > 0) "+" else "−"}${won(kotlin.math.abs(change))}" } +
        (if (added.isEmpty()) emptyList() else listOf("이번 달에 처음 적은 ${added.size}개는 비교에서 뺐어요.")) + basis(assets, now.toEpochDay())
    return Reply(heading, lines.joinToString("\n"), AssistantLink.Assets)
}

private fun days(day: Long, today: Long) = when (val left = day - today) {
    0L -> "오늘"
    in 1..Long.MAX_VALUE -> "${left}일 남음"
    else -> "${-left}일 지남"
}

private fun maturityReply(items: List<AssetBalance>, today: Long, reminders: Boolean, name: String = ""): Reply {
    val dated = items.filter { it.maturity != null && it.amount > 0 }.sortedBy { it.maturity }
    val what = if (name.isEmpty()) "" else "$name "
    if (dated.isEmpty()) return Reply("기록한 ${what}만기일이 없어요",
        "${if (reminders) "자산 공간에서 예금이나" else "예금이나"} 적금에 만기일을 적으면 ${if (reminders) "일주일 전과 당일에 알려드릴 수 있어요." else "며칠 남았는지 알려드려요."}", AssistantLink.Assets)
    val next = dated.firstOrNull { it.maturity!! >= today } ?: dated.last()
    val heading = "${next.name} 만기 ${date(next.maturity!!)}"
    val rows = (listOf(next) + (dated - next)).take(5).map { "${it.name} · ${date(it.maturity!!)} · ${days(it.maturity, today)}" }
    return Reply(heading, (rows + "직접 적은 날짜예요. 받을 금액과 자동 연장 여부는 금융사에서 확인해 주세요.").joinToString("\n"), AssistantLink.Assets)
}
