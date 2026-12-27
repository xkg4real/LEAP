package io.github.xkg4real.leap.concept

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.entry.TaskInput
import java.util.UUID

@Composable
internal fun TaskForm(c: Concept) {
    val s = c.state
    val id = c.route.id
    val existing = s.tasks.find { it.id == id }
    val idea = id.takeIf { it.startsWith("idea:") }?.removePrefix("idea:")
    val ideaKey = idea?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: existing?.ideaKey
    val goalId = if (id.startsWith("goal:")) id.removePrefix("goal:") else existing?.goalId
    val goal = s.goals.find { it.id == goalId }
    if ((goalId != null && goal == null) || (existing == null && id.isNotEmpty() && goal == null && ideaKey == null)) {
        Gap(12)
        Title("점검 일정이나 목표가 변경됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val draft = c.route.draft.task ?: run {
        val ideaName = idea?.substringAfter(':', "")?.takeIf(::validTaskTitle) ?: if (ideaKey != null) "제안 다시 확인" else ""
        TaskDraft(existing, existing?.title ?: goal?.let { "${it.title} 점검" } ?: ideaName,
            existing?.nextDue(s.today) ?: TaskInput.firstDay(goal != null, ideaKey != null, s.today), ready = goal != null || ideaKey != null)
    }.also { c.route.draft.task = it }
    if (existing?.done == true) return Completed(c, draft, existing, goal)

    val askPermission = rememberNotificationRequest(c)
    val canSavePlan = existing == null && goalId != null && s.planSnapshot() != null
    fun input() = TaskInput(draft.title.value, draft.due.value, draft.monthly.value, existing, s.today)

    fun questions() = buildList {
        val typed = input()
        add(Question("title", "무엇을 점검할까요?", "이름", draft.title.value.trim().ifEmpty { null },
            ready = { draft.title.value.isNotBlank() && input().titleProblem == null }, action = "다음", typing = true, holds = listOf(draft.title)) { asking ->
            NameField(draft.title.value, { if (it.length <= 32 && !it.any { ch -> ch.isISOControl() }) draft.title.value = it }, "점검 이름", "taskTitle", asking,
                "카드 명세서 확인", typed.titleProblem, "실명이나 계좌번호를 빼고 32자 이내로 입력하세요.")
        })
        add(Question("due", "언제 확인할까요?", "다음 점검일", date(draft.due.value, s.today), ready = { input().dateProblem == null },
            action = "다음", holds = listOf(draft.due)) { asking ->
            MonthGrid(draft.due.value, s.today, "taskDate", asking) {
                draft.due.value = it
                asking.done()
            }
            Gap(10)
            Under(typed.dateProblem, null, "정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요.")
        })
        add(Question("monthly", "매월 반복할까요?", "반복", if (draft.monthly.value) "매월" else "한 번만", listed = false) { asking ->
            ChoiceTiles(listOf(Choice(false, "한 번만"), Choice(true, "매월 반복")), draft.monthly.value, asking) { draft.monthly.value = it }
        })
        if (!s.demo) add(alarmQuestion("점검일에 알려드릴까요?", "점검일 오전 9시 무렵에 알려드려요.", c, draft.remind, askPermission))
        add(switchRow("repeat") { SwitchLine("매월 반복", typed.frequency, draft.monthly.value) { draft.monthly.value = it } })
        if (!s.demo) add(switchRow("alarm") {
            SwitchLine("점검 알림", if (draft.remind.value && !s.reminders) "내 정보에서 결제 알림을 켜세요."
                else "점검일 오전 9시 무렵에 알려드려요.", draft.remind.value) {
                draft.remind.value = it
                if (it && s.reminders) askPermission()
            }
        })
        if (canSavePlan) add(switchRow("plan") {
            SwitchLine("자금 계획도 공간에 보관", "보관할 공간 · ${s.targetSpaceTitle(goalId)}", draft.savePlan.value) { draft.savePlan.value = it }
        })
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (existing == null) "점검 저장" else "수정 저장", { input().ready }) {
        val task = input().task(UUID.randomUUID().toString(), draft.remind.value, goalId, ideaKey)
        val storePlan = canSavePlan && draft.savePlan.value
        if (task != null) c.vm.saveTask(task, savePlan = storePlan) {
            c.back()
            c.feedback(if (storePlan) "점검 일정을 저장하고 계획을 보관했어요." else "${date(task.dueDay, c.state.today)} 점검을 저장했어요.")
        }
    }, reviewTitle(existing == null, draft.steps), "task", existing?.title ?: "점검 등록", goal?.let { "연결한 목표 · ${it.title}" },
        top = {
            Gap(8)
            Hint("정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요.")
            if (s.demo) Hint("예시 내역에만 저장해요. 실제 알림을 보내지 않아요.", color = blue)
        },
    ) {
        if (canSavePlan && draft.savePlan.value) {
            Gap(12)
            Hint("월급·정기지출·적금·CMA 합계와 기준일만 기기에 저장해요. 같은 날 보관한 계산은 교체돼요.")
        }
        if (draft.remind.value && s.reminders) NotificationAccess(c)
        if (existing != null) Removal(c, draft, existing)
    }
}

@Composable
private fun Completed(c: Concept, draft: TaskDraft, task: CheckTask, goal: Goal?) {
    Gap(12)
    Title(task.title)
    Gap(10)
    Note("검토 완료 · 납입액과 목표 달성률은 바뀌지 않았어요.")
    for (day in task.completedDays) LineItem(date(day, c.state.today), "검토 완료", icon = "check")
    if (goal != null) LineItem(goal.title, "연결한 목표 보기", icon = goal.kind.icon) { c.open(Page.GOALS, goal.id) }
    Removal(c, draft, task)
    Gap(24)
}

@Composable
private fun Removal(c: Concept, draft: TaskDraft, task: CheckTask) {
    var deleting by draft.deleting
    val completed = task.done
    Gap(12)
    TextAction(if (completed) "점검 기록 삭제" else "점검 취소", danger = true, flush = true) { if (!c.vm.saving) deleting = true }
    if (deleting && c.showing) AlertDialog(onDismissRequest = { deleting = false },
        title = { Text(if (completed) "점검 기록을 삭제할까요?" else "점검을 취소할까요?") },
        text = { Text("이 점검과 관련된 예약과 검토 기록이 지워져요. 보관한 자금 계획, 목표와 납입 기록은 유지돼요.") },
        confirmButton = { TextAction(if (completed) "기록 삭제" else "예약 취소", danger = true) {
            deleting = false
            c.vm.deleteTask(task.id) {
                c.back()
                c.feedback(if (completed) "점검 기록을 삭제했어요." else "점검을 취소했어요.")
            }
        } },
        dismissButton = { TextAction("유지") { deleting = false } },
    )
}
