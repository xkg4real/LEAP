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
import io.github.xkg4real.leap.entry.FormQuestion
import io.github.xkg4real.leap.entry.HoldingInput
import io.github.xkg4real.leap.entry.chips
import io.github.xkg4real.leap.entry.later
import io.github.xkg4real.leap.entry.maturityChips
import io.github.xkg4real.leap.entry.removedAsset
import io.github.xkg4real.leap.entry.savedAsset
import java.util.UUID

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
    fun input() = HoldingInput(draft.kind.value, draft.name.value, draft.amount.value,
        draft.maturity.value != null, draft.maturity.value, existing, c.state.holdings)
    fun facts() = input().questions(!c.state.demo, draft.remind.value, c.state.reminders)

    fun questions(): List<Question> {
        val facts = facts()
        val picked = draft.kind.value
        fun alarm(q: FormQuestion) = q.toSwitch(draft.remind.value) {
            draft.remind.value = it
            if (it && c.state.reminders) requestPermission()
        }
        return facts.map { q ->
            when (q.key) {
                "kind" -> q.toStep(holds = listOf(draft.kind, draft.maturity, draft.remind)) { asking ->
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
                }
                "amount" -> q.toStep(readyNow(q.key, ::facts), holds = listOf(draft.amount)) { asking ->
                    AmountField(draft.amount.value, { draft.amount.value = it }, q.name, "원", "assetAmount", asking, q.problem, q.hint, q.reading)
                    Gap(16)
                    Chips(picked.chips.adding(draft.amount), asking)
                }
                "name" -> q.toStep(readyNow(q.key, ::facts), { draft.name.value = "" }.takeIf { q.skips }, holds = listOf(draft.name)) { asking ->
                    NameField(draft.name.value, { draft.name.value = it.take(40) }, q.name, "assetName", asking, q.placeholder, q.problem, q.hint)
                }
                "maturity" -> q.toStep(readyNow(q.key, ::facts), {
                    draft.maturity.value = null
                    draft.remind.value = false
                }, holds = listOf(draft.maturity, draft.remind)) { asking ->
                    Hint(q.hint.orEmpty())
                    Gap(14)
                    Chips(picked.maturityChips.map { Chip(it.label, it.spoken) { draft.maturity.value = later(draft.maturity.value, c.state.today, it.months) } }, asking)
                    Gap(8)
                    MonthGrid(draft.maturity.value, c.state.today, "assetMaturity", asking) { draft.maturity.value = it }
                    if (!asking.editing) facts.find { it.key == "alarm" }?.let { alarm(it).row?.invoke() }
                }
                else -> alarm(q)
            }
        }
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (existing == null) "자산 저장" else "오늘 금액으로 저장", { input().ready }) {
        val item = input().holding(UUID.randomUUID().toString(), draft.remind.value, c.state.today)
        if (item != null) c.vm.saveHolding(item) { undo ->
            c.finish(savedAsset(item.name, existing == null), undo, item.card(existing))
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
                c.finish(removedAsset(existing.name), undo, Card(Entry.Remove(Shelf.ASSET, existing.name), existing.name, listOf("지우기" to bankWon(existing.amount))))
            }
        } },
        dismissButton = { TextAction("취소") { deleting = false } },
    )
}
