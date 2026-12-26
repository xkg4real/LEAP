package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.LedgerView

/** 먼저 보여 줄 순서. */
enum class Priority { BILLING, DUE, LIMIT, REVIEW, PLAN }

/** 제안이 여는 화면. 이름이 저장한 제안의 [Idea.key]에 들어가므로 바꾸지 않는다. */
enum class IdeaPage { INSIGHTS, EXPENSE, ASSET_FORM, SPACE_DETAIL, BANK_FORM, ASSISTANT, GOAL_REVIEW, BILL, SUB }

/** [IdeaPage.ASSISTANT]로 이번 달 자금 계획을 연다. */
const val OPEN_PLAN = "open-plan"

/** 직접 적은 기록에서 고른 제안. 기록을 바꾸지 않고 확인할 화면만 연다. */
data class Idea(
    val priority: Priority, val title: String, val reason: String, val action: String, val icon: String,
    val page: IdeaPage, val id: String,
) {
    // Stable across refreshes. A reminder needs neither the original message nor the amount.
    val key get() = nameUuid("$page:$priority:$id")
    /** 이 제안을 목표 점검으로 예약할 때의 목표. */
    val goalId get() = id.takeIf { page == IdeaPage.GOAL_REVIEW }
    /** 점검으로 예약할 때 처음 적어 주는 이름. 금액이나 결제처 이름은 넣지 않는다. */
    val taskTitle get() = when (page) {
        IdeaPage.ASSISTANT -> "자금 계획 확인"
        IdeaPage.BANK_FORM -> "입출금 일정 확인"
        IdeaPage.ASSET_FORM -> "만기 확인"
        IdeaPage.SPACE_DETAIL -> "자산 금액 확인"
        else -> "결제 내역 확인"
    }
}

/** [idea]를 이미 예약한 점검. */
fun LedgerView.scheduledFor(idea: Idea): CheckTask? = tasks.firstOrNull {
    !it.done && (it.ideaKey == idea.key || idea.goalId != null && it.goalId == idea.goalId)
}

/** 오늘 숨긴 제안이 있는지. */
fun LedgerView.hasPausedIdeas(today: Long) = ideaPauses.any { it.value > today }

/**
 * 오늘 보여 줄 제안. 앱을 얼마나 썼는지나 잔액은 짐작하지 않는다.
 * [signals]와 [rows]는 결제 알림에서 찾은 내용이고, 알림을 읽지 않는 앱은 비워 둔다. [demo]는 체험용 기록이다.
 */
fun LedgerView.ideas(
    today: Long, signals: List<Signal> = emptyList(), rows: List<BankRow> = emptyList(),
    demo: Boolean = false, includePaused: Boolean = false,
): List<Idea> = buildList {
    val date = LocalDate.ofEpochDay(today)
    val thisMonth = YearMonth.from(date)
    val month = thisMonth.toString()
    val schedule = MonthSchedule(expenses, date)
    // A recharge linked to a review already has a dedicated action on Today.
    for (signal in signals) {
        if (signal.reviewId != null) continue
        val payment = signal.payment
        val amount = payment.price
        val (reason, action) = when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $amount 승인 알림" to "내역 확인"
            SignalKind.DUPLICATE -> "24시간 안에 $amount 승인 알림 2건" to "중복 확인"
            SignalKind.SEPARATE -> "다른 요금에 포함된 구독인데 $amount 결제됐어요" to "확인하기"
            SignalKind.INCREASE -> (if (signal.earlierMillis == null) "등록한 금액보다" else "직전 승인보다") + " ${payment.currency.format(payment.amount - requireNotNull(signal.previousAmount))} 늘었어요" to "비교하기"
            SignalKind.RECURRING -> "약 한 달 간격으로 승인 알림 ${signal.count}건 · 최근 $amount" to "검토하기"
        }
        val priority = if (signal.kind == SignalKind.RECURRING) Priority.REVIEW else Priority.BILLING
        add(Idea(priority, "${signal.name} 결제", reason, action, signal.merchantId, IdeaPage.INSIGHTS, signal.id))
    }
    if (!demo) for ((item, day) in schedule.renewals) {
        val reason = if (item.inTrial(today)) "무료 체험이 끝나고 ${shortDate(day, today)}에 ${item.price} 결제돼요"
            else "${shortDate(day, today)}에 ${item.price} 갱신 예정이에요"
        add(Idea(Priority.DUE, item.title, reason, "일정 확인", item.service, IdeaPage.EXPENSE, item.id))
    }
    for (item in holdings.filter { it.endsSoon(today) || it.ended(today) }.sortedBy { it.maturity }) {
        val day = if (item.maturity == today) "오늘" else "${shortDate(item.maturity!!, today)}에"
        val reason = when {
            item.ended(today) -> "만기가 지났어요. ${if (item.kind.debt) "연장하거나 갚은" else "옮기거나 연장한"} 뒤 금액을 새로 적어 주세요"
            item.kind.debt -> "$day 만기예요. 연장이나 상환 조건을 확인하세요"
            else -> "$day 만기예요. 자동 연장 여부와 금리를 확인하세요"
        }
        add(Idea(Priority.DUE, "${item.name} 만기", reason, "확인하기", "savings", IdeaPage.ASSET_FORM, item.id))
    }
    val stale = holdings.count { it.stale(today) && !it.ended(today) }
    if (stale > 0) add(Idea(Priority.PLAN, "자산 금액 확인", "한 달 넘게 확인하지 않은 금액이 ${stale}개 있어요", "확인하기", "bank",
        IdeaPage.SPACE_DETAIL, Space.ASSET.key))
    bankPlans.sortedBy { it.on(thisMonth) }.forEach { plan ->
        val day = plan.on(thisMonth)
        if (plan.checkedMonth != month && day <= date.dayOfMonth) {
            val savings = plan.kind == BankKind.SAVINGS
            add(Idea(Priority.DUE, "${plan.label} · ${day}일", "${won(plan.amount)} 일정 미확인",
                if (savings) "납입 확인" else "일정 확인", if (savings) "savings" else "bank",
                IdeaPage.BANK_FORM, "plan:${plan.id}"))
        }
    }
    val salary = rows.firstOrNull {
        it.event.kind == BankKind.SALARY && it.event.incoming && it.event.day in thisMonth.atDay(1).toEpochDay()..today &&
            it.linked == null && it.opposite == null
    }
    if (salary != null && bankPlans.none { it.kind == BankKind.SALARY && it.checkedMonth == month }) {
        val match = salary.similar
        // A due plan already has an action. A receipt alone never marks a salary as paid.
        if (match == null || match.on(thisMonth) > date.dayOfMonth) {
            add(Idea(Priority.REVIEW, "급여로 추정되는 입금", "${shortDate(salary.event.day, today)} · ${won(salary.event.amount)} 알림",
                "일정 대조", "income", IdeaPage.BANK_FORM, (if (match == null) "event:" else "match:") + salary.event.id))
        }
    }
    planSnapshot(today)?.let { plan ->
        val saved = spaces.flatMap { it.snapshots }.filter { it.month == thisMonth }
        val confirmed = bankPlans.filter { it.kind == BankKind.SALARY }.all { it.checkedMonth == month }
        val short = plan.unallocated < 0
        val changed = saved.isNotEmpty()
        if ((confirmed || short || changed) && saved.none { it.matches(plan) }) {
            val reason = when {
                short -> "등록한 지출과 저축 일정이 월급보다 ${won(-plan.unallocated)} 많아요"
                changed -> "보관한 계산과 이번 달 일정이 달라졌어요"
                plan.savings != null || plan.cma != null -> "저축에 ${won((plan.savings ?: 0) + (plan.cma ?: 0))} 배정"
                else -> "월급에서 정기지출 ${won(plan.expenses)} 차감"
            }
            add(Idea(if (short) Priority.LIMIT else Priority.PLAN, "이번 달 자금 계획", reason,
                "계획 보기", "bank", IdeaPage.ASSISTANT, OPEN_PLAN))
        }
    }
    for (goal in goals) {
        val progress = goal.progress(thisMonth, bankPlans, expenses)
        if (goal.kind.cap && progress.value > goal.target) {
            add(Idea(Priority.LIMIT, goal.title, progress.status, "상한 확인", "goal", IdeaPage.GOAL_REVIEW, goal.id))
        } else if (!goal.kind.cap && progress.remaining > 0) {
            // Compare the opening target with the entire plan, including already checked items.
            val scheduled = bankPlans.filter { it.id in goal.planIds && goal.kind.accepts(it) }.sumOf { it.amount }
            val needed = progress.monthly?.minus(scheduled)
            if (needed == null || needed > 0) {
                val reason = if (needed == null) progress.status else "이번 달 예정액 외에 ${won(needed)} 더 필요해요"
                add(Idea(Priority.PLAN, goal.title, reason, "계획 검토", "goal", IdeaPage.GOAL_REVIEW, goal.id))
            }
        }
    }
    if (demo && signals.isEmpty()) {
        schedule.active.filter { it.amount > it.previous }.maxByOrNull { it.amount - it.previous }?.let {
            add(Idea(Priority.REVIEW, "${it.title} 변동", "지난달보다 ${won(it.amount - it.previous)} 늘었어요",
                "비교하기", it.service, if (it.fixed) IdeaPage.BILL else IdeaPage.SUB, it.id))
        }
    }
}.filter { includePaused || (ideaPauses[it.key] ?: Long.MIN_VALUE) <= today }.sortedBy { it.priority }
