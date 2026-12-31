package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.date.LocalDate

/** 결과 변경은 사용자가 명세서를 대조하고 직접 선택한 경우에만 가능하다. */
enum class Outcome { WAITING, NO_CHARGE, CHARGED, RESOLVED }

enum class Stage(val label: String) {
    DUE("명세서 확인 필요"), CHARGED("추가 결제 확인"), UPCOMING("확인 예정"), NO_CHARGE("확인 시점까지 청구 없음"), RESOLVED("문의 해결"),
}

/**
 * 날짜는 기기의 현지 달력 날짜를 1970-01-01부터의 일수로 저장한다.
 * 사용자가 기록한 환불 약속과 확인한 누계만 남긴다. 알림 원문과 카드·계정 정보는 보관하지 않는다.
 */
data class FollowUp(
    val id: String,
    val serviceId: String,
    val channel: BillingChannel,
    val requestedDay: Long,
    val dueDay: Long,
    val remind: Boolean,
    val outcome: Outcome = Outcome.WAITING,
    val checkedDay: Long? = null,
    // 이전 기록에는 날짜만 있다. 기기 시간대가 바뀌어도 새 승인과 비교할 수 있게 절대 시각을 쓴다.
    val checkedAtMillis: Long? = null,
    /** 사용자가 추가 결제를 확인한 뒤 문의 진행 상황을 다시 볼 날. 발송이나 접수 여부를 뜻하지 않는다. */
    val inquiryDueDay: Long? = null,
    val refund: RefundPromise? = null,
) {
    val service: SubscriptionService
        get() = requireNotNull(subscriptionServices.find { it.id == serviceId })

    init {
        require(id.isNotBlank())
        require(channel != BillingChannel.UNKNOWN && service.routes.any { it.channel == channel })
        require(requestedDay <= dueDay)
        require((outcome == Outcome.WAITING) == (checkedDay == null))
        require(checkedDay == null || checkedDay >= requestedDay)
        require(checkedAtMillis == null || (checkedDay != null && checkedAtMillis >= 0))
        if (inquiryDueDay != null) {
            require(outcome == Outcome.CHARGED && checkedDay != null)
            require(inquiryDueDay > checkedDay || inquiryDueDay == checkedDay && refund?.dueDay == checkedDay)
            LocalDate.ofEpochDay(inquiryDueDay)
        }
        if (refund != null) {
            if (refund.remaining == 0L) {
                require(outcome == Outcome.RESOLVED && checkedAtMillis == refund.confirmedAtMillis)
                require(requireNotNull(checkedDay) >= refund.recordedDay)
            } else {
                require(outcome == Outcome.CHARGED && refund.recordedDay >= requireNotNull(checkedDay))
                require(checkedAtMillis == null || refund.recordedAtMillis >= checkedAtMillis)
                require(inquiryDueDay == null || inquiryDueDay >= refund.dueDay)
            }
        }
        if (outcome == Outcome.NO_CHARGE) require(checkedDay != null && checkedDay >= dueDay)
    }

    fun stage(today: Long): Stage = when (outcome) {
        Outcome.WAITING -> if (today >= dueDay) Stage.DUE else Stage.UPCOMING
        Outcome.NO_CHARGE -> Stage.NO_CHARGE
        Outcome.CHARGED -> Stage.CHARGED
        Outcome.RESOLVED -> Stage.RESOLVED
    }

    fun recordResult(result: Outcome, today: Long, checkedAtMillis: Long? = null): FollowUp {
        // 갱신일 전에 승인될 수도 있지만, 청구가 없다는 결론은 예정일 뒤에만 내린다.
        require(result != Outcome.RESOLVED || outcome == Outcome.CHARGED && refund == null)
        return if (result == Outcome.WAITING) copy(outcome = result, checkedDay = null, checkedAtMillis = null, inquiryDueDay = null, refund = null)
        else copy(outcome = result, checkedDay = today, checkedAtMillis = checkedAtMillis,
            inquiryDueDay = if (result == Outcome.CHARGED) nextInquiryDay(today) else null, refund = null)
    }

    /** 미해결 문의만 다시 점검한다. 날짜를 빼도 확인해 둔 추가 결제는 그대로 남는다. */
    fun recheckInquiry(today: Long): FollowUp {
        require(outcome == Outcome.CHARGED && today >= requireNotNull(checkedDay))
        return copy(inquiryDueDay = nextInquiryDay(today)?.let { maxOf(it, refund?.dueDay ?: it) })
    }

    /** 명세서를 보고 고른 결과. 기기 날짜가 신청일보다 앞서거나, 예정일 전에 청구가 없다고 고르거나, 추가 결제 없이 해결됐다고 고르면 null이다. */
    fun reviewed(result: Outcome, today: Long, atMillis: Long): FollowUp? = when {
        result != Outcome.WAITING && today < requestedDay -> null
        result == Outcome.NO_CHARGE && today < dueDay -> null
        result == Outcome.RESOLVED && (outcome != Outcome.CHARGED || refund != null) -> null
        else -> recordResult(result, today, atMillis)
    }

    fun inquiry(dateText: (Long) -> String): String = inquiryDraft(dateText).original

    /** 두 문안 모두 사용자가 확인한 기록만 사용한다. 날짜 표시는 플랫폼에서 맡는다. */
    fun inquiryDraft(dateText: (Long) -> String): InquiryDraft {
        require(outcome == Outcome.CHARGED)
        return InquiryDraft(
            "안녕하세요. ${dateText(requestedDay)}에 ${service.name} 구독 해지를 신청했습니다. " +
                "다음 결제 예정일은 ${dateText(dueDay)}입니다. 명세서에 추가 결제 내역이 보입니다. ",
        )
    }
}

private fun nextInquiryDay(today: Long): Long? =
    (today + 3).takeIf { today <= LocalDate.of(9999, 12, 31).toEpochDay() - 3 }

class InquiryDraft internal constructor(facts: String) {
    val original = facts + "해지 처리 상태와 이번 결제의 이용 기간을 확인해 주세요. " +
        "취소나 환불이 가능하다면 절차도 안내 부탁드립니다."
    val polished = facts + "구독 해지 처리 상태와 이번 결제에 해당하는 이용 기간을 확인해 주시겠어요? " +
        "취소 또는 환불이 가능한 경우 절차도 안내해 주시면 감사하겠습니다."
}

fun List<FollowUp>.forReview(today: Long): List<FollowUp> = sortedWith(
    compareBy<FollowUp> { it.stage(today) }.thenBy { it.checkedDay?.let { day -> -day } ?: it.dueDay },
)
