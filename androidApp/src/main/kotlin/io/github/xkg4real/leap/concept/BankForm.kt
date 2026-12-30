package io.github.xkg4real.leap.concept

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.bankSources
import io.github.xkg4real.leap.entry.BankPlanInput
import java.util.UUID

private val BankKind.question get() = when (this) {
    BankKind.SALARY, BankKind.DEPOSIT -> "얼마가 들어오나요?"
    BankKind.SAVINGS, BankKind.CMA -> "얼마를 넣나요?"
    BankKind.TRANSFER, BankKind.WITHDRAWAL -> "얼마가 나가나요?"
}

@Composable
internal fun BankForm(c: Concept) {
    val id = c.route.id
    val preset = BankKind.entries.find { id == "new:${it.name}" }
    val rows = c.kept(c.vm.bankRows)
    val match = rows.find { id == "match:${it.event.id}" }
    val retained = c.route.draft.bank
    // A refreshed notification must never redirect edits to a different plan.
    val existing = if (match != null) match.similar?.takeIf { retained == null || it.id == retained.planId }
        else c.state.bankPlans.find { id == "plan:${it.id}" }
    val row = rows.find { id == "event:${it.event.id}" }
    val event = row?.event
    if (id.isNotEmpty() && preset == null && existing == null && (event == null || row.linked != null)) {
        Gap(18)
        Title("일정이나 알림이 변경됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val month = c.state.currentMonth.toString()
    val draft = retained ?: BankDraft(existing, event, preset).also { c.route.draft.bank = it }
    val linked = existing != null && c.state.goals.any { existing.id in it.planIds && c.state.currentMonth in it.start..it.deadline }
    val requestPermission = rememberNotificationRequest(c)
    fun input() = BankPlanInput(draft.kind.value, draft.label.value, draft.amount.value, draft.day.value)

    fun questions() = buildList {
        val input = input()
        val kind = draft.kind.value
        add(Question("kind", "무엇을 적을까요?", "종류", kind.title, kind.icon, holds = listOf(draft.kind)) { asking ->
            ChoiceTiles(BankKind.entries.map { Choice(it, it.title, it.icon) }, kind, asking) { draft.kind.value = it }
        })
        val amount = draft.amount.value.toLongOrNull()?.takeIf { input.amountProblem == null }
        add(Question("amount", kind.question, "금액", amount?.let(::bankWon),
            ready = { draft.amount.value.isNotEmpty() && input().amountProblem == null },
            action = "다음", typing = true, holds = listOf(draft.amount)) { asking ->
            AmountField(draft.amount.value, { draft.amount.value = it }, "금액", "원", "bankAmount", asking, input.amountProblem,
                "매월 오가는 금액을 적어 주세요.", reading(amount))
            Gap(16)
            Chips(plus(listOf(10_000, 100_000, 1_000_000), { draft.amount.value }) { draft.amount.value = it }, asking)
        })
        add(Question("day", "매월 며칠인가요?", "날짜", input.day?.let { "매월 ${it}일" }, ready = { input().day != null }, holds = listOf(draft.day)) { asking ->
            DayGrid(input.day, "bankDay", asking) { draft.day.value = "$it" }
        })
        add(Question("label", "어떤 이름으로 부를까요?", "이름", draft.label.value.trim().ifEmpty { kind.title },
            ready = { input().labelProblem == null }, skip = { draft.label.value = "" },
            action = "다음", typing = true, holds = listOf(draft.label)) { asking ->
            NameField(draft.label.value, { if (it.length <= 24) draft.label.value = it }, "이름", "bankLabel", asking, kind.title, input.labelProblem,
                "계좌번호나 실명은 입력하지 마세요.")
        })
        add(switchRow("checked") {
            SwitchLine("이번 달 확인 완료", "직접 확인하면 이번 달 알림은 건너뛰어요.", draft.checkedMonth.value == month) {
                draft.checkedMonth.value = if (it) month else null
            }
        })
        if (c.state.demo) return@buildList
        add(alarmQuestion("예정일에 알려드릴까요?", "예정일 오전 9시 무렵에 알려드려요.", c, draft.remind, requestPermission))
        add(switchRow("alarm") {
            SwitchLine("매월 일정 알림", if (draft.remind.value && !c.state.reminders) "내 정보에서 결제 알림을 켜세요."
                else "예정일 오전 9시 무렵에 알려드려요.", draft.remind.value) {
                draft.remind.value = it
                if (it && c.state.reminders) requestPermission()
            }
        })
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (existing == null) "일정 저장" else "수정 저장", { input().ready }) {
        val plan = input().plan(existing?.id ?: UUID.randomUUID().toString(), draft.remind.value, existing?.eventId ?: event?.id,
            draft.checkedMonth.value.takeIf { it == month })
        if (plan != null) c.vm.saveBankPlan(plan) { undo ->
            c.finish(if (existing == null) "${plan.label} 일정을 저장했어요." else "${plan.label} 일정을 수정했어요.", undo, plan.card(existing))
        }
    }, if (match != null) "이 일정의 거래인가요?" else reviewTitle(existing == null, draft.steps),
        draft.kind.value.icon, if (existing == null) "${draft.kind.value.title} 등록" else existing.label.takeUnless { it == existing.kind.title } ?: draft.kind.value.title,
        top = {
            Gap(8)
            Hint(when {
                row?.opposite != null -> "같은 금액의 입출금이 있어요. 한 번의 이체라면 한쪽만 등록하세요."
                event != null -> "알림에서 찾은 금액과 날짜예요. 매월 반복되는지 확인하고 수정하세요."
                else -> "매월 예정 금액을 기록해요. 실제 이체는 은행 앱에서 진행하세요."
            })
            if (event != null) SavedIsSent(c)
            if (match != null && existing != null) Match(c, match.event, existing)
            if (c.state.demo) Hint("예시에만 반영돼요. 실제 알림을 보내지 않아요.", color = blue)
        },
    ) {
        if ((input().day ?: 0) >= 29) {
            Gap(12)
            Hint("해당 날짜가 없는 달에는 그달 마지막 날로 표시해요.")
        }
        if (linked) {
            Gap(12)
            Hint("금액이나 확인 상태를 바꾸면 연결한 목표의 이번 달 납입액도 다시 계산해요. 지난달까지의 기록은 유지돼요.")
        }
        if (draft.remind.value && c.state.reminders) NotificationAccess(c)
        if (existing != null) Removal(c, draft, existing, linked)
    }
}

@Composable
private fun Match(c: Concept, item: BankEvent, plan: BankPlan) {
    val direction = if (item.incoming) "입금" else "출금"
    Gap(14)
    Panel(top = 14, bottom = 14) {
        Section("알림과 일정 대조")
        Gap(6)
        Note("${bankSources[item.source] ?: "금융 앱"} · ${date(item.day, c.state.today)} $direction ${bankWon(item.amount)}", color = blue)
        Note("저장한 일정 · 매월 ${plan.day}일 ${bankWon(plan.amount)}")
        Gap(6)
        Note("이번 달 거래가 맞을 때만 확인 완료를 켜세요. 금액을 바꾸면 매월 예정액이 달라져요.")
    }
}

@Composable
private fun Removal(c: Concept, draft: BankDraft, existing: BankPlan, linked: Boolean) {
    var deleting by draft.deleting
    Gap(12)
    TextAction("일정 삭제", danger = true, flush = true) { if (!c.vm.saving) deleting = true }
    if (deleting && c.showing) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("매월 일정을 삭제할까요?") },
        text = { Text(if (linked) "일정과 알림 예약을 삭제하고 연결한 목표의 이번 달 납입액을 다시 계산해요. 지난달까지의 기록과 실제 자동이체는 그대로예요."
            else "일정과 알림 예약만 삭제해요. 실제 자동이체와 감지한 입출금 내역은 그대로예요.") },
        confirmButton = { TextAction("삭제", danger = true) {
            deleting = false
            c.vm.deleteBankPlan(existing.id) { undo ->
                c.finish("${existing.label} 일정을 삭제했어요.", undo, Card(Entry.Remove(Shelf.PLAN, existing.id), existing.label,
                    listOf("지우기" to "매월 ${existing.day}일 ${bankWon(existing.amount)}")))
            }
        } },
        dismissButton = { TextAction("취소") { deleting = false } },
    )
}
