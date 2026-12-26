package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.entry.TaskInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import java.util.UUID

private fun ConceptUiState.pendingTasks() = pendingTasks(today)

@Composable
internal fun TaskPreview(c: Concept) {
    val pending = c.state.pendingTasks()
    if (pending.isEmpty()) return
    Panel(top = 12, bottom = 8) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section("다음 점검", Modifier.weight(1f))
            TextAction("전체 ${pending.size}건") { c.open(Page.TASKS) }
        }
        for (task in pending.take(2)) {
            LineItem(task.title, task.whenLabel(c.state.today), icon = "calendar") { c.open(Page.TASKS, task.id) }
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
        for (task in due) {
            LineItem(task.title, task.whenLabel(c.state.today), icon = "calendar") { c.open(Page.TASKS, task.id) }
        }
    }
    Gap(14)
}

@Composable
internal fun Tasks(c: Concept) {
    val s = c.state
    val pending = s.pendingTasks().sortedByDescending { it.id == c.route.id }
    val history = s.tasks.flatMap { task -> task.completedDays.map { it to task } }.sortedByDescending { it.first }
    var expanded by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Title("예정된 점검", Modifier.weight(1f))
        TextAction("점검 추가") { c.open(Page.TASK_FORM) }
    }
    Gap(8)
    Note(if (s.demo) "예시 내역에만 반영돼요. 실제 알림을 보내지 않아요."
        else "확인한 날짜만 기록해요. 이체나 구독 해지를 실행하지 않아요.")
    Gap(16)
    if (pending.isEmpty()) {
        Panel(bottom = 20) {
            Section("예정된 점검이 없어요")
            Gap(8)
            Note("다음 달 명세서나 저축 목표를 다시 확인할 날을 정해 보세요.")
        }
        Gap(14)
    }
    val sources = if (pending.any { it.ideaKey != null }) {
        s.ideas(c.vm.signals, c.vm.bankRows, includePaused = true).associateBy { it.key }
    } else emptyMap()
    for (task in pending) key(task.id) { PendingTask(c, task, sources[task.ideaKey]) }
    if (history.isNotEmpty()) {
        Gap(8)
        Section("지난 점검")
        Gap(8)
        Panel(top = 8) {
            for ((day, task) in if (expanded) history else history.take(5)) {
                LineItem(task.title, "${date(day, c.state.today)} · 검토 완료", icon = "check") {
                    c.open(Page.TASK_FORM, task.id)
                }
            }
            if (history.size > 5) TextAction(if (expanded) "접기" else "전체 ${history.size}건 보기") { expanded = !expanded }
        }
    }
    Gap(24)
}

@Composable
private fun PendingTask(c: Concept, task: CheckTask, source: Idea?) {
    val s = c.state
    var confirming by remember(task) { mutableStateOf(false) }
    Panel(bottom = 16) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Section(task.title, Modifier.weight(1f))
            TextAction("수정", accessibilityLabel = "${task.title} 점검 수정") { c.open(Page.TASK_FORM, task.id) }
        }
        Note(task.whenLabel(s.today), color = blue)
        Note(when {
            s.demo -> "체험용 점검"
            !task.remind -> "앱에서만 확인"
            !s.reminders || !c.vm.notificationAllowed -> "알림 꺼짐"
            c.vm.notificationIssue -> "알림 예약 확인 필요"
            else -> "오전 9시 무렵 알림"
        })
        val goal = s.goals.find { it.id == task.goalId }
        if (goal != null) LineItem(goal.title, "연결한 목표 보기", icon = "goal") { c.open(Page.GOALS, goal.id) }
        if (source != null) {
            LineItem(source.title, source.reason, source.action, source.icon, accent = true) {
                c.open(source.route, source.id)
            }
        } else if (task.ideaKey != null) {
            Note("기록이 바뀌어 원래 제안은 더 이상 표시되지 않아요.")
        }
        if (task.nextDue(s.today) <= s.today) {
            Gap(8)
            Secondary("검토 완료", enabled = !c.vm.saving) { confirming = true }
        }
    }
    Gap(12)
    if (confirming) {
        val checked = task.complete(s.today)
        val next = if (task.monthly) " 다음 점검일은 ${date(checked.dueDay, c.state.today)}이에요." else ""
        AlertDialog(onDismissRequest = { confirming = false },
            title = { Text("‘${task.title}’ 검토를 마쳤나요?") },
            text = { Text("점검 기록만 남겨요. 납입 확인과 목표 달성률은 바뀌지 않아요.$next") },
            confirmButton = { TextAction("검토 기록") {
                confirming = false
                c.vm.saveTask(checked) { c.feedback("오늘 점검을 마쳤어요.$next") }
            } },
            dismissButton = { TextAction("나중에") { confirming = false } },
        )
    }
}

@Composable
internal fun TaskForm(c: Concept) {
    val s = c.state
    val id = c.route.id
    val existing = s.tasks.find { it.id == id }
    val idea = id.takeIf { it.startsWith("idea:") }?.removePrefix("idea:")
    val ideaKey = idea?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: existing?.ideaKey
    val goalId = if (id.startsWith("goal:")) id.removePrefix("goal:") else existing?.goalId
    val goal = s.goals.find { it.id == goalId }
    Gap(12)
    if ((goalId != null && goal == null) || (existing == null && id.isNotEmpty() && goal == null && ideaKey == null)) {
        Title("점검 일정이나 목표가 변경됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val goalName = goal?.let { "${it.title} 점검" }
    val ideaName = idea?.substringAfter(':', "")?.takeIf(::validTaskTitle) ?: if (ideaKey != null) "제안 다시 확인" else ""
    val originalDay = existing?.nextDue(s.today) ?: TaskInput.firstDay(goal != null, ideaKey != null, s.today)
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    val askPermission = rememberNotificationRequest(c)
    var title by remember(existing) { mutableStateOf(existing?.title ?: goalName ?: ideaName) }
    var due by remember(existing) { mutableLongStateOf(originalDay) }
    var monthly by remember(existing) { mutableStateOf(existing?.monthly == true) }
    var remind by remember(existing) { mutableStateOf(existing?.remind == true) }
    var savePlan by remember(existing) { mutableStateOf(false) }
    var deleting by remember(existing) { mutableStateOf(false) }
    val canSavePlan = existing == null && goalId != null && s.planSnapshot() != null
    val completed = existing?.done == true
    val typed = TaskInput(title, due, monthly, existing, s.today)
    if (completed) {
        Title(requireNotNull(existing).title)
        Gap(10)
        Note("검토 완료 · 납입액과 목표 달성률은 바뀌지 않았어요.")
        for (day in existing.completedDays) LineItem(date(day, c.state.today), "검토 완료", icon = "check")
        if (goal != null) LineItem(goal.title, "연결한 목표 보기", icon = "goal") { c.open(Page.GOALS, goal.id) }
    } else {
        Title(if (existing == null) "점검 추가" else "점검 수정")
        Gap(8)
        Note("정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요.")
        if (goal != null) Note("연결한 목표 · ${goal.title}", color = blue)
        Gap(16)
        CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            OutlinedTextField(title, { if (it.length <= 32 && !it.any { ch -> ch.isISOControl() }) title = it },
                label = { Text("점검 이름") }, placeholder = { Text("카드 명세서 확인") },
                enabled = !saving, singleLine = true, isError = typed.titleProblem != null,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("taskTitle"))
        }
        Gap(8)
        typed.titleProblem?.let { Note(it, color = danger) } ?: Note("실명이나 계좌번호를 빼고 32자 이내로 입력하세요.")
        DateField("다음 점검일", due, s.today) { due = it }
        typed.dateProblem?.let { Note(it, color = danger) }
        ToggleRow("매월 반복", typed.frequency, monthly) { monthly = it }
        if (s.demo) Note("예시 내역에만 저장해요. 실제 알림을 보내지 않아요.", color = blue)
        else {
            ToggleRow("점검 알림", if (remind && !s.reminders) "내 정보에서 결제 알림을 켜세요."
                else "점검일 오전 9시 무렵에 알려드려요.", remind) {
                focus.clearFocus()
                remind = it
                if (it && s.reminders) askPermission()
            }
            if (remind && s.reminders) NotificationAccess(c)
        }
        if (canSavePlan) {
            ToggleRow("자금 계획도 공간에 보관", "보관할 공간 · ${s.targetSpaceTitle(goalId)}", savePlan) { savePlan = it }
            if (savePlan) Note("월급·정기지출·적금·CMA 합계와 기준일만 기기에 저장해요. 같은 날 보관한 계산은 교체돼요.")
        }
        FixedAction {
            Primary(if (existing == null) "점검 저장" else "수정 저장", enabled = !saving && typed.ready) {
                focus.clearFocus()
                val task = typed.task(UUID.randomUUID().toString(), remind, goalId, ideaKey) ?: return@Primary
                val storePlan = canSavePlan && savePlan
                c.vm.saveTask(task, savePlan = storePlan) {
                    c.back()
                    c.feedback(if (storePlan) "점검 일정을 저장하고 계획을 보관했어요." else "${date(due, c.state.today)} 점검을 저장했어요.")
                }
            }
        }
    }
    if (existing != null) {
        Gap(12)
        TextAction(if (completed) "점검 기록 삭제" else "점검 취소", danger = true) { if (!saving) deleting = true }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false },
            title = { Text(if (completed) "점검 기록을 삭제할까요?" else "점검을 취소할까요?") },
            text = { Text("이 점검과 관련된 예약과 검토 기록이 지워져요. 보관한 자금 계획, 목표와 납입 기록은 유지돼요.") },
            confirmButton = { TextAction(if (completed) "기록 삭제" else "예약 취소", danger = true) {
                deleting = false
                c.vm.deleteTask(existing.id) {
                    c.back()
                    c.feedback(if (completed) "점검 기록을 삭제했어요." else "점검을 취소했어요.")
                }
            } },
            dismissButton = { TextAction("유지") { deleting = false } },
        )
    }
    Gap(24)
}
