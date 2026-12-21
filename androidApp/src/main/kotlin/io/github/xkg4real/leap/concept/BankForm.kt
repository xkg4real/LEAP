package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.bankSources
import java.time.LocalDate
import java.util.UUID

// Do not retain rejected labels in the Activity saved-state bundle.
private val labelSaver = Saver<String, String>(
    save = { it.takeUnless(PrivateInput::mayContainSecret) },
    restore = { it },
)

@Composable
internal fun BankForm(c: Concept) {
    val id = c.route.id
    val match = c.vm.bankRows.find { id == "match:${it.event.id}" }
    val matchingId = rememberSaveable(id) { match?.similar?.id.orEmpty() }
    val existing = if (match != null) match.similar?.takeIf { it.id == matchingId }
        else c.state.bankPlans.find { id == "plan:${it.id}" }
    val row = c.vm.bankRows.find { id == "event:${it.event.id}" }
    val event = row?.event
    Gap(18)
    if (id.isNotEmpty() && existing == null && (event == null || row.linked != null)) {
        Title("일정이나 알림이 변경됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val month = c.state.currentMonth.toString()
    var kind by rememberSaveable(id) { mutableStateOf(existing?.kind ?: event?.kind ?: BankKind.SALARY) }
    var label by rememberSaveable(id, stateSaver = labelSaver) { mutableStateOf(existing?.label.orEmpty()) }
    var amountText by rememberSaveable(id) { mutableStateOf((existing?.amount ?: event?.amount)?.toString().orEmpty()) }
    val initialDay = existing?.day ?: event?.let { LocalDate.ofEpochDay(it.day).dayOfMonth }
    var dayText by rememberSaveable(id) { mutableStateOf(initialDay?.toString().orEmpty()) }
    var checked by rememberSaveable(id, month) { mutableStateOf(existing?.checkedMonth == month) }
    var remind by rememberSaveable(id) { mutableStateOf(existing?.remind ?: false) }
    var deleting by rememberSaveable(id) { mutableStateOf(false) }
    val amount = amountText.toLongOrNull()?.takeIf { it in 1L..9_999_999_999L }
    val day = dayText.toIntOrNull()?.takeIf { it in 1..31 }
    val sensitiveLabel = PrivateInput.mayContainSecret(label)
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    val requestPermission = rememberNotificationRequest(c)

    Title(if (existing == null) "매월 일정 추가" else "매월 일정 관리")
    Gap(8)
    Note(when {
        row?.opposite != null -> "같은 금액의 입출금이 있어요. 한 번의 이체라면 한쪽만 등록하세요."
        event != null -> "알림에서 찾은 금액과 날짜예요. 매월 반복되는지 확인하고 수정하세요."
        else -> "매월 예정 금액을 기록해요. 실제 이체는 은행 앱에서 진행하세요."
    })
    if (match != null && existing != null) {
        val item = match.event
        val direction = if (item.incoming) "입금" else "출금"
        Gap(12)
        Panel(top = 14, bottom = 14) {
            Section("알림과 일정 대조")
            Gap(6)
            Note("${bankSources[item.source] ?: "금융 앱"} · ${date(item.day)} $direction ${bankWon(item.amount)}", color = blue)
            Note("저장한 일정 · 매월 ${existing.day}일 ${bankWon(existing.amount)}")
            Gap(6)
            Note("이번 달 거래가 맞을 때만 확인 완료를 켜세요. 금액을 바꾸면 매월 예정액이 달라져요.")
        }
    }
    if (c.state.demo) Note("예시에만 반영돼요. 실제 알림을 보내지 않아요.", color = blue)
    Gap(16)
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (group in BankKind.entries.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in group) {
                    val selected = kind == option
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(if (selected) blue else paper)
                        .selectable(selected, enabled = !saving, role = Role.RadioButton) { kind = option }
                        .heightIn(min = 48.dp).padding(6.dp), contentAlignment = Alignment.Center) {
                        Text(option.title, style = MaterialTheme.typography.titleSmall, color = if (selected) paper else ink)
                    }
                }
            }
        }
    }
    Gap(16)
    OutlinedTextField(
        value = label, isError = sensitiveLabel, onValueChange = { if (it.length <= 24) label = it },
        label = { Text("일정 이름 (선택)") }, placeholder = { Text(kind.title) },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), singleLine = true, enabled = !saving,
        shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("bankLabel"),
    )
    Gap(6)
    if (sensitiveLabel) Text("번호와 이메일을 빼고 일정 이름을 적어 주세요.", color = MaterialTheme.colorScheme.error)
    else Note("계좌번호나 실명은 입력하지 마세요.")
    Gap(12)
    ExpenseNumber("예정 금액", "원", "bankAmount", amountText, !saving, ImeAction.Next,
        if (amountText.isNotEmpty() && amount == null) "1원부터 9,999,999,999원까지 숫자로 입력하세요." else null,
    ) { amountText = it }
    Gap(12)
    ExpenseNumber("매월 날짜", "일", "bankDay", dayText, !saving, ImeAction.Done,
        if (dayText.isNotEmpty() && day == null) "1일부터 31일 사이로 입력하세요." else null,
    ) { dayText = it }
    Gap(12)
    if (amount != null && day != null) Note("매월 ${day}일 · ${bankWon(amount)}", color = blue)
    if (day != null && day >= 29) Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.")
    Gap(10)
    ToggleRow("이번 달 확인 완료", "직접 확인하면 이번 달 알림은 건너뛰어요.", checked) {
        focus.clearFocus()
        checked = it
    }
    if (!c.state.demo) {
        ToggleRow("매월 일정 알림", if (remind && !c.state.reminders) "기타에서 결제 알림을 켜세요."
            else "예정일 오전 9시 무렵에 알려드려요.", remind) {
            focus.clearFocus()
            remind = it
            if (it && c.state.reminders) requestPermission()
        }
        if (remind && c.state.reminders) NotificationAccess(c)
    }
    if (existing != null) {
        Gap(12)
        TextAction("일정 삭제", danger = true) { if (!saving) deleting = true }
        if (deleting) AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("매월 일정을 삭제할까요?") },
            text = { Text("일정과 알림 예약만 삭제해요. 실제 자동이체와 감지한 입출금 내역은 그대로예요.") },
            confirmButton = { TextAction("삭제", danger = true) {
                deleting = false
                c.vm.deleteBankPlan(existing.id) { c.back() }
            } },
            dismissButton = { TextAction("취소") { deleting = false } },
        )
    }
    Gap(24)
    FixedAction {
        Primary(if (existing == null) "일정 저장" else "수정 저장", enabled = !saving && !sensitiveLabel && amount != null && day != null) {
            focus.clearFocus()
            val plan = BankPlan(existing?.id ?: UUID.randomUUID().toString(), kind, label.trim().ifEmpty { kind.title },
                amount ?: return@Primary, day ?: return@Primary, remind, existing?.eventId ?: event?.id,
                if (checked) month else null)
            c.vm.saveBankPlan(plan) { c.back() }
        }
    }
}
