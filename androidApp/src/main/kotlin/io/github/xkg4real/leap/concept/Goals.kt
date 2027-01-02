package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.automation.PaymentListener
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.followup.currentReview
import io.github.xkg4real.leap.followup.ReservationStatus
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
            if (!s.demo) {
                val report = c.vm.automation?.report
                LineItem("자동화 규칙", report?.history?.firstOrNull() ?: "잔액이나 결제일을 한 문장으로 점검해요.",
                    report?.rules?.size?.takeIf { it > 0 }?.let { "${it}개" } ?: "만들기", "task", true) { c.open(Page.RULES) }
                Rule()
                val rules = c.vm.watch?.rules
                val summary = when {
                    c.vm.watchFailed -> "설정 확인 필요"
                    rules?.active != true -> "저축 한도와 출금 점검을 직접 정해요."
                    rules.attention -> listOfNotNull("환불·이상 결제", "저축".takeIf { rules.savings != null },
                        "출금".takeIf { rules.transfers }).joinToString(" · ")
                    rules.savings != null && rules.transfers -> "매월 추가 저축 계산 · 출금 대조"
                    rules.transfers -> "예정한 출금과 알림 대조"
                    else -> "매월 추가 저축 계산"
                }
                LineItem("자동 점검", summary, if (rules?.active == true) "켬" else "설정", "savings", true) { c.open(Page.WATCH) }
                val reservations = s.bankPlans.filter { it.reservation?.status?.let { status -> status != ReservationStatus.MATCHED } == true }
                if (reservations.isNotEmpty()) {
                    Rule()
                    LineItem("은행 예약 확인", "기존 예약을 조회한 뒤 결과를 기록하세요.", "${reservations.size}건", "bank", true) {
                        c.open(Page.BANK, reservations.first().id)
                    }
                }
                Rule()
                LineItem("재정 시뮬레이션", "3개월·6개월·1년 뒤 남는 돈 비교", icon = "goal") { c.open(Page.FORECAST) }
                Rule()
                LineItem("구매 시점 비교", "날짜별 예상 잔액과 구매 가능 금액", icon = "goal") { c.open(Page.PURCHASE) }
                Rule()
                LineItem("명세서 분석", "CSV·PDF·사진에서 금액 확인", icon = "bank") { c.open(Page.STATEMENT) }
                Rule()
            }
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
            GoalBar(goal, s)
            Gap(10)
            Note(progress.status)
            goal.leftOut(s.currentMonth, s.expenses).let { if (it > 0) Note("다른 요금에 포함된 ${it}개는 뺐어요.") }
            if (focused && !goal.kind.cap) {
                val counted = goal.confirmedTotals()[s.currentMonth] ?: 0L
                Gap(8)
                Note("이번 달 확인액 ${bankWon(counted)}이 반영돼 있어요. 점검을 예약해도 금액은 그대로예요.")
            }
            if (!goal.kind.cap && goal.planIds.isEmpty()) {
                LineItem("연결된 일정이 없어요", "일정을 추가한 뒤 목표 수정에서 연결하세요.", icon = "savings") {
                    c.open(Page.BANK_FORM, if (goal.kind == GoalKind.CMA) "new:CMA" else "new:SAVINGS")
                }
            }
            Gap(4)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextAction(if (details) "내역 닫기" else "진행 내역", flush = true) { details = !details }
                TextAction("AI에게 묻기", accessibilityLabel = "${goal.title}에 대해 AI에게 묻기", flush = true) {
                    c.open(Page.ASSISTANT)
                }
            }
            Unfold(details) {
                Rule()
                if (!goal.kind.cap) {
                    GoalSavingsReview(c, goal)
                    if (!s.demo && s.currentMonth in goal.start..goal.deadline) ConfirmSaving(c, goal)
                }
                GoalActions(c, goal)
                Rule()
                if (goal.kind.cap) {
                    val count = goal.kind == GoalKind.SUBSCRIPTION_CAP
                    LineItem(if (count) "등록한 구독 보기" else "등록한 정기지출 보기", "실제 결제 여부는 명세서에서 확인하세요.") {
                        if (count) c.showSubscriptions(false) else c.open(Page.MONEY)
                    }
                } else {
                    Gap(12)
                    Note("직접 확인한 일정과 추가 납입을 합쳐요. 같은 일정을 여러 목표에 연결하면 자동 배분을 보류해요.")
                    for (plan in s.bankPlans.filter { it.id in goal.planIds }) {
                        val checked = plan.confirmed(s.currentMonth)
                        LineItem(plan.label, "${plan.kind.title} · ${bankWon(plan.amount)}",
                            if (checked) "확인 완료" else "미확인", icon = plan.kind.icon) {
                            c.open(Page.BANK_FORM, "plan:${plan.id}")
                        }
                        BankHandoff(c, plan)
                    }
                    val history = goal.confirmedTotals().filterKeys { it <= s.currentMonth }.toSortedMap(reverseOrder())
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
internal fun GoalBar(goal: Goal, state: ConceptUiState) {
    val progress = state.goalProgress(goal)
    val percent = progress.percent(goal)
    val ratio = (progress.value.toFloat() / goal.target).coerceIn(0f, 1f)
    val length = rememberLength(ratio, goal.id to state.book)
    val over = goal.kind.cap && progress.value > goal.target
    val tone = if (over) danger else if (goal.kind.cap) chartBlue else chartMint
    val amount = goal.kind.format(progress.value) + " / " + goal.kind.format(goal.target)
    val status = if (over) "상한 초과" else if (goal.kind.cap) "$percent% 사용" else "$percent% 달성"
    Text("$amount  ·  $status", color = if (over) danger else ink, style = MaterialTheme.typography.titleSmall)
    Gap(8)
    LinearProgressIndicator(progress = { length.value }, color = tone, trackColor = wash, gapSize = 0.dp, drawStopIndicator = {},
        modifier = Modifier.reached(ratio).fillMaxWidth().height(9.dp).clip(RoundedCornerShape(5.dp)))
}

@Composable
internal fun GoalsPreview(c: Concept) {
    val goal = c.state.goals.firstOrNull() ?: return
    Panel(top = 8, bottom = 18, onClick = { c.open(Page.GOALS, goal.id) }) {
        LineItem(goal.title, "나의 목표 · ${goal.kind.label}", icon = goal.kind.icon, arrow = true)
        GoalBar(goal, c.state)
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
            GoalBar(goal, c.state)
        }
        Gap(12)
    }
    TextAction("다른 목표 만들기", flush = true) { c.open(Page.GOAL_FORM, PLAN_DRAFT) }
}

@Composable
internal fun GoalSavingsReview(c: Concept, goal: Goal, offerCheck: Boolean = true) {
    val state = c.state
    val watch = c.vm.watch.takeUnless { state.demo }
    val rule = watch?.rules?.savings?.takeIf { goal.id in it.orderedIds }
    if (!state.demo && watch == null) {
        if (c.vm.watchFailed) Note("자동 점검 설정을 읽을 수 없어 추가 저축 제안을 보류했어요.")
        return
    }
    if (rule == null && watch?.rules?.savings != null) {
        Note("이 목표는 자동 점검에 포함되지 않았어요. 전체 저축 한도와 순서를 확인해 주세요.")
        TextAction("자동 점검 보기", flush = true) { c.open(Page.WATCH) }
        return
    }
    if (rule != null && watch.rules.closedMonth == state.currentMonth.toString()) {
        Note("이번 달 점검을 마쳤어요.")
        return
    }
    val review = if (rule != null) {
        Note("자동 점검 · ${bankWon(rule.reserve)}을 남기고 월 ${bankWon(rule.monthlyLimit)}까지 제안해요.")
        watchResult(c, watch).review
    } else {
        val journal = if (!state.demo && detectionAccess(c) == DetectionAccess.READY) c.vm.journal else DetectionState()
        val missed by PaymentListener.missed.collectAsState()
        remember(state, goal.id, journal, missed) { state.currentReview(goal.id, null, journal, missed) }
    } ?: return
    Gap(12)
    val share = review.shares.singleOrNull { it.goalId == goal.id } ?: return
    val gap = share.gap
    if (gap > 0) {
        val basis = if (rule?.priorityUntilFull == true && rule.goalId == goal.id) "최종 목표" else "월 목표"
        Note("이번 달 예정액을 다 넣어도 ${basis}까지 ${bankWon(gap)} 부족해요.", color = ink)
        Gap(4)
    }
    review.estimate?.let { estimate ->
        val extra = share.amount
        if (extra > 0) {
            Note("추가 저축 추정액 ${bankWon(extra)}", color = ink)
            Gap(4)
        }
        Note("월급 ${bankWon(estimate.salary)}에서 정기지출 ${bankWon(estimate.recurring)}, " +
            "저축·이체·출금 ${bankWon(estimate.outgoing)}, 예상 생활비 ${bankWon(estimate.living)}을 뺐어요.")
        Gap(4)
        if (review.paid > 0L) Note("이번 달 전체 추가 납입 ${bankWon(review.paid)}도 반영했어요.")
        Note("생활비는 지난달과 이번 달 지출, 설정한 생활비 하한 중 더 큰 금액을 기준으로 해요.")
        Gap(4)
    }
    Note(review.note)
    if (state.needsCashRefresh(state.today)) TextAction("현금 잔액 확인", flush = true) { c.open(Page.SPACE_DETAIL, Space.ASSET.key) }
    if (offerCheck) state.monthlySavingCheck(goal)?.let { check ->
        Gap(12)
        val first = date(requireNotNull(check.due), state.today)
        Note("${first}부터 매월 저축액을 확인해요. 점검은 직접 끌 때까지 반복돼요.")
        TextAction("매월 ${check.day}일 저축 점검 예약", flush = true) {
            if (c.showing && !c.vm.saving && c.vm.state == state) c.vm.record(listOf(check)) { saved ->
                when (saved) {
                    is Recorded.Done -> c.done("매월 점검을 예약했어요. 이체는 실행하지 않아요.") {
                        saved.undo { if (!it) c.vm.error = "기록이 바뀌어 되돌리지 못했어요." }
                    }
                    is Recorded.Failed -> c.vm.error = saved.reason
                }
            }
        }
    }
    Gap(8)
}

@Composable
private fun ConfirmSaving(c: Concept, goal: Goal) {
    val month = c.state.currentMonth
    val paid = goal.additional[month] ?: 0L
    var open by remember(goal, month) { mutableStateOf(false) }
    var value by remember(goal, month) { mutableStateOf(paid.takeIf { it > 0L }?.toString().orEmpty()) }
    Rule()
    LineItem("추가 납입 기록", "이번 달 일정 외 납입 누계", bankWon(paid), "savings", true) { open = !open }
    if (open) {
        Note("실제로 더 넣은 돈만 입력하세요. 정기 납입과 다른 목표에 적은 금액은 제외해요. 기존 누계를 바꾸며 0원을 입력하면 지워요.")
        Gap(12)
        val watch = c.vm.watch
        val suggested = if (watch == null) null else watchResult(c, watch).review?.shares?.find { it.goalId == goal.id }?.amount
        if (suggested != null && suggested > 0L && suggested + paid <= SavingsRule.MAX_AMOUNT) {
            TextAction("제안대로 넣었다면 누계 ${bankWon(paid + suggested)} 입력", flush = true) {
                value = (paid + suggested).toString()
            }
        }
        WatchAmount("${month.monthValue}월 추가 납입 총액", "extraPaid", value, 0L) { value = it }
        Gap(8)
        val amount = value.toLongOrNull()
        Primary("실제 납입액 저장", enabled = !c.vm.saving && amount != paid && amount != null && amount in 0..SavingsRule.MAX_AMOUNT) {
            if (c.showing && amount != null) c.vm.confirmExtra(goal, month, amount) { undo ->
                open = false
                c.feedback("추가 납입 누계를 저장했어요.", undo)
            }
        }
        TextAction("취소", flush = true) { open = false }
    }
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
