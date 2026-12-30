package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.resolved

internal val Idea.route get() = Page.valueOf(page.name)
internal val Idea.taskRoute get() = goalId?.let { "goal:$it" } ?: "idea:$key:$taskTitle"

internal fun ConceptUiState.ideas(
    signals: List<Signal>, rows: List<BankRow>, includePaused: Boolean = false, payments: List<Payment> = emptyList(),
) = ideas(today, signals, rows, demo, includePaused, payments)

/**
 * 아침 알림이 셀 할 일의 키. 제안과 오늘 확인할 점검, 해지 기록이고, [ConceptUiState.reminders]가 켜져 있으면 일정 알림이 알리는 것을 뺀다.
 * 점검으로 예약한 제안은 그 점검일에 센다.
 */
internal fun ConceptUiState.chores(journal: DetectionState, includePaused: Boolean): Set<String> {
    val signals = detectedSignals(this, journal)
    val ideas = ideas(signals, bankHistory(journal.bankEvents, bankPlans, journal.dismissed), includePaused, journal.payments.resolved(contracts))
    val recharged = signals.filter { it.reviewId != null }
    return buildSet {
        for (idea in ideas) if (scheduledFor(idea) == null) add(idea.key)
        for (signal in recharged) add("signal:${signal.id}")
        for (task in pendingTasks()) if (task.nextDue(today) <= today && !(reminders && task.remind)) add("check:${task.id}:${task.nextDue(today)}")
        for (record in recordsToReview(today)) if (!(reminders && record.remind) && recharged.none { it.reviewId == record.id }) add("${record.id}:${record.dueDay}")
    }
}

/** 공용 코어는 만기에 모두 저금통을, 목표에 모두 과녁을 쓴다. 목록에서 본 그림과 같도록 그 자산과 목표의 그림을 찾는다. */
internal fun ConceptUiState.icon(idea: Idea) = when (idea.page) {
    IdeaPage.ASSET_FORM -> holdings.find { it.id == idea.id }?.kind?.icon
    IdeaPage.GOAL_REVIEW -> goals.find { it.id == idea.id }?.kind?.icon
    else -> null
} ?: idea.icon

/** 다 읽어서 합계를 말해도 되는 결제 내역. 읽지 못한 결제 내역으로는 지출이 늘었다고 말하지 않는다. */
internal val ConceptModel.readable get() = if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList() else payments

/** 앱에 보이는 모든 제안. */
internal fun ConceptModel.ideas(includePaused: Boolean = false) = state.ideas(signals, bankRows, includePaused, readable)

@Composable
internal fun IdeaPanel(c: Concept) {
    // 비서가 먼저 살펴보고 고른 제안은 바로 위의 카드에 있다.
    val covered = outsideAi?.daily?.takeUnless { c.state.demo }?.today?.items.orEmpty().mapNotNull { it.ideaKey }
    val ideas = c.vm.ideas().filterNot { it.key in covered }
    val paused = c.state.hasPausedIdeas(c.state.today)
    if (ideas.isEmpty() && !paused) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    Panel(bottom = 10) {
        if (ideas.isEmpty()) Section("LEAP의 제안")
        else Section("LEAP의 제안", if (manage) "닫기" else "제안 관리") { manage = !manage }
        Gap(4)
        Note("적어 둔 기록과 결제 알림에서 챙길 일을 골랐어요.")
        Gap(6)
        val picks = ideas.picks(3)
        for (idea in ideas) key(idea.key) { Unfold(expanded || manage || idea in picks) {
            LineItem(idea.title, idea.reason, idea.action, c.state.icon(idea), accent = true,
                valueColor = if (idea.priority == Priority.BILLING) danger else blue) {
                c.open(idea.route, idea.id)
            }
            Unfold(manage) {
                val task = c.state.scheduledFor(idea)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("오늘은 숨기기", accessibilityLabel = "${idea.title} 오늘은 숨기기", flush = true) {
                        c.vm.pauseIdea(idea.key) { c.feedback("내일 다시 제안할게요.") }
                    }
                    if (task == null) TextAction("점검 예약", accessibilityLabel = "${idea.title} 점검 예약", flush = true) {
                        c.open(Page.TASK_FORM, idea.taskRoute)
                    } else TextAction("예약 보기", accessibilityLabel = "${idea.title} 예약 보기", flush = true) {
                        c.open(Page.TASKS, task.id)
                    }
                }
            }
        } }
        if (!manage && ideas.size > 3) TextAction(if (expanded) "접기" else "전체 ${ideas.size}건", flush = true) { expanded = !expanded }
        if (paused) TextAction("오늘 숨긴 제안 다시 보기", flush = true) {
            c.vm.pauseIdea(null) { c.feedback("숨긴 제안을 다시 표시해요.") }
        }
    }
    Gap(12)
}
