package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.detectionGranted
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.*
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

private fun Concept.refundTime(): ZonedDateTime = if (state.demo) {
    LocalDate.ofEpochDay(state.today).atTime(12, 0).atZone(ZoneId.systemDefault())
} else ZonedDateTime.now()

private fun Concept.saveRefund(record: FollowUp, message: String, change: (Long, Long) -> FollowUp) {
    val now = refundTime()
    val next = try {
        change(now.toLocalDate().toEpochDay(), now.toInstant().toEpochMilli())
    } catch (_: IllegalArgumentException) {
        feedback("날짜와 금액을 다시 확인해 주세요.")
        return
    }
    val saved = showing && record in vm.state.records && vm.save(next) {
        val undo = { if (next in vm.state.records) vm.save(record) }
        if (next.outcome == Outcome.RESOLVED) done(message, undo) else feedback(message, undo)
    }
    if (!saved) feedback("기록을 저장하지 못했어요. 다시 확인해 주세요.")
}

@Composable
private fun RefundAmount(label: String, tag: String, value: String, currency: Currency, change: (String) -> Unit) {
    OutlinedTextField(
        value, { if (it.length <= 16) change(it) }, Modifier.fillMaxWidth().testTag(tag),
        label = { Text(label) }, suffix = { Text(if (currency == Currency.KRW) "원" else currency.name) },
        singleLine = true, shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (currency.digits == 0) KeyboardType.Number else KeyboardType.Decimal),
    )
}

@Composable
internal fun RefundEntry(c: Concept, record: FollowUp, resolve: () -> Unit) {
    var entering by remember(record) { mutableStateOf(false) }
    if (!entering) {
        Secondary("환불 약속 기록하기") { entering = true }
        Gap(10)
        Secondary("문의가 해결됐어요", onClick = resolve)
        return
    }
    var value by remember { mutableStateOf("") }
    var due by remember { mutableStateOf<Long?>(null) }
    var currency by remember { mutableStateOf(Currency.KRW) }
    var choosing by remember { mutableStateOf(false) }
    val amount = currency.parse(value)?.takeIf { it in 1..RefundPromise.MAX_AMOUNT }
    val date = due?.takeIf { it >= c.state.today }
    val focus = LocalFocusManager.current
    val asking = Asking(!c.vm.saving, due != null, false, false, remember { FocusRequester() }) { focus.clearFocus() }
    Gap(12)
    Section("결제처에서 안내한 환불 약속")
    Gap(6)
    Note("환불받기로 한 금액과 예정일을 입력하세요. 기존 문의 점검일도 이 날짜로 바뀌어요.")
    Box {
        TextAction("통화 · ${currency.label}", flush = true) { choosing = true }
        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
            for (option in Currency.entries) DropdownMenuItem(text = { Text(option.label) }, onClick = {
                if (currency != option) value = ""
                currency = option
                choosing = false
            })
        }
    }
    RefundAmount("약속한 환불액", "refund-expected", value, currency) { value = it }
    if (value.isNotBlank() && amount == null) Note("0보다 큰 금액을 통화에 맞게 입력하세요.", color = danger)
    Gap(14)
    InfoRow("환불 예정일", due?.let(::fullDate) ?: "날짜 선택")
    MonthGrid(due, c.state.today, "refund-due", asking) { due = it; focus.clearFocus() }
    if (due != null && date == null) Note("오늘 또는 이후 날짜를 선택하세요.", color = danger)
    Gap(12)
    Primary("환불 약속 저장", enabled = amount != null && date != null && !c.vm.saving) {
        if (amount != null && date != null) c.saveRefund(record, "환불 약속을 기록했어요.") { today, now ->
            record.expectRefund(amount, currency, date, today, now)
        }
    }
    TextAction("입력 취소", flush = true) { entering = false }
}

@Composable
internal fun RefundSummary(plan: RefundPromise) {
    InfoRow("약속한 환불액", plan.currency.format(plan.expected))
    InfoRow("환불 예정일", fullDate(plan.dueDay))
    InfoRow("확인한 누계", plan.currency.format(plan.confirmed))
    InfoRow("남은 환불액", plan.currency.format(plan.remaining))
}

private fun Concept.currentEvidence(record: FollowUp): RefundEvidence? {
    val journal = vm.journal
    val access = vm.detection
    if (!vm.state.demo && (!journal.enabled || access.busy || access.stopping || access.loading ||
            access.failed || DetectionStore.pauseRequested)) return null
    val time = refundTime()
    return record.refundEvidence(
        if (journal.includeShops) vm.payments else journal.payments.filter { it.merchantId != SHOP },
        vm.state.records, vm.state.contracts, journal.sources.mapNotNull(paymentSources::get).toSet(),
        journal.dismissed, time.toLocalDate().toEpochDay(), time.toInstant().toEpochMilli(),
    )
}

private enum class RefundAction { MATCH, MANUAL, REMOVE }

@Composable
internal fun RefundReview(c: Concept, record: FollowUp) {
    val plan = record.refund ?: return
    val currency = plan.currency
    val context = LocalContext.current
    val ready = detectionAccess(c) == DetectionAccess.READY
    val journal = c.vm.journal
    val evidence = if (ready) c.currentEvidence(record) else null
    val suggested = evidence?.suggestedTotal(plan)
    var action by remember(record) { mutableStateOf<RefundAction?>(null) }
    // 알림이나 권한이 바뀌면 이전 제안으로 확인을 마칠 수 없다.
    var selected by remember(record, journal, ready) { mutableStateOf<RefundEvidence?>(null) }
    Section(if (c.state.today > plan.dueDay) "환불 예정일이 지났어요" else "환불 진행 상황")
    Gap(10)
    RefundSummary(plan)
    Gap(10)
    val total = evidence?.total
    when {
        !ready -> Note("결제 알림 감지를 사용할 수 없어 명세서로 확인해야 해요.")
        evidence == null -> Note("약속을 기록한 뒤 새로 대조할 취소 알림이 없어요. 실제 환불 여부는 명세서에서 확인하세요.")
        total == null -> Note("취소 알림이 겹치거나 이전 누계와 맞지 않아요. 명세서에서 환불 총액을 확인하세요.")
        else -> {
            Note("${fullDate(evidence.latestDay)}까지 취소 알림 ${evidence.count}건 · 누계 ${currency.format(total)}")
            when {
                total > plan.expected -> Note("약속보다 ${currency.format(total - plan.expected)} 많아요. 다른 거래가 섞였는지 확인하세요.", color = danger)
                total < plan.expected -> Note("약속보다 ${currency.format(plan.expected - total)} 적어요. 부분 환불인지 확인하세요.")
                else -> Note("약속한 금액과 같아요. 해당 결제의 환불인지 명세서에서 확인하세요.")
            }
        }
    }
    Gap(14)
    val current = action
    if (current == null) {
        if (suggested != null) {
            Primary("알림과 명세서 대조하기") { selected = evidence; action = RefundAction.MATCH }
            Gap(10)
        }
        Secondary("환불 누계 직접 입력") { action = RefundAction.MANUAL }
        TextAction("환불 약속 지우기", flush = true) { action = RefundAction.REMOVE }
        return
    }
    if (current == RefundAction.MATCH && (selected != evidence || suggested == null)) {
        LaunchedEffect(Unit) { action = null; selected = null; c.feedback("알림이 바뀌었어요. 다시 확인해 주세요.") }
        return
    }
    RefundConfirmation(current, plan, suggested, dismiss = { action = null; selected = null }) { amount ->
        action = null
        // 설정 화면에서 막 돌아왔거나 확인 직전에 권한·선택 앱이 바뀐 경우를 다시 검사한다.
        if (current == RefundAction.MATCH && (journal != c.vm.journal || selected == null ||
                (!c.vm.state.demo && (!detectionGranted(context) || DetectionStore.missingPermit(context, journal))) ||
                selected != c.currentEvidence(record))) {
            c.feedback("알림을 다시 확인할 수 없어요. 명세서에서 확인한 누계를 직접 입력하세요.")
        } else if (current == RefundAction.REMOVE) {
            c.saveRefund(record, "환불 약속을 지웠어요.") { _, _ -> record.copy(refund = null, inquiryDueDay = null) }
        } else if (amount != null) {
            val message = if (amount == plan.expected) "환불 확인을 마쳤어요." else "확인한 환불 누계를 기록했어요."
            c.saveRefund(record, message) { today, now -> record.confirmRefund(amount, today, now) }
        }
        selected = null
    }
}

@Composable
private fun RefundConfirmation(
    action: RefundAction, plan: RefundPromise, suggested: Long?, dismiss: () -> Unit, confirm: (Long?) -> Unit,
) {
    var entered by remember(action) { mutableStateOf("") }
    val currency = plan.currency
    val manual = action == RefundAction.MANUAL
    val removing = action == RefundAction.REMOVE
    val total = (if (manual) currency.parse(entered) else suggested)?.takeIf { it > plan.confirmed && it <= plan.expected }
    val focus = LocalFocusManager.current
    Rule()
    Gap(14)
    if (removing) {
        Section("환불 약속을 지울까요?")
        Gap(8)
        Note("환불 약속과 확인한 누계, 점검 일정을 지워요. 추가 결제 기록은 남아요.")
        TextAction("약속 지우기", danger = true) { confirm(null) }
    } else {
        Section("명세서에서 확인한 환불 총액")
        Gap(8)
        Note("이 결제에 대해 지금까지 돌려받은 금액을 모두 합친 값이에요. 이전에 확인한 ${currency.format(plan.confirmed)}도 포함하세요.")
        Gap(10)
        if (manual) RefundAmount("누적 환불액", "refund-total", entered, currency) { entered = it }
        else InfoRow("취소 알림 누계", currency.format(requireNotNull(total)))
        if (total != null) {
            InfoRow("반영 후 남은 금액", currency.format(plan.expected - total))
            if (total == plan.expected) Note("전액을 확인하면 문의를 해결로 표시하고 점검 일정을 종료해요.")
        } else if (entered.isNotBlank()) Note("이전 누계보다 크고 약속한 ${currency.format(plan.expected)} 이하인 금액을 입력하세요.", color = danger)
        Gap(12)
        Primary("명세서 확인 완료", enabled = total != null) { focus.clearFocus(); confirm(total) }
    }
    TextAction("취소", flush = true) { focus.clearFocus(); dismiss() }
}
