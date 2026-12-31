package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.Contract
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentChannel
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.SignalKind

/**
 * 해지 기록에 결제 알림을 저장하지 않는다. 추가 결제를 확인한 뒤에는 감지 목록에서 후보가 사라지므로
 * 그 기록만 미확인으로 간주해 같은 규칙으로 다시 찾는다. 명세서와 대조할 후보일 뿐이다.
 */
fun FollowUp.inquiryCandidate(
    payments: List<Payment>, records: List<FollowUp>, contracts: List<Contract>,
    sources: Set<String>, hidden: Set<String>, today: Long,
): Payment? {
    if (outcome != Outcome.CHARGED || this !in records || sources.isEmpty()) return null
    val pending = records.map { if (it == this) it.recordResult(Outcome.WAITING, today) else it }
    val signal = PaymentDetector.detect(payments, pending, today, contracts).singleOrNull {
        it.kind == SignalKind.RECHARGE && it.reviewId == id && it.id !in hidden
    } ?: return null
    val charge = signal.payment
    if (charge.source !in sources || charge.day > requireNotNull(checkedDay) ||
        checkedAtMillis != null && charge.atMillis > checkedAtMillis) return null
    if (charge.channel == PaymentChannel.PLAY && channel != BillingChannel.GOOGLE_PLAY ||
        charge.channel == PaymentChannel.APPLE && channel != BillingChannel.APPLE) return null
    // 같은 기간에 여러 건이 있거나 일부가 환불되어 금액이 바뀌었다면 한 건을 골라 주지 않는다.
    val settled = PaymentDetector.settled(payments).singleOrNull {
        it.merchantId == serviceId && it.day > requestedDay && it.day - dueDay in -2L..7L && it.day <= today
    }
    return charge.takeIf { it == settled }
}

/** 사용자가 이 알림의 날짜와 금액을 대조하겠다고 선택한 동안에만 화면에서 만든다. */
fun FollowUp.inquiryWith(payment: Payment, dateText: (Long) -> String): String {
    require(outcome == Outcome.CHARGED && payment.merchantId == serviceId && !payment.cancelled && payment.amount > 0)
    require(payment.day > requestedDay && payment.day <= requireNotNull(checkedDay) && payment.day - dueDay in -2L..7L)
    return InquiryDraft(
        "안녕하세요. ${dateText(requestedDay)}에 ${service.name} 구독 해지를 신청했습니다. " +
            "다음 결제 예정일은 ${dateText(dueDay)}입니다. 명세서에서 다음 추가 결제를 확인했습니다. ${dateText(payment.day)} · ${payment.price}. ",
    ).original
}

/** 해지 신청용이 아닌 결제 문의 창구다. 다른 청구처에는 이 주소를 사용하지 않는다. 근거는 docs/cancellation-sources.md. */
val FollowUp.inquiryEmail: String?
    get() = "cs@watcha.com".takeIf { outcome == Outcome.CHARGED && channel == BillingChannel.WEB && serviceId == "watcha" }
