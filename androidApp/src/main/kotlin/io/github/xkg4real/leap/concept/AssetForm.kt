package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.entry.HoldingInput
import java.util.UUID

private val AssetKind.question get() = when (this) {
    AssetKind.LOAN -> "얼마가 남았나요?"
    AssetKind.INVEST -> "지금 얼마가 됐나요?"
    AssetKind.OTHER -> "지금 얼마인가요?"
    else -> "얼마가 들어 있나요?"
}
private val AssetKind.amountName get() = if (debt) "남은 대출금" else if (this == AssetKind.INVEST) "평가액" else "잔액"
/** 종류마다 자주 적는 자릿수가 다르다. */
private val AssetKind.sizes get() = when (this) {
    AssetKind.CMA, AssetKind.CASH, AssetKind.OTHER -> listOf(10_000L, 100_000L, 1_000_000L)
    AssetKind.LOAN -> listOf(1_000_000L, 10_000_000L, 100_000_000L)
    else -> listOf(100_000L, 1_000_000L, 10_000_000L)
}

@Composable
internal fun AssetForm(c: Concept) {
    val existing = c.state.holdings.find { it.id == c.route.id }
    if (c.route.id.isNotEmpty() && existing == null) {
        Gap(18)
        Title("이 자산은 삭제됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val draft = c.route.draft.asset ?: AssetDraft(existing).also { c.route.draft.asset = it }
    val kind by draft.kind
    val requestPermission = rememberNotificationRequest(c)
    fun input(name: String = draft.name.value) = HoldingInput(draft.kind.value, name, draft.amount.value,
        draft.maturity.value != null, draft.maturity.value, existing, c.state.holdings)

    val alarm = @Composable {
        SwitchLine("만기 알림", if (draft.remind.value && !c.state.reminders) "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
            else "일주일 전과 만기일 오전 9시 무렵에 알려드려요.", draft.remind.value) {
            draft.remind.value = it
            if (it && c.state.reminders) requestPermission()
        }
    }

    fun questions() = buildList {
        val picked = draft.kind.value
        val input = input()
        add(Question("kind", "무엇을 적을까요?", "종류", picked.label, picked.icon, holds = listOf(draft.kind, draft.maturity, draft.remind)) { asking ->
            ChoiceTiles(AssetKind.entries.map { Choice(it, it.label, it.icon) }, picked, asking) {
                draft.kind.value = it
                if (!it.matures) {
                    draft.maturity.value = null
                    draft.remind.value = false
                }
            }
            if (existing == null && !asking.editing) {
                Gap(16)
                Hint("계좌를 연결하지 않고 이 휴대폰에만 저장해요.")
            }
        })
        add(Question("amount", picked.question, picked.amountName, input.amount?.let(::bankWon), ready = { input().amount != null },
            action = "다음", typing = true, holds = listOf(draft.amount)) { asking ->
            val amount = input.amount
            val change = existing?.let { item -> (amount ?: item.amount) - item.amount }?.takeIf { it != 0L }
            AmountField(draft.amount.value, { draft.amount.value = it }, picked.amountName, "원", "assetAmount", asking, input.amountProblem,
                hint = if (amount == 0L) "정리한 항목으로 옮기고 지난 기록은 남겨요." else "금융사 앱에서 본 금액을 원화로 적어 주세요.",
                reading = listOfNotNull(reading(amount), change?.takeIf { amount != 0L }?.let { "적어 둔 금액보다 ${signedWon(it)}" })
                    .joinToString(" · ").ifEmpty { null })
            Gap(16)
            Chips(plus(picked.sizes, { draft.amount.value }) { draft.amount.value = it }, asking)
        })
        val duplicate = input("").nameProblem != null
        add(Question("name", "어떤 이름으로 부를까요?", "이름", draft.name.value.trim().ifEmpty { if (duplicate) null else picked.label },
            ready = { input().nameProblem == null }, skip = { draft.name.value = "" }.takeUnless { duplicate },
            action = "다음", typing = true, holds = listOf(draft.name)) { asking ->
            NameField(draft.name.value, { draft.name.value = it.take(40) }, "이름", "assetName", asking, picked.label,
                input.nameProblem, "예: 청년 적금, 비상금. 계좌번호는 적지 마세요.")
        })
        if (picked.matures) add(Question("maturity", if (picked.debt) "언제까지 갚나요?" else "만기가 언제인가요?", "만기일",
            draft.maturity.value?.let(::fullDate), ready = { draft.maturity.value != null },
            skip = {
                draft.maturity.value = null
                draft.remind.value = false
            },
            action = "다음", holds = listOf(draft.maturity, draft.remind)) { asking ->
            Hint(if (picked.debt) "연장이나 상환을 준비할 수 있게 알려드려요." else "만기 뒤에는 이자가 줄 수 있어 미리 알려요.")
            Gap(14)
            Chips(later(if (picked.debt) listOf(12, 60, 120) else listOf(1, 6, 12), draft.maturity, c.state.today), asking)
            Gap(8)
            MonthGrid(draft.maturity.value, c.state.today, "assetMaturity", asking) { draft.maturity.value = it }
            if (draft.maturity.value != null && !c.state.demo && !asking.editing) alarm()
        })
        if (draft.maturity.value != null && !c.state.demo) add(switchRow("alarm", alarm))
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (existing == null) "자산 저장" else "오늘 금액으로 저장", { input().ready }) {
        val item = input().holding(UUID.randomUUID().toString(), draft.remind.value, c.state.today)
        if (item != null) c.vm.saveHolding(item) { undo ->
            c.finish(if (existing == null) "${item.name}, 자산에 적었어요." else "${item.name} 금액을 저장했어요.", undo, item.card(existing))
        }
    }, reviewTitle(existing == null, draft.steps), kind.icon, if (existing == null) "${kind.label} 등록" else existing.name.takeUnless { it == existing.kind.label } ?: kind.label,
        existing?.let { "${date(it.checkedDay, c.state.today)}에 확인한 금액 ${bankWon(it.amount)}" },
        top = {
            if (c.state.demo) {
                Gap(8)
                Hint("예시에만 반영돼요.", color = blue)
            }
        },
    ) {
        if (draft.maturity.value != null && draft.remind.value && c.state.reminders) NotificationAccess(c)
        if (existing != null) Past(c, existing, draft)
    }
}

/** 지난달까지 적은 금액과 삭제. */
@Composable
private fun Past(c: Concept, existing: Holding, draft: AssetDraft) {
    var deleting by draft.deleting
    Gap(12)
    Hint("저장하면 오늘 확인한 금액으로 기록해요. 지난달까지 적은 금액은 그대로 남아요.")
    val months = listOf(existing).months(c.state.currentMonth, 12).reversed().drop(1)
    if (months.isNotEmpty()) {
        Gap(20)
        Section("지난 기록")
        Gap(6)
        for ((month, _) in months) Note("${month.year}년 ${month.monthValue}월  ·  ${bankWon(existing.at(month)!!)}", Modifier.padding(vertical = 4.dp), ink)
    }
    Gap(12)
    TextAction("자산 삭제", danger = true, flush = true) { if (!c.vm.saving) deleting = true }
    if (deleting && c.showing) AlertDialog(
        onDismissRequest = { deleting = false }, containerColor = paper,
        title = { Section("${existing.name} 항목을 삭제할까요?") },
        text = { Note("지난 기록도 함께 지워져서 월별 금액이 다시 계산돼요. 통장을 해지했다면 삭제하지 말고 금액을 0원으로 저장하세요.") },
        confirmButton = { TextAction("삭제", danger = true) {
            deleting = false
            c.vm.deleteHolding(existing.id) { undo ->
                c.finish("${existing.name} 자산을 삭제했어요.", undo, Card(Entry.Remove(Shelf.ASSET, existing.name), existing.name, listOf("지우기" to bankWon(existing.amount))))
            }
        } },
        dismissButton = { TextAction("취소") { deleting = false } },
    )
}

/** 고른 날에서 몇 달 뒤로 옮기는 단추. 아직 고르지 않았으면 오늘부터 센다. */
private fun later(months: List<Int>, day: MutableState<Long?>, today: Long) = months.map { count ->
    val name = if (count % 12 == 0) "${count / 12}년" else "${count}개월"
    Chip("+$name", "$name 뒤로") { day.value = LocalDate.ofEpochDay(day.value ?: today).plusMonths(count.toLong()).toEpochDay() }
}
