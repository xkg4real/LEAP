package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankPlan

internal fun ConceptUiState.pendingTasks() = pendingTasks(today)

@Composable
internal fun TaskPreview(c: Concept) {
    val pending = c.state.pendingTasks()
    if (pending.isEmpty()) return
    Panel {
        Section("다음 점검", "전체 ${pending.size}건") { c.open(Page.TASKS) }
        Gap(6)
        for (task in pending.take(2)) {
            LineItem(task.title, task.whenLabel(c.state.today), icon = "task") { c.open(Page.TASKS, task.id) }
        }
    }
    Gap(12)
}

@Composable
internal fun TaskActivity(c: Concept) {
    val due = c.state.pendingTasks().filter { it.nextDue(c.state.today) <= c.state.today }
    if (due.isEmpty()) return
    Panel {
        Section("확인할 점검 일정")
        Gap(4)
        for (task in due) {
            LineItem(task.title, task.whenLabel(c.state.today), icon = "task") { c.open(Page.TASKS, task.id) }
        }
    }
    Gap(12)
}

@Composable
internal fun Tasks(c: Concept) {
    val s = c.state
    val pending = s.pendingTasks().sortedByDescending { it.id == c.route.id }
    val history = s.tasks.flatMap { task -> task.completedDays.map { it to task } }.sortedByDescending { it.first }
    var expanded by remember { mutableStateOf(false) }
    PageTitle("예정된 점검", "점검 추가") { c.open(Page.TASK_FORM) }
    Note(if (s.demo) "예시 내역에만 반영돼요. 실제 알림을 보내지 않아요."
        else "확인한 날짜만 기록해요. 이체나 구독 해지를 실행하지 않아요.", Modifier.padding(horizontal = 12.dp))
    Gap(16)
    if (pending.isEmpty()) {
        Panel(bottom = 20) {
            Section("예정된 점검이 없어요")
            Gap(8)
            Note("다음 달 명세서나 저축 목표를 다시 확인할 날을 정해 보세요.")
            Gap(14)
            Primary(if (history.isEmpty()) "첫 점검 예약" else "다음 점검 예약") { c.open(Page.TASK_FORM) }
        }
        Gap(14)
    }
    val sources = if (pending.any { it.ideaKey != null }) {
        c.vm.ideas(includePaused = true).associateBy { it.key }
    } else emptyMap()
    val plans = if (pending.any { it.ideaKey != null }) s.bankPlans.associateBy { it.reviewKey } else emptyMap()
    for (task in pending) key(task.id) { PendingTask(c, task, sources[task.ideaKey], plans[task.ideaKey]) }
    if (history.isNotEmpty()) {
        Panel {
            Section("지난 점검")
            Gap(4)
            @Composable fun rows(done: List<Pair<Long, CheckTask>>) {
                for ((day, task) in done) LineItem(task.title, "${date(day, c.state.today)} · 검토 완료", icon = "check") {
                    c.open(Page.TASK_FORM, task.id)
                }
            }
            rows(history.take(5))
            Unfold(expanded) { rows(history.drop(5)) }
            if (history.size > 5) TextAction(if (expanded) "접기" else "전체 ${history.size}건 보기", flush = true) { expanded = !expanded }
        }
    }
    Gap(24)
}

@Composable
private fun PendingTask(c: Concept, task: CheckTask, source: Idea?, plan: BankPlan?) {
    val s = c.state
    var confirming by remember(task) { mutableStateOf(false) }
    Panel(bottom = 16) {
        Section(task.title, "수정", accessibilityLabel = "${task.title} 점검 수정") { c.open(Page.TASK_FORM, task.id) }
        Gap(4)
        Note(task.whenLabel(s.today), color = blue)
        Note(when {
            s.demo -> "체험용 점검"
            !task.remind -> "앱에서만 확인"
            !s.reminders || !c.vm.notificationAllowed -> "알림 꺼짐"
            c.vm.notificationIssue -> "알림 예약 확인 필요"
            else -> "오전 9시 무렵 알림"
        })
        val goal = s.goals.find { it.id == task.goalId }
        if (goal != null) LineItem(goal.title, "연결한 목표 보기", icon = goal.kind.icon) { c.open(Page.GOALS, goal.id) }
        if (plan != null) {
            LineItem(plan.label, "매월 ${plan.day}일 · 예정액 ${won(plan.amount)}", "일정 확인", icon = "bank", accent = true) {
                c.open(Page.BANK_FORM, "plan:${plan.id}")
            }
            Note("은행 앱에서 실제 거래를 확인해 주세요. 검토 완료는 점검 기록에만 남아요.")
        } else if (source != null) {
            LineItem(source.title, source.reason, source.action, c.state.icon(source), accent = true) {
                c.open(source.route, source.id)
            }
        } else if (task.ideaKey != null) {
            Note("기록이 바뀌어 원래 제안은 더 이상 표시되지 않아요.")
        }
        if (task.nextDue(s.today) <= s.today) {
            Gap(14)
            Secondary("검토 완료", enabled = !c.vm.saving) { confirming = true }
        }
    }
    Gap(12)
    if (confirming) {
        val checked = task.complete(s.today)
        val next = if (task.monthly) " 다음 점검일은 ${date(checked.dueDay, c.state.today)}이에요." else ""
        AlertDialog(onDismissRequest = { confirming = false }, containerColor = paper,
            title = { Section("‘${task.title}’ 검토를 마쳤나요?") },
            text = { Note("점검 기록만 남겨요. 납입 확인과 목표 달성률은 바뀌지 않아요.$next") },
            confirmButton = { TextAction("검토 기록") {
                confirming = false
                c.vm.saveTask(checked) { c.done("오늘 점검을 마쳤어요.$next") }
            } },
            dismissButton = { TextAction("나중에") { confirming = false } },
        )
    }
}
