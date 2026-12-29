package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.entry.AmountChip
import io.github.xkg4real.leap.entry.EntryLimits
import io.github.xkg4real.leap.entry.GoalInput
import io.github.xkg4real.leap.entry.GoalQuestions
import io.github.xkg4real.leap.entry.acceptsDigits
import io.github.xkg4real.leap.entry.acceptsName
import io.github.xkg4real.leap.entry.added
import java.util.UUID

@Composable
internal fun GoalForm(c: Concept) {
    val fromPlan = c.route.id == PLAN_DRAFT
    val id = if (fromPlan) "" else c.route.id
    val s = c.state
    val existing = s.goals.find { it.id == id }
    if (id.isNotEmpty() && existing == null) {
        Gap(16)
        Title("목표가 변경됐어요")
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val draft = c.route.draft.goal ?: GoalDraft(existing, null,
        if (fromPlan) s.bankPlans.filter(GoalKind.COMBINED::accepts).map { it.id }.toSet() else null, s.currentMonth).also { c.route.draft.goal = it }
    val kind by draft.kind
    fun input() = GoalInput(draft.kind.value, draft.title.value, draft.amount.value, draft.months.value, existing, s.currentMonth)

    StepFlow(c, draft.steps, { goalQuestions(c, draft, existing, fromPlan, ::input) }, Saving(if (existing == null) "목표 저장" else "수정 저장", { input().ready }) {
        val goal = input().goal(UUID.randomUUID().toString(), draft.plans.value)
        if (goal != null) c.vm.saveGoal(goal) { undo ->
            if (fromPlan) c.replace(Page.GOAL_REVIEW, goal.id) else c.back()
            c.feedback(if (existing == null) "목표를 만들었어요." else "목표를 수정했어요.", undo)
        }
    }, reviewTitle(existing == null, draft.steps), kind.icon, existing?.title ?: "${kind.label} 목표", existing?.kind?.label,
        top = {
            if (fromPlan) {
                Gap(8)
                Hint(GoalQuestions.FROM_PLAN)
            }
            if (s.demo) {
                Gap(8)
                Hint("예시 내역에만 반영돼요.", color = blue)
            }
        },
    ) {
        if (!kind.cap && s.bankPlans.none(kind::accepts)) {
            Gap(12)
            Hint("목표 저장 후 입출금에서 일정을 만들고 목표 수정에서 연결하세요.", color = blue)
        }
        if (existing != null) Removal(c, draft, existing)
    }
}

private fun goalQuestions(c: Concept, draft: GoalDraft, existing: Goal?, fromPlan: Boolean, input: () -> GoalInput): List<Question> {
    val plans = c.state.bankPlans
    val kind = draft.kind.value
    fun facts() = input().questions(plans, draft.plans.value, fromPlan)
    return facts().map { q ->
        val ready = { facts().find { it.key == q.key }?.ready != false }
        when (q.key) {
            "kind" -> q.toStep(holds = listOf(draft.kind, draft.amount, draft.plans)) { asking ->
                ChoiceTiles(GoalKind.entries.map { Choice(it, it.label, it.icon) }, kind, asking) { picked ->
                    if (!GoalQuestions.keepsAmount(kind, picked)) draft.amount.value = ""
                    draft.kind.value = picked
                    draft.plans.value = GoalQuestions.keep(picked, draft.plans.value, plans)
                }
            }
            "amount" -> q.toStep(ready, holds = listOf(draft.amount)) { asking ->
                AmountField(draft.amount.value, { if (acceptsDigits(it, EntryLimits.AMOUNT)) draft.amount.value = it }, q.name, GoalQuestions.unit(kind),
                    "goalAmount", asking, q.problem, q.hint, q.reading)
                val sizes = GoalQuestions.chips(kind)
                if (sizes.isNotEmpty()) {
                    Gap(16)
                    Chips(sizes.adding(draft.amount, Currency.KRW::added), asking)
                }
            }
            "months" -> q.toStep(ready, holds = listOf(draft.months)) { asking ->
                AmountField(draft.months.value, { if (acceptsDigits(it, EntryLimits.MONTHS)) draft.months.value = it },
                    "이번 달 포함 남은 기간", "개월", "goalMonths", asking, q.problem, q.hint, q.reading)
                Gap(16)
                Chips(GoalQuestions.monthChips.adding(draft.months, GoalQuestions::monthsAdded), asking)
            }
            "plans" -> q.toStep(skip = { draft.plans.value = emptySet() }, holds = listOf(draft.plans)) { asking ->
                Column(Modifier.fillMaxWidth().stepSurface(RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 6.dp)) {
                    for (plan in plans.filter(kind::accepts)) PickLine(plan.label, "${plan.kind.title} · 매월 ${bankWon(plan.amount)}", plan.kind.icon,
                        plan.id in draft.plans.value, asking.enabled) {
                        draft.plans.value = if (it) draft.plans.value + plan.id else draft.plans.value - plan.id
                    }
                }
                Gap(12)
                Hint(q.hint.orEmpty())
            }
            else -> q.toStep(ready, holds = listOf(draft.title)) { asking ->
                NameField(draft.title.value, { if (acceptsName(it, EntryLimits.NAME)) draft.title.value = it }, "목표 이름", "goalTitle", asking,
                    q.placeholder, q.problem, q.hint)
                if (existing == null) {
                    Gap(16)
                    Chips(GoalQuestions.names(kind).map { Chip(it, "$it 이름 쓰기") { draft.title.value = it } }, asking)
                }
            }
        }
    }
}

private fun List<AmountChip>.adding(text: MutableState<String>, add: (String, Long) -> String) =
    map { Chip(it.label, it.spoken) { text.value = add(text.value, it.size) } }

@Composable
private fun Removal(c: Concept, draft: GoalDraft, existing: Goal) {
    var deleting by draft.deleting
    Gap(12)
    TextAction("목표 삭제", danger = true, flush = true) { if (!c.vm.saving) deleting = true }
    if (deleting && c.showing) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("목표를 삭제할까요?") },
        text = { Text("이 목표와 월별 진행 내역만 지워져요. 연결한 일정은 유지돼요.") },
        confirmButton = { TextAction("삭제", danger = true) {
            deleting = false
            c.vm.deleteGoal(existing.id) { undo ->
                c.back()
                c.feedback(GoalQuestions.REMOVED, undo)
            }
        } }, dismissButton = { TextAction("취소") { deleting = false } })
}
