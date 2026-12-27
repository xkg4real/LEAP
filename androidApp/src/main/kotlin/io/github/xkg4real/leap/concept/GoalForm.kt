package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.entry.GoalInput
import java.util.UUID

private const val FROM_PLAN = "자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요."

private val GoalKind.question get() = when (this) {
    GoalKind.EXPENSE_CAP -> "한 달에 얼마까지 쓸까요?"
    GoalKind.SUBSCRIPTION_CAP -> "구독을 몇 개까지 둘까요?"
    else -> "얼마를 모을까요?"
}
private val GoalKind.names get() = if (cap) listOf("지출 줄이기", "구독 정리") else listOf("여행 자금", "비상금", "내 집 마련")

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
                Hint(FROM_PLAN)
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

private fun goalQuestions(c: Concept, draft: GoalDraft, existing: Goal?, fromPlan: Boolean, input: () -> GoalInput) = buildList {
    val typed = input()
    val kind = draft.kind.value
    val count = kind == GoalKind.SUBSCRIPTION_CAP
    // 목표의 종류는 만들 때 정한다. 지난달까지의 기록이 종류를 따라가기 때문이다.
    if (existing == null) add(Question("kind", "어떤 목표를 세울까요?", "종류", kind.label, kind.icon,
        holds = listOf(draft.kind, draft.amount, draft.plans)) { asking ->
        ChoiceTiles(GoalKind.entries.map { Choice(it, it.label, it.icon) }, kind, asking) { picked ->
            // 금액과 개수는 서로 바꿔 쓸 수 없다.
            if ((picked == GoalKind.SUBSCRIPTION_CAP) != count) draft.amount.value = ""
            draft.kind.value = picked
            draft.plans.value = c.state.bankPlans.filter { it.id in draft.plans.value && picked.accepts(it) }.map { it.id }.toSet()
        }
    })
    val target = draft.amount.value.toLongOrNull()?.takeIf { typed.amountProblem == null }
    add(Question("amount", kind.question, if (kind.cap) "매월 상한" else "목표 금액", target?.let(kind::format),
        ready = { draft.amount.value.isNotEmpty() && input().amountProblem == null }, action = "다음", typing = true, holds = listOf(draft.amount)) { asking ->
        AmountField(draft.amount.value, { if (it.length <= 12 && it.all { ch -> ch in '0'..'9' }) draft.amount.value = it },
            if (kind.cap) "매월 상한" else "목표 금액", if (count) "개" else "원", "goalAmount", asking, typed.amountProblem,
            when {
                kind.cap -> "매달 등록된 ${if (count) "구독 수" else "구독료와 고정비 합계"}를 기준으로 비교해요."
                fromPlan -> FROM_PLAN
                else -> "이미 모은 돈까지 더한 전체 금액을 적어 주세요."
            }, if (count) null else reading(target))
        if (!count) {
            Gap(16)
            Chips(plus(if (kind.cap) listOf(10_000, 50_000, 100_000) else listOf(100_000, 1_000_000, 10_000_000), { draft.amount.value }) {
                draft.amount.value = it
            }, asking)
        }
    })
    if (!kind.cap) {
        add(Question("months", "언제까지 모을까요?", "기간", typed.until, ready = { input().monthsProblem == null },
            action = "다음", typing = true, holds = listOf(draft.months)) { asking ->
            AmountField(draft.months.value, { if (it.length <= 3 && it.all { ch -> ch in '0'..'9' }) draft.months.value = it },
                "이번 달 포함 남은 기간", "개월", "goalMonths", asking, typed.monthsProblem, null, typed.until)
            Gap(16)
            Chips(listOf(1, 6, 12).map { more ->
                val name = if (more == 12) "1년" else "${more}개월"
                Chip("+$name", "$name 더하기") { draft.months.value = ((draft.months.value.toIntOrNull() ?: 0) + more).coerceAtMost(999).toString() }
            }, asking)
        })
        val choices = c.state.bankPlans.filter(kind::accepts)
        val linked = choices.filter { it.id in draft.plans.value }
        if (choices.isNotEmpty()) add(Question("plans", "어떤 일정으로 모으나요?", "연결할 일정",
            linked.firstOrNull()?.let { it.label + if (linked.size > 1) " 외 ${linked.size - 1}건" else "" },
            skip = { draft.plans.value = emptySet() }, action = "다음", holds = listOf(draft.plans)) { asking ->
            Column(Modifier.fillMaxWidth().stepSurface(RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 6.dp)) {
                for (plan in choices) PickLine(plan.label, "${plan.kind.title} · 매월 ${bankWon(plan.amount)}", plan.kind.icon,
                    plan.id in draft.plans.value, asking.enabled) {
                    draft.plans.value = if (it) draft.plans.value + plan.id else draft.plans.value - plan.id
                }
            }
            Gap(12)
            Hint("직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요.")
        })
    }
    add(Question("title", "목표에 이름을 붙여 주세요", "이름", draft.title.value.trim().ifEmpty { null },
        ready = { draft.title.value.isNotBlank() && input().titleProblem == null }, action = "다음", typing = true, holds = listOf(draft.title)) { asking ->
        NameField(draft.title.value, { if (it.length <= 24 && !it.any { ch -> ch.isISOControl() }) draft.title.value = it }, "목표 이름", "goalTitle", asking,
            if (kind.cap) "이번 달 지출 관리" else "여행 자금", typed.titleProblem, "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.")
        if (existing == null) {
            Gap(16)
            Chips(kind.names.map { Chip(it, "$it 이름 쓰기") { draft.title.value = it } }, asking)
        }
    })
}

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
                c.feedback("목표를 삭제했어요.", undo)
            }
        } }, dismissButton = { TextAction("취소") { deleting = false } })
}
