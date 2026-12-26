package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.monthlyPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.LedgerView

/** 자금 계획에서 검토할 목표. 저축 목표가 여럿이면 말없이 하나를 고르지 않는다. */
fun LedgerView.planGoals(month: YearMonth): List<Goal> = goals.filter { !it.kind.cap && month in it.start..it.deadline }

fun LedgerView.planGoalLabel(month: YearMonth): String {
    val matches = planGoals(month)
    return when (matches.size) {
        0 -> "목표 만들기"
        1 -> "${matches.single().title} 목표 검토"
        else -> "검토할 목표 선택"
    }
}

/** 끝내지 않은 점검을 확인할 날이 가까운 순서로 돌려준다. */
fun LedgerView.pendingTasks(today: Long): List<CheckTask> = tasks.filterNot { it.done }.sortedBy { it.nextDue(today) }

fun LedgerView.nextCheck(goalId: String, today: Long): CheckTask? = pendingTasks(today).firstOrNull { it.goalId == goalId }

internal fun LedgerView.linkedSpace(goalId: String): CustomSpace? = spaces.firstOrNull { goalId in it.goalIds }

/** 자금 계획을 보관할 공간의 이름. 이름이 같다는 까닭만으로 연결하지 않은 공간에 넣지 않는다. */
fun LedgerView.targetSpaceTitle(goalId: String): String {
    linkedSpace(goalId)?.let { return it.title }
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

/** 이번 달 전체 자금 계획. 월급이나 정기지출이 없으면 계산하지 않는다. */
fun LedgerView.planSnapshot(today: Long): PlanSnapshot? {
    val plan = monthlyPlan(MonthSchedule(expenses, LocalDate.ofEpochDay(today)).charges, bankPlans) ?: return null
    return PlanSnapshot(today, plan.salary, plan.expenses, plan.savings, plan.cma)
}

/** "오늘 · 한 번", "9월 5일 · 미확인 · 매월 5일" */
fun CheckTask.whenLabel(today: Long): String {
    val day = nextDue(today)
    val due = when {
        day == today -> "오늘"
        day < today -> "${shortDate(day, today)} · 미확인"
        else -> shortDate(day, today)
    }
    return "$due · " + if (monthly) "매월 ${anchorDay}일" else "한 번"
}
