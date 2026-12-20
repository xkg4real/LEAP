package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.merchantName
import java.time.LocalDate

// Review possible billing errors before comparing plans. Never add overlapping signals as savings.
private val priority = listOf(SignalKind.RECHARGE, SignalKind.DUPLICATE, SignalKind.INCREASE, SignalKind.RECURRING)
private val firstToReview = compareBy<Signal> { priority.indexOf(it.kind) }
    .thenByDescending { it.payment.atMillis }.thenByDescending { it.payment.amount }

private fun Signal.usable() = !payment.cancelled && payment.amount > 0

// The detector emits one signal per receipt. A higher recurring charge is tagged as an increase.
private fun Signal.matchesKind(requested: SignalKind?) =
    requested == null || requested == kind ||
        (requested == SignalKind.RECURRING && kind == SignalKind.INCREASE && count >= 2)

/** One locally supported next step for the home card or the assistant. */
fun savingsAdvice(signals: List<Signal>, charges: List<SampleCharge>): String {
    val signal = signals.filter { it.usable() }.minWithOrNull(firstToReview)
    if (signal != null) {
        val name = merchantName(signal.merchantId)
        val amount = won(signal.payment.amount)
        return when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $name $amount 알림이 왔어요. 명세서에서 이용 기간을 확인해 보세요."
            SignalKind.DUPLICATE -> "$name $amount 알림이 반복됐어요. 명세서에 두 번 청구됐는지 확인해 보세요."
            SignalKind.INCREASE -> {
                val old = signal.previousAmount
                val comparison = if (old != null && old in 1 until signal.payment.amount)
                    "이전 알림보다 ${won(signal.payment.amount - old)} 높아요." else "이전 청구액과 비교해 보세요."
                "$name $amount 알림이 왔어요. $comparison 요금제와 할인 종료일을 확인해 보세요."
            }
            SignalKind.RECURRING -> "$name $amount 정기결제 후보예요. 다음 결제 전에 이용 빈도와 요금제를 비교해 보세요."
        }
    }
    val largest = charges.maxByOrNull { it.amount } ?: return "정기지출을 등록하면 금액이 큰 항목부터 살펴볼 수 있어요."
    return "${largest.name} 월 ${won(largest.amount)} 예정이에요. " +
        if (largest.fixed) "계약 조건과 할인 혜택을 확인해 보세요." else "최근 이용 빈도에 맞는 요금제인지 확인해 보세요."
}

private fun SignalKind.label() = when (this) {
    SignalKind.RECHARGE -> "해지 후 재청구 의심"
    SignalKind.DUPLICATE -> "중복 결제 의심"
    SignalKind.INCREASE -> "가격 인상 의심"
    SignalKind.RECURRING -> "정기결제 후보"
}

private fun Signal.evidence(): String {
    val amount = won(payment.amount)
    val previous = previousAmount
    val detail = when {
        kind == SignalKind.INCREASE && previous != null -> "${won(previous)} → $amount"
        kind == SignalKind.DUPLICATE -> "$amount · 같은 금액의 알림이 반복됐어요"
        kind == SignalKind.RECURRING && count > 1 -> "$amount · 알림 ${count}회"
        else -> amount
    }
    return "${date(payment.day)} · ${merchantName(merchantId)} · $detail"
}

private fun String.includes(vararg terms: String) = terms.any { it in this }

// The local classifier rejects unsupported actions before we ever select a notification.
internal fun insightReply(
    intent: QuestionIntent,
    text: String,
    serviceId: String?,
    today: LocalDate,
    signals: List<Signal>,
): Reply? {
    val savings = intent == QuestionIntent.SAVINGS
    val kind = when (intent) {
        QuestionIntent.SAVINGS -> null
        QuestionIntent.INQUIRY -> when {
            text.includes("문의", "초안", "문구", "고객센터", "환불") -> return null
            text.includes("중복", "이중", "두번") -> SignalKind.DUPLICATE
            else -> SignalKind.RECHARGE
        }
        QuestionIntent.INSIGHTS -> when {
            text.includes("인상", "가격", "올랐", "오른", "비싸", "늘었") -> SignalKind.INCREASE
            text.includes("정기", "반복", "매달", "구독") -> SignalKind.RECURRING
            else -> null
        }
        else -> return null
    }
    val billIds = fixedBills.filterKeys { it in text }.values
    val fixedOnly = "고정비" in text
    val subscriptionsOnly = "구독" in text
    val matches = signals.filter { signal ->
        val id = signal.merchantId
        val day = signal.payment.day
        signal.usable() && day <= today.toEpochDay() && signal.matchesKind(kind) &&
            (serviceId == null || serviceId == id) && (billIds.isEmpty() || id in billIds) &&
            (!fixedOnly || id in fixedBills.values) && (!subscriptionsOnly || id !in fixedBills.values) &&
            when {
                "오늘" in text -> day == today.toEpochDay()
                "이번달" in text || "이달" in text -> day >= today.withDayOfMonth(1).toEpochDay()
                "지난달" in text -> day in today.minusMonths(1).withDayOfMonth(1).toEpochDay() until today.withDayOfMonth(1).toEpochDay()
                else -> true
            }
    }.distinctBy { it.id }.sortedWith(firstToReview)
    if (matches.isEmpty()) {
        if (savings) return null // Fall back to the manual schedule, scoped to the same service.
        return Reply("해당하는 감지 내역이 없어요",
            "기기에 저장된 알림만 살펴봤어요. 알림이 없어도 실제 청구가 있을 수 있으니 명세서를 확인해 주세요.",
            AssistantLink.Insights)
    }
    val first = matches.first()
    if (savings) {
        val amount = first.payment.amount
        val prior = first.previousAmount
        val projection = when {
            first.kind == SignalKind.INCREASE && prior != null && prior in 1 until amount ->
                "\n같은 차이가 12개월 이어지면 비용이 ${won((amount - prior) * 12L)} 더 들어요."
            first.kind == SignalKind.RECURRING ->
                "\n매달 같은 금액을 내면 1년에 ${won(amount * 12L)}이에요."
            else -> ""
        }
        return Reply("절약을 위해 먼저 확인할 항목",
            "${date(first.payment.day)} · ${first.kind.label()}\n${savingsAdvice(matches, emptyList())}$projection",
            AssistantLink.Insights)
    }
    val details = matches.take(4).joinToString("\n") {
        if (kind == null) "${it.kind.label()} · ${it.evidence()}" else it.evidence()
    }
    val more = if (matches.size > 4) "\n외 ${matches.size - 4}건" else ""
    return Reply("${kind?.label() ?: "감지 내역"} ${matches.size}건",
        "$details$more\n저장된 알림을 바탕으로 추정했어요. 실제 청구 여부는 명세서에서 확인해 주세요.",
        AssistantLink.Insights)
}
