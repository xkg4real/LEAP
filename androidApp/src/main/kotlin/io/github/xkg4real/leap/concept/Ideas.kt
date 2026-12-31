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
import io.github.xkg4real.leap.followup.chores

internal val Idea.route get() = Page.valueOf(page.name)
internal val Idea.taskRoute get() = goalId?.let { "goal:$it" } ?: "idea:$key:$taskTitle"

internal fun ConceptUiState.ideas(
    signals: List<Signal>, rows: List<BankRow>, includePaused: Boolean = false, payments: List<Payment> = emptyList(),
) = ideas(today, signals, rows, demo, includePaused, payments)

/** 직접 적은 기록과 감지한 결제에서 아침 알림이 셀 할 일의 키. */
internal fun ConceptUiState.chores(journal: DetectionState, includePaused: Boolean) = chores(today, reminders, includePaused,
    detectedSignals(this, journal), bankHistory(journal.bankEvents, bankPlans, journal.dismissed), journal.payments.resolved(contracts))

/** 다 읽어서 합계를 말해도 되는 결제 내역. 읽지 못한 결제 내역으로는 지출이 늘었다고 말하지 않는다. */
internal val ConceptModel.readable get() = if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList() else payments

/** 앱에 보이는 모든 제안. */
internal fun ConceptModel.ideas(includePaused: Boolean = false) = state.ideas(signals, bankRows, includePaused, readable)

/** 두 제안 목록 모두 앱이 만든 제목과 연결 대상만 점검 입력 화면에 넘긴다. */
@Composable
internal fun IdeaCheckAction(c: Concept, idea: Idea) {
    val label = if (c.state.scheduledFor(idea) == null) "점검 예약" else "예약 보기"
    TextAction(label, accessibilityLabel = "${idea.title} $label", flush = true) {
        // 표시한 뒤 감지 내역이나 점검이 바뀌었을 수 있다.
        val current = c.vm.ideas().find { it.key == idea.key }
        if (current == null) {
            c.feedback("이미 처리했거나 숨긴 제안이에요")
        } else {
            val task = c.state.scheduledFor(current)
            if (task == null) c.open(Page.TASK_FORM, current.taskRoute)
            else c.open(Page.TASKS, task.id)
        }
    }
}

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
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("오늘은 숨기기", accessibilityLabel = "${idea.title} 오늘은 숨기기", flush = true) {
                        c.vm.pauseIdea(idea.key) { c.feedback("내일 다시 제안할게요.") }
                    }
                    IdeaCheckAction(c, idea)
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
