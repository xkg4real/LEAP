package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.entry.SpaceInput
import java.util.UUID

private fun nameQuestion(ask: String, title: MutableState<String>, input: () -> SpaceInput) =
    Question("title", ask, "공간 이름", title.value.trim().ifEmpty { null },
        ready = { input().ready }, action = "다음", typing = true, holds = listOf(title)) { asking ->
        NameField(title.value, { if (it.length <= 24 && it.none { ch -> ch.isISOControl() }) title.value = it }, "공간 이름", "spaceTitle", asking,
            "가족 여행", input().problem, "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.")
    }

/** 여럿을 고르는 질문. [items]의 값은 기록의 식별자다. */
private fun linkQuestion(key: String, ask: String, name: String, items: List<Choice<String>>, chosen: MutableState<Set<String>>): Question {
    val linked = items.filter { it.value in chosen.value }
    return Question(key, ask, name, linked.firstOrNull()?.let { it.label + if (linked.size > 1) " 외 ${linked.size - 1}개" else "" },
        skip = { chosen.value = emptySet() }, action = "다음", holds = listOf(chosen)) { asking ->
        Column(Modifier.fillMaxWidth().stepSurface(RoundedCornerShape(24.dp)).padding(horizontal = 20.dp, vertical = 6.dp)) {
            for (item in items) PickLine(item.label, item.note.orEmpty(), item.icon.orEmpty(), item.value in chosen.value, asking.enabled) {
                chosen.value = if (it) chosen.value + item.value else chosen.value - item.value
            }
        }
        Gap(12)
        Hint("같은 항목을 여러 공간에 표시할 수 있어요. 연결을 바꿔도 원래 금액과 기록은 유지돼요.")
    }
}

@Composable
internal fun SpaceForm(c: Concept) {
    val s = c.state
    val old = s.spaces.find { it.id == c.route.id }
    if (old == null && c.route.id.isNotEmpty()) return Unavailable(c)
    val draft = c.route.draft.space ?: SpaceDraft(old).also { c.route.draft.space = it }
    fun input() = SpaceInput(draft.title.value, old?.id, c.state)

    fun questions() = buildList {
        add(nameQuestion("공간에 이름을 붙여 주세요", draft.title, ::input))
        if (s.goals.isNotEmpty()) add(linkQuestion("goals", "어떤 목표를 모아 볼까요?", "목표", s.goals.map { Choice(it.id, it.title, it.kind.icon, it.kind.label) }, draft.goals))
        if (s.bankPlans.isNotEmpty()) add(linkQuestion("plans", "어떤 일정을 모아 볼까요?", "입출금 일정",
            s.bankPlans.map { Choice(it.id, it.label, it.kind.icon, "${it.kind.title} · 매월 ${it.day}일 · ${bankWon(it.amount)}") }, draft.plans))
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (old == null) "공간 만들기" else "공간 수정 저장", { input().ready }) {
        val value = input().space(UUID.randomUUID().toString(), old, draft.goals.value, draft.plans.value)
        if (value != null) c.vm.saveSpace(value) {
            if (old == null) c.replace(Page.CUSTOM_SPACE, value.id) else c.back()
            c.feedback(if (old == null) "공간을 만들었어요." else "공간을 수정했어요.")
        }
    }, if (old == null) "이대로 만들까요?" else reviewTitle(false, draft.steps), "space", old?.title ?: "새로운 공간") {
        if (s.goals.isEmpty() && s.bankPlans.isEmpty()) {
            Gap(12)
            Hint("목표와 입출금 일정을 등록하면 여기서 연결할 수 있어요.")
        }
        if (s.demo) {
            Gap(12)
            Hint("예시 내역에만 반영돼요.", color = blue)
        }
    }
}

@Composable
internal fun SavePlan(c: Concept) {
    val s = c.state
    val snapshot = s.planSnapshot() ?: return Unavailable(c)
    val source = c.route.id
    val goal = s.goals.singleOrNull { "goal:${it.id}" == source }
    val fixed = s.spaces.singleOrNull { "space:${it.id}" == source }
    if (source.isNotEmpty() && goal == null && fixed == null) return Unavailable(c)
    val draft = c.route.draft.plan ?: run {
        val suggested = if (goal == null) s.spaces.singleOrNull() else s.spaces.singleOrNull { goal.id in it.goalIds }
        SavePlanDraft((fixed ?: suggested)?.id.orEmpty(), goal?.title.orEmpty())
    }.also { c.route.draft.plan = it }
    val existing = s.spaces.find { it.id == draft.space.value }
    if (draft.space.value.isNotEmpty() && existing == null) return Unavailable(c)
    val replace = existing?.snapshots?.any { it.day == snapshot.day } == true
    fun input() = SpaceInput(draft.title.value, null, c.state)
    fun new() = draft.space.value.isEmpty()

    fun questions() = buildList {
        if (fixed == null && s.spaces.isNotEmpty()) add(Question("space", "어느 공간에 저장할까요?", "저장할 공간", existing?.title ?: "새 공간",
            "space", holds = listOf(draft.space)) { asking ->
            ChoiceTiles(s.spaces.map { Choice(it.id, it.title, "space") } + Choice("", "새 공간에 저장", "space"), draft.space.value, asking) { draft.space.value = it }
        })
        if (new()) add(nameQuestion("새 공간에 이름을 붙여 주세요", draft.title, ::input))
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (replace) "오늘 계산 교체" else "이 공간에 계획 저장", { !new() || input().ready }) {
        val space = existing ?: input().space(UUID.randomUUID().toString(), null, emptySet(), emptySet())
        if (space != null) {
            val linked = if (goal == null) space else space.copy(goalIds = space.goalIds + goal.id)
            c.vm.saveSpace(linked.withSnapshot(snapshot)) {
                if (fixed == null) c.replace(Page.CUSTOM_SPACE, space.id) else c.back()
                c.feedback("자금 계획을 저장했어요.")
            }
        }
    }, "이번 달 전체 자금 계획", "space", existing?.title ?: "새 공간", "저장할 공간",
        about = "이번 달 전체 자금 계획을 담을 곳이에요.",
        top = {
            Gap(6)
            Hint("${snapshot.dateLabel} 기준 · 공간에 연결하지 않은 일정도 포함해요.")
            Gap(12)
            Panel(bottom = 18) { SnapshotValues(snapshot) }
        },
    ) {
        Gap(12)
        if (goal != null && goal.id !in existing?.goalIds.orEmpty()) Hint("저장하면 ‘${goal.title}’ 목표도 이 공간에 연결돼요.", color = blue)
        Hint(if (s.demo) "예시 공간에만 저장해요." else "계산 결과는 기준일과 항목별 합계만 이 기기에 보관해요. 대화 원문은 남기지 않아요.")
        if (replace) Hint("같은 날짜에 저장한 계산을 교체해요.", color = danger)
    }
}
