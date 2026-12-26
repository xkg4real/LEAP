package io.github.xkg4real.leap.concept

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.followup.Stage
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID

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
    Gap(8)
    if (!focused) Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Title("나의 목표", Modifier.weight(1f))
        TextAction("목표 만들기") { c.open(Page.GOAL_FORM) }
    }
    Gap(12)
    if (s.demo) {
        Note("예시 내역으로 체험해요. 내 기록에는 저장되지 않아요.", Modifier.padding(horizontal = 8.dp))
        Gap(12)
    }
    if (!focused && c.route.id.isEmpty()) {
        val pending = s.tasks.count { !it.done }
        Panel(top = 6, bottom = 6) {
            LineItem("점검 일정", if (pending == 0) "다시 확인할 날짜를 정해요." else "예정 ${pending}건",
                "관리", "calendar", true) { c.open(Page.TASKS) }
        }
        Gap(12)
    }
    val reviews = s.records.filter { it.stage(s.today) == Stage.DUE || it.stage(s.today) == Stage.CHARGED }
    val plans = s.bankPlans.filter { it.checkedMonth != s.currentMonth.toString() }
    if (c.route.id.isEmpty() && (reviews.isNotEmpty() || plans.isNotEmpty())) {
        Panel {
            Section("이번 달 확인할 일")
            for (review in reviews.take(3)) {
                val action = if (review.stage(s.today) == Stage.DUE) "결제 내역 확인" else "재결제 문의 확인"
                LineItem(review.service.name, action, icon = review.serviceId) { c.open(Page.REVIEW, review.id) }
            }
            if (reviews.size > 3) TextAction("구독 점검 전체 보기") { c.showSubscriptions(records = true) }
            for (plan in plans.take(3)) {
                LineItem(plan.label, "${plan.on(s.currentMonth)}일 · ${bankWon(plan.amount)}", "확인", "bank", true) {
                    c.open(Page.BANK_FORM, "plan:${plan.id}")
                }
            }
            if (plans.size > 3) TextAction("입출금 일정 전체 보기") { c.open(Page.BANK) }
        }
        Gap(14)
    }
    if (s.goals.isEmpty()) {
        Panel(bottom = 20) {
            Section("어떤 목표를 세워 볼까요?")
            Gap(8)
            Note("매월 나가는 돈에 상한을 정하거나, 여러 적금과 CMA를 하나로 묶어 모은 금액을 확인해요.")
            Gap(14)
            Secondary("첫 목표 설정") { c.open(Page.GOAL_FORM) }
        }
    }
    for (goal in s.goals.filter { !focused || it.id == c.route.id }.sortedByDescending { it.id == c.route.id }) key(goal.id) {
        val progress = s.goalProgress(goal)
        var details by remember(c.route.id) { mutableStateOf(goal.id == c.route.id) }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Section(goal.title, Modifier.weight(1f))
                TextAction("목표 수정", accessibilityLabel = "${goal.title} 목표 수정") {
                    c.open(Page.GOAL_FORM, goal.id)
                }
            }
            Note(if (goal.kind.cap) "${goal.kind.label} · ${s.month}월 등록 기준"
                else "${goal.kind.label} · ${goal.deadline.label()}까지")
            Gap(12)
            GoalBar(goal, progress)
            Gap(10)
            Note(progress.status)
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
            Gap(6)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextAction(if (details) "내역 닫기" else "진행 내역") { details = !details }
                TextAction("AI에게 묻기", accessibilityLabel = "${goal.title}에 대해 AI에게 묻기") {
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
                        val checked = plan.checkedMonth == s.currentMonth.toString()
                        LineItem(plan.label, "${plan.kind.title} · ${bankWon(plan.amount)}",
                            if (checked) "확인 완료" else "미확인", icon = if (checked) "check" else "calendar") {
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
    LinearProgressIndicator(progress = { ratio }, color = tone, trackColor = wash, drawStopIndicator = {},
        modifier = Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)))
}

@Composable
internal fun GoalsPreview(c: Concept) {
    val goal = c.state.goals.firstOrNull() ?: return
    Panel(top = 8, bottom = 18, onClick = { c.open(Page.GOALS, goal.id) }) {
        LineItem(goal.title, "나의 목표 · ${goal.kind.label}", icon = if (goal.kind.cap) "receipt" else "savings")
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
            LineItem(goal.title, goal.kind.label, icon = "goal") { c.open(Page.GOAL_REVIEW, goal.id) }
            GoalBar(goal, c.state.goalProgress(goal))
        }
        Gap(12)
    }
    TextAction("다른 목표 만들기") { c.open(Page.GOAL_FORM, PLAN_DRAFT) }
}

@Composable
private fun GoalActions(c: Concept, goal: Goal) {
    val state = c.state
    val task = state.nextCheck(goal)
    if (task == null) {
        LineItem("다음 점검 예약", "확인할 날짜를 직접 정해요.", icon = "calendar", accent = true) {
            c.openGoalCheck(goal)
        }
    } else {
        LineItem("다음 점검", date(task.nextDue(state.today), state.today), "일정 보기", "calendar", true) {
            c.openGoalCheck(goal)
        }
    }
    if (!goal.kind.cap && state.planSnapshot() != null) {
        TextAction("전체 자금 계획 보관") { c.open(Page.SAVE_PLAN, "goal:" + goal.id) }
    }
}

@Composable
internal fun GoalForm(c: Concept) {
    val fromPlan = c.route.id == PLAN_DRAFT
    val id = if (fromPlan) "" else c.route.id
    val s = c.state
    val existing = s.goals.find { it.id == id }
    Gap(16)
    if (id.isNotEmpty() && existing == null) {
        Title("목표가 변경됐어요")
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    val month = s.currentMonth
    val start = existing?.start ?: month
    val allowedMonths = ChronoUnit.MONTHS.between(month, start.plusMonths(120))
    // Private drafts stay in memory, never in the activity saved-state bundle.
    val spoken = c.route.draft.goal.takeIf { existing == null }
    var title by remember(existing) { mutableStateOf(existing?.title ?: spoken?.title.orEmpty()) }
    var kind by remember(existing) { mutableStateOf(existing?.kind ?: GoalKind.COMBINED) }
    var input by remember(existing) { mutableStateOf((existing?.target ?: spoken?.target)?.toString().orEmpty()) }
    var duration by remember(existing, month) {
        mutableStateOf((existing?.deadline ?: spoken?.deadline)?.let { (ChronoUnit.MONTHS.between(month, it) + 1).coerceAtLeast(0).toString() } ?: "12")
    }
    var selected by remember(existing) {
        val initial = if (fromPlan) s.bankPlans.filter(GoalKind.COMBINED::accepts).map { it.id }.toSet()
            else existing?.planIds ?: spoken?.planIds.orEmpty()
        mutableStateOf(initial)
    }
    var deleting by remember(existing) { mutableStateOf(false) }
    val count = kind == GoalKind.SUBSCRIPTION_CAP
    val amount = input.toLongOrNull()?.takeIf { it in 1L..(if (count) 99L else 999_999_999_999L) }
    val deadline = if (kind.cap) start else duration.toLongOrNull()?.takeIf { it in 1L..allowedMonths }
        ?.let { month.plusMonths(it - 1) }?.takeIf { it >= start }
    val hasSecret = PrivateInput.mayContainSecret(title)
    Title(if (existing == null) "목표 만들기" else "목표 수정")
    Gap(12)
    if (fromPlan) {
        Note("자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요.")
        Gap(10)
    }
    if (existing == null) {
        Column(Modifier.selectableGroup()) {
            for (option in GoalKind.entries) {
                val chosen = kind == option
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen, !saving, Role.RadioButton) {
                    if (kind != option) {
                        if ((kind == GoalKind.SUBSCRIPTION_CAP) != (option == GoalKind.SUBSCRIPTION_CAP)) input = ""
                        kind = option
                        selected = emptySet()
                    }
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(chosen, null)
                    Gap(12)
                    Text(option.label, color = if (chosen) blue else ink, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    } else Note(kind.label)
    Gap(12)
    OutlinedTextField(title, { if (it.length <= 24 && !it.any { ch -> ch.isISOControl() }) title = it },
        modifier = Modifier.fillMaxWidth().testTag("goalTitle"), enabled = !saving, singleLine = true, isError = hasSecret,
        label = { Text("목표 이름") }, placeholder = { Text(if (kind.cap) "이번 달 지출 관리" else "여행 자금") },
        shape = RoundedCornerShape(16.dp), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next))
    Gap(6)
    if (hasSecret) Note("번호와 이메일을 빼고 입력하세요.", color = danger) else Note("24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.")
    Gap(12)
    ExpenseNumber(if (kind.cap) "매월 상한" else "목표 금액", if (count) "개" else "원", "goalAmount", input, !saving,
        if (kind.cap) ImeAction.Done else ImeAction.Next,
        if (input.isEmpty() || amount != null) null else if (count) "1~99개로 입력하세요." else "1~999,999,999,999원으로 입력하세요.",
    ) { if (it.length <= 12 && it.all { ch -> ch in '0'..'9' }) input = it }
    Gap(12)
    if (kind.cap) Note("매달 등록된 ${if (count) "구독 수" else "구독료와 고정비 합계"}를 기준으로 비교해요.")
    else {
        ExpenseNumber("이번 달 포함 남은 기간", "개월", "goalMonths", duration, !saving, ImeAction.Done,
            if (deadline != null) null else "1~${allowedMonths}개월로 입력하세요.",
        ) { if (it.length <= 3 && it.all { ch -> ch in '0'..'9' }) duration = it }
        if (deadline != null) Note("${deadline.label()} 말까지", color = blue)
        Gap(20)
        Section("연결할 일정")
        Gap(8)
        Note("직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요.")
        val choices = s.bankPlans.filter(kind::accepts)
        if (choices.isEmpty()) Note("목표 저장 후 입출금에서 일정을 만들고 목표 수정에서 연결하세요.", color = blue)
        for (plan in choices) {
            ToggleRow(plan.label, "${plan.kind.title} · 매월 ${bankWon(plan.amount)}", plan.id in selected) {
                if (!saving) selected = if (it) selected + plan.id else selected - plan.id
            }
        }
    }
    if (s.demo) Note("예시 내역에만 반영돼요.", color = blue)
    if (existing != null) {
        Gap(12)
        TextAction("목표 삭제", danger = true) { if (!saving) deleting = true }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("목표를 삭제할까요?") },
            text = { Text("이 목표와 월별 진행 내역만 지워져요. 연결한 일정은 유지돼요.") },
            confirmButton = { TextAction("삭제", danger = true) {
                deleting = false
                c.vm.deleteGoal(id) { undo ->
                    c.back()
                    c.feedback("목표를 삭제했어요.", undo)
                }
            } }, dismissButton = { TextAction("취소") { deleting = false } })
    }
    Gap(24)
    FixedAction {
        Primary(if (existing == null) "목표 저장" else "수정 저장",
            enabled = !saving && title.isNotBlank() && !hasSecret && amount != null && deadline != null) {
            focus.clearFocus()
            val goalId = existing?.id ?: UUID.randomUUID().toString()
            c.vm.saveGoal(Goal(goalId, title.trim(), kind,
                amount ?: return@Primary, start, deadline ?: return@Primary, selected)) { undo ->
                if (fromPlan) c.replace(Page.GOAL_REVIEW, goalId) else c.back()
                c.feedback(if (existing == null) "목표를 만들었어요." else "목표를 수정했어요.", undo)
            }
        }
    }
}
