package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.monthlyPlan
import java.util.UUID

/** Candidate selection is deterministic. Never silently pick one of several savings goals. */
internal val ConceptUiState.planGoals: List<Goal>
    get() = goals.filter { !it.kind.cap && currentMonth in it.start..it.deadline }

internal fun ConceptUiState.planGoalLabel() = when (planGoals.size) {
    0 -> "목표 만들기"
    1 -> "${planGoals.single().title} 목표 검토"
    else -> "검토할 목표 선택"
}

internal const val PLAN_DRAFT = "new-from-plan"
internal const val OPEN_PLAN = "open-plan"

internal fun Concept.openPlanGoal() {
    val matches = state.planGoals
    when (matches.size) {
        0 -> open(Page.GOAL_FORM, PLAN_DRAFT)
        1 -> open(Page.GOAL_REVIEW, matches.single().id)
        else -> open(Page.GOAL_PICKER)
    }
}

internal fun ConceptUiState.nextCheck(goal: Goal) =
    tasks.filter { it.goalId == goal.id && !it.done }.minByOrNull { it.nextDue(today) }

internal fun Concept.openGoalCheck(goal: Goal) {
    val task = state.nextCheck(goal)
    if (task == null) open(Page.TASK_FORM, "goal:" + goal.id)
    else open(Page.TASKS, task.id)
}

private fun ConceptUiState.destination(goalId: String) = spaces.firstOrNull { goalId in it.goalIds }

// Use a linked collection or create a new one. A matching name does not imply consent to link.
internal fun ConceptUiState.targetSpaceTitle(goalId: String): String {
    destination(goalId)?.let { return it.title }
    val base = goals.firstOrNull { it.id == goalId }?.title ?: "자금 계획"
    val taken = spaces.mapTo(mutableSetOf()) { it.title }
    if (base !in taken) return base
    var n = 2
    while (true) {
        val suffix = " ($n)"
        val name = base.take(24 - suffix.length).trimEnd() + suffix
        val candidate = if (PrivateInput.mayContainSecret(name)) "자금 계획$suffix" else name
        if (candidate !in taken) return candidate
        n++
    }
}

internal fun ConceptUiState.withTask(task: CheckTask, savePlan: Boolean): ConceptUiState {
    val next = copy(tasks = tasks.filterNot { it.id == task.id } + task)
    if (!savePlan) return next
    val goalId = requireNotNull(task.goalId)
    val goal = goals.single { it.id == goalId }
    val space = destination(goalId) ?: CustomSpace(
        id = UUID.randomUUID().toString(), title = targetSpaceTitle(goalId),
        goalIds = setOf(goalId), planIds = goal.planIds,
    )
    return next.withSpace(space.withSnapshot(requireNotNull(planSnapshot())))
}

internal fun ConceptUiState.withSpace(space: CustomSpace) =
    copy(spaces = if (spaces.any { it.id == space.id }) spaces.map { if (it.id == space.id) space else it }
        else listOf(space) + spaces)

// Deletion only removes the link. Snapshots and independent reminders belong to the user.
internal fun ConceptUiState.withGoals(updated: List<Goal>): ConceptUiState {
    val kept = updated.mapTo(mutableSetOf()) { it.id }
    return copy(goals = updated,
        tasks = tasks.map { if (it.goalId == null || it.goalId in kept) it else it.copy(goalId = null) },
        spaces = spaces.map { it.copy(goalIds = it.goalIds.intersect(kept)) },
    )
}

internal fun ConceptUiState.planSnapshot(): PlanSnapshot? {
    val plan = monthlyPlan(charges, bankPlans) ?: return null
    return PlanSnapshot(today, plan.salary, plan.expenses, plan.savings, plan.cma)
}
