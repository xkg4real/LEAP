package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal

internal val Idea.route get() = Page.valueOf(page.name)
internal val Idea.taskRoute get() = goalId?.let { "goal:$it" } ?: "idea:$key:$taskTitle"

internal fun ConceptUiState.ideas(
    signals: List<Signal>, rows: List<BankRow>, includePaused: Boolean = false, payments: List<Payment> = emptyList(),
) = ideas(today, signals, rows, demo, includePaused, payments)

/** 앱에 보이는 모든 제안. 읽지 못한 결제 내역으로는 지출이 늘었다고 말하지 않는다. */
internal fun ConceptModel.ideas(includePaused: Boolean = false) = state.ideas(signals, bankRows, includePaused,
    if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList() else payments)

@Composable
internal fun IdeaPanel(c: Concept) {
    val ideas = c.vm.ideas()
    val paused = c.state.hasPausedIdeas(c.state.today)
    if (ideas.isEmpty() && !paused) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    Panel(bottom = 10) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Section("LEAP의 제안", Modifier.weight(1f))
            if (ideas.isNotEmpty()) TextAction(if (manage) "닫기" else "제안 관리") { manage = !manage }
        }
        Note("적어 둔 금액과 날짜, 결제 알림에서 지금 챙길 일을 골랐어요.")
        Gap(6)
        (if (expanded || manage) ideas else ideas.picks(3)).forEachIndexed { index, idea ->
            if (index > 0) Rule()
            LineItem(idea.title, idea.reason, idea.action, idea.icon, accent = true,
                valueColor = if (idea.priority == Priority.BILLING) danger else blue) {
                c.open(idea.route, idea.id)
            }
            if (manage) {
                val task = c.state.scheduledFor(idea)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("오늘은 숨기기", accessibilityLabel = "${idea.title} 오늘은 숨기기") {
                        c.vm.pauseIdea(idea.key) { c.feedback("내일 다시 제안할게요.") }
                    }
                    if (task == null) TextAction("점검 예약", accessibilityLabel = "${idea.title} 점검 예약") {
                        c.open(Page.TASK_FORM, idea.taskRoute)
                    } else TextAction("예약 보기", accessibilityLabel = "${idea.title} 예약 보기") {
                        c.open(Page.TASKS, task.id)
                    }
                }
            }
        }
        if (!manage && ideas.size > 3) TextAction(if (expanded) "접기" else "전체 ${ideas.size}건") { expanded = !expanded }
        if (paused) TextAction("오늘 숨긴 제안 다시 보기") {
            c.vm.pauseIdea(null) { c.feedback("숨긴 제안을 다시 표시해요.") }
        }
    }
    Gap(12)
}
