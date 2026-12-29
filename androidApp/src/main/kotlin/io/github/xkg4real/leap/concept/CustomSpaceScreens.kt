package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

@Composable
internal fun CustomSpaces(c: Concept) {
    val state = c.state
    Panel {
        Section("맞춤 공간")
        Gap(if (state.spaces.isEmpty()) 8 else 4)
        if (state.spaces.isEmpty()) Note("일정과 목표, 자금 계획을 한곳에 모아 보세요. 목표 없이 시작해도 돼요.")
        for (space in state.spaces) {
            LineItem(space.title, "목표 ${space.goalIds.size}개 · 일정 ${space.planIds.size}건 · 계획 ${space.snapshots.size}개",
                icon = "space") { c.open(Page.CUSTOM_SPACE, space.id) }
        }
        TextAction("새로운 공간 만들기", flush = true) { c.open(Page.SPACE_FORM) }
    }
    // Goals created before independent spaces existed keep their previous shortcut.
    val linked = state.spaces.flatMapTo(mutableSetOf()) { it.goalIds }
    val other = state.goals.filterNot { it.id in linked }
    if (other.isNotEmpty()) {
        Gap(12)
        Panel(bottom = 18) {
            Section("공간에 담지 않은 목표")
            Gap(4)
            for (goal in other) {
                LineItem(goal.title, goal.kind.label, icon = goal.kind.icon) { c.open(Page.GOALS, goal.id) }
                GoalBar(goal, state.goalProgress(goal))
                Gap(8)
            }
        }
    }
}

@Composable
internal fun Unavailable(c: Concept) {
    Gap(16)
    Note("연결한 항목이 사라졌어요. 이전 화면에서 다시 선택해 주세요.")
    Gap(12)
    Secondary("돌아가기", onClick = c::back)
}

@Composable
internal fun SnapshotValues(plan: PlanSnapshot) {
    fun amount(value: Long?) = value?.let(::bankWon) ?: "미등록"
    for ((name, value) in listOf("월급" to plan.salary, "정기지출" to plan.expenses,
        "적금 납입" to plan.savings, "CMA 이체" to plan.cma)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Note(name, Modifier.weight(1f))
            Text(amount(value), style = MaterialTheme.typography.titleSmall, color = ink)
        }
    }
    Rule()
    Gap(10)
    val over = plan.unallocated < 0
    Note(if (over) "월급을 초과한 금액" else "생활비 차감 전 남은 금액")
    Text(bankWon(abs(plan.unallocated)), color = if (over) danger else blue, style = MaterialTheme.typography.titleLarge)
    Gap(6)
    Hint("생활비, 변동지출, 기타 이체, 외화 결제는 빠져 있어요. 실제 잔액이나 저축 가능액과 달라요.")
}

private val snapshotDate = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREA)
internal val PlanSnapshot.dateLabel get() = LocalDate.ofEpochDay(day).format(snapshotDate)

@Composable
private fun SavedCalculation(c: Concept, space: CustomSpace, snapshot: PlanSnapshot, current: PlanSnapshot?) {
    var expanded by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val status = snapshot.status(current, c.state.currentMonth)
    LineItem("${snapshot.dateLabel} · 전체 재정", status, if (expanded) "접기" else "보기", "history", true) {
        expanded = !expanded
    }
    if (expanded) {
        SnapshotValues(snapshot)
        TextAction("저장한 계산 삭제", danger = true, flush = true) { deleting = true }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false }, containerColor = paper, title = { Section("저장한 계산을 삭제할까요?") },
            text = { Note("이 공간의 ${snapshot.dateLabel} 계산만 지워져요. 원래 일정과 목표는 유지돼요.") },
            confirmButton = { TextAction("삭제", danger = true) {
                deleting = false
                c.vm.saveSpace(space.copy(snapshots = space.snapshots - snapshot)) { c.feedback("저장한 계산을 삭제했어요.") }
            } }, dismissButton = { TextAction("취소") { deleting = false } })
    }
}

@Composable
internal fun CustomSpaceDetail(c: Concept) {
    val s = c.state
    val space = s.spaces.singleOrNull { it.id == c.route.id } ?: return Unavailable(c)
    val goals = s.goals.filter { it.id in space.goalIds }
    val plans = s.bankPlans.filter { it.id in space.planIds }
    val linked = s.tasks.filter { it.goalId in space.goalIds }
    val tasks = linked.filterNot { it.done }.sortedBy { it.nextDue(s.today) }
    val recent = linked.filter { it.completedDays.isNotEmpty() }.maxByOrNull { it.completedDays.first() }
    val current = remember(s.today, s.thisMonth, s.bankPlans) { s.planSnapshot() }
    var deleting by remember { mutableStateOf(false) }
    PageTitle(space.title, "공간 편집") { c.open(Page.SPACE_FORM, space.id) }
    if (goals.isEmpty() && plans.isEmpty() && space.snapshots.isEmpty()) {
        Panel {
            Section("어떤 항목을 모아 볼까요?")
            Gap(8)
            Note("이 공간에 목표나 입출금 일정을 연결해 보세요.")
            TextAction("항목 연결하기", flush = true) { c.open(Page.SPACE_FORM, space.id) }
        }
        Gap(12)
    }
    for (goal in goals) {
        val watched = tasks.any { it.goalId == goal.id }
        Panel(top = 8, bottom = if (watched) 20 else 8) {
            LineItem(goal.title, goal.kind.label, icon = goal.kind.icon) { c.open(Page.GOALS, goal.id) }
            GoalBar(goal, s.goalProgress(goal))
            if (!watched) {
                Gap(4)
                TextAction("점검 예약", accessibilityLabel = "${goal.title} 점검 예약", flush = true) {
                    c.open(Page.TASK_FORM, "goal:${goal.id}")
                }
            }
        }
        Gap(12)
    }
    if (tasks.isNotEmpty() || recent != null) {
        Panel {
            Section("목표 점검")
            Gap(4)
            for (task in tasks) {
                val due = task.nextDue(s.today)
                LineItem(task.title, date(due, c.state.today) + if (task.monthly) " · 매월" else " · 한 번",
                    if (due <= s.today) "확인" else "예정", "task", true) { c.open(Page.TASKS, task.id) }
            }
            if (recent != null) {
                LineItem(recent.title, "${date(recent.completedDays.first(), c.state.today)} · 최근 점검 완료", icon = "check") {
                    c.open(Page.TASK_FORM, recent.id)
                }
            }
        }
        Gap(12)
    }
    if (plans.isNotEmpty()) {
        Panel {
            Section("연결한 입출금 일정")
            Gap(4)
            for (plan in plans.sortedBy { it.on(s.currentMonth) }) {
                LineItem(plan.label, "${plan.kind.title} · ${plan.on(s.currentMonth)}일", bankWon(plan.amount),
                    icon = plan.kind.icon) { c.open(Page.BANK_FORM, "plan:${plan.id}") }
            }
        }
        Gap(12)
    }
    Panel {
        Section("저장한 계획")
        Gap(if (space.snapshots.isEmpty()) 8 else 4)
        if (space.snapshots.isEmpty()) Note("전체 자금 계획을 저장하면 당시 계산을 다시 볼 수 있어요.")
        for (snapshot in space.snapshots) key(snapshot.day) {
            SavedCalculation(c, space, snapshot, current)
        }
        if (current != null) {
            TextAction("이번 달 전체 자금 계획 검토", flush = true) { c.open(Page.SAVE_PLAN, "space:${space.id}") }
        } else {
            Note("월급과 정기지출을 등록한 뒤 계산을 저장할 수 있어요.")
        }
    }
    Gap(12)
    Box(Modifier.padding(horizontal = 12.dp)) { TextAction("공간 삭제", danger = true, flush = true) { deleting = true } }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, containerColor = paper, title = { Section("공간을 삭제할까요?") },
        text = { Note("이 공간과 저장한 계산이 지워져요. 연결한 목표와 일정, 점검 예약은 유지돼요.") },
        confirmButton = { TextAction("삭제", danger = true) {
            deleting = false
            c.vm.deleteSpace(space.id) {
                c.back()
                c.feedback("공간을 삭제했어요.")
            }
        } }, dismissButton = { TextAction("취소") { deleting = false } })
    Gap(18)
}
