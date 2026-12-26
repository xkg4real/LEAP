package io.github.xkg4real.leap.concept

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
