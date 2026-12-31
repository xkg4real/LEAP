package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.followup.canReviewPayment
import io.github.xkg4real.leap.automation.BankPlan

internal fun ConceptUiState.pendingTasks() = pendingTasks(today)

@Composable
internal fun TaskPreview(c: Concept) {
    val pending = c.state.pendingTasks().sortedByDescending { it.cancelCheck != null }
    if (pending.isEmpty()) return
    Panel {
        Section("다음 점검", "전체 ${pending.size}건") { c.open(Page.TASKS) }
        Gap(6)
        for (task in pending.take(2)) {
            LineItem(task.cancelCheck?.let { "${it.service.name} 해지 결과 확인" } ?: task.title, task.whenLabel(c.state.today), icon = "task") { c.open(Page.TASKS, task.id) }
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
            LineItem(task.cancelCheck?.let { "${it.service.name} 해지 결과 확인" } ?: task.title, task.whenLabel(c.state.today), icon = "task") { c.open(Page.TASKS, task.id) }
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
        else "확인한 결과를 기록해요. 이체나 구독 해지를 실행하지 않아요.", Modifier.padding(horizontal = 12.dp))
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
    for (task in pending) key(task.id) {
        if (task.cancelCheck != null) CancelResult(c, task)
        else PendingTask(c, task, sources[task.ideaKey], plans[task.ideaKey])
    }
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
            val related = s.planGoals.singleOrNull { plan.id in it.planIds && (goal == null || it.id == goal.id) }
            if (related != null && task.nextDue(s.today) <= s.today) GoalSavingsReview(c, related, offerCheck = false)
            BankHandoff(c, plan)
            if (s.canReviewPayment(plan, task, s.today)) {
                Note("은행에서 이번 달 출금을 확인했다면 납입과 점검을 함께 기록할 수 있어요. 이체는 실행하지 않아요.")
                Gap(10)
                Secondary("${won(plan.amount)} 출금 확인 · 점검 완료", enabled = !c.vm.saving) {
                    c.vm.reviewPayment(plan, task, s.today) { undo ->
                        c.done("이번 달 출금 확인과 점검을 기록했어요.") { undo { ok ->
                            if (!ok) c.vm.error = "기록이 바뀌어 되돌리지 못했어요."
                        } }
                    }
                }
            } else Note("은행 앱에서 실제 거래를 확인해 주세요. 검토 완료는 점검 기록에만 남아요.")
        } else if (source != null) {
            LineItem(source.title, source.reason, source.action, c.state.icon(source), accent = true) {
                c.open(source.route, source.id)
            }
        } else if (task.ideaKey != null) {
            Note("기록이 바뀌어 원래 제안은 더 이상 표시되지 않아요.")
        }
        if (task.nextDue(s.today) <= s.today) {
            Gap(14)
            if (plan != null && s.canReviewPayment(plan, task, s.today)) {
                TextAction("점검만 마치기", flush = true) { confirming = true }
            } else Secondary("검토 완료", enabled = !c.vm.saving) { confirming = true }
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

/** 기록만 이어서 처리한다. 이 화면은 해지 실행 경로를 갖지 않는다. */
@Composable
private fun CancelResult(c: Concept, task: CheckTask) {
    val mark = task.cancelCheck ?: return
    val busy = c.nav.browsing != null || cancelPilot?.state is io.github.xkg4real.leap.outside.PilotState.Running
    val charge = c.state.expenses.singleOrNull { it.id == mark.chargeId && it.service == mark.serviceId }
    val title = charge?.title ?: mark.service.name
    Panel(bottom = 16) {
        Section("$title 해지 결과 확인")
        Gap(6)
        Note("${mark.channel.label} · ${date(task.dueDay, c.state.today)} 시작")
        Note("다음 결제 예정일 · ${date(mark.nextBill, c.state.today)}", color = blue)
        Gap(10)
        if (busy) {
            Note("해지 진행 중이에요. 진행이 끝나면 결과를 확인해 주세요.")
        } else {
            Note("신청 내역이나 확인 메일을 먼저 확인해 주세요. 결과를 기록해도 해지를 다시 요청하지 않아요.")
            Gap(12)
            if (charge != null) Secondary("해지 신청을 확인했어요", enabled = !c.vm.saving) {
                c.vm.resolveCancellation(task) { result ->
                    when (result) {
                        is Recorded.Done -> c.done("다음 결제일에 청구 여부를 확인할 수 있어요.") {
                            result.undo { if (!it) c.vm.error = "기록이 바뀌어 되돌리지 못했어요." }
                        }
                        is Recorded.Failed -> c.vm.error = result.reason
                    }
                }
            } else Note("등록했던 구독이 없어졌어요. 결제처에서 결과를 확인해 주세요.")
            TextAction("이 점검만 지우기", accessibilityLabel = "$title 해지 결과 점검만 지우기", flush = true) {
                c.vm.dismissCancellation(task)
            }
        }
    }
    Gap(12)
}
