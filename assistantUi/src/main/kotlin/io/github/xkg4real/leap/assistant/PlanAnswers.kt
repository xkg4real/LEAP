package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.followup.subscriptionServices
import java.math.BigDecimal
import java.math.RoundingMode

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

private val payQuestion = Regex(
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

    if (yearQuestion.matches(text)) {
        val monthly = charges.filterNot { it.fixed }.monthly()
        if (monthly == 0L) return Reply("등록한 구독료가 없어요",
            "구독료를 등록하면 1년 비용을 계산할 수 있어요.", AssistantLink.Subscriptions)
        return Reply("구독료가 같다면 1년에 ${won(monthly * 12)}이에요",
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
