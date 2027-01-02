package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.PaymentListener
import io.github.xkg4real.leap.followup.*

/** 화면에서도 알람과 같은 권한 및 누락 조건으로 다시 계산한다. 저장한 이전 금액은 표시하지 않는다. */
@Composable
internal fun watchResult(c: Concept, watch: WatchState): WatchResult {
    val state = c.state
    val vm = c.vm
    val journal = if (state.demo || vm.detection.failed || vm.detection.stopping ||
        vm.detection.loading || !hasAccess()) DetectionState() else vm.journal
    val missed by PaymentListener.missed.collectAsState()
    return remember(state, watch, journal, missed) { state.evaluateWatch(watch, journal, missed) }
}

@Composable
internal fun WatchScreen(c: Concept) {
    if (c.state.demo) return
    Gap(12)
    val vm = c.vm
    val watch = vm.watch
    if (watch == null) {
        Panel {
            if (vm.watchFailed) {
                Note("자동 점검 설정을 읽을 수 없어요. 설정을 지워도 목표와 결제 기록은 남아요.")
                TextAction("자동 점검 설정 지우기", danger = true) { vm.saveWatch(null, WatchRules()) {} }
            } else Note("설정을 불러오고 있어요.")
        }
        return
    }
    val rules = watch.rules
    var editing by remember(c.route) { mutableStateOf(c.route.draft.watchDraft != null ||
        c.route.draft.compoundDraft != null || c.route.draft.flexibleDraft != null) }
    if (rules.active && !editing) {
        WatchSummary(c, watch)
        if (rules.savings != null && rules.learning != null) LearningPanel(c, watch)
        Panel {
            Section("맡긴 일", "수정") { editing = true }
            Gap(8)
            rules.savings?.let {
                Note("매월 ${bankWon(it.reserve)}을 남기고 최대 ${bankWon(it.monthlyLimit)}까지 추가 저축을 제안해요.", color = ink)
                if (it.livingFloor > 0L) Note("월 생활비 최소 ${bankWon(it.livingFloor)} 확보")
                if (it.following.isNotEmpty()) {
                    Note(it.orderedIds.mapNotNull { id -> c.state.goals.find { g -> g.id == id }?.title }.joinToString(" → "))
                    if (rules.adaptive) Note("금액이 부족한 달에는 기한이 가까운 목표부터 배분해요.")
                    if (it.priorityUntilFull) Note("첫 목표는 최종 목표액까지 먼저 채워요.")
                }
                it.pauseAbove?.let { threshold ->
                    val scope = if (it.medicalOnly) "병원·의원·약국 등" else "감지한 전체"
                    val period = it.pauseMonth?.toString() ?: "매월"
                    Note("$period · $scope 결제가 ${bankWon(threshold)}을 넘으면 제안을 쉬어요.")
                }
                Gap(8)
            }
            if (rules.savings != null) PreferenceEditor(c, rules)
            if (rules.attention) Note("환불 후보와 평소보다 큰 결제를 찾아요.", color = ink)
            if (rules.transfers) Note("적금·CMA·이체 일정과 출금 알림을 대조해요.", color = ink)
            if (rules.alerts && !c.state.reminders) {
                LineItem("알림이 꺼져 있어요", "결제 알림을 켜면 점검 결과를 받을 수 있어요.") { c.open(Page.PREFS) }
            } else if (rules.alerts) {
                Note("저축 제안이 줄거나 보류될 때, 월말에 제안이 남거나 직접 확인할 내역이 있을 때 알려요.")
                NotificationAccess(c, vm.watchAllowed)
            } else Note("결과는 앱에서만 보여요.")
            Gap(12)
            TextAction("자동 점검 끄기", danger = true, flush = true) {
                if (c.showing) vm.saveWatch(rules, WatchRules()) { c.feedback("자동 점검을 껐어요.") }
            }
        }
    } else key(rules) {
        WatchSettings(c, rules) {
            c.route.draft.flexibleDraft = null
            c.route.draft.watchDraft = null
            c.route.draft.compoundDraft = null
            editing = false
        }
    }
    Gap(20)
}

@Composable
private fun WatchSummary(c: Concept, watch: WatchState) {
    val s = c.state
    val rules = watch.rules
    val result = watchResult(c, watch)
    val rule = rules.savings
    val goal = s.goals.find { it.id == rule?.goalId }
    if (goal != null && rule != null) {
        Panel(bottom = 18) {
            if (rule.following.isEmpty()) Section("${s.month}월 · ${goal.title}", "목표 보기") { c.open(Page.GOAL_REVIEW, goal.id) }
            else Section("${s.month}월 · 목표 ${rule.orderedIds.size}개")
            Gap(12)
            if (rules.closedMonth == s.currentMonth.toString()) {
                Note("이번 달 점검을 마쳤어요.", color = ink)
                Note(if (goal.deadline > s.currentMonth) "다음 달에 다시 계산해요. 납입 내역은 바뀌지 않았어요."
                    else "이번 달이 목표의 마지막 달이에요. 납입 내역은 바뀌지 않았어요.")
            } else {
                val review = result.review
                val extra = review?.estimate?.extra
                val complete = rule.orderedIds.all { id ->
                    s.goals.find { it.id == id }?.let { s.goalProgress(it).remaining == 0L } == true
                }
                val title = when {
                    complete -> "저축 목표를 달성했어요"
                    extra != null && extra > 0L -> "추가 저축 제안 ${bankWon(extra)}"
                    result.next.change == SavingsChange.WITHDRAWN -> "이전 제안을 거뒀어요"
                    review?.gap == 0L -> "추가 저축이 필요 없어요"
                    else -> "지금은 제안을 보류해요"
                }
                Text(title, style = MaterialTheme.typography.headlineSmall, color = ink)
                Gap(8)
                if (result.next.change == SavingsChange.LOWER) Note("지출과 일정을 다시 확인해 제안액을 줄였어요.")
                review?.estimate?.let {
                    Note("월급 ${bankWon(it.salary)}에서 정기지출 ${bankWon(it.recurring)}, 예정 출금 ${bankWon(it.outgoing)}, 예상 생활비 ${bankWon(it.living)}, 여유자금 ${bankWon(rule.reserve)}을 뺐어요.")
                    Gap(6)
                }
                if (review != null && review.paid > 0L) Note("이번 달 추가 납입 ${bankWon(review.paid)}을 한도와 여유액에 반영했어요.")
                if (!complete) Note(review?.note ?: "목표 기간과 남은 금액을 확인해 주세요.")
                if (rule.following.isNotEmpty()) {
                    val order = review?.shares?.map { it.goalId }?.takeIf { it.isNotEmpty() } ?: rule.orderedIds
                    if (order != rule.orderedIds) Note("이번 달 여유액이 부족해 가까운 기한부터 배분했어요.", color = ink)
                    order.forEachIndexed { index, id ->
                        val target = s.goals.find { it.id == id } ?: return@forEachIndexed
                        val share = review?.shares?.find { it.goalId == id }
                        val paid = target.additional[s.currentMonth] ?: 0L
                        LineItem("${index + 1}순위 · ${target.title}", "추가 납입 ${bankWon(paid)}",
                            if (extra != null && share != null) bankWon(share.amount) else "목표 보기", "savings", true) {
                            c.open(Page.GOAL_REVIEW, id)
                        }
                    }
                }
                val guard = s.savingsGuard?.takeIf { it.month == s.currentMonth }
                if (!complete && (s.needsCashRefresh(s.today) || guard != null && guard.pendingCash.isNotEmpty())) {
                    TextAction("현금 잔액 확인", flush = true) { c.open(Page.SPACE_DETAIL, Space.ASSET.key) }
                } else if (!complete && guard == null && (detectionAccess(c) != DetectionAccess.READY || !c.vm.journal.includeShops)) {
                    LineItem("결제 감지 설정", "일반 결제 알림을 허용해야 계산할 수 있어요.") { c.open(Page.DETECTION_SETTINGS) }
                } else if (!complete && guard == null && (s.bankPlans.none { it.kind == BankKind.SALARY } ||
                    s.bankPlans.any { it.kind == BankKind.SALARY && !it.confirmed(s.currentMonth) })) {
                    TextAction("월급 일정 확인", flush = true) { c.open(Page.BANK) }
                }
                if (extra != null && extra > 0 && rule.following.isEmpty()) {
                    TextAction("추가 납입 기록하기", flush = true) { c.open(Page.GOAL_REVIEW, goal.id) }
                    val plan = s.bankPlans.singleOrNull { it.id in goal.planIds }
                    if (plan != null) BankHandoff(c, plan)
                    else TextAction("입출금 일정 보기", flush = true) { c.open(Page.BANK) }
                }
                if (!complete && review?.estimate != null) ReplanComparison(c, rules, review)
                Gap(14)
                Secondary("이번 달 점검 마치기", enabled = !c.vm.saving) {
                    if (c.showing && s.today == c.vm.state.today) {
                        c.vm.saveWatch(rules, rules.copy(closedMonth = s.currentMonth.toString())) {}
                    }
                }
                Gap(8)
                Note("이번 달 제안만 닫아요. 이체하거나 납입을 기록하지 않아요.")
            }
        }
        Gap(12)
    }
    if (rules.transfers) {
        Panel {
            Section("출금 확인")
            if (detectionAccess(c, bank = true) != DetectionAccess.READY) {
                LineItem("입출금 감지 설정", "허용한 은행 앱의 알림만 대조할 수 있어요.") { c.open(Page.BANK_SETTINGS) }
            } else if (result.exceptions.isEmpty()) {
                LineItem("입출금 일정 보기", "현재 대조할 항목이 없어요. 실제 출금 여부는 은행에서 확인하세요.") { c.open(Page.BANK) }
            } else for (plan in s.bankPlans) {
                val issue = result.exceptions[plan.id] ?: continue
                val note = when (issue.status) {
                    PlanReviewStatus.NO_MATCH -> "대조할 알림이 없어 내역 확인이 필요해요."
                    PlanReviewStatus.PREVIOUS_AMOUNT -> "이전 금액과 같은 알림이 있어요."
                    else -> "어떤 출금인지 확인해 주세요."
                }
                LineItem(plan.label, note, "대조", "bank", true) { c.open(Page.BANK) }
            }
        }
        Gap(12)
    }
    if (rules.attention) {
        AttentionPanel(c)
        Gap(12)
    }
    val due = s.records.filter { (it.inquiryDueDay ?: Long.MAX_VALUE) <= s.today }
    if (due.isNotEmpty()) {
        Panel {
            Section(if (due.any { it.refund != null }) "확인할 문의와 환불" else "답변 확인할 문의")
            for (item in due) LineItem(item.service.name, if (item.refund != null) "환불 내역 확인" else "문의 진행 상황 확인",
                icon = item.service.mark) { c.open(Page.REVIEW, item.id) }
        }
        Gap(12)
    }
}

@Composable
private fun WatchSettings(c: Concept, original: WatchRules, back: () -> Unit) {
    val goals = c.state.planGoals
    val focus = LocalFocusManager.current
    val request = rememberNotificationRequest(c)
    val draft = c.route.draft.watchDraft
    val compound = c.route.draft.compoundDraft
    val flexible = c.route.draft.flexibleDraft
    val fromChat = draft != null || compound != null || flexible != null
    var savings by remember { mutableStateOf(original.savings != null || fromChat) }
    var attention by remember { mutableStateOf(original.attention) }
    var transfers by remember { mutableStateOf(original.transfers) }
    var alerts by remember { mutableStateOf(original.alerts) }
    val initial = original.validFor(c.state).savings
    val requested = compound?.let { d ->
        val first = goals.singleOrNull { it.title == d.first && it.target == d.target }
        val second = goals.singleOrNull { it.title == d.second }
        if (first != null && second != null) listOf(first.id, second.id) else emptyList()
    }
    val named = flexible?.takeIf { it.first != null }?.let { d ->
        val first = goals.singleOrNull { it.title == d.first }
        val second = goals.singleOrNull { it.title == d.second }
        if (first != null && second != null && first.id != second.id) listOf(first.id, second.id) else emptyList()
    }
    var order by remember(goals.map { it.id }) {
        mutableStateOf(named ?: requested ?: initial?.orderedIds ?: listOfNotNull(goals.singleOrNull()?.id))
    }
    var priority by remember { mutableStateOf(compound != null || named == null && initial?.priorityUntilFull == true) }
    var adaptive by remember { mutableStateOf(original.adaptive && named == null && compound == null) }
    var learn by remember { mutableStateOf(original.learning != null) }
    var reserve by remember { mutableStateOf((draft?.first ?: flexible?.reserve ?: initial?.reserve ?: compound?.let { 0L })?.toString().orEmpty()) }
    var limit by remember { mutableStateOf((draft?.second ?: flexible?.limit ?: initial?.monthlyLimit)?.toString().orEmpty()) }
    var floor by remember { mutableStateOf((compound?.living ?: flexible?.living ?: initial?.livingFloor)?.takeIf { it > 0 }?.toString().orEmpty()) }
    var stop by remember { mutableStateOf((compound?.threshold ?: initial?.pauseAbove)?.toString().orEmpty()) }
    var medical by remember { mutableStateOf(compound?.medical ?: initial?.medicalOnly ?: false) }
    var once by remember { mutableStateOf(compound?.thisMonth ?: (initial?.pauseMonth != null)) }
    var advanced by remember { mutableStateOf(compound != null || floor.isNotEmpty() || stop.isNotEmpty()) }
    val keep = reserve.toLongOrNull()
    val cap = limit.toLongOrNull()
    val living = floor.ifBlank { "0" }.toLongOrNull()
    val threshold = stop.toLongOrNull()
    val missing = goals.any { it.id !in order && c.state.goalProgress(it).remaining > 0L }
    val validOrder = order.isNotEmpty() && !missing && order.all { id -> goals.any { it.id == id } }
    val rule = if (savings && validOrder && keep != null && cap != null && living != null &&
        keep in 0..SavingsRule.MAX_AMOUNT && cap in 1..SavingsRule.MAX_AMOUNT && living in 0..SavingsRule.MAX_AMOUNT &&
        (stop.isEmpty() || threshold != null && threshold in 0..SavingsRule.MAX_AMOUNT)) {
        SavingsRule(order.first(), keep, cap, order.drop(1), living, threshold, threshold != null && medical,
            priority && order.size > 1, c.state.currentMonth.takeIf { once && threshold != null })
    } else null
    Panel(bottom = 16) {
        Section("어디까지 맡길까요?")
        if (fromChat) {
            Gap(8)
            Note("대화에서 가져온 조건이에요. 저장하기 전에는 적용되지 않아요.", color = ink)
            if (flexible != null && initial != null) Note("따로 말하지 않은 조건은 이전 설정을 유지했어요. 순서와 중단 조건도 확인해 주세요.")
            if (named != null) {
                Note("${flexible.first}의 월 목표액을 먼저 채운 다음 ${flexible.second}에 배분해요.")
                if (named.isEmpty()) Note("요청한 목표를 정확히 찾지 못했어요. 목표와 순서를 직접 선택해 주세요.", color = danger)
            }
            if (compound != null) {
                Note("${compound.first} ${bankWon(compound.target)} 달성 후 ${compound.second} 순서예요. 월 한도를 확인해 주세요.")
                if (requested.isNullOrEmpty()) Note("목표 이름 또는 금액이 맞지 않아요. 목표를 먼저 맞추거나 직접 새 순서를 선택해 주세요.", color = danger)
            }
        }
        Gap(6)
        Note("결제 알림이 오면 이 기기에서 다시 계산하고 매일 오전 9시쯤 점검해요. 송금과 자동이체 변경은 직접 해요.")
        Gap(8)
        SwitchLine("매월 추가 저축 계산", "월급 입금을 직접 확인하면 지출에 맞춰 제안액을 조정해요.", savings) { savings = it }
        if (savings) {
            if (goals.isEmpty()) {
                LineItem("저축 목표 만들기", "목표를 정한 뒤 점검을 맡길 수 있어요.") { c.open(Page.GOAL_FORM) }
            } else {
                if (goals.size == 1 && compound == null && named == null) Note("점검할 목표 · ${goals.first().title}", color = ink)
                else {
                    Note("먼저 채울 순서로 선택하세요. 다시 누르면 순서에서 빠져요.")
                    for (option in goals) {
                        val rank = order.indexOf(option.id) + 1
                        val note = if (rank == 0) "선택 안 함" else "${rank}순위"
                        PickLine(option.title, "$note · 목표 ${bankWon(option.target)}", option.kind.icon,
                            rank > 0, true) { order = if (it) order + option.id else order - option.id }
                    }
                    if (missing) Note("진행 중인 목표를 모두 선택해 주세요.")
                    if (order.size > 1) SwitchLine("첫 목표부터 완성", "켜면 첫 목표를 달성할 때까지 우선해요. 끄면 월 목표액까지만 순서대로 채워요.", priority) { priority = it }
                    if (order.size > 1 && !priority) SwitchLine("기한에 따라 자동 재배분",
                        "이번 달 여유액이 부족하면 기한이 가까운 목표를 먼저 채워요. 기한이 같으면 선택한 순서를 따라요.",
                        adaptive) { adaptive = it }
                    if (compound != null && requested.isNullOrEmpty() || named?.isEmpty() == true) TextAction("저축 목표 만들기") { c.open(Page.GOAL_FORM) }
                }
                Gap(12)
                WatchAmount("남겨 둘 돈", "watchReserve", reserve, 0L) { reserve = it }
                Gap(10)
                WatchAmount("월 추가 저축 한도", "watchLimit", limit, 1L) { limit = it }
                Gap(8)
                Note("모든 목표에 한도를 함께 써요. 정기 납입은 제외하고 직접 기록한 추가 납입은 차감해요.")
                SwitchLine("납입 결과로 제안 조정",
                    "켠 뒤 제안액과 직접 확인한 추가 납입액을 월별로 이 기기에만 보관해요. 3개월분부터 제안을 낮출 수 있어요.",
                    learn) { learn = it }
                if (learn) Note("지난 1년 중 최근 6개월분의 납입액 중앙값을 넘지 않게 제안해요. 목표 순서와 지출 확인 기준은 그대로예요.")
                if (original.learning != null) Note("조정을 끄거나 저축 조건·배분 방식·출금 대조 설정을 바꾸면 이전 조정 기록은 삭제돼요.")
                TextAction(if (advanced) "생활비·중단 조건 접기" else "생활비·중단 조건 설정", flush = true) { advanced = !advanced }
                if (advanced) {
                    WatchAmount("최소 생활비 (선택)", "watchFloor", floor, 0L) { floor = it }
                    Gap(8)
                    Note("예상 생활비와 비교해 더 큰 금액을 확보해요. 남겨 둘 돈은 생활비와 별도예요.")
                    Gap(12)
                    WatchAmount("이 금액 초과 시 저축 쉬기 (선택)", "watchPause", stop, 0L) { stop = it }
                    if (stop.isNotEmpty()) {
                        SwitchLine("병원비만 합산", "가게 이름에 병원·의원·약국·치과·의료원이 있는 결제만 세요. 일부 결제가 빠질 수 있어요.", medical) { medical = it }
                        SwitchLine("이번 달만 중단 조건 적용", "끄면 매월 같은 기준으로 확인해요.", once) { once = it }
                        Note("허용한 앱의 이번 달 결제에서 취소를 반영한 금액만 비교해요.")
                    }
                }
            }
            Gap(12)
        }
        Rule()
        SwitchLine("출금 내역 대조", "기존 일정과 다른 금액이 보이거나 대조가 어려운 경우를 찾아요.", transfers) { transfers = it }
        Rule()
        SwitchLine("환불·이상 결제 점검", "허용한 결제 알림에서 환불 후보와 평소보다 큰 결제를 찾아요.", attention) { attention = it }
        Rule()
        SwitchLine("확인이 필요할 때만 알림", "제안 변경·월말 점검과 직접 확인이 필요한 내역을 알려요.", alerts) { alerts = it }
    }
    Gap(12)
    val active = savings || transfers || attention
    val next = WatchRules(rule, transfers, alerts && active, original.closedMonth?.takeIf { rule?.goalId == original.savings?.goalId },
        attention = attention, adaptive = adaptive && rule != null && rule.following.isNotEmpty() && !rule.priorityUntilFull,
        preference = original.preference.takeIf { rule != null },
        learning = if (learn && rule != null) original.learning ?: SavingsLearning() else null)
    Primary(if (original.active && !active) "자동 점검 끄기" else "점검 설정 저장",
        enabled = !c.vm.saving && (active || original.active) && (!savings || rule != null)) {
        focus.clearFocus()
        if (c.showing) c.vm.saveWatch(original, next) {
            back()
            if (alerts && c.state.reminders && !original.alerts) request()
        }
    }
    if (original.active) TextAction("수정 취소") { back() }
    else if (fromChat) TextAction("취소하고 대화로 돌아가기") { c.back() }
    Gap(12)
    Note("자동 점검 설정은 이 기기에만 저장해요. 언제든 끌 수 있고 백업 복원 시에는 다시 설정해야 해요.")
}

@Composable
internal fun WatchAmount(label: String, tag: String, value: String, minimum: Long, change: (String) -> Unit) {
    val amount = value.toLongOrNull()
    val invalid = value.isNotBlank() && (amount == null || amount !in minimum..SavingsRule.MAX_AMOUNT)
    OutlinedTextField(value, { next -> if (next.length <= 10 && next.all { it in '0'..'9' }) change(next) },
        modifier = Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        visualTransformation = remember { AmountText("") }, suffix = { Text("원") }, isError = invalid, shape = RoundedCornerShape(14.dp))
    if (invalid) Note("${bankWon(minimum)} 이상 입력해 주세요.", color = danger)
}
