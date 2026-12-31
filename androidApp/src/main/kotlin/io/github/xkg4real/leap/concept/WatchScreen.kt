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
    var editing by remember(c.route) { mutableStateOf(c.route.draft.watchDraft != null) }
    if (rules.active && !editing) {
        WatchSummary(c, watch)
        Panel {
            Section("맡긴 일", "수정") { editing = true }
            Gap(8)
            rules.savings?.let {
                Note("매월 ${bankWon(it.reserve)}을 남기고 최대 ${bankWon(it.monthlyLimit)}까지 추가 저축을 제안해요.", color = ink)
                Gap(8)
            }
            if (rules.transfers) Note("적금·CMA·이체 일정과 출금 알림을 대조해요.", color = ink)
            if (rules.alerts && !c.state.reminders) {
                LineItem("알림이 꺼져 있어요", "결제 알림을 켜면 점검 결과를 받을 수 있어요.") { c.open(Page.PREFS) }
            } else if (rules.alerts) {
                Note("제안이 줄거나 보류될 때, 월말에 제안이 남거나 출금 확인이 필요할 때만 알려요.")
                NotificationAccess(c, vm.watchAllowed)
            } else Note("결과는 앱에서만 보여요.")
            Gap(12)
            TextAction("자동 점검 끄기", danger = true, flush = true) {
                if (c.showing) vm.saveWatch(rules, WatchRules()) { c.feedback("자동 점검을 껐어요.") }
            }
        }
    } else key(rules) {
        WatchSettings(c, rules) {
            c.route.draft.watchDraft = null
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
            Section("${s.month}월 · ${goal.title}", "목표 보기") { c.open(Page.GOAL_REVIEW, goal.id) }
            Gap(12)
            if (rules.closedMonth == s.currentMonth.toString()) {
                Note("이번 달 점검을 마쳤어요.", color = ink)
                Note(if (goal.deadline > s.currentMonth) "다음 달에 다시 계산해요. 납입 내역은 바뀌지 않았어요."
                    else "이번 달이 목표의 마지막 달이에요. 납입 내역은 바뀌지 않았어요.")
            } else {
                val review = result.review
                val extra = review?.estimate?.extra
                val title = when {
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
                Note(review?.note ?: "목표 기간과 남은 금액을 확인해 주세요.")
                if (detectionAccess(c) != DetectionAccess.READY || !c.vm.journal.includeShops) {
                    LineItem("결제 감지 설정", "일반 결제 알림을 허용해야 계산할 수 있어요.") { c.open(Page.DETECTION_SETTINGS) }
                } else if (s.bankPlans.none { it.kind == BankKind.SALARY } ||
                    s.bankPlans.any { it.kind == BankKind.SALARY && !it.confirmed(s.currentMonth) }) {
                    TextAction("월급 일정 확인", flush = true) { c.open(Page.BANK) }
                }
                if (extra != null && extra > 0) {
                    val plan = s.bankPlans.singleOrNull { it.id in goal.planIds }
                    if (plan != null) BankHandoff(c, plan)
                    else TextAction("입출금 일정 보기", flush = true) { c.open(Page.BANK) }
                }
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
    val due = s.records.filter { (it.inquiryDueDay ?: Long.MAX_VALUE) <= s.today }
    if (due.isNotEmpty()) {
        Panel {
            Section("답변 확인할 문의")
            for (item in due) LineItem(item.service.name, "문의 진행 상황 확인", icon = item.service.mark) { c.open(Page.REVIEW, item.id) }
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
    var savings by remember { mutableStateOf(original.savings != null || draft != null) }
    var transfers by remember { mutableStateOf(original.transfers) }
    var alerts by remember { mutableStateOf(original.alerts) }
    var id by remember { mutableStateOf(original.savings?.goalId ?: goals.singleOrNull()?.id) }
    var reserve by remember { mutableStateOf((draft?.first ?: original.savings?.reserve)?.toString().orEmpty()) }
    var limit by remember { mutableStateOf((draft?.second ?: original.savings?.monthlyLimit)?.toString().orEmpty()) }
    val goal = goals.find { it.id == id } ?: goals.singleOrNull()
    val keep = reserve.toLongOrNull()
    val cap = limit.toLongOrNull()
    val rule = if (savings && goal != null && keep != null && cap != null &&
        keep in 0..SavingsRule.MAX_AMOUNT && cap in 1..SavingsRule.MAX_AMOUNT) SavingsRule(goal.id, keep, cap) else null
    Panel(bottom = 16) {
        Section("어디까지 맡길까요?")
        if (draft != null) {
            Gap(8)
            Note("대화에서 가져온 조건이에요. 저장하기 전에는 적용되지 않아요.", color = ink)
        }
        Gap(6)
        Note("결제 알림이 오면 이 기기에서 다시 계산하고 매일 오전 9시쯤 점검해요. 송금과 자동이체 변경은 직접 해요.")
        Gap(8)
        SwitchLine("매월 추가 저축 계산", "월급 입금을 직접 확인하면 지출에 맞춰 제안액을 조정해요.", savings) { savings = it }
        if (savings) {
            if (goals.isEmpty()) {
                LineItem("저축 목표 만들기", "목표를 정한 뒤 점검을 맡길 수 있어요.") { c.open(Page.GOAL_FORM) }
            } else {
                if (goals.size == 1 && goal != null) Note("점검할 목표 · ${goal.title}", color = ink)
                else for (option in goals) PickLine(option.title, "한 가지 목표만 선택해요.", option.kind.icon,
                    option.id == id, true) { id = option.id }
                Gap(12)
                WatchAmount("남겨 둘 돈", "watchReserve", reserve, 0L) { reserve = it }
                Gap(10)
                WatchAmount("월 추가 저축 한도", "watchLimit", limit, 1L) { limit = it }
                Gap(8)
                Note("등록한 납입액은 한도에서 제외해요. 알림이 부족하거나 여러 목표가 겹치면 제안을 보류해요.")
            }
            Gap(12)
        }
        Rule()
        SwitchLine("출금 내역 대조", "기존 일정과 다른 금액이 보이거나 대조가 어려운 경우를 찾아요.", transfers) { transfers = it }
        Rule()
        SwitchLine("확인이 필요할 때만 알림", "제안 축소·보류, 월말에 남은 제안, 출금 확인이 필요한 경우만 알려요.", alerts) { alerts = it }
    }
    Gap(12)
    val active = savings || transfers
    val next = WatchRules(rule, transfers, alerts && active, original.closedMonth?.takeIf { rule?.goalId == original.savings?.goalId })
    Primary(if (original.active && !active) "자동 점검 끄기" else "점검 설정 저장",
        enabled = !c.vm.saving && (active || original.active) && (!savings || rule != null)) {
        focus.clearFocus()
        if (c.showing) c.vm.saveWatch(original, next) {
            back()
            if (alerts && c.state.reminders && !original.alerts) request()
        }
    }
    if (original.active) TextAction("수정 취소") { back() }
    else if (draft != null) TextAction("취소하고 대화로 돌아가기") { c.back() }
    Gap(12)
    Note("자동 점검 설정은 이 기기에만 저장해요. 언제든 끌 수 있고 백업 복원 시에는 다시 설정해야 해요.")
}

@Composable
private fun WatchAmount(label: String, tag: String, value: String, minimum: Long, change: (String) -> Unit) {
    val amount = value.toLongOrNull()
    val invalid = value.isNotBlank() && (amount == null || amount !in minimum..SavingsRule.MAX_AMOUNT)
    OutlinedTextField(value, { next -> if (next.length <= 10 && next.all { it in '0'..'9' }) change(next) },
        modifier = Modifier.fillMaxWidth().testTag(tag), label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        visualTransformation = remember { AmountText("") }, suffix = { Text("원") }, isError = invalid, shape = RoundedCornerShape(14.dp))
    if (invalid) Note("${bankWon(minimum)} 이상 입력해 주세요.", color = danger)
}
