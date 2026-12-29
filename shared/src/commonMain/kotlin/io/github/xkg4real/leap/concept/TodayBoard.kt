package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.LedgerView
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.forReview

/** 오늘 화면에서 크게 말할 것 하나. 위에 있을수록 먼저다. */
enum class Headline {
    /** 정기지출도 해지 기록도 없는 첫 화면. */
    START,
    /** 명세서를 볼 날이 된 해지 기록. */
    DUE,
    /** 해지 신청 뒤에 결제된 기록. */
    CHARGED,
    /** 이번 달에 남은 다음 결제. 달력이 말하므로 큰 제목은 없다. */
    NEXT,
    /** 아직 오지 않은 확인일. */
    REVIEW,
    /** 정기지출은 있지만 이번 달에 나가는 것이 없다. 모두 합계에서 뺐을 때도 그렇다. */
    NONE_THIS_MONTH,
    /** 이번 달 예정일이 모두 지났다. 이것도 달력이 말한다. */
    ALL_PASSED,
    /** 해지 기록만 있고 모두 확인했다. */
    REVIEWED,
    /** 예시에 보여 줄 것이 없을 때의 안내. */
    EXPLORE,
}

/** 달력이 없을 때 대신 보여 줄 안내. [Headline]의 같은 이름과 뜻이 같다. */
enum class TodayGuide { REVIEW, NONE_THIS_MONTH, REVIEWED, EXPLORE }

/**
 * 오늘 화면의 내용과 순서. [linked]는 확인한 뒤에 결제 알림이 와서 다시 볼 해지 기록이다.
 * 예시([demo])에서는 오늘 날짜의 결제도 끝난 것으로 본다.
 */
class TodayBoard(book: LedgerView, today: LocalDate, linked: Set<String> = emptySet(), demo: Boolean = false) {
    private val now = today.toEpochDay()
    private val schedule = MonthSchedule(book.expenses, today)
    /** 이번 달에 남은 결제. 날짜 순서다. */
    val upcoming = schedule.billed.filterNot { it.past(today, demo) }.sortedBy { it.day }
    val due = book.records.filter { it.stage(now) == Stage.DUE || it.id in linked }.sortedByDescending { it.dueDay }
    val charged = book.records.filter { it.outcome == Outcome.CHARGED }
    val nextReview = book.records.filter { it.stage(now) == Stage.UPCOMING && it.id !in linked }.minByOrNull { it.dueDay }
    /** 급한 일이 있으면 제안보다 먼저 보여 준다. */
    val urgent = due.isNotEmpty() || charged.isNotEmpty()
    val headline = when {
        !demo && book.expenses.isEmpty() && book.records.isEmpty() -> Headline.START
        due.isNotEmpty() -> Headline.DUE
        charged.isNotEmpty() -> Headline.CHARGED
        upcoming.isNotEmpty() -> Headline.NEXT
        nextReview != null -> Headline.REVIEW
        demo -> Headline.EXPLORE
        schedule.active.isEmpty() && book.records.isNotEmpty() -> Headline.REVIEWED
        schedule.billed.isEmpty() -> Headline.NONE_THIS_MONTH
        else -> Headline.ALL_PASSED
    }
    /** 달력에 보여 줄 일정이 있는지. */
    val calendar = book.hasCalendar(today)
    /** 달력 아래에 적는 남은 결제. 오늘 나갈 돈은 달력 카드가 이미 말한다. */
    val later = upcoming.filterNot { it.day == today.dayOfMonth }
    /** 안내로 말하지 않은 다음 확인일. */
    val reviewLater = nextReview.takeIf { calendar || urgent }
    /** 이번 달 결제가 하나도 없을 때 그 까닭을 적을 항목. */
    val absent = if (schedule.billed.isEmpty()) schedule.absent else emptyList()
    /** 해지 기록을 모두 확인한 사실은 달력이 있어도 알린다. 그때는 화면 아래쪽에 둔다. */
    val guide = when (headline) {
        Headline.REVIEW -> TodayGuide.REVIEW.takeUnless { calendar }
        Headline.NONE_THIS_MONTH -> TodayGuide.NONE_THIS_MONTH.takeUnless { calendar }
        Headline.REVIEWED -> TodayGuide.REVIEWED
        Headline.EXPLORE -> TodayGuide.EXPLORE.takeUnless { calendar }
        else -> null
    }
}

/**
 * 적은 내용이 오늘 화면의 첫 단추보다 먼저 나오는지. 정기지출이 없어도 달력과 목표, 점검, 제안이 맨 위에 와서 단추를 아래로 민다.
 * 결제 알림에서만 찾은 내용은 직접 적은 것이 아니라서 세지 않는다.
 */
fun LedgerView.fillsToday(today: LocalDate): Boolean = expenses.isNotEmpty() || records.isNotEmpty() || goals.isNotEmpty() ||
    pendingTasks(today.toEpochDay()).isNotEmpty() || hasCalendar(today) || ideas(today.toEpochDay(), includePaused = true).isNotEmpty()

/** 오늘이 예정일이고 이번 달 거래를 아직 확인하지 않은 입출금 일정. */
fun LedgerView.bankToday(today: LocalDate): List<BankPlan> {
    val month = MonthSchedule(expenses, today).month
    return bankPlans.filter { it.on(month) == today.dayOfMonth && !it.confirmed(month) }
}

/** 이레 안에 만기가 오는 자산. 가까운 날부터다. */
fun LedgerView.maturing(today: Long) = holdings.filter { it.endsSoon(today) }.sortedBy { it.maturity }

/** 알림 화면에 보여 줄 해지 기록. 오늘 화면의 [TodayBoard.due]와 같은 기록이어야 두 화면이 다른 말을 하지 않는다. */
fun LedgerView.recordsToReview(today: Long, linked: Set<String> = emptySet()): List<FollowUp> =
    records.filter { it.stage(today) == Stage.DUE || it.id in linked }.forReview(today)

/** 종에 점을 찍을지. 알림을 켜 둔 기록 가운데 오늘 볼 것이 있을 때만이다. */
fun LedgerView.hasReminder(today: LocalDate, demo: Boolean = false): Boolean {
    val now = today.toEpochDay()
    val schedule = MonthSchedule(expenses, today)
    return tasks.any { !it.done && it.remind && it.nextDue(now) <= now } ||
        bankToday(today).any { it.remind } ||
        records.any { it.remind && it.stage(now) == Stage.DUE } ||
        maturing(now).any { it.remind } ||
        !demo && (schedule.billed.any { it.remind && it.day == today.dayOfMonth } || schedule.renewals.any { it.first.remind })
}
