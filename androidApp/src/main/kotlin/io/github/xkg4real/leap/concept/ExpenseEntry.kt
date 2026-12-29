package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.assistant.ui.pressScale
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.entry.ExpenseInput
import java.util.UUID

/** 따로 내지 않는 구독. 주기를 고르는 자리에서 함께 고른다. */
private const val INCLUDED = 0
/** 구독이라고 부르지 않는 지출. */
private val BILLS = setOf(PayeeCategory.TELECOM, PayeeCategory.UTILITY, PayeeCategory.INSURANCE, PayeeCategory.FINANCE)

@Composable
internal fun ExpenseEntry(c: Concept) {
    val detected = c.route.page == Page.DETECTED_EXPENSE
    val signals = c.kept(c.vm.signals)
    val signal = if (detected) signals.find { it.id == c.route.id } else null
    val linked = c.state.expenses.find { it.id == if (detected) signal?.contractId else c.route.id }
    val payments = c.kept(c.vm.payments)
    val payment = signal?.payment ?: payments.find { RECEIPT_ROUTE + it.id == c.route.id }
    val suggested = detected || payment != null
    if (payment == null && c.route.id.isNotEmpty() && linked == null) {
        Gap(20)
        Title("등록된 지출을 찾을 수 없어요")
        Gap()
        Secondary("돌아가기", onClick = c::back)
        return
    }
    // 다른 계정의 결제로 바꾸면 초안을 새로 만든다. 그때 이 화면도 다시 그린다.
    var draft by remember(c.route) {
        mutableStateOf(c.route.draft.expense
            ?: ExpenseDraft(payment?.merchantId.orEmpty(), linked, payment, c.state.today).also { c.route.draft.expense = it })
    }
    val separate = draft.separate.value
    val existing = linked.takeUnless { separate }
    val requestPermission = rememberNotificationRequest(c)
    val form = ExpenseQuestions(c, draft, existing, suggested)
    val input = form.input()
    val excluded = form.excluded
    val resume = form.resume

    val alarm = @Composable {
        SwitchLine(if (input.dated) "결제 전 알림" else "매월 결제일 알림", if (draft.remind.value && !c.state.reminders)
            "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요." else input.reminderNote, draft.remind.value) {
            draft.remind.value = it
            if (it && c.state.reminders) requestPermission()
        }
    }

    val sort = if (input.bill) "고정비" else "구독"
    val named = existing != null || suggested
    StepFlow(c, draft.steps, { form.list(alarm) }, Saving(if (existing == null) "지출 저장" else "수정 저장", {
        form.input().ready && form.counted
    }) {
        val typed = form.input()
        val expense = typed.expense(UUID.randomUUID().toString(), draft.remind.value, if (resume) null else excluded, draft.merchant, draft.aliases.value)
        if (expense != null) c.vm.saveExpense(expense) { undo ->
            c.finish("${typed.fullTitle} " + when {
                resume -> "일정을 다시 포함했어요."
                existing == null -> "지출을 저장했어요."
                else -> "지출을 수정했어요."
            }, undo, expense.card(existing))
        }
    }, reviewTitle(existing == null, draft.steps), form.mark(input), if (named) input.title.ifEmpty { "직접 입력" } else "$sort 등록", sort.takeIf { named },
        top = {
            Gap(8)
            Hint(when {
                c.state.demo -> "예시 내역에만 반영돼요. 실제 알림은 보내지 않아요."
                suggested -> "알림에서 찾은 금액이에요. 매월 나가는 돈이 맞는지 금액과 날짜를 확인해 주세요."
                else -> "계획을 세우기 위한 기록이에요. 실제 결제나 자동이체는 일어나지 않아요."
            })
            if (suggested && linked != null) TextAction(if (separate) "등록한 ${linked.title} 금액을 수정할게요" else "다른 계정의 결제예요") {
                if (!c.vm.saving) {
                    draft = ExpenseDraft(linked.service, linked.takeIf { separate }, payment, c.state.today).also { it.separate.value = !separate }
                    c.route.draft.expense = draft
                }
            }
            // 제외한 일정은 이것을 켜야 저장된다. 이유를 단추보다 먼저 보게 한다.
            if (excluded != null) {
                Gap(16)
                Column(Modifier.fillMaxWidth().stepSurface(RoundedCornerShape(24.dp)).padding(horizontal = if (compact) 16.dp else 20.dp, vertical = 6.dp)) {
                    SwitchLine("일정 다시 포함", "${excluded.year}년 ${excluded.monthValue}월부터 제외돼요. 켜고 저장하면 합계와 알림에 다시 반영돼요.", resume) {
                        draft.resumeFrom.value = if (it) excluded else null
                    }
                }
            }
        },
    ) {
        Outlook(input)
        if (draft.remind.value && form.alarmed(input) && c.state.reminders) NotificationAccess(c)
        Payees(c, draft, input.fullTitle)
        if (existing != null && !suggested) Removal(c, draft, existing)
    }
}

/** 정기지출을 적을 때 차례로 묻는 것. 고른 답에 따라 다음 질문이 달라진다. */
private class ExpenseQuestions(private val c: Concept, private val d: ExpenseDraft, private val existing: Expense?, private val suggested: Boolean) {
    fun input() = ExpenseInput(d.service.value, d.name.value, d.label.value, d.fixed.value, d.currency.value, d.amount.value, d.day.value,
        d.every.value, d.included.value, d.trial.value, d.next.value, d.shown, existing, c.state.expenses, c.state.today)

    val excluded = existing?.excludedFrom
    /** 제외한 일정을 이번에 다시 넣는다. */
    val resume get() = excluded != null && d.resumeFrom.value == excluded
    /** 저장하면 합계에 드는 일정인지. */
    val counted get() = excluded == null || excluded > c.state.currentMonth || resume
    /** 알림에서 찾은 결제는 이름을 바꿔도 저장한 뒤와 같은 그림이 나오게 가맹점 이름도 본다. */
    fun mark(input: ExpenseInput) = if (input.custom) expenseMark(input.title, d.merchant) else input.mark
    fun alarmed(input: ExpenseInput) = !c.state.demo && !input.bundled && counted

    fun list(alarmRow: @Composable () -> Unit) = buildList {
        val input = input()
        val alarm = alarmRow.takeIf { alarmed(input) }
        if (existing == null && !suggested) add(service(input))
        if (input.custom) {
            add(name(input))
            add(sort(input))
        }
        if (!input.bundled) add(amount(input))
        add(cycle(input))
        if (input.dated) add(date(input)) else if (!input.bundled) add(day())
        if (!input.custom) add(label(input))
        val trial: (@Composable () -> Unit)? = if (input.bill || input.bundled) null else ({
            SwitchLine("무료 체험 중", "체험이 끝날 때까지 합계에 넣지 않고, 결제되기 전에 알려드려요.", d.trial.value) { d.trial.value = it }
        })
        if (trial != null || alarm != null) add(extras(trial, alarm))
        if (trial != null) add(switchRow("trial", trial))
        if (alarm != null) add(switchRow("alarm", alarm))
    }

    private fun service(input: ExpenseInput) = Question("service", "무엇을 내고 있나요?", "항목",
        if (input.custom) d.name.value.takeIf { d.fixed.value && it in HOUSING } ?: "직접 입력" else input.title.ifEmpty { null }, mark(input),
        ready = { d.service.value.isNotEmpty() }, holds = listOf(d.service, d.label, d.name, d.fixed)) { asking ->
        ServicePicker(c, d, asking) { picked, typed, housing ->
            d.service.value = picked
            d.label.value = ""
            if (housing) {
                // 이름과 분류를 이미 고른 셈이라 다시 묻지 않는다.
                d.name.value = typed
                d.fixed.value = true
                d.steps.answered("name", "sort")
            } else if (picked == CUSTOM_SERVICE) {
                if (d.fixed.value && d.name.value in HOUSING) {
                    d.name.value = ""
                    d.fixed.value = false
                    d.steps.ask("name", "sort")
                }
                if (typed.isNotEmpty()) d.name.value = typed
            }
        }
    }

    private fun name(input: ExpenseInput) = Question("name", "이름이 무엇인가요?", "이름", input.title.ifEmpty { null },
        ready = { input().run { title.isNotEmpty() && nameProblem == null } }, action = "다음", typing = true, holds = listOf(d.name)) { asking ->
        NameField(d.name.value, { d.name.value = it.take(40) }, "이름", "expenseName", asking, "동네 헬스장", input.nameProblem,
            "명세서에서 알아볼 수 있는 이름으로 적어 주세요.")
    }

    /** 이름이 월세나 보험료처럼 읽히면 고정비를 먼저 골라 둔다. 합계와 해지 안내가 이 답에 따라 달라진다. */
    private fun sort(input: ExpenseInput) = Question("sort", "구독인가요, 고정비인가요?", "구분", if (d.fixed.value) "고정비" else "구독",
        holds = listOf(d.fixed)) { asking ->
        ChoiceTiles(listOf(Choice(false, "구독", "subs", "필요 없으면 해지하는 것"), Choice(true, "고정비", "fixed", "월세나 보험료처럼 꼭 내는 것")),
            d.fixed.value, asking, guess = true.takeIf { payeeCategory(input.title) in BILLS }) { d.fixed.value = it }
    }

    private fun amount(input: ExpenseInput): Question {
        val currency = d.currency.value
        val value = currency.parse(d.amount.value)?.takeIf { input.amountProblem == null }
        return Question("amount", "얼마를 내나요?", if (d.every.value == 1) "금액" else "한 번에 내는 금액", value?.let(currency::format),
            ready = { input().run { bundled || (d.amount.value.isNotEmpty() && amountProblem == null) } },
            action = "다음", typing = true, holds = listOf(d.amount, d.currency)) { asking ->
            AmountField(d.amount.value, { d.amount.value = it }, "금액", if (currency == Currency.KRW) "원" else " ${currency.name}", "expenseAmount", asking,
                input.amountProblem, if (currency == Currency.KRW) "한 번 결제할 때 나가는 금액을 적어 주세요." else "환율을 조회하지 않아요. 원화 합계와 나란히 표시해요.",
                if (currency == Currency.KRW) reading(value) else null, decimal = currency.digits > 0)
            Gap(16)
            Chips(currency.chips(d.amount, if (d.fixed.value && d.name.value in HOUSING) 10 else 1), asking)
            Gap(8)
            Currencies(d, asking)
            // 글자만 있는 단추라 왼쪽 여백을 빼고 다른 줄과 맞춘다.
            if (!input.bill && !asking.editing) Box(Modifier.offset(x = (-12).dp)) {
                TextAction("따로 내지 않아요") {
                    d.included.value = true
                    d.steps.answered("cycle")
                    asking.done()
                }
            }
        }
    }

    private fun cycle(input: ExpenseInput) = Question("cycle", "얼마나 자주 내나요?", "결제 주기",
        if (input.bundled) "따로 내지 않음" else cycleName(d.every.value), holds = listOf(d.every, d.included, d.day)) { asking ->
        val options = CYCLES.map { Choice(it, cycleName(it)) } + if (input.bill) emptyList() else listOf(Choice(INCLUDED, "따로 내지 않음", note = "다른 요금에 포함"))
        ChoiceTiles(options, if (input.bundled) INCLUDED else d.every.value, asking) { picked ->
            d.included.value = picked == INCLUDED
            if (picked != INCLUDED) {
                // Moving between a day and a date keeps what the user already typed.
                if (picked == 1 && d.day.value.isEmpty()) d.day.value = d.next.value?.let { LocalDate.ofEpochDay(it).dayOfMonth.toString() }.orEmpty()
                d.every.value = picked
            }
        }
        Gap(14)
        Hint("결제되는 달에만 합계에 넣어요.")
    }

    private fun day() = Question("day", "매월 며칠에 나가나요?", "결제일", d.day.value.toIntOrNull()?.takeIf { it in 1..31 }?.let { "${it}일" },
        ready = { input().day != null }, holds = listOf(d.day)) { asking ->
        DayGrid(d.day.value.toIntOrNull(), "expenseDay", asking) { d.day.value = "$it" }
    }

    private fun date(input: ExpenseInput) = Question("date", if (input.onTrial) "처음 결제되는 날이 언제인가요?" else "결제일이 언제인가요?",
        if (input.onTrial) "첫 결제일" else "결제일", d.next.value?.let(::fullDate),
        ready = { input().run { day != null && dateProblem == null } }, holds = listOf(d.next)) { asking ->
        MonthGrid(d.next.value, c.state.today, "expenseDate", asking) {
            d.next.value = it
            asking.done()
        }
        Gap(10)
        Under(input.dateProblem, null, if (input.onTrial) "가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요." else "지난 결제일이나 다음 결제일을 고르세요.")
    }

    private fun label(input: ExpenseInput): Question {
        // 이름 없는 계정이 이미 있으면 이번에는 이름이 있어야 구별된다.
        val needed = c.state.expenses.any { it.id != existing?.id && it.service == d.service.value && it.label.isEmpty() }
        return Question("label", "어느 계정의 결제인가요?", "계정 이름", d.label.value.trim().ifEmpty { null },
            ready = { input().labelProblem == null }, skip = { d.label.value = "" }.takeUnless { needed },
            action = "다음", typing = true, holds = listOf(d.label), asked = input.sameService) { asking ->
            NameField(d.label.value, { d.label.value = it.take(40) }, "계정 이름", "expenseLabel", asking, "부모님 계정", input.labelProblem.takeIf { d.label.value.isNotEmpty() },
                input.labelProblem ?: "같은 서비스를 여러 계정으로 쓸 때 구별하는 이름이에요.")
        }
    }

    private fun extras(trial: (@Composable () -> Unit)?, alarm: (@Composable () -> Unit)?) = Question("extras", when {
        alarm == null -> "무료 체험 중인가요?"
        trial == null -> "결제일에 알려드릴까요?"
        else -> "더 챙길 게 있나요?"
    }, "", null, action = "다음".takeIf { d.trial.value || d.remind.value }, skip = {}.takeUnless { d.trial.value || d.remind.value }, listed = false) {
        Column(Modifier.fillMaxWidth().stepSurface(RoundedCornerShape(24.dp)).padding(horizontal = if (compact) 16.dp else 20.dp, vertical = 6.dp)) {
            trial?.invoke()
            if (trial != null && alarm != null) Rule()
            alarm?.invoke()
        }
    }
}

/** 저장하면 언제 얼마가 되는지. */
@Composable
private fun Outlook(input: ExpenseInput) {
    Gap(14)
    if (input.bundled) Hint("통신 요금이나 멤버십에 포함된 구독이에요. 합계와 알림에는 넣지 않고, 따로 결제되면 결제 자동 감지에서 알려드려요.")
    input.summary?.let { Hint(it, color = blue) }
    if (!input.bundled && (input.day ?: 0) >= 29) {
        Gap(6)
        Hint("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.")
    }
}

/** 금액 아래의 통화. 누르면 그 자리에서 펼쳐진다. */
@Composable
private fun Currencies(d: ExpenseDraft, asking: Asking) {
    val shape = RoundedCornerShape(16.dp)
    if (!d.choosingCurrency.value) {
        Row(Modifier.heightIn(min = 48.dp).clickable(asking.enabled, "통화 바꾸기", Role.Button) { d.choosingCurrency.value = true }.padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Note("통화")
            Gap(8)
            Text(d.currency.value.label, color = ink, style = MaterialTheme.typography.titleSmall)
            Gap(4)
            Symbol("down", 16, muted)
        }
        return
    }
    FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in Currency.entries) {
            val chosen = option == d.currency.value
            val source = remember { MutableInteractionSource() }
            Box(Modifier.pressScale(source).stepSurface(shape).then(if (chosen) Modifier.background(blue) else Modifier)
                .selectable(chosen, source, ripple(), asking.enabled, Role.RadioButton) {
                    d.currency.value = option
                    d.choosingCurrency.value = false
                }.heightIn(min = 48.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                Text(option.label, color = if (chosen) MaterialTheme.colorScheme.onPrimary else ink, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** 집에 드는 돈은 천 원씩 더해서 닿지 않는다. 원화는 [times]배씩 더한다. */
private fun Currency.chips(amount: MutableState<String>, times: Long): List<Chip> {
    if (this == Currency.KRW) return plus(listOf(1_000 * times, 5_000 * times, 10_000 * times), { amount.value }) { amount.value = it }
    return listOf(100L, 500L, 1_000L).map { size ->
        val shown = if (digits == 0) "$size" else "${size / 100}"
        Chip("+$shown", "$shown $label 더하기") { amount.value = plain((parse(amount.value) ?: 0) + size) }
    }
}

/** 이 지출로 보는 결제처 이름. */
@Composable
private fun Payees(c: Concept, draft: ExpenseDraft, title: String) {
    var aliases by draft.aliases
    if (aliases.isEmpty()) return
    Gap(20)
    Section("연결한 결제처")
    Gap(6)
    Hint("알림에 이 이름으로 오는 결제를 $title 결제로 봐요.")
    for (alias in aliases) Row(verticalAlignment = Alignment.CenterVertically) {
        Text(alias, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = ink)
        TextAction("연결 해제", accessibilityLabel = "$alias 연결 해제") { if (!c.vm.saving) aliases = aliases - alias }
    }
}

@Composable
private fun Removal(c: Concept, draft: ExpenseDraft, existing: Expense) {
    var deleting by draft.deleting
    Gap(18)
    TextAction("지출 삭제", danger = true, flush = true) { if (!c.vm.saving) deleting = true }
    if (deleting && c.showing) AlertDialog(
        onDismissRequest = { deleting = false },
        containerColor = paper,
        title = { Section("지출을 삭제할까요?") },
        text = { Note("${existing.title} 항목을 정기지출에서 지워요. 실제 구독이나 자동이체는 유지돼요.") },
        confirmButton = {
            TextAction("삭제", danger = true) {
                deleting = false
                if (!c.vm.saving) c.vm.deleteExpense(existing.id) { undo ->
                    c.finish("${existing.title} 지출을 삭제했어요.", undo, Card(Entry.Remove(Shelf.CHARGE, existing.id), existing.title,
                        listOf("지우기" to if (existing.included) existing.cycle else "${existing.cycle} ${existing.price}")))
                }
            }
        },
        dismissButton = { TextAction("취소") { deleting = false } },
    )
}
