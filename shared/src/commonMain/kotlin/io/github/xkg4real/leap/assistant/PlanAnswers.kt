package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.followup.subscriptionServices

const val PLAN_QUESTION = "이번 달 저축할 수 있는 돈이 얼마야?"
const val PAY_QUESTION = "월급에서 정기지출 빼면 얼마 남아?"
const val YEAR_QUESTION = "구독료 1년이면 얼마야?"

/** Only the totals selected by the question. No bank events, names, IDs or notification text. */
private data class PayComparison(val pay: Long, val subscriptions: Long, val fixed: Long) {
    val expenses = subscriptions + fixed
    val difference = pay - expenses
    val percent = percentOf(expenses, pay)
}

/** Round only the displayed percentage, half up to one decimal. Amounts stay in whole won. */
internal fun percentOf(part: Long, whole: Long): String {
    val scaled = part * 1_000
    val tenths = scaled / whole + if (scaled % whole * 2 >= whole) 1 else 0
    return if (tenths % 10 == 0L) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
}

/** Monthly allocations only. A missing savings schedule is not evidence of a zero payment. */
data class MonthlyPlan(val salary: Long, val expenses: Long, val savings: Long?, val cma: Long?) {
    val unallocated = salary - expenses - (savings ?: 0L) - (cma ?: 0L)
}

private val allocationQuestion = Regex(
    "(이번달|이달)?(내)?((등록된|등록한)?자금계획[은을]?|" +
        "저축(할수있는돈|가능액|가능금액)[이은]?(얼마야|얼마지|얼마인가요)?|얼마나?저축할수있어)" +
        "(알려줘|보여줘|알려주세요|보여주세요)?"
)

/** Use identical inputs and duplicate handling for the chat card and user-saved snapshots. */
fun monthlyPlan(charges: List<SampleCharge>, plans: List<BankPlan>): MonthlyPlan? {
    // A notification can be linked to a plan. Count each source once, never the notification
    // itself, unrelated transfers or amounts already attributed to a goal.
    val sources = mutableSetOf<String>()
    val unique = plans.filter { it.kind in setOf(BankKind.SALARY, BankKind.SAVINGS, BankKind.CMA) }
        .distinctBy { it.id }.filter { it.eventId?.let(sources::add) ?: true }
    fun amount(kind: BankKind) = unique.filter { it.kind == kind }.sumOf { it.amount }.takeIf { it > 0 }
    val salary = amount(BankKind.SALARY) ?: return null
    val expenses = charges.distinctBy { it.id }.monthly()
    if (expenses == 0L) return null
    return MonthlyPlan(salary, expenses, amount(BankKind.SAVINGS), amount(BankKind.CMA))
}

private fun allocationReply(charges: List<SampleCharge>, plans: List<BankPlan>): Reply {
    if (plans.none { it.kind == BankKind.SALARY }) return Reply("월급 일정을 먼저 등록해 주세요",
        "매월 받을 월급을 등록하면 이번 달 자금 계획을 계산할 수 있어요.", AssistantLink.BankPlans)
    val plan = monthlyPlan(charges, plans) ?: return Reply("정기지출을 먼저 등록해 주세요",
        "구독료나 고정비를 등록하면 월급에서 남는 금액을 계산할 수 있어요." + charges.foreignNote(), AssistantLink.Monthly)
    return Reply(if (plan.unallocated < 0) "등록한 지출과 저축이 월급보다 ${won(-plan.unallocated)} 많아요" else "이번 달 월급에서 다 빼면 ${won(plan.unallocated)} 남아요",
        "월급에서 등록한 정기지출과 적금·CMA 일정을 뺐어요. 생활비·변동지출과 기타 이체는 반영하지 않아 실제 잔액이나 저축 가능액과 달라요." + charges.foreignNote(),
        AssistantLink.Monthly, plan = plan)
}

private const val SUBTRACT = "[을를]?(빼면|빼고|빼고나면|제외하면|제외하고|제하면)(얼마(나|가)?(남아|남지|남나요|남을까|야)?|남는돈[은이]?(얼마야)?)"
internal val payQuestion = Regex(
    "(이번달|이달)?(내)?(월급|급여)(에서정기지출$SUBTRACT|" +
        "대비정기지출(비율|비중|이몇퍼센트)(은|이|얼마야)?)(알려줘|알려주세요|보여줘)?"
)
// 고정비만 물으면 구독료를 섞지 않는다. 답변에 뺀 항목과 빼지 않은 항목을 함께 적는다.
private val fixedPayQuestion = Regex("(이번달|이달)?(내)?(월급|급여)에서고정비$SUBTRACT(알려줘|알려주세요|보여줘)?")
private val unusedQuestion = Regex(
    "(요즘|최근|이번달)?(내가)?(잘)?((사용|이용)하지않는|안(쓰는|보는|듣는)|쓰지않는|사용안하는|이용안하는)" +
        "구독(서비스)?[은는이가도]?(있어|있나요|있을까|뭐야|뭐가있어)?(알려줘|찾아줘|보여줘)?"
)
private val trialQuestion = Regex(
    "(내|지금|이번달)?무료(체험|이용)(중인(구독|거|것|서비스)|기간|구독)?[은는이가도을를]?" +
        "(있어|있나요|뭐야|뭐있어|뭐가있어|언제끝나(요)?|언제까지(야|예요)?|끝나는날(언제야|이언제야)?|종료일(언제야|이언제야)?)?(알려줘|보여줘|알려주세요)?"
)
private val longCycleQuestion = Regex(
    "(내|다음)?(연간|1년|일년|분기|반기)(에한번|마다|단위)?(결제|구독|갱신)(하는|되는)?(구독|거|것|일|날|날짜)?[은는이가도]?" +
        "(있어|있나요|뭐야|뭐있어|뭐가있어|언제야|언제예요|언제지)?(알려줘|보여줘|알려주세요)?"
)
private val yearQuestion = Regex(
    "(내)?((구독료|구독비)(는|가)?(1년|일년|연간|12개월)(이면|에|동안)?|연간(구독료|구독비)(는|가)?)" +
        "(합계|얼마|얼마야|얼마지|얼마인가요)?(알려줘|알려주세요|보여줘)?"
)
private val cancellationQuestion = Regex(
    "(구독(을)?)?(해지하면|취소하면|끊으면)(한달에|매달|연간|1년에|일년에|12개월에)?" +
        "(얼마(나)?(아껴|아낄수있어|아껴요|절약돼|절약할수있어|줄어|줄어들어)|절약액)(알려줘|알려주세요)?"
)

private fun fixedPayReply(pay: Long, charges: List<SampleCharge>): Reply {
    val fixed = charges.filter { it.fixed }.monthly()
    if (fixed == 0L) return Reply("고정비를 먼저 등록해 주세요",
        "통신비나 보험료 같은 고정비를 등록하면 월급과 비교할 수 있어요." + charges.foreignNote(), AssistantLink.Fixed)
    val fees = charges.filterNot { it.fixed }.monthly()
    val rest = pay - fixed
    return Reply(if (rest < 0) "고정비가 월급보다 ${won(-rest)} 많아요" else "고정비를 빼면 ${won(rest)} 남아요",
        "월급 ${won(pay)} − 고정비 ${won(fixed)}\n" +
            (if (fees > 0) "구독료 ${won(fees)}까지 빼면 ${won(rest - fees)}이에요.\n" else "") +
            "\n이번 달 등록한 예정액 기준이에요. 적금·CMA·기타 이체와 생활비는 빼지 않았어요. 실제 잔액은 은행에서 확인하세요." +
            charges.foreignNote(),
        AssistantLink.Monthly)
}

// 앱 사용 기록은 읽지 않는다. 쓰지 않는 구독을 단정하지 않고 직접 확인할 순서만 제안한다.
private fun usageReply(charges: List<SampleCharge>): Reply {
    val fees = charges.filterNot { it.fixed }.distinctBy { it.id }.bySize()
    if (fees.isEmpty()) return Reply("등록한 구독이 없어요",
        "구독을 등록하면 금액이 큰 순서로 이용 여부를 점검할 수 있어요.", AssistantLink.Subscriptions)
    val lines = fees.take(5).joinToString("\n") { "${it.title} · ${if (it.included) "다른 요금에 포함" else it.rate}" }
    val more = if (fees.size > 5) "\n외 ${fees.size - 5}건" else ""
    return Reply("실제 이용 여부는 알 수 없어요",
        "앱 사용 기록은 읽지 않아요. 금액이 큰 구독부터 최근 한 달 동안 썼는지 확인해 보세요.\n$lines$more", AssistantLink.Subscriptions)
}

private fun trialReply(charges: List<SampleCharge>): Reply {
    val trials = charges.filter { it.trial && it.next != null }.sortedBy { it.next }
    val first = trials.firstOrNull() ?: return Reply("등록한 무료 체험이 없어요",
        "정기지출 추가에서 ‘무료 체험 중’을 켜고 첫 결제일을 적으면 결제되기 전에 알려드려요.", AssistantLink.Subscriptions)
    return Reply("${first.title} 무료 체험은 ${date(first.next!!)}에 결제로 바뀌어요",
        trials.joinToString("\n") { "${it.title} · ${date(it.next!!)}부터 ${it.rate}" } +
            "\n계속 쓰지 않을 구독은 그 전에 결제처에서 해지하세요. 해지 마감 시각은 결제처마다 달라요.", AssistantLink.Subscriptions)
}

private fun longCycleReply(charges: List<SampleCharge>): Reply {
    val items = charges.filter { it.every > 1 && it.next != null }.sortedBy { it.next }
    if (items.isEmpty()) return Reply("매월이 아닌 결제가 없어요",
        "정기지출의 결제 주기에서 분기나 연간 결제를 고르면 결제되는 달에만 합계에 넣어요.", AssistantLink.Subscriptions)
    val more = if (items.size > 5) "\n외 ${items.size - 5}건" else ""
    return Reply("다음은 ${date(items.first().next!!)} ${items.first().title} ${items.first().price}이에요",
        items.take(5).joinToString("\n") { "${date(it.next!!)} · ${it.title} · ${it.rate}" } + more +
            "\n직접 등록한 일정 기준이에요. 갱신을 원하지 않으면 결제일 전에 결제처에서 확인하세요.", AssistantLink.Subscriptions)
}

// A full match is required for each calculation. Never derive a scope from a fuzzy topic match.
/** [detects]는 결제 알림을 읽는 앱인지다. 읽지 않으면 알림을 뺐다고 말하지 않는다. */
internal fun planReply(text: String, charges: List<SampleCharge>, plans: List<BankPlan>, detects: Boolean): Reply? {
    if (allocationQuestion.matches(text)) return allocationReply(charges, plans)
    if (unusedQuestion.matches(text)) return usageReply(charges)
    if (trialQuestion.matches(text)) return trialReply(charges)
    if (longCycleQuestion.matches(text)) return longCycleReply(charges)
    val fixedOnly = fixedPayQuestion.matches(text)
    if (fixedOnly || payQuestion.matches(text)) {
        val pay = plans.filter { it.kind == BankKind.SALARY }.sumOf { it.amount }
        if (pay == 0L) return Reply("월급 일정을 먼저 등록해 주세요",
            "입출금에서 매월 받을 월급을 등록하면 정기지출을 뺀 금액을 계산해요.", AssistantLink.BankPlans)
        if (charges.monthly() == 0L) return Reply("정기지출을 먼저 등록해 주세요",
            "구독료와 고정비를 등록하면 월급과 비교할 수 있어요." + charges.foreignNote(), AssistantLink.Monthly)
        if (fixedOnly) return fixedPayReply(pay, charges)
        val budget = PayComparison(pay, charges.filterNot { it.fixed }.monthly(), charges.filter { it.fixed }.monthly())
        val headline = when {
            budget.difference < 0 -> "정기지출이 월급보다 ${won(-budget.difference)} 많아요"
            budget.difference == 0L -> "월급과 정기지출 예정액이 같아요"
            else -> "정기지출을 빼면 ${won(budget.difference)} 남아요"
        }
        return Reply(headline,
            "월급 ${won(pay)} − 정기지출 ${won(budget.expenses)}\n" +
                "구독료 ${won(budget.subscriptions)} · 고정비 ${won(budget.fixed)}\n" +
                "정기지출은 월급의 ${budget.percent}%예요.\n\n" +
                "이번 달 등록한 예정액 기준이에요. 적금·CMA·기타 이체와 생활비는 빼지 않았어요. 실제 잔액은 은행에서 확인하세요." +
                charges.foreignNote(),
            AssistantLink.Monthly)
    }

    val named = charges.named(text) { yearQuestion.matches(it) }
    if (yearQuestion.matches(text) || named != null) {
        val items = (named?.charges ?: charges.filterNot { it.fixed }).filterNot { it.included }
        val fees = items.sums()
        val prefix = named?.let { "${it.name} " }.orEmpty()
        if (fees.isEmpty()) return Reply("등록한 ${prefix}구독료가 없어요",
            "구독료를 등록하면 1년 비용을 계산할 수 있어요.", AssistantLink.Subscriptions)
        val basis = if (items.all { it.every == 1 && it.billed }) "이번 달 구독료 ${fees.text()} × 12개월"
            else items.groupBy { it.every }.entries.sortedBy { it.key }.joinToString("\n") { (every, group) ->
                (if (every == 1) "매달 내는 구독료" else if (every == 12) "매년 내는 구독료" else "${every}개월마다 내는 구독료") +
                    " ${group.sums().text()} × ${12 / every}번"
            }
        val trials = items.count { it.trial }
        return Reply("${prefix}구독료가 같다면 1년에 ${items.yearly().text()}이에요",
            "$basis\n" + (if (trials > 0) "무료 체험이 끝난 뒤 내게 될 ${trials}건도 넣었어요.\n" else "") +
                (if (detects) "고정비와 미등록 결제 알림은" else "고정비는") + " 제외했어요. 실제 연간 결제액과 다를 수 있어요.",
            AssistantLink.Subscriptions)
    }

    // Restrict hypothetical cancellations to a single named subscription and its recorded fee.
    val target = charges.named(text) {
        cancellationQuestion.matches(it.removePrefix("프리미엄").removePrefix("premium"))
    } ?: return null
    if (target.charges.isEmpty()) return Reply("${target.name} 구독료를 확인해 주세요",
        "구독에 매월 결제 금액을 등록하면 비용 차이를 계산해요.", AssistantLink.Subscriptions)
    val paid = target.charges.filterNot { it.included }
    if (paid.isEmpty()) return Reply("${target.name} 요금은 따로 내지 않아요",
        "다른 요금에 포함된 구독으로 등록했어요. 이 구독만 해지해도 줄어드는 금액은 없어요. 포함된 요금제를 바꿀 때 함께 확인해 보세요.",
        AssistantLink.Subscriptions)
    val fee = paid.sums()
    val several = paid.size > 1
    val monthly = paid.all { it.every == 1 }
    val saved = if (monthly) "월 ${fee.text()}" else "1년에 ${paid.yearly().text()}"
    return Reply(if (several) "${target.name} ${paid.size}건을 모두 해지하면 $saved 줄어요" else "${target.name} 해지 시 $saved 줄어요",
        (if (several || !monthly) paid.joinToString("\n", postfix = "\n") { "${it.title} · ${it.rate}" } else "") +
            (if (monthly) "등록한 요금이 그대로 유지되고 12번의 결제를 모두 피하면 ${paid.yearly().text()} 차이예요.\n"
            else "등록한 요금이 그대로 유지될 때 1년 동안 내지 않을 금액이에요. 이미 낸 기간의 남은 요금은 반영하지 않았어요.\n") +
            "환불과 위약금은 반영하지 않았어요. 해지를 신청하거나 일정을 바꾸지 않았어요.",
        target.serviceId?.let { AssistantLink.Guide(it) } ?: AssistantLink.Subscriptions)
}

/** One subscription named at the start of a question: a catalog service or an item the user added. */
private class Named(val name: String, val serviceId: String?, val charges: List<SampleCharge>)

private fun List<SampleCharge>.named(text: String, asks: (String) -> Boolean): Named? {
    val fees = filterNot { it.fixed }
    for (service in subscriptionServices) {
        if (IntentModel.serviceAliases[service.id].orEmpty().any { text.startsWith(it) && asks(text.removePrefix(it)) }) {
            return Named(service.name, service.id, fees.filter { it.service == service.id })
        }
    }
    val own = OwnNames(this)
    val key = own.items.firstOrNull { text.startsWith(it) && asks(text.removePrefix(it)) } ?: return null
    val mine = fees.filter { it.service == CUSTOM_SERVICE && IntentModel.compactQuery(it.name) == key }
    return mine.firstOrNull()?.let { Named(it.name, null, mine) }
}

private fun List<SampleCharge>.yearly() = sumByCurrency({ it.currency }, { it.yearly })

// Only won amounts enter arithmetic with a salary. State what was left out instead of converting it.
private val shareAsked = "(몇\\s*(프로|퍼센트|%)|비율|비중|대비)".let { Regex("(월급|급여|봉급)(?![일날]).*$it|$it.*(월급|급여|봉급)(?![일날])") }

/** "월급에서 구독이 몇 퍼센트야". 직접 적은 월급과 이번 달 예정 금액을 견준다. */
internal fun Assistant.payShare(said: String): ConversationReply? {
    if (!shareAsked.containsMatchIn(said) || Regex("썼|쓴|남|여유|올랐|오른|인상").containsMatchIn(said)) return null
    val plan = monthlyPlan(samples.orEmpty(), plans) ?: return ruled(SHARE)
    val whole = listOf("구독", "고정비").filter { it in said }.map { group(it) }
    val about = whole.ifEmpty { subject(plainly(said), null).orEmpty().filterIsInstance<About.Charges>().filter { it.ids.isNotEmpty() && it.title != "정기지출" } }
    val (name, part) = when {
        about.isNotEmpty() -> about.joinToString("+") { it.title } to charges(about.flatMap { it.ids }.distinct()).monthly()
        Regex("적금|저축").containsMatchIn(said) -> "적금" to (plan.savings ?: return null)
        else -> return ruled(SHARE)
    }
    return ConversationReply(Reply("$name${topicMark(name)} 월급의 ${percentOf(part, plan.salary)}%예요", "월급 ${won(plan.salary)} 가운데 ${won(part)}이에요.\n직접 적은 이번 달 예정 금액 기준이에요.", AssistantLink.Monthly), null)
}
private const val SHARE = "월급 대비 정기지출 비율 알려줘"
internal fun List<SampleCharge>.monthly() = filter { it.billed && it.currency == Currency.KRW }.sumOf { it.amount }
internal fun List<SampleCharge>.foreignNote(): String {
    val foreign = filter { it.billed && it.currency != Currency.KRW }.sums()
    return if (foreign.isEmpty()) "" else "\n외화 ${foreign.text()}는 환산하지 않아 계산에서 뺐어요."
}
