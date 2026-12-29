package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.date.LocalDate

// Review possible billing errors before comparing plans. Never add overlapping signals as savings.
private val priority = listOf(SignalKind.RECHARGE, SignalKind.DUPLICATE, SignalKind.SEPARATE, SignalKind.INCREASE, SignalKind.RECURRING)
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
        val name = signal.name
        val amount = signal.payment.price
        return when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $name $amount 알림이 왔어요. 명세서에서 이용 기간을 확인해 보세요."
            SignalKind.DUPLICATE -> "$name $amount 알림이 반복됐어요. 명세서에 두 번 청구됐는지 확인해 보세요."
            SignalKind.SEPARATE -> "다른 요금에 포함된 $name 요금이 따로 결제됐어요($amount). 제휴가 끝났거나 두 번 내고 있는지 확인해 보세요."
            SignalKind.INCREASE -> {
                val old = signal.previousAmount
                val comparison = if (old != null && old in 1 until signal.payment.amount)
                    "${if (signal.earlierMillis == null) "등록한 금액" else "이전 알림"}보다 ${signal.payment.currency.format(signal.payment.amount - old)} 높아요." else "이전 청구액과 비교해 보세요."
                "$name $amount 알림이 왔어요. $comparison 요금제와 할인 종료일을 확인해 보세요."
            }
            SignalKind.RECURRING -> "$name $amount 정기결제로 보여요. 다음 결제 전에 이용 빈도와 요금제를 비교해 보세요."
        }
    }
    val largest = charges.filterNot { it.included }.bySize().firstOrNull() ?: return "정기지출을 등록하면 금액이 큰 항목부터 살펴볼 수 있어요."
    return "${largest.title} ${largest.rate} 예정이에요. " +
        if (largest.fixed) "계약 조건과 할인 혜택을 확인해 보세요." else "최근 이용 빈도에 맞는 요금제인지 확인해 보세요."
}

private fun SignalKind.label() = when (this) {
    SignalKind.RECHARGE -> "해지 후 재청구 의심"
    SignalKind.DUPLICATE -> "중복 결제 의심"
    SignalKind.SEPARATE -> "따로 결제 의심"
    SignalKind.INCREASE -> "가격 인상 의심"
    SignalKind.RECURRING -> "정기결제로 보이는 결제"
}

private fun Signal.evidence(): String {
    val amount = payment.price
    val previous = previousAmount
    val detail = when {
        kind == SignalKind.INCREASE && previous != null -> "${payment.currency.format(previous)} → $amount"
        kind == SignalKind.DUPLICATE -> "$amount · 같은 금액의 알림이 반복됐어요"
        kind == SignalKind.SEPARATE -> "$amount · 다른 요금에 포함된 구독이에요"
        kind == SignalKind.RECURRING && count > 1 -> "$amount · 알림 ${count}회" +
            if (previous != null && payment.amount > previous) " · 직전보다 ${payment.currency.format(payment.amount - previous)} 많아요" else ""
        else -> amount
    }
    return "${date(payment.day)} · $name · $detail"
}

private fun Signal.link() = AssistantLink.SignalDetail(id, name, kind)

// The local classifier rejects unsupported actions before we ever select a notification.
internal fun insightReply(
    intent: QuestionIntent,
    text: String,
    serviceId: String?,
    today: LocalDate,
    signals: List<Signal>,
    hiddenSignals: List<Signal>,
    access: DetectionAccess,
    period: QueryPeriod,
    shops: List<String> = emptyList(),
): Reply? {
    when (access) {
        DetectionAccess.FAILED -> return Reply("감지 기록을 열지 못했어요",
            "결제 알림을 확인하지 못했어요. 잠시 후 다시 시도해 주세요.", AssistantLink.RetryDetection)
        DetectionAccess.LOADING -> return Reply("감지 기록을 불러오고 있어요",
            "기록을 다 읽은 뒤 다시 물어보세요.", usesDetection = true)
        else -> Unit
    }
    val savings = intent == QuestionIntent.SAVINGS
    val kind = when (intent) {
        QuestionIntent.SAVINGS -> null
        QuestionIntent.INQUIRY -> if (text.isDuplicate()) SignalKind.DUPLICATE else SignalKind.RECHARGE
        QuestionIntent.INSIGHTS -> when {
            text.isDuplicate() -> SignalKind.DUPLICATE
            text.includes("인상", "가격", "올랐", "오른", "비싸", "늘었") -> SignalKind.INCREASE
            text.includes("정기", "반복", "매달", "구독") -> SignalKind.RECURRING
            else -> null
        }
        else -> return null
    }
    val billIds = fixedBills.filterKeys { it in text }.values
    val fixedOnly = "고정비" in text
    val subscriptionsOnly = "구독" in text
    val range = period.label
    val days = when (period) {
        QueryPeriod.TODAY -> today.toEpochDay()..today.toEpochDay()
        QueryPeriod.THIS_MONTH -> today.withDayOfMonth(1).toEpochDay()..today.toEpochDay()
        QueryPeriod.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1).toEpochDay() until today.withDayOfMonth(1).toEpochDay()
        QueryPeriod.DEFAULT -> Long.MIN_VALUE..today.toEpochDay()
        QueryPeriod.UNSUPPORTED -> error("지원하지 않는 기간이에요")
    }
    fun matchesScope(signal: Signal): Boolean {
        val id = signal.merchantId
        return signal.usable() && signal.payment.day in days && signal.matchesKind(kind) &&
            (serviceId == null || serviceId == id) && (shops.isEmpty() || shops.any { sameShop(it, signal.payment.shop) }) && (billIds.isEmpty() || id in billIds) &&
            (!fixedOnly || id in fixedBills.values) && (!subscriptionsOnly || id !in fixedBills.values)
    }
    val matches = signals.filter(::matchesScope).distinctBy { it.id }.sortedWith(firstToReview)
    if (matches.isEmpty()) {
        if (!savings) access.settingsPrompt()?.let { return it }
        if (hiddenSignals.any(::matchesScope)) return Reply("해당 감지 내역이 숨겨져 있어요",
            "$range · 숨긴 내역을 복원하면 다시 확인할 수 있어요.", AssistantLink.RestoreDetection)
        if (savings) return null // Fall back to the manual schedule, scoped to the same service.
        return Reply("해당하는 감지 내역이 없어요",
            "$range · 기기에 저장된 알림만 살펴봤어요. 알림이 없어도 실제 청구가 있을 수 있으니 명세서를 확인해 주세요.",
            AssistantLink.Insights)
    }
    val scope = access.stopped?.let { "$it. 이전에 저장한 알림만 표시해요.\n" }.orEmpty()
    val first = matches.first()
    if (savings) {
        val amount = first.payment.amount
        val currency = first.payment.currency
        val prior = first.previousAmount
        val projection = when {
            first.kind == SignalKind.INCREASE && prior != null && prior in 1 until amount ->
                "\n같은 차이가 12개월 이어지면 비용이 ${currency.format((amount - prior) * 12)} 더 들어요."
            first.kind == SignalKind.RECURRING ->
                "\n매달 같은 금액을 내면 1년에 ${currency.format(amount * 12)}이에요."
            else -> ""
        }
        return Reply("절약을 위해 먼저 확인할 항목",
            "$scope${date(first.payment.day)} · ${first.kind.label()}\n${savingsAdvice(matches, emptyList())}$projection",
            first.link())
    }
    val details = matches.take(4).joinToString("\n") {
        if (kind == null) "${it.kind.label()} · ${it.evidence()}" else it.evidence()
    }
    val more = if (matches.size > 4) "\n외 ${matches.size - 4}건" else ""
    return Reply("${kind?.label() ?: "감지 내역"} ${matches.size}건",
        "$scope$details$more\n$range · 저장된 알림을 바탕으로 추정했어요. 실제 청구 여부는 명세서에서 확인해 주세요.",
        matches.singleOrNull()?.link() ?: AssistantLink.Insights)
}
