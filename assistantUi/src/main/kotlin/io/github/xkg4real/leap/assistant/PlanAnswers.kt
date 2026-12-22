package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.followup.subscriptionServices
import java.math.BigDecimal
import java.math.RoundingMode

internal const val PLAN_QUESTION = "이번 달 저축할 수 있는 돈이 얼마야?"
internal const val PAY_QUESTION = "월급에서 정기지출 빼면 얼마 남아?"
internal const val YEAR_QUESTION = "구독료 1년이면 얼마야?"

/** Only the totals selected by the question. No bank events, names, IDs or notification text. */
private data class PayComparison(val pay: Long, val subscriptions: Long, val fixed: Long) {
    val expenses = subscriptions + fixed
    val difference = pay - expenses
    // Round only the displayed percentage. Amounts stay in whole won.
    val percent = BigDecimal.valueOf(expenses).movePointRight(2)
        .divide(BigDecimal.valueOf(pay), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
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
    if (charges.isEmpty()) return null
    return MonthlyPlan(salary, charges.distinctBy { it.id }.monthly(), amount(BankKind.SAVINGS), amount(BankKind.CMA))
}

private fun allocationReply(charges: List<SampleCharge>, plans: List<BankPlan>): Reply {
    if (plans.none { it.kind == BankKind.SALARY }) return Reply("월급 일정을 먼저 등록해 주세요",
        "매월 받을 월급을 등록하면 이번 달 자금 계획을 계산할 수 있어요.", AssistantLink.BankPlans)
    val plan = monthlyPlan(charges, plans) ?: return Reply("정기지출을 먼저 등록해 주세요",
        "구독료나 고정비를 등록하면 월급에서 남는 금액을 계산할 수 있어요.", AssistantLink.Monthly)
    return Reply("이번 달 등록된 자금 계획",
        "월급에서 등록한 정기지출과 적금·CMA 일정을 뺐어요. 생활비·변동지출과 기타 이체는 반영하지 않아 실제 잔액이나 저축 가능액과 달라요.",
        AssistantLink.Monthly, plan = plan)
}

internal val payQuestion = Regex(
    "(이번달|이달)?(내)?(월급|급여)(에서정기지출(을)?(빼면|빼고)(얼마(나)?(남아|남지|남나요|야)?|남는돈)|" +
        "대비정기지출(비율|비중|이몇퍼센트)(은|이|얼마야)?)(알려줘|알려주세요|보여줘)?"
)
private val yearQuestion = Regex(
    "(내)?((구독료|구독비)(는|가)?(1년|일년|연간|12개월)(이면|에|동안)?|연간(구독료|구독비)(는|가)?)" +
        "(합계|얼마|얼마야|얼마지|얼마인가요)?(알려줘|알려주세요|보여줘)?"
)
private val cancellationQuestion = Regex(
    "(구독(을)?)?(해지하면|취소하면|끊으면)(한달에|매달|연간|1년에|일년에|12개월에)?" +
        "(얼마(나)?(아껴|아낄수있어|아껴요|절약돼|절약할수있어|줄어|줄어들어)|절약액)(알려줘|알려주세요)?"
)

// A full match is required for each calculation. Never derive a scope from a fuzzy topic match.
internal fun planReply(text: String, charges: List<SampleCharge>, plans: List<BankPlan>): Reply? {
    if (allocationQuestion.matches(text)) return allocationReply(charges, plans)
    if (payQuestion.matches(text)) {
        val pay = plans.filter { it.kind == BankKind.SALARY }.sumOf { it.amount }
        if (pay == 0L) return Reply("월급 일정을 먼저 등록해 주세요",
            "입출금에서 매월 받을 월급을 등록하면 정기지출을 뺀 금액을 계산해요.", AssistantLink.BankPlans)
        if (charges.isEmpty()) return Reply("정기지출을 먼저 등록해 주세요",
            "구독료와 고정비를 등록하면 월급과 비교할 수 있어요.", AssistantLink.Monthly)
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
                "이번 달 등록한 예정액 기준이에요. 적금·CMA·기타 이체와 생활비는 빼지 않았어요. 실제 잔액은 은행에서 확인하세요.",
            AssistantLink.Monthly)
    }

    val named = subscriptionServices.firstOrNull { service ->
        IntentModel.serviceAliases[service.id].orEmpty().any { alias ->
            text.startsWith(alias) && yearQuestion.matches(text.removePrefix(alias))
        }
    }
    if (yearQuestion.matches(text) || named != null) {
        val monthly = charges.filter { !it.fixed && (named == null || it.id == named.id) }.monthly()
        val prefix = named?.let { "${it.name} " }.orEmpty()
        if (monthly == 0L) return Reply("등록한 ${prefix}구독료가 없어요",
            "구독료를 등록하면 1년 비용을 계산할 수 있어요.", AssistantLink.Subscriptions)
        return Reply("${prefix}구독료가 같다면 1년에 ${won(monthly * 12)}이에요",
            "이번 달 구독료 ${won(monthly)} × 12개월\n고정비와 미등록 결제 알림은 제외했어요. 실제 연간 결제액과 다를 수 있어요.",
            AssistantLink.Subscriptions)
    }

    // Restrict hypothetical cancellations to a single named subscription and its recorded fee.
    val service = subscriptionServices.firstOrNull { service ->
        IntentModel.serviceAliases[service.id].orEmpty().any { alias ->
            text.startsWith(alias) && cancellationQuestion.matches(
                text.removePrefix(alias).removePrefix("프리미엄").removePrefix("premium")
            )
        }
    } ?: return null
    val charge = charges.singleOrNull { !it.fixed && it.id == service.id }
        ?: return Reply("${service.name} 구독료를 확인해 주세요",
            "구독에 매월 결제 금액을 등록하면 비용 차이를 계산해요.", AssistantLink.Subscriptions)
    return Reply("${service.name} 해지 시 월 ${won(charge.amount)} 줄어요",
        "등록한 요금이 그대로 유지되고 12번의 결제를 모두 피하면 ${won(charge.amount.toLong() * 12)} 차이예요.\n" +
            "환불과 위약금은 반영하지 않았어요. 해지를 신청하거나 일정을 바꾸지 않았어요.",
        AssistantLink.Guide(service.id))
}

private fun List<SampleCharge>.monthly() = sumOf { it.amount.toLong() }
