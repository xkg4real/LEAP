package io.github.xkg4real.leap.concept

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Stage

private fun YearMonth.label() = "${year}년 ${monthValue}월"

@Composable
internal fun Goals(c: Concept) {
    val s = c.state
    val focused = c.route.page == Page.GOAL_REVIEW
    if (focused && s.goals.none { it.id == c.route.id }) {
        Note("이 목표는 삭제됐어요.")
        Secondary("돌아가기") { c.back() }
        return
    }
    if (!focused) PageTitle("나의 목표", "목표 만들기") { c.open(Page.GOAL_FORM) } else Gap(12)
    if (s.demo) {
        Note("예시 내역으로 체험해요. 내 기록에는 저장되지 않아요.", Modifier.padding(horizontal = 12.dp))
        Gap(12)
    }
    if (!focused && c.route.id.isEmpty()) {
        val pending = s.tasks.count { !it.done }
        Panel(top = 8, bottom = 8) {
            LineItem("점검 일정", if (pending == 0) "다시 확인할 날짜를 정해요." else "예정 ${pending}건",
                "관리", "task", true) { c.open(Page.TASKS) }
        }
        Gap(12)
    }
    val reviews = s.records.filter { it.stage(s.today) == Stage.DUE || it.stage(s.today) == Stage.CHARGED }
    val plans = s.bankPlans.filterNot { it.confirmed(s.currentMonth) }
    if (c.route.id.isEmpty() && (reviews.isNotEmpty() || plans.isNotEmpty())) {
        Panel {
            Section("이번 달 확인할 일")
            Gap(4)
            for (review in reviews.take(3)) {
                val action = if (review.stage(s.today) == Stage.DUE) "결제 내역 확인" else "재결제 문의 확인"
                LineItem(review.service.name, action, icon = review.service.mark) { c.open(Page.REVIEW, review.id) }
            }
            if (reviews.size > 3) TextAction("구독 점검 전체 보기", flush = true) { c.showSubscriptions(records = true) }
            for (plan in plans.take(3)) {
                LineItem(plan.label, "${plan.on(s.currentMonth)}일 · ${bankWon(plan.amount)}", "확인", plan.kind.icon, true) {
                    c.open(Page.BANK_FORM, "plan:${plan.id}")
                }
            }
            if (plans.size > 3) TextAction("입출금 일정 전체 보기", flush = true) { c.open(Page.BANK) }
        }
        Gap(12)
    }
    if (s.goals.isEmpty()) {
        Panel(bottom = 20) {
            Section("어떤 목표를 세워 볼까요?")
            Gap(8)
            Note("매월 나가는 돈에 상한을 정하거나, 여러 적금과 CMA를 하나로 묶어 모은 금액을 확인해요.")
            Gap(14)
            Primary("첫 목표 설정") { c.open(Page.GOAL_FORM) }
        }
    }
    for (goal in s.goals.filter { !focused || it.id == c.route.id }.sortedByDescending { it.id == c.route.id }) key(goal.id) {
        val progress = s.goalProgress(goal)
        var details by remember(c.route.id) { mutableStateOf(goal.id == c.route.id) }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(goal.kind.icon)
                Gap(12)
                Column(Modifier.weight(1f)) {
                    Section(goal.title, "수정", accessibilityLabel = "${goal.title} 목표 수정") { c.open(Page.GOAL_FORM, goal.id) }
                    Note(if (goal.kind.cap) "${goal.kind.label} · ${s.month}월 등록 기준"
                        else "${goal.kind.label} · ${goal.deadline.label()}까지")
                }
            }
            Gap(14)
            GoalBar(goal, progress)
            Gap(10)
            Note(progress.status)
            goal.leftOut(s.currentMonth, s.expenses).let { if (it > 0) Note("다른 요금에 포함된 ${it}개는 뺐어요.") }
            if (focused && !goal.kind.cap) {
                val counted = goal.history[s.currentMonth] ?: 0L
                Gap(8)
                Note("이번 달 확인액 ${bankWon(counted)}이 반영돼 있어요. 점검을 예약해도 금액은 그대로예요.")
            }
            if (!goal.kind.cap && goal.planIds.isEmpty()) {
                LineItem("연결된 일정이 없어요", "일정을 추가한 뒤 목표 수정에서 연결하세요.", icon = "savings") {
                    c.open(Page.BANK_FORM, if (goal.kind == GoalKind.CMA) "new:CMA" else "new:SAVINGS")
                }
            }
            Gap(4)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextAction(if (details) "내역 닫기" else "진행 내역", flush = true) { details = !details }
                TextAction("AI에게 묻기", accessibilityLabel = "${goal.title}에 대해 AI에게 묻기", flush = true) {
                    c.open(Page.ASSISTANT)
                }
            }
            if (details) {
                Rule()
                GoalActions(c, goal)
                Rule()
                if (goal.kind.cap) {
                    val count = goal.kind == GoalKind.SUBSCRIPTION_CAP
                    LineItem(if (count) "등록한 구독 보기" else "등록한 정기지출 보기", "실제 결제 여부는 명세서에서 확인하세요.") {
                        if (count) c.showSubscriptions(false) else c.open(Page.MONEY)
                    }
                } else {
                    Gap(12)
                    Note("연결한 일정에서 직접 확인한 금액만 더해요. 다른 목표와 같은 일정을 공유할 수 있어요.")
                    for (plan in s.bankPlans.filter { it.id in goal.planIds }) {
                        val checked = plan.confirmed(s.currentMonth)
                        LineItem(plan.label, "${plan.kind.title} · ${bankWon(plan.amount)}",
                            if (checked) "확인 완료" else "미확인", icon = plan.kind.icon) {
                            c.open(Page.BANK_FORM, "plan:${plan.id}")
                        }
                    }
                    val history = goal.history.filterKeys { it <= s.currentMonth }.toSortedMap(reverseOrder())
                    if (history.isEmpty()) Note("아직 확인한 납입 내역이 없어요.")
                    for ((month, amount) in history) {
                        Note("${month.label()}  ·  ${bankWon(amount)}", Modifier.padding(vertical = 5.dp), ink)
                    }
                }
            }
        }
        Gap(12)
    }
    Gap(16)
}

@Composable
internal fun GoalBar(goal: Goal, progress: GoalProgress) {
    val percent = progress.percent(goal)
    val ratio by animateFloatAsState(
        (progress.value.toFloat() / goal.target).coerceIn(0f, 1f), tween(260), label = "goalProgress",
    )
    val over = goal.kind.cap && progress.value > goal.target
    val tone = if (over) danger else if (goal.kind.cap) blue else mint
    val amount = goal.kind.format(progress.value) + " / " + goal.kind.format(goal.target)
    val status = if (over) "상한 초과" else if (goal.kind.cap) "$percent% 사용" else "$percent% 달성"
    Text("$amount  ·  $status", color = if (over) danger else ink, style = MaterialTheme.typography.titleSmall)
    Gap(8)
    LinearProgressIndicator(progress = { ratio }, color = tone, trackColor = wash, gapSize = 0.dp, drawStopIndicator = {},
        modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)))
}

@Composable
internal fun GoalsPreview(c: Concept) {
    val goal = c.state.goals.firstOrNull() ?: return
    Panel(top = 8, bottom = 18, onClick = { c.open(Page.GOALS, goal.id) }) {
        LineItem(goal.title, "나의 목표 · ${goal.kind.label}", icon = goal.kind.icon, arrow = true)
        GoalBar(goal, c.state.goalProgress(goal))
    }
    Gap(12)
}

@Composable
internal fun GoalPicker(c: Concept) {
    Title("어떤 목표를 확인할까요?")
    Gap(12)
    Note("같은 일정이 여러 목표에 연결될 수 있어요. 각 목표의 확인액은 서로 더하지 않아요.")
    Gap(16)
    for (goal in c.state.planGoals) {
        Panel(onClick = { c.open(Page.GOAL_REVIEW, goal.id) }) {
            LineItem(goal.title, goal.kind.label, icon = goal.kind.icon) { c.open(Page.GOAL_REVIEW, goal.id) }
            GoalBar(goal, c.state.goalProgress(goal))
        }
        Gap(12)
    }
    TextAction("다른 목표 만들기", flush = true) { c.open(Page.GOAL_FORM, PLAN_DRAFT) }
}

@Composable
private fun GoalActions(c: Concept, goal: Goal) {
    val state = c.state
    val task = state.nextCheck(goal)
    if (task == null) {
        LineItem("다음 점검 예약", "확인할 날짜를 직접 정해요.", icon = "task", accent = true) {
            c.openGoalCheck(goal)
        }
    } else {
        LineItem("다음 점검", date(task.nextDue(state.today), state.today), "일정 보기", "task", true) {
            c.openGoalCheck(goal)
        }
    }
    if (!goal.kind.cap && state.planSnapshot() != null) {
        TextAction("전체 자금 계획 보관", flush = true) { c.open(Page.SAVE_PLAN, "goal:" + goal.id) }
    }
}
