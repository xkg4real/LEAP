package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.date.shortDate

/** 목록에서 이름 아래에 적는 확인일과 결제처. */
fun FollowUp.caption(today: Long): String {
    val day = when (dueDay) {
        today -> "오늘"
        today - 1 -> "어제"
        else -> shortDate(dueDay, today)
    }
    return "$day · ${if (channel == BillingChannel.WEB) "직접 결제" else channel.label}"
}

/** 목록의 오른쪽에 짧게 적는 상태나 할 일. */
val Stage.chip get() = when (this) {
    Stage.DUE -> "확인"
    Stage.CHARGED -> "문의 초안"
    Stage.UPCOMING -> "확인 예정"
    Stage.NO_CHARGE -> "확인 당시 청구 없음"
    Stage.RESOLVED -> "문의 해결"
}

/** 아직 볼 일이 남은 해지 기록. 나머지는 확인을 마친 기록이다. [linked]는 확인한 뒤에 결제 알림이 온 기록이다. */
fun LedgerView.reviewing(linked: Set<String> = emptySet()) =
    records.filter { it.outcome == Outcome.WAITING || it.outcome == Outcome.CHARGED || it.id in linked }

/** 해지 기록을 [before]에서 [after]로 바꾼 일을 활동 기록에 적는 말. 새 기록이면 [before]가 null이다. */
fun recordEvent(before: FollowUp?, after: FollowUp): String {
    val action = when (after.outcome) {
        Outcome.WAITING -> when {
            before == null -> "해지 신청 기록"
            before.outcome != Outcome.WAITING -> "확인 전으로 복원"
            else -> "날짜 및 알림 수정"
        }
        Outcome.CHARGED -> when {
            before == null || before.outcome != Outcome.CHARGED -> "추가 결제 확인"
            before.refund == null && after.refund != null -> "환불 약속 기록"
            before.refund != null && after.refund == null -> "환불 약속 삭제"
            before.refund?.confirmed != after.refund?.confirmed -> "환불 누계 확인"
            after.refund != null -> if (after.inquiryDueDay == null) "환불 점검 중지" else "환불 점검 예약"
            after.inquiryDueDay == null -> "문의 점검 중지"
            else -> "문의 점검 예약"
        }
        Outcome.NO_CHARGE -> "확인 시점까지 청구 없음"
        Outcome.RESOLVED -> if (after.refund != null) "환불 확인 완료" else "문의 해결"
    }
    return "${after.service.name} · $action"
}
