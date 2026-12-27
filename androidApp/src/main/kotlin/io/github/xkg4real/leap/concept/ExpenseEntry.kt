package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.payeeMark
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.entry.ExpenseInput
import io.github.xkg4real.leap.entry.expenseOptions
import io.github.xkg4real.leap.entry.searchExpenseOptions
import kotlinx.coroutines.launch
import java.util.UUID

private data class ExpenseOption(val service: String, val name: String, val fixed: Boolean = false)

@Composable
internal fun ExpenseEntry(c: Concept) {
    val detected = c.route.page == Page.DETECTED_EXPENSE
    val signal = if (detected) c.vm.signals.find { it.id == c.route.id } else null
    val linked = c.state.expenses.find { it.id == if (detected) signal?.contractId else c.route.id }
    val payment = signal?.payment ?: c.vm.payments.find { RECEIPT_ROUTE + it.id == c.route.id }
    val suggested = detected || payment != null
    val requestPermission = rememberNotificationRequest(c)
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    Gap(20)
    if (payment == null && c.route.id.isNotEmpty() && linked == null) {
        Title("등록된 지출을 찾을 수 없어요")
        Gap()
        Secondary("돌아가기", onClick = c::back)
        return
    }

    val draft = c.route.draft.expense
        ?: ExpenseDraft(payment?.merchantId.orEmpty(), linked, payment, c.state.today).also { c.route.draft.expense = it }
    val separate = draft.separate.value
    val existing = linked.takeUnless { separate }
    val excluded = existing?.excludedFrom
    val inactive = excluded != null && excluded <= c.state.currentMonth
    var service by draft.service
    var name by draft.name
    var fixed by draft.fixed
    var label by draft.label
    var currency by draft.currency
    var choosing by draft.choosing
    var choosingCurrency by draft.choosingCurrency
    var deleting by draft.deleting
    var amountText by draft.amount
    var dayText by draft.day
    var resumeFrom by draft.resumeFrom
    val resume = excluded != null && resumeFrom == excluded
    var remind by draft.remind
    var every by draft.every
    var included by draft.included
    var trial by draft.trial
    var next by draft.next
    var aliases by draft.aliases
    var choosingCycle by draft.choosingCycle

    val input = ExpenseInput(service, name, label, fixed, currency, amountText, dayText, every, included, trial, next, draft.shown,
        existing, c.state.expenses, c.state.today)
    val custom = input.custom
    val choice = expenseOptions.find { it.service == service }
    val title = input.title
    // 알림에서 찾은 결제는 이름을 바꿔도 저장한 뒤와 같은 그림이 나오게 가맹점 이름도 본다.
    val mark = if (custom) payeeMark(title, draft.merchant) else input.mark
    val fullTitle = input.fullTitle
    val bill = input.bill
    val bundled = input.bundled
    val onTrial = input.onTrial
    val dated = input.dated

    Title(if (existing == null) "매달 나가는 돈을 기록해요" else "금액과 결제일을 수정해요")
    Gap(8)
    Note(when {
        c.state.demo -> "예시 내역에만 반영돼요. 실제 알림은 보내지 않아요."
        draft.filled && !suggested -> "붙여 넣은 글에서 읽은 내용이에요. 정기적으로 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
        suggested -> "알림에서 찾은 금액이에요. 매월 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
        else -> "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요."
    })
    if (existing == null && !suggested) {
        Gap(6)
        Note("목록에 없으면 직접 입력하고, 같은 서비스를 여러 계정으로 쓰면 따로 등록하세요.")
    }
    Gap(22)
    Panel(top = 4, bottom = 4) {
        val category = if (service.isEmpty()) "구독 또는 고정비"
            else if (custom) "직접 입력" else if (choice?.fixed ?: fixed) "고정비" else "구독"
        if (existing != null || suggested) LineItem(title.ifEmpty { "직접 입력" }, category, icon = mark)
        else LineItem(if (custom) "직접 입력" else choice?.name ?: "항목 선택",
            if (custom) "목록에 없는 항목" else category, icon = mark) {
            if (!saving) {
                focus.clearFocus()
                choosing = true
            }
        }
        // 예시를 보는 동안과 AI Lab에서는 실제 문자를 붙여 넣게 하지 않는다.
        if (existing == null && !draft.filled && service.isEmpty() && !c.state.demo && LocalContext.current.applicationContext !is SyntheticDemo) {
            LineItem("결제 문구 붙여 넣기", "카드 문자나 결제 알림을 복사해서", icon = "chat") {
                if (!saving) {
                    focus.clearFocus()
                    c.open(Page.PASTE)
                }
            }
        }
    }
    if (suggested && linked != null) {
        TextAction(if (separate) "등록한 ${linked.title} 금액을 수정할게요" else "다른 계정의 결제예요") {
            if (!saving) {
                focus.clearFocus()
                c.route.draft.expense = ExpenseDraft(linked.service, linked.takeIf { separate }, payment, c.state.today).also {
                    it.separate.value = !separate
                    // Read by this composition only. Replacing the draft must redraw the form.
                    draft.separate.value = !separate
                }
            }
        }
    }
    if (custom) {
        Gap(18)
        ExpenseField("이름", "expenseName", name, !saving, input.nameProblem) { name = it }
        ToggleRow("고정비로 분류", "월세나 관리비처럼 구독이 아닌 지출이면 켜세요.", fixed) {
            focus.clearFocus()
            fixed = it
        }
    } else if (input.sameService || label.isNotEmpty()) {
        Gap(18)
        ExpenseField("구분 이름", "expenseLabel", label, !saving, input.labelProblem, "예: 부모님 계정") { label = it }
    }
    Gap(12)
    LineItem("결제 주기", if (bundled) "따로 내지 않음" else cycleName(every), value = "변경") {
        if (!saving) {
            focus.clearFocus()
            choosingCycle = true
        }
    }
    if (bundled) {
        Gap(6)
        Note("통신 요금이나 멤버십에 포함된 구독이에요. 합계와 알림에는 넣지 않고, 따로 결제되면 결제 자동 감지에서 알려드려요.")
    } else {
        LineItem("통화", currency.label, value = "변경") {
            if (!saving) {
                focus.clearFocus()
                choosingCurrency = true
            }
        }
        Gap(6)
        ExpenseNumber(
            if (every == 1) "월 금액" else "한 번에 내는 금액", if (currency == Currency.KRW) "원" else currency.name, "expenseAmount", amountText, !saving, ImeAction.Next,
            input.amountProblem,
            decimal = currency.digits > 0,
        ) { amountText = it }
        if (!bill) {
            Gap(8)
            ToggleRow("무료 체험 중", "체험이 끝날 때까지 합계에 넣지 않고, 결제되기 전에 알려드려요.", trial) {
                focus.clearFocus()
                trial = it
            }
        }
        if (dated) {
            Gap(8)
            DateField(if (onTrial) "첫 결제일" else "결제일", next, c.state.today) { if (!saving) next = it }
            val problem = input.dateProblem
            if (problem != null) Note(problem, color = danger)
            else Note(if (onTrial) "체험이 끝나고 처음 결제되는 날을 고르세요. 가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요."
                else "지난 결제일이나 다음 결제일을 고르세요.")
        } else {
            Gap(16)
            ExpenseNumber(
                "결제일", "일", "expenseDay", dayText, !saving, ImeAction.Done,
                input.dayProblem,
            ) { dayText = it }
        }
        Gap(12)
        val summary = input.summary
        if (summary != null) {
            Note(summary, color = blue)
            if (currency != Currency.KRW) {
                Gap(6)
                Note("환율을 조회하지 않아요. 원화 합계와 나란히 표시해요.")
            }
        }
        if ((input.day ?: 0) >= 29) {
            Gap(6)
            Note("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.")
        }
    }
    Gap(16)
    if (excluded != null) {
        ToggleRow("일정 다시 포함", "${excluded.year}년 ${excluded.monthValue}월부터 제외돼요. 켜고 저장하면 합계와 알림에 다시 반영돼요.", resume) {
            focus.clearFocus()
            resumeFrom = if (it) excluded else null
        }
    }
    if (!c.state.demo && !bundled && (!inactive || resume)) ToggleRow(if (dated) "결제 전 알림" else "매월 결제일 알림", when {
        remind && !c.state.reminders -> "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
        else -> input.reminderNote
    }, remind) {
        focus.clearFocus()
        remind = it
        if (it && c.state.reminders) requestPermission()
    }
    if (remind && !bundled && c.state.reminders && (!inactive || resume)) NotificationAccess(c)
    if (aliases.isNotEmpty()) {
        Gap(18)
        Section("연결한 결제처")
        Gap(6)
        Note("알림에 이 이름으로 오는 결제를 $fullTitle 결제로 봐요.")
        for (alias in aliases) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(alias, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink)
            TextAction("연결 해제", accessibilityLabel = "$alias 연결 해제") { if (!saving) aliases = aliases - alias }
        }
    }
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
    val ready = input.ready && (!inactive || resume)
    FixedAction {
        Primary(if (existing == null) "지출 저장" else "수정 저장", enabled = !saving && ready) {
            if (!ready || c.vm.saving) return@Primary
            focus.clearFocus()
            val expense = input.expense(UUID.randomUUID().toString(), remind, if (resume) null else excluded, draft.merchant, aliases) ?: return@Primary
            c.vm.saveExpense(expense) {
                c.savedExpense()
                if (resume) c.feedback("$fullTitle 일정을 다시 포함했어요.")
            }
        }
    }

    if (choosing) {
        ExpenseChooser(c.state.expenses, c.state.currentMonth, { choosing = false }, { choosing = false; c.open(Page.EXPENSE, it.id) }) { picked, typed ->
            choosing = false
            service = picked
            label = ""
            if (picked == CUSTOM_SERVICE && typed.isNotEmpty()) name = typed
        }
    }
    if (choosingCycle) CycleChooser(every, bundled, bill, { choosingCycle = false }) { picked ->
        choosingCycle = false
        included = picked == null
        if (picked != null) {
            // Moving between a day and a date keeps what the user already typed.
            if (picked == 1 && dayText.isEmpty()) dayText = next?.let { LocalDate.ofEpochDay(it).dayOfMonth.toString() }.orEmpty()
            every = picked
        }
    }
    if (choosingCurrency) CurrencyChooser(currency, { choosingCurrency = false }) {
        choosingCurrency = false
        currency = it
    }
    if (deleting && existing != null) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = paper,
            title = { Section("지출을 삭제할까요?") },
            text = { Note("${existing.title} 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.") },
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
    decimal: Boolean = false,
    onChange: (String) -> Unit,
) = ExpenseText(label, tag, value, enabled, problem, unit,
    KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = action), onChange = onChange)

@Composable
private fun ExpenseField(
    label: String, tag: String, value: String, enabled: Boolean, problem: String?, hint: String? = null,
    onChange: (String) -> Unit,
) = ExpenseText(label, tag, value, enabled, problem, null,
    KeyboardOptions(imeAction = ImeAction.Next), hint) { onChange(it.take(40)) }

@Composable
private fun ExpenseText(
    label: String, tag: String, value: String, enabled: Boolean, problem: String?, unit: String?,
    keyboard: KeyboardOptions, hint: String? = null, onChange: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    // Keep the text editor's internal saved state out of the Activity bundle too.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            label = { Text(label) },
            suffix = unit?.let { { Text(it) } },
            placeholder = hint?.let { { Text(it) } },
            singleLine = true,
            enabled = enabled,
            textStyle = MaterialTheme.typography.titleMedium,
            shape = RoundedCornerShape(16.dp),
            keyboardOptions = keyboard,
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
    expenses: List<Expense>, month: YearMonth, dismiss: () -> Unit, restore: (Expense) -> Unit,
    select: (service: String, typed: String) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun close(action: () -> Unit) {
        scope.launch {
            sheet.hide()
            action()
        }
    }
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "정기지출 항목 선택" },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            var query by remember { mutableStateOf("") }
            OutlinedTextField(query, { query = it.take(40) }, singleLine = true,
                label = { Text("서비스 이름 검색") }, modifier = Modifier.fillMaxWidth().testTag("service-search"))
            val typed = query.trim()
            val matches = searchExpenseOptions(typed)
            Gap(12)
            if (matches.isEmpty()) Note("일치하는 항목이 없어요.")
            LineItem(if (matches.isEmpty()) "‘$typed’ 직접 입력" else "직접 입력", "목록에 없는 구독이나 고정비", icon = "receipt", accent = true) {
                close { select(CUSTOM_SERVICE, typed) }
            }
            for (fixed in listOf(false, true)) {
                val choices = matches.filter { it.fixed == fixed }
                if (choices.isEmpty()) continue
                Gap(18)
                Section(if (fixed) "고정비" else "구독")
                Gap(6)
                for (item in choices) {
                    val (active, excluded) = expenses.filter { it.service == item.service }.partition { it.activeIn(month) }
                    for (old in excluded) LineItem(old.title, "제외한 일정 · 복원 또는 삭제", icon = old.mark) { close { restore(old) } }
                    if (active.isNotEmpty() || excluded.isEmpty()) {
                        LineItem(item.name, if (active.isEmpty()) null else "${active.size}건 등록됨 · 다른 계정 추가", icon = item.mark) {
                            close { select(item.service, "") }
                        }
                    }
                }
            }
            Gap(24)
        }
    }
}

/** Selecting null means the subscription is part of another bill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleChooser(current: Int, included: Boolean, bill: Boolean, dismiss: () -> Unit, select: (Int?) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun choose(value: Int?) {
        scope.launch {
            sheet.hide()
            select(value)
        }
    }
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "결제 주기 선택" },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            Section("얼마나 자주 결제하나요?")
            Gap(8)
            Note("결제되는 달에만 합계에 넣어요.")
            Gap(12)
            for (every in CYCLES) LineItem(cycleName(every), value = if (!included && every == current) "선택됨" else null, accent = true) { choose(every) }
            if (!bill) LineItem("따로 내지 않음", "통신 요금이나 멤버십에 포함된 구독", value = if (included) "선택됨" else null, accent = true) { choose(null) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CurrencyChooser(current: Currency, dismiss: () -> Unit, select: (Currency) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "통화 선택" },
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            Section("어떤 통화로 결제하나요?")
            Gap(8)
            Note("카드 알림이나 영수증에 표시된 통화를 고르세요.")
            Gap(12)
            for (currency in Currency.entries) {
                LineItem(currency.label, currency.name, value = if (currency == current) "선택됨" else null, accent = true) {
                    scope.launch {
                        sheet.hide()
                        select(currency)
                    }
                }
            }
        }
    }
}
