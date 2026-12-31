package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.Entry

internal const val PLAN_DRAFT = "new-from-plan"

internal val ConceptUiState.planGoals: List<Goal> get() = planGoals(currentMonth)
internal fun ConceptUiState.planGoalLabel() = planGoalLabel(currentMonth)
internal fun ConceptUiState.nextCheck(goal: Goal) = nextCheck(goal.id, today)
internal fun ConceptUiState.planSnapshot() = planSnapshot(today)

internal fun Concept.openPlanGoal() {
    val matches = state.planGoals
    when (matches.size) {
        0 -> open(Page.GOAL_FORM, PLAN_DRAFT)
        1 -> open(Page.GOAL_REVIEW, matches.single().id)
        else -> open(Page.GOAL_PICKER)
    }
}

internal fun Concept.openGoalCheck(goal: Goal) {
    val task = state.nextCheck(goal)
    if (task == null) open(Page.TASK_FORM, "goal:" + goal.id)
    else open(Page.TASKS, task.id)
}

/** 대상과 날짜가 하나로 정해질 때만 한 번에 예약한다. 기존 점검을 옮기거나 덮어쓰지 않는다. */
internal fun ConceptUiState.monthlySavingCheck(goal: Goal): Entry.Task? {
    if (goal !in planGoals || nextCheck(goal) != null || goalProgress(goal).remaining == 0L) return null
    val plan = bankPlans.singleOrNull { it.id in goal.planIds && goal.kind.accepts(it) } ?: return null
    if (tasks.any { !it.done && it.ideaKey == plan.reviewKey }) return null
    val first = currentMonth.atDay(plan.on(currentMonth)).toEpochDay()
    val month = if (first < today || plan.confirmed(currentMonth)) currentMonth.plusMonths(1) else currentMonth
    if (month > goal.deadline) return null
    return Entry.Task(null, "월 저축 점검", month.atDay(plan.on(month)).toEpochDay(), true,
        goalId = goal.id, day = plan.day, basis = this, planId = plan.id)
}
