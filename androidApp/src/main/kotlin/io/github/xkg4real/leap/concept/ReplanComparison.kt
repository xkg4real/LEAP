package io.github.xkg4real.leap.concept

import androidx.compose.runtime.*
import io.github.xkg4real.leap.followup.PlanPreference
import io.github.xkg4real.leap.followup.WatchRules

@Composable
internal fun ReplanComparison(c: Concept, rules: WatchRules, review: SavingsReview) {
    val rule = rules.savings ?: return
    val state = c.state
    val options = remember(state, rule, review) { state.catchUp(state.currentMonth, review, rule) }
    if (options.isEmpty()) return
    Gap(14)
    Rule()
    Gap(12)
    Section("부족한 금액 다시 계획하기")
    Gap(6)
    Note("이번 달 제안대로 넣고 정기 납입을 계속하면 다음 달부터 더 필요한 금액이에요. 실제 여유액은 매달 다시 계산해요.")
    for (option in options) {
        val target = state.goals.singleOrNull { it.id == option.goalId } ?: continue
        Gap(12)
        Note("${target.title} · 이번 달 ${bankWon(option.missing)} 부족", color = ink)
        val same = option.monthly?.let { "기한 유지 · 매월 ${bankWon(it)} 추가" } ?: "이번 달이 마감이라 기한 안에 부족분을 채우기 어려워요."
        val later = option.later
        val reduced = if (later != null) "${later.year}년 ${later.monthValue}월까지 연장 · 매월 ${bankWon(requireNotNull(option.laterMonthly))} 추가"
            else null
        if (rules.preference == PlanPreference.LOWER && reduced != null) Note(reduced, color = ink)
        if (rules.preference == PlanPreference.KEEP) Note(same, color = ink) else Note(same)
        if (rules.preference != PlanPreference.LOWER && reduced != null) Note(reduced)
        if (option.otherMonthly > 0L) Note("다른 목표에 매월 ${bankWon(option.otherMonthly)} 추가 필요")
        if (option.otherDue) Note("이번 달 마감인 다른 목표도 부족해 함께 조정해야 해요.")
        else if (option.otherMonthly + (option.monthly ?: 0L) > rule.monthlyLimit)
            Note("현재 기한대로라면 월 추가 저축 한도 ${bankWon(rule.monthlyLimit)}을 넘어요.", color = danger)
        if (later != null) {
            TextAction("${target.title} 기한 변경안 검토", flush = true) {
                if (c.showing && c.vm.state == state) c.open(Page.GOAL_FORM, target.id) {
                    goal = GoalDraft(target.copy(deadline = later), null, null, state.currentMonth)
                }
            }
        } else if (!option.otherDue) {
            Note("기한을 최대 12개월 연장해도 한도 안에서 월 부담을 더 줄일 수 없어요.")
            TextAction("${target.title} 목표 검토", flush = true) { c.open(Page.GOAL_FORM, target.id) }
        }
    }
    if (options.size > 1) Note("각 대안은 다른 목표의 기한을 그대로 둔 경우예요.")
    Note("직접 저장하기 전까지 목표와 납입 기록은 바뀌지 않아요.")
}

/** 대화나 선택 이력을 추측해 저장하지 않는다. 명시적으로 고른 이유 하나만 비교 순서에 쓴다. */
@Composable
internal fun PreferenceEditor(c: Concept, rules: WatchRules) {
    var editing by remember(rules) { mutableStateOf(false) }
    val preference = rules.preference
    if (preference != null) Note("기억한 선호 · ${preference.label}", color = ink)
    TextAction(if (editing) "선호 설정 접기" else if (preference != null) "기억한 선호 수정" else "다음 재계획에 내 선호 기억하기",
        flush = true) { editing = !editing }
    if (!editing) return
    Note("선택한 이유 하나만 이 기기에 기억하고 다음 비교에서 선호하는 안을 먼저 보여요. 한도와 자동 배분은 바꾸지 않아요. 저축 점검을 끄면 지워져요.")
    fun choose(next: PlanPreference?) {
        if (c.showing && !c.vm.saving) c.vm.saveWatch(rules, rules.copy(preference = next)) { editing = false }
    }
    for (choice in PlanPreference.entries) {
        PickLine(choice.label, if (choice == PlanPreference.KEEP) "기한 유지안 먼저" else "월 부담을 줄인 안 먼저",
            "goal", choice == preference, !c.vm.saving) { if (it) choose(choice) else editing = false }
    }
    if (preference != null) TextAction("기억한 선호 삭제", danger = true, flush = true) { choose(null) }
}
