package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth

enum class GoalKind(val label: String) {
    COMBINED("통합 저축"), SAVINGS("적금"), CMA("CMA"), EXPENSE_CAP("정기지출 상한"), SUBSCRIPTION_CAP("구독 개수 상한");

    val cap get() = this == EXPENSE_CAP || this == SUBSCRIPTION_CAP
    fun accepts(plan: BankPlan): Boolean = when (plan.kind) {
        BankKind.SAVINGS -> this == SAVINGS || this == COMBINED
        BankKind.CMA -> this == CMA || this == COMBINED
        else -> false
    }
    fun format(value: Long) = if (this == SUBSCRIPTION_CAP) "${value}개" else won(value)
}

data class Goal(
    val id: String,
    val title: String,
    val kind: GoalKind,
    val target: Long,
    val start: YearMonth,
    val deadline: YearMonth = start,
    val planIds: Set<String> = emptySet(),
    val history: Map<YearMonth, Long> = emptyMap(),
    // 일정 외에 실제로 납입했다고 직접 확인한 월 누계. 제안만으로 바뀌지 않는다.
    val additional: Map<YearMonth, Long> = emptyMap(),
) {
    init {
        require(id.isNotBlank() && title.isNotBlank() && title.length <= 24 && !title.any { it.isISOControl() })
        require(!PrivateInput.mayContainSecret(title))
        require(target in 1L..(if (kind == GoalKind.SUBSCRIPTION_CAP) 99L else 999_999_999_999L))
        require(start.monthsUntil(deadline) in 0..119L)
        require(planIds.none { it.isBlank() })
        require(!kind.cap || (history.isEmpty() && additional.isEmpty() && planIds.isEmpty()))
        require(additional.all { (month, value) -> month in start..deadline && value in 1..SavingsRule.MAX_AMOUNT })
        require(history.all { (month, value) -> month in start..deadline && value in 1..999_999_999_999_999L })
    }

    fun confirmedTotals() = (history.keys + additional.keys).associateWith {
        (history[it] ?: 0L) + (additional[it] ?: 0L)
    }

    // Capture only user-confirmed plan amounts. Editing or unchecking a plan replaces this
    // month's snapshot, never older months. No balance, bank notification or transfer enters it.
    fun reconcile(month: YearMonth, plans: List<BankPlan>): Goal {
        if (kind.cap) return this
        val linked = plans.filter { it.id in planIds && kind.accepts(it) }
        val ids = linked.mapTo(mutableSetOf()) { it.id }
        if (month !in start..deadline) return copy(planIds = ids)
        val events = mutableSetOf<String>()
        val total = linked.distinctBy { it.id }.filter {
            it.checkedMonth == month.toString() && (it.eventId?.let(events::add) ?: true)
        }.sumOf { it.amount }
        return copy(planIds = ids, history = if (total > 0) history + (month to total) else history - month)
    }
}

data class GoalProgress(
    val value: Long,
    val remaining: Long,
    val months: Long,
    val monthly: Long?,
    val status: String,
) {
    fun percent(goal: Goal) = (value.coerceAtMost(goal.target) * 100 / goal.target).toInt()
}

/** [month]은 이번 달이다. 상한은 등록한 정기지출로, 저축은 사용자가 확인한 일정으로만 계산한다. */
fun Goal.progress(month: YearMonth, plans: List<BankPlan>, expenses: List<Expense>): GoalProgress {
    val history = reconcile(month, plans).confirmedTotals()
    val value = when (kind) {
        GoalKind.EXPENSE_CAP -> expenses.filter { it.billedIn(month) }.wonTotal()
        GoalKind.SUBSCRIPTION_CAP -> expenses.count { it.activeIn(month) && !it.fixed && !it.included }.toLong()
        else -> history.filterKeys { it <= month }.values.sum()
    }
    val remaining = (target - value).coerceAtLeast(0L)
    val months = if (kind.cap) 0L else (month.monthsUntil(deadline) + 1).coerceAtLeast(0)
    // Freeze the monthly target at the opening shortfall. A payment this month
    // counts towards that target, it must not trigger a second contribution.
    val opening = remaining + (history[month] ?: 0L)
    val monthly = if (months > 0 && remaining > 0) (opening + months - 1) / months else null
    val status = when {
        kind.cap && value > target -> "상한보다 ${kind.format(value - target)} 많아요"
        kind.cap -> "상한까지 ${kind.format(remaining)} 남았어요"
        remaining == 0L -> "저축 목표를 달성했어요"
        monthly == null -> "기한이 지났어요. ${won(remaining)} 남았어요"
        else -> "남은 ${won(remaining)} · 이번 달 포함 ${months}개월\n월초 기준 월 목표 ${won(monthly)}"
    }
    return GoalProgress(value, remaining, months, monthly, status)
}

/** 개수 상한에서 세지 않은 구독 수. 다른 요금에 포함돼 따로 내지 않는 구독은 개수에 넣지 않는다. */
fun Goal.leftOut(month: YearMonth, expenses: List<Expense>) =
    if (kind == GoalKind.SUBSCRIPTION_CAP) expenses.count { it.activeIn(month) && !it.fixed && it.included } else 0

/** 목표를 열고 질문할 때 답으로 쓰는 제목과 내용. */
fun Goal.context(month: YearMonth, plans: List<BankPlan>, expenses: List<Expense>): Pair<String, String> {
    val progress = progress(month, plans, expenses)
    val foreign = kind == GoalKind.EXPENSE_CAP && expenses.filter { it.billedIn(month) }.foreign().isNotEmpty()
    val basis = if (kind.cap) "${month.monthValue}월 등록 기준" + (if (foreign) " · 외화 제외" else "") + leftOut(month, expenses).let { if (it > 0) " · 다른 요금에 포함된 ${it}개 제외" else "" } else if (additional.isEmpty()) "${deadline}까지 직접 확인한 일정 기준"
        else "${deadline}까지 직접 확인한 일정과 추가 납입 기준"
    return title to "${kind.label} · $basis\n${kind.format(progress.value)} / ${kind.format(target)}\n${progress.status}"
}
