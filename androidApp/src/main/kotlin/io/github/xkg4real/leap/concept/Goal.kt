package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import java.time.YearMonth
import java.time.temporal.ChronoUnit

internal enum class GoalKind(val label: String) {
    COMBINED("통합 저축"), SAVINGS("적금"), CMA("CMA"), EXPENSE_CAP("정기지출 상한"), SUBSCRIPTION_CAP("구독 개수 상한");

    val cap get() = this == EXPENSE_CAP || this == SUBSCRIPTION_CAP
    fun accepts(plan: BankPlan): Boolean = when (plan.kind) {
        BankKind.SAVINGS -> this == SAVINGS || this == COMBINED
        BankKind.CMA -> this == CMA || this == COMBINED
        else -> false
    }
    fun format(value: Long) = if (this == SUBSCRIPTION_CAP) "${value}개" else bankWon(value)
}

internal data class Goal(
    val id: String,
    val title: String,
    val kind: GoalKind,
    val target: Long,
    val start: YearMonth,
    val deadline: YearMonth = start,
    val planIds: Set<String> = emptySet(),
    val history: Map<YearMonth, Long> = emptyMap(),
) {
    init {
        require(id.isNotBlank() && title.isNotBlank() && title.length <= 24 && !title.any { it.isISOControl() })
        require(!PrivateInput.mayContainSecret(title))
        require(target in 1L..(if (kind == GoalKind.SUBSCRIPTION_CAP) 99L else 999_999_999_999L))
        require(ChronoUnit.MONTHS.between(start, deadline) in 0..119L)
        require(planIds.none { it.isBlank() })
        require(!kind.cap || (history.isEmpty() && planIds.isEmpty()))
        require(history.all { (month, value) -> month in start..deadline && value in 1..999_999_999_999_999L })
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

internal data class GoalProgress(
    val value: Long,
    val remaining: Long,
    val months: Long,
    val monthly: Long?,
    val status: String,
) {
    fun percent(goal: Goal) = (value.coerceAtMost(goal.target) * 100 / goal.target).toInt()
}

internal fun ConceptUiState.goalProgress(goal: Goal): GoalProgress {
    val kind = goal.kind
    val history = goal.reconcile(currentMonth, bankPlans).history
    val value = when (kind) {
        GoalKind.EXPENSE_CAP -> total
        GoalKind.SUBSCRIPTION_CAP -> activeExpenses.count { !it.fixed && !it.included }.toLong()
        else -> history.filterKeys { it <= currentMonth }.values.sum()
    }
    val remaining = (goal.target - value).coerceAtLeast(0L)
    val months = if (kind.cap) 0L else (ChronoUnit.MONTHS.between(currentMonth, goal.deadline) + 1).coerceAtLeast(0)
    // Freeze the monthly target at the opening shortfall. A payment this month
    // counts towards that target, it must not trigger a second contribution.
    val opening = remaining + (history[currentMonth] ?: 0L)
    val monthly = if (months > 0 && remaining > 0) (opening + months - 1) / months else null
    val status = when {
        kind.cap && value > goal.target -> "상한보다 ${kind.format(value - goal.target)} 많아요"
        kind.cap -> "상한까지 ${kind.format(remaining)} 남았어요"
        remaining == 0L -> "저축 목표를 달성했어요"
        monthly == null -> "기한이 지났어요. ${bankWon(remaining)} 남았어요"
        else -> "남은 ${bankWon(remaining)} · 이번 달 포함 ${months}개월\n월초 기준 월 목표 ${bankWon(monthly)}"
    }
    return GoalProgress(value, remaining, months, monthly, status)
}

internal fun ConceptUiState.goalContext(id: String): Pair<String, String>? {
    val goal = goals.singleOrNull { it.id == id } ?: return null
    val progress = goalProgress(goal)
    val kind = goal.kind
    val basis = if (kind.cap) "${month}월 등록 기준" + if (kind == GoalKind.EXPENSE_CAP && foreign.isNotEmpty()) " · 외화 제외" else "" else "${goal.deadline}까지 직접 확인한 일정 기준"
    return goal.title to "${kind.label} · $basis\n${kind.format(progress.value)} / ${kind.format(goal.target)}\n${progress.status}"
}
