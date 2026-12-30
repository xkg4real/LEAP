package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.automation.payeeMark
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.MAX_NAME
import io.github.xkg4real.leap.concept.MAX_PRICE
import io.github.xkg4real.leap.concept.cycleName
import io.github.xkg4real.leap.concept.expenseMark
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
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

/** 목록에서 고르지만 직접 적은 고정비로 저장하는 이름. */
val HOUSING = listOf("월세", "관리비")
/** 구독이라고 부르지 않는 지출. */
private val BILLS = setOf(PayeeCategory.TELECOM, PayeeCategory.UTILITY, PayeeCategory.INSURANCE, PayeeCategory.FINANCE)

/** 무엇을 내는지 고르는 타일. 월세와 관리비([housing])는 직접 입력이라 고르면 이름과 고정비까지 채운다. [note]는 이미 적은 항목이라는 말이다. */
class ServiceTile(val service: String, val name: String, val mark: String, val note: String?, val housing: Boolean)
/** [excluded]는 합계에서 뺀 항목이다. 타일보다 먼저 놓고, 고르면 그 항목을 연다. */
class ServiceSection(val title: String, val excluded: List<Expense>, val tiles: List<ServiceTile>)
/** [typed]는 앞뒤 띄어쓰기를 뺀 찾는 글자다. 직접 입력을 고르면 이름에 채운다. */
class ServiceList(val typed: String, val sections: List<ServiceSection>) {
    val none get() = sections.isEmpty()
    /** 직접 적는 줄의 이름. */
    val custom get() = if (none) "‘$typed’ 직접 입력" else "직접 입력"
}

fun serviceList(query: String, expenses: List<Expense>, month: YearMonth): ServiceList {
    val typed = query.trim()
    val found = searchExpenseOptions(typed)
    return ServiceList(typed, listOf(false, true).mapNotNull { fixed ->
        val mine = found.filter { it.fixed == fixed }.associateWith { item -> expenses.filter { it.service == item.service } }
        val housing = if (fixed) HOUSING.filter { typed in it } else emptyList()
        if (mine.isEmpty() && housing.isEmpty()) return@mapNotNull null
        ServiceSection(if (fixed) "고정비" else "구독", mine.values.flatten().filterNot { it.activeIn(month) },
            // 빼 둔 것만 있는 서비스는 새로 적지 않고 그 항목을 되살리게 한다.
            mine.filterValues { all -> all.isEmpty() || all.any { it.activeIn(month) } }.map { (item, all) ->
                val count = all.count { it.activeIn(month) }
                ServiceTile(item.service, item.name, item.mark, if (count > 0) "${count}개 등록됨" else null, false)
            } + housing.map { name -> ServiceTile(CUSTOM_SERVICE, name, expenseMark(name), "등록됨".takeIf { expenses.any { it.title == name } }, true) })
    })
}

/**
 * 정기지출 입력 화면의 판단. 두 앱이 같은 규칙과 문구를 쓴다. 적은 글자는 고치지 않고 문제만 알려 준다.
 *
 * [next]는 고른 결제일이고 [shown]은 화면을 열 때 [shownDate]로 보여 준 값이다. 둘이 같으면 처음 적은 결제일을 그대로 둔다.
 * 그래야 31일 결제를 30일까지 있는 달에 열어 저장해도 30일로 바뀌지 않는다.
 * [trialDate]는 무료 체험을 켠 동안 고른 첫 결제일이다. 체험을 끄면 [next]가 그대로 남아 있게 따로 받는다. 고르기 전에는 [next]를 보여 준다.
 */
class ExpenseInput(
    private val service: String, name: String, private val label: String, private val fixed: Boolean,
    private val currency: Currency, amountText: String, dayText: String,
    private val every: Int, included: Boolean, private val trial: Boolean, next: Long?, shown: Long?,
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
    /** 목록에서 고른 월세나 관리비. */
    val housing = name.takeIf { custom && fixed && it in HOUSING }
    /** 이름이 월세나 보험료처럼 읽히면 고정비를 먼저 골라 둔다. 합계와 해지 안내가 이 답에 따라 달라진다. */
    val seemsBill get() = payeeCategory(title) in BILLS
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

    /**
     * 차례로 물을 것. 고른 답에 따라 다음 질문이 달라진다. [picks]는 무엇을 내는지부터 묻는지,
     * [alarms]는 알림을 줄 수 있는 때인지(예시가 아니고 저장하면 합계에 드는 일정)다. [remind]는 이 항목의 알림, [reminders]는 전체 알림이다.
     */
    fun questions(picks: Boolean, alarms: Boolean, remind: Boolean, reminders: Boolean): List<FormQuestion> = buildList {
        val won = currency == Currency.KRW
        val trials = !bill && !bundled
        val alarm = alarms && !bundled
        if (picks) add(FormQuestion("service", "무엇을 내고 있나요?", "항목", if (custom) housing ?: "직접 입력" else title.ifEmpty { null }, mark,
            ready = service.isNotEmpty()))
        if (custom) {
            add(FormQuestion("name", "이름이 무엇인가요?", "이름", title.ifEmpty { null }, ready = title.isNotEmpty() && nameProblem == null,
                action = STEP_NEXT, typing = true, problem = nameProblem, hint = "명세서에서 알아볼 수 있는 이름으로 적어 주세요.", placeholder = "동네 헬스장"))
            add(FormQuestion("sort", "구독인가요, 고정비인가요?", "구분", if (fixed) "고정비" else "구독"))
        }
        if (!bundled) add(FormQuestion("amount", "얼마를 내나요?", if (every == 1) "금액" else "한 번에 내는 금액", amount?.let(currency::format),
            ready = amount != null, action = STEP_NEXT, typing = true, problem = amountProblem, reading = if (won) amountReading(amount) else null,
            hint = if (won) "한 번 결제할 때 나가는 금액을 적어 주세요." else "환율을 조회하지 않아요. 원화 합계와 나란히 표시해요."))
        add(FormQuestion("cycle", "얼마나 자주 내나요?", "결제 주기", if (bundled) "따로 내지 않음" else cycleName(every), hint = "결제되는 달에만 합계에 넣어요."))
        if (dated) add(FormQuestion("date", if (onTrial) "처음 결제되는 날이 언제인가요?" else "결제일이 언제인가요?", if (onTrial) "첫 결제일" else "결제일",
            date?.let(::fullDate), ready = day != null && dateProblem == null, problem = dateProblem,
            hint = if (onTrial) "가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요." else "지난 결제일이나 다음 결제일을 고르세요."))
        else if (!bundled) add(FormQuestion("day", "매월 며칠에 나가나요?", "결제일", day?.let { "${it}일" }, ready = day != null))
        if (!custom) add(FormQuestion("label", "어느 계정의 결제인가요?", "계정 이름", tag.ifEmpty { null }, ready = labelProblem == null,
            // 이름 없는 계정이 이미 있으면 이번에는 이름이 있어야 구별된다.
            skips = others.none { it.service == service && it.label.isEmpty() },
            action = STEP_NEXT, typing = true, problem = labelProblem.takeIf { label.isNotEmpty() },
            hint = labelProblem ?: "같은 서비스를 여러 계정으로 쓸 때 구별하는 이름이에요.", placeholder = "부모님 계정", asked = sameService))
        if (trials || alarm) add(FormQuestion("extras", if (!alarm) "무료 체험 중인가요?" else if (!trials) "결제일에 알려드릴까요?" else "더 챙길 게 있나요?",
            skips = !trial && !remind, action = STEP_NEXT.takeIf { trial || remind }, listed = false))
        if (trials) add(switchRow("trial", "무료 체험 중", "체험이 끝날 때까지 합계에 넣지 않고, 결제되기 전에 알려드려요."))
        if (alarm) add(switchRow("alarm", if (dated) "결제 전 알림" else "매월 결제일 알림", if (remind && !reminders) ALARMS_OFF else reminderNote))
    }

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

const val ALARMS_OFF = "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
