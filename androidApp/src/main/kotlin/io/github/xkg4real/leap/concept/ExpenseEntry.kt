package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlinx.coroutines.launch

private data class ExpenseOption(
    val id: String, val name: String, val fixed: Boolean = false, val excluded: Boolean = false,
)

private val expenseOptions = subscriptionServices.map { ExpenseOption(it.id, it.name) } + listOf(
    ExpenseOption("mobile", "통신비", fixed = true),
    ExpenseOption("power", "전기요금", fixed = true),
    ExpenseOption("insurance", "보험료", fixed = true),
)

@Composable
internal fun ExpenseEntry(c: Concept) {
    val suggested = c.route.page == Page.DETECTED_EXPENSE
    val signal = if (suggested) c.vm.signals.find { it.id == c.route.id } else null
    val id = signal?.merchantId ?: c.route.id
    val existing = c.state.expenses.find { it.id == id }
    val available = expenseOptions.mapNotNull { option ->
        val saved = c.state.expenses.find { it.id == option.id }
        when {
            saved == null -> option
            saved.activeIn(c.state.currentMonth) -> null
            else -> option.copy(excluded = true)
        }
    }
    val excluded = existing?.excludedFrom
    val inactive = excluded != null && excluded <= c.state.currentMonth
    val requestPermission = rememberNotificationRequest(c)
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    Gap(20)
    if (signal == null && id.isNotEmpty() && existing == null) {
        Title("등록된 지출을 찾을 수 없어요")
        Gap()
        Secondary("돌아가기", onClick = c::back)
        return
    }
    if (existing == null && available.isEmpty()) {
        Title("모든 항목을 등록했어요")
        Gap(10)
        Note("금액이나 결제일은 구독 또는 고정비에서 항목을 눌러 수정할 수 있어요.")
        Gap(24)
        Secondary("돌아가기", onClick = c::back)
        return
    }

    val draft = c.route.draft.expense ?: ExpenseDraft(id, existing, signal?.payment).also { c.route.draft.expense = it }
    var selectedId by draft.selectedId
    var choosing by draft.choosing
    var deleting by draft.deleting
    var amountText by draft.amount
    var dayText by draft.day
    var resumeFrom by draft.resumeFrom
    val resume = excluded != null && resumeFrom == excluded
    var remind by draft.remind
    val choice = existing?.let { ExpenseOption(it.id, it.name, it.fixed) } ?: available.find { it.id == selectedId }
    val amount = amountText.toIntOrNull()?.takeIf { it in 1..100_000_000 }
    val day = dayText.toIntOrNull()?.takeIf { it in 1..31 }

    Title(if (existing == null) "매달 나가는 돈을 기록해요" else "금액과 결제일을 수정해요")
    Gap(8)
    Note(when {
        c.state.demo -> "예시 내역에만 반영돼요. 실제 알림은 보내지 않아요."
        suggested -> "알림에서 찾은 금액이에요. 매월 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
        else -> "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요."
    })
    if (existing == null) {
        Gap(6)
        Note("총 ${expenseOptions.size}종(구독 ${subscriptionServices.size}종, 고정비 ${expenseOptions.count { it.fixed }}종)을 항목별로 1건씩 등록할 수 있어요.")
    }
    Gap(22)
    Panel(top = 4, bottom = 4) {
        val category = choice?.let { if (it.fixed) "고정비" else "구독" }
        if (existing != null) {
            LineItem(existing.name, category, icon = existing.id)
        } else {
            LineItem(choice?.name ?: "항목 선택", category ?: "구독 또는 고정비", icon = choice?.id ?: "receipt") {
                if (!saving) {
                    focus.clearFocus()
                    choosing = true
                }
            }
        }
    }
    Gap(18)
    ExpenseNumber(
        "월 금액", "원", "expenseAmount", amountText, !saving, ImeAction.Next,
        if (amountText.isNotEmpty() && amount == null) "1원부터 1억 원까지 숫자로 입력해 주세요." else null,
    ) { amountText = it }
    Gap(16)
    ExpenseNumber(
        "결제일", "일", "expenseDay", dayText, !saving, ImeAction.Done,
        if (dayText.isNotEmpty() && day == null) "1일부터 31일 사이의 날짜를 입력해 주세요." else null,
    ) { dayText = it }
    Gap(12)
    if (amount != null && day != null) {
        Note("매월 ${day}일 · ${won(amount)}", color = blue)
    }
    if (day != null && day >= 29) {
        Gap(6)
        Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.")
    }
    Gap(16)
    if (excluded != null) {
        ToggleRow("일정 다시 포함", "${excluded.year}년 ${excluded.monthValue}월부터 제외돼요. 켜고 저장하면 합계와 알림에 다시 반영돼요.", resume) {
            focus.clearFocus()
            resumeFrom = if (it) excluded else null
        }
    }
    if (!c.state.demo && (!inactive || resume)) ToggleRow("매월 결제일 알림", if (remind && !c.state.reminders) {
        "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
    } else "결제 예정일 오전 9시 무렵에 알려드려요.", remind) {
        focus.clearFocus()
        remind = it
        if (it && c.state.reminders) requestPermission()
    }
    if (remind && c.state.reminders && (!inactive || resume)) NotificationAccess(c)
    if (existing != null && !suggested) {
        Gap(18)
        TextAction("지출 삭제", danger = true) {
            if (!saving) {
                focus.clearFocus()
                deleting = true
            }
        }
    }
    Gap(24)
    FixedAction {
        Primary(
            if (existing == null) "지출 저장" else "수정 저장",
            enabled = !saving && choice != null && amount != null && day != null && (!inactive || resume),
        ) {
            if (choice == null || amount == null || day == null || c.vm.saving) return@Primary
            focus.clearFocus()
            // 말일 보정은 표시할 달에만 적용한다. 등록한 일자는 그대로 보존한다.
            val expense = Expense(
                choice.id, choice.name, amount, day, fixed = choice.fixed, remind = remind,
                excludedFrom = if (resume) null else excluded,
            )
            c.vm.saveExpense(expense) {
                c.back()
                if (resume) c.feedback("${choice.name} 일정을 다시 포함했어요.")
            }
        }
    }

    if (choosing) {
        ExpenseChooser(available, { choosing = false }) {
            choosing = false
            if (it.excluded) c.open(Page.EXPENSE, it.id) else selectedId = it.id
        }
    }
    if (deleting && existing != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = paper,
            title = { Section("지출을 삭제할까요?") },
            text = { Note("${existing.name} 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.") },
            confirmButton = {
                TextAction("삭제", danger = true) {
                    deleting = false
                    if (!c.vm.saving) c.vm.deleteExpense(existing.id) { c.back() }
                }
            },
            dismissButton = { TextAction("취소") { deleting = false } },
        )
    }
}

@Composable
internal fun ExpenseNumber(
    label: String,
    unit: String,
    tag: String,
    value: String,
    enabled: Boolean,
    action: ImeAction,
    problem: String?,
    onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    // Keep the text editor's internal saved state out of the Activity bundle too.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            suffix = { Text(unit) },
            singleLine = true,
            enabled = enabled,
            textStyle = MaterialTheme.typography.titleMedium,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = action),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            isError = problem != null,
            modifier = Modifier.fillMaxWidth().testTag(tag).semantics { if (problem != null) error(problem) },
        )
    }
    if (problem != null) {
        Gap(6)
        Note(problem, color = danger)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExpenseChooser(
    options: List<ExpenseOption>,
    dismiss: () -> Unit,
    select: (ExpenseOption) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "정기지출 항목 선택" },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Note("이번 달 일정에 없는 항목만 보여요.")
            var query by remember { mutableStateOf("") }
            OutlinedTextField(query, { query = it.take(40) }, singleLine = true,
                label = { Text("서비스 이름 검색") }, modifier = Modifier.fillMaxWidth().testTag("service-search"))
            val matches = options.filter { item ->
                item.name.contains(query.trim(), ignoreCase = true) || subscriptionServices.find { it.id == item.id }
                    ?.aliases?.any { it.contains(query.trim(), ignoreCase = true) } == true
            }
            if (matches.isEmpty()) Note("일치하는 항목이 없어요.")
            for (fixed in listOf(false, true)) {
                val choices = matches.filter { it.fixed == fixed }
                if (choices.isEmpty()) continue
                Gap(18)
                Section(if (fixed) "고정비" else "구독")
                Gap(6)
                for (item in choices) {
                    LineItem(item.name, if (item.excluded) "제외한 일정 · 복원 또는 삭제" else null, icon = item.id) {
                        scope.launch {
                            sheet.hide()
                            select(item)
                        }
                    }
                }
            }
            Gap(24)
        }
    }
}
