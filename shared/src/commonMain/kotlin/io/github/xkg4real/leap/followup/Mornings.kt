package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.concept.BankRow
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.concept.pendingTasks
import io.github.xkg4real.leap.concept.recordsToReview
import io.github.xkg4real.leap.concept.scheduledFor
import io.github.xkg4real.leap.date.LocalDate

/** 아침 살펴보기 알림에 적는 말. 이름과 금액은 적지 않고 몇 가지인지만 알린다. */
fun morningTitle(count: Int) = "LEAP이 살펴본 할 일이 ${count}가지 있어요"
const val MORNING_TEXT = "오늘 화면에서 확인해 주세요."

/**
 * 아침 알림이 셀 할 일의 키. 제안과 [today]에 확인할 점검, 해지 기록이고, [reminders]가 켜져 있으면 일정 알림을 켠 점검과 해지 기록을 뺀다.
 * 일정 알림을 켠 입출금, 만기, 갱신도 제안으로 남아 있으면 센다. 확인을 잊은 일을 챙기려고 일정 알림이 나간 다음 날 한 번 더 알린다.
 * 점검으로 예약한 제안은 그 점검일에 센다. [signals], [rows]와 [payments]는 결제 알림에서 찾은 내용이고, 알림을 읽지 않는 앱은 비워 둔다.
 */
fun LedgerView.chores(
    today: Long, reminders: Boolean, includePaused: Boolean,
    signals: List<Signal> = emptyList(), rows: List<BankRow> = emptyList(), payments: List<Payment> = emptyList(),
): Set<String> {
    val recharged = signals.filter { it.reviewId != null }
    return buildSet {
        for (idea in ideas(today, signals, rows, includePaused = includePaused, payments = payments)) if (scheduledFor(idea) == null) add(idea.key)
        for (signal in recharged) add("signal:${signal.id}")
        for (task in pendingTasks(today)) if (task.nextDue(today) <= today && !(reminders && task.remind)) add("check:${task.id}:${task.nextDue(today)}")
        for (record in recordsToReview(today)) if (!(reminders && record.remind) && recharged.none { it.reviewId == record.id }) add("${record.id}:${record.dueDay}")
    }
}

/** 아침 알림 하나. [day] 아침에 새로 생긴 할 일이 [count]가지라고 알린다. */
data class Morning(val day: Long, val count: Int)

/**
 * 알림이 울릴 때 앱을 실행할 수 없는 아이폰에서 미리 예약할 아침 알림. 앱을 연 [today]의 할 일은 모두 본 것으로 치고, 다음 날부터 [days]일 동안을 센다.
 * [reminders]가 켜져 있으면 일정 알림이 나가는 날에는 내지 않고, 세지 않은 것은 다음 날 아침에 센다.
 */
fun LedgerView.mornings(today: LocalDate, reminders: Boolean, days: Int): List<Morning> = buildList {
    val now = today.toEpochDay()
    val busy = if (reminders) ReminderPlan(this@mornings, today, late = true, limit = days).upcoming.map { it.day }.toSet() else emptySet()
    // 오늘 숨긴 제안은 내일 다시 보인다. 그것도 본 것이라 새 일이 아니다.
    var known = chores(now, reminders, includePaused = true)
    for (day in now + 1..now + days) {
        val all = chores(day, reminders, includePaused = true)
        if (day in busy) known = known intersect all
        else {
            val fresh = all.count { it !in known }
            if (fresh > 0) add(Morning(day, fresh))
            known = all
        }
    }
}
