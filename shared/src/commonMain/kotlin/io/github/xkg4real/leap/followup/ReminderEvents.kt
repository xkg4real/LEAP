package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.concept.MATURITY_LEAD
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 알림에 적는 말. 잠금 화면에 보일 수 있어 서비스 이름과 금액은 넣지 않는다. */
const val REMINDER_TITLE = "확인할 기록이 있어요"
const val REMINDER_TEXT = "LEAP에서 오늘의 일정을 확인해 주세요."
/** 그날 알림을 보내는 시각. */
const val REMINDER_HOUR = 9

enum class ReminderKind {
    /** 해지 신청 뒤 결제 여부를 볼 날. */
    RECORD,
    /** 직접 정한 점검일. */
    TASK,
    /** 정기지출, 입출금 일정, 자산 만기. */
    SCHEDULE,
}

/**
 * 알림 하나. [day] 오전에 알리고, 그때 휴대폰이 꺼져 있었다면 [until]까지는 늦게라도 알린다.
 * [key]는 같은 알림을 두 번 보내지 않으려고 쓴다. 날짜가 바뀌면 새 알림이 된다. [target]은 열어 볼 기록이다.
 */
data class ReminderEvent(val kind: ReminderKind, val target: String, val key: String, val day: Long, val until: Long)

/**
 * 알림을 켠 기록이 알릴 날. 매달 돌아오는 일정은 [today] 이후 [times]번까지 계산한다.
 * 이미 지난 매월 일정은 뒤늦게 알리지 않지만, 확인하지 않은 해지 기록과 점검은 끝낼 때까지 남는다.
 */
fun LedgerView.reminderEvents(today: LocalDate, times: Int = 2): List<ReminderEvent> = buildList {
    val now = today.toEpochDay()
    val month = YearMonth.from(today)
    for (item in records) if (item.remind && item.checkedDay == null) {
        add(ReminderEvent(ReminderKind.RECORD, item.id, "${item.id}:${item.dueDay}", item.dueDay, Long.MAX_VALUE))
    }
    for (item in records) if (item.remind && item.outcome == Outcome.CHARGED) {
        val due = item.inquiryDueDay ?: continue
        add(ReminderEvent(ReminderKind.RECORD, item.id, "inquiry:${item.id}:$due", due, Long.MAX_VALUE))
    }
    for (task in tasks) if (task.remind && !task.done) {
        var day = task.nextDue(now)
        repeat(if (task.monthly) times else 1) {
            add(ReminderEvent(ReminderKind.TASK, task.id, "check:${task.id}:$day", day, Long.MAX_VALUE))
            if (task.monthly) day = task.nextAfter(day)
        }
    }
    for (item in expenses) if (item.remind) {
        var charge = item.nextCharge(today)
        repeat(times) {
            val date = charge ?: return@repeat
            val day = date.toEpochDay()
            add(ReminderEvent(ReminderKind.SCHEDULE, item.id, "expense:${item.id}:$day", day, day))
            // 해지할 수 있을 때 알려 준다. 휴대폰이 꺼져 있었다면 결제일 전까지 한 번 알린다.
            item.warnsOn(date)?.let {
                add(ReminderEvent(ReminderKind.SCHEDULE, item.id, "expense:${item.id}:before:$day", it.toEpochDay(), day - 1))
            }
            charge = item.nextCharge(date.plusDays(1))
        }
    }
    for (item in holdings) {
        val end = item.maturity ?: continue
        if (!item.remind || item.amount == 0L || end < now) continue
        // 만기 뒤에는 이자가 줄어들 수 있다. 갈아탈 곳을 알아볼 시간을 두고 한 번, 당일에 한 번 알린다.
        add(ReminderEvent(ReminderKind.SCHEDULE, item.id, "asset:${item.id}:$end:before", end - MATURITY_LEAD, end - 1))
        add(ReminderEvent(ReminderKind.SCHEDULE, item.id, "asset:${item.id}:$end", end, end))
    }
    for (plan in bankPlans) if (plan.remind) {
        // 이미 확인한 달은 건너뛴다. 각 달의 말일 보정은 원래 등록한 일자로 계산한다.
        val months = generateSequence(month) { it.plusMonths(1) }.filter { it.toString() != plan.checkedMonth }.take(times)
        for (each in months) {
            val day = each.atDay(minOf(plan.day, each.lengthOfMonth())).toEpochDay()
            add(ReminderEvent(ReminderKind.SCHEDULE, plan.id, "bank:${plan.id}:$day", day, day))
        }
    }
}

/** 그날 한 번에 알릴 일. */
data class ReminderDay(val day: Long, val keys: List<String>)

/**
 * 알림이 울릴 때 앱을 실행할 수 없는 아이폰에서 미리 예약할 날과 지금 알릴 일. 하루에 여러 건이 있어도 알림은 하나다.
 * [late]는 오늘 [REMINDER_HOUR]시가 지났다는 뜻이고, 앞으로의 날은 가까운 [limit]일만 남긴다.
 */
class ReminderPlan(book: LedgerView, today: LocalDate, late: Boolean, limit: Int) {
    private val now = today.toEpochDay()
    private val events = book.reminderEvents(today, times = 13)
    private val due = events.filter { (it.day < now || late && it.day == now) && now <= it.until }
    /** 이미 알렸어야 하고 아직 끝나지 않은 일. */
    val dueKeys = due.map { it.key }
    val upcoming = events.filter { it.day > now || !late && it.day == now }.groupBy { it.day }
        .map { (day, items) -> ReminderDay(day, items.map { it.key }) }.sortedBy { it.day }.take(limit)
    /** 오늘이 지나도 남겨 둘 알림인지. 매월 일정만 있으면 날이 바뀔 때 거둔다. */
    val lasting = due.any { it.kind != ReminderKind.SCHEDULE }
    /** 알림을 눌렀을 때 알림 목록을 연다. 해지 기록만 남았으면 해지 기록을 연다. */
    val opensList = due.isEmpty() || due.any { it.kind != ReminderKind.RECORD }
    /** 볼 해지 기록이 하나뿐이면 그 기록. */
    val record = due.singleOrNull()?.takeIf { it.kind == ReminderKind.RECORD }?.target
}
