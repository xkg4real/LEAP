package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.payeeMark
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.MAX_NAME
import io.github.xkg4real.leap.concept.MAX_PRICE
import io.github.xkg4real.leap.concept.cycleName
import io.github.xkg4real.leap.concept.expenseMark
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.newId
import io.github.xkg4real.leap.followup.subscriptionServices

data class ExpenseOption(val service: String, val name: String, val fixed: Boolean = false) {
    val mark get() = payeeMark(name)
}

/** 직접 적지 않고 고를 수 있는 정기지출. */
val expenseOptions = subscriptionServices.map { ExpenseOption(it.id, it.name) } + listOf(
    ExpenseOption("mobile", "통신비", fixed = true),
    ExpenseOption("power", "전기요금", fixed = true),
    ExpenseOption("insurance", "보험료", fixed = true),
)

fun searchExpenseOptions(query: String): List<ExpenseOption> {
    val typed = query.trim()
    return expenseOptions.filter { item ->
        item.name.contains(typed, ignoreCase = true) ||
            subscriptionServices.find { it.id == item.service }?.aliases?.any { it.contains(typed, ignoreCase = true) } == true
    }
}

/**
 * 정기지출 입력 화면의 판단. 두 앱이 같은 규칙과 문구를 쓴다. 적은 글자는 고치지 않고 문제만 알려 준다.
 *
 * [next]는 고른 결제일이고 [shown]은 화면을 열 때 [shownDate]로 보여 준 값이다. 둘이 같으면 처음 적은 결제일을 그대로 둔다.
 * 그래야 31일 결제를 30일까지 있는 달에 열어 저장해도 30일로 바뀌지 않는다.
 * [trialDate]는 무료 체험을 켠 동안 고른 첫 결제일이다. 체험을 끄면 [next]가 그대로 남아 있게 따로 받는다. 고르기 전에는 [next]를 보여 준다.
 */
class ExpenseInput(
    private val service: String, name: String, label: String, fixed: Boolean,
    private val currency: Currency, amountText: String, dayText: String,
    private val every: Int, included: Boolean, trial: Boolean, next: Long?, shown: Long?,
    private val existing: Expense?, private val expenses: List<Expense>, today: Long, trialDate: Long? = null,
) {
    val custom = service == CUSTOM_SERVICE
    private val option = expenseOptions.find { it.service == service }
    private val others = expenses.filterNot { it.id == existing?.id }
    /** 같은 서비스를 이미 등록했다. 다른 계정이라면 구분할 이름이 필요하다. */
    val sameService = !custom && others.any { it.service == service }
    val title = (if (custom) name.trim() else option?.name ?: existing?.name).orEmpty()
    /** 이름 앞에 보여 줄 그림. 항목을 고르기 전에는 아이콘을 쓴다. */
    val mark = if (service.isEmpty()) "receipt" else expenseMark(title, existing?.merchant.orEmpty())
    private val tag = label.trim()
    val fullTitle = if (tag.isEmpty()) title else "$title · $tag"
    val nameProblem = when {
        !custom || name.isEmpty() -> null
        !Expense.validName(title, MAX_NAME) -> "${MAX_NAME}자 이내로 입력해 주세요. 계좌나 카드번호는 적지 마세요."
        others.any { it.title == fullTitle } -> "같은 이름의 정기지출이 있어요."
        else -> null
    }
    val labelProblem = when {
        tag.isNotEmpty() && !Expense.validName(tag, 12) -> "12자 이내로 입력해 주세요. 계좌나 카드번호는 적지 마세요."
        !custom && title.isNotEmpty() && others.any { it.title == fullTitle } ->
            if (tag.isEmpty()) "이미 등록한 서비스예요. 구분할 이름을 붙여 주세요." else "같은 이름의 정기지출이 있어요."
        else -> null
    }

    /** 고정비인지. 목록에 있는 항목은 분류가 정해져 있다. */
    val bill = if (custom) fixed else option?.fixed ?: fixed
    val bundled = included && !bill
    val onTrial = trial && !bill && !bundled
    /** 매달 같은 날이 아니라 날짜를 골라야 하는 결제. */
    val dated = !bundled && (every > 1 || onTrial)
    /** 날짜 칸에 보여 줄 날. */
    val date = if (onTrial) trialDate ?: next else next
    // 체험을 새로 켰으면 예전 첫 결제일이 아니라 고른 날이 첫 결제일이다.
    private val first = if (!dated) null else if (!onTrial && next == shown && every == existing?.every) existing.first else date
    private val amount = if (bundled) 0L else currency.parse(amountText)?.takeIf { it in 1..MAX_PRICE }
    val day = when {
        bundled -> 1
        dated -> first?.let { LocalDate.ofEpochDay(it).dayOfMonth }
        else -> dayText.toIntOrNull()?.takeIf { it in 1..31 }
    }
    val amountProblem = when {
        amountText.isEmpty() || amount != null -> null
        currency == Currency.KRW -> "1원부터 1억 원까지 숫자로 입력해 주세요."
        // 적은 모양은 맞고 크기만 벗어났으면 자릿수를 탓하지 않는다.
        currency.parse(amountText) != null -> listOf(1L, MAX_PRICE).map { currency.format(it).removePrefix("${currency.name} ") }.let { (low, high) -> "${low}부터 ${high}까지 입력해 주세요." }
        currency.digits == 0 -> "숫자로 입력해 주세요."
        else -> "20.00처럼 소수점 둘째 자리까지 입력해 주세요."
    }
    val dayProblem = if (dated || dayText.isEmpty() || day != null) null else "1일부터 31일 사이의 날짜를 입력해 주세요."
    val dateProblem = if (onTrial && date != null && date <= today) "체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요." else null

    /** 알림 스위치 아래에 적는 말. 알리는 날은 [Expense.warnsOn]이 정한다. */
    val reminderNote = when {
        onTrial && every >= 6 -> "첫 결제 이틀 전과 결제일 오전 9시 무렵에 알려드려요. 다음 갱신부터는 일주일 전에 알려드려요."
        onTrial -> "첫 결제 이틀 전과 결제일 오전 9시 무렵에 알려드려요."
        every >= 6 -> "결제 일주일 전과 결제일 오전 9시 무렵에 알려드려요."
        else -> "결제 예정일 오전 9시 무렵에 알려드려요."
    }

    /** "매월 5일 · 13,500원"처럼 저장할 내용을 한 줄로 보여 준다. */
    val summary = if (bundled || amount == null || day == null || dateProblem != null) null else {
        val month = first?.let { LocalDate.ofEpochDay(it).monthValue }
        val rhythm = if (every == 12) "매년 ${month}월 ${day}일" else "${cycleName(every)} ${day}일"
        listOfNotNull(if (onTrial) "${month}월 ${day}일 첫 결제" else null, rhythm, currency.format(amount),
            if (every > 1) "월평균 ${currency.format((amount + every / 2) / every)}" else null).joinToString(" · ")
    }

    val ready = title.isNotEmpty() && nameProblem == null && labelProblem == null && amount != null && day != null && dateProblem == null

    /** [unique]는 새 항목의 식별자에 쓴다. 적은 내용에 문제가 있으면 null이다. */
    fun expense(unique: String, remind: Boolean, excludedFrom: YearMonth?, merchant: String, aliases: Set<String>): Expense? {
        if (!ready || amount == null || day == null) return null
        val id = existing?.id ?: expenses.newId(service, unique)
        // 말일 보정은 표시할 달에만 적용한다. 등록한 일자는 그대로 보존한다.
        return Expense(
            id, title, amount, day, fixed = bill, remind = remind && !bundled, excludedFrom = excludedFrom, service = service, label = tag,
            currency = if (bundled) Currency.KRW else currency, merchant = if (custom) merchant else "",
            every = if (bundled) 1 else every, first = first, trial = onTrial, aliases = aliases,
        )
    }

    companion object {
        /** 처음 결제일 대신 다음에 결제될 날을 보여 준다. */
        fun shownDate(item: Expense, today: Long): Long? =
            item.first?.let { item.nextCharge(LocalDate.ofEpochDay(today))?.toEpochDay() ?: it }
    }
}
