package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.BudgetDraft
import io.github.xkg4real.leap.agent.asksForBudgetDraft
import io.github.xkg4real.leap.agent.localBudgetDraft
import io.github.xkg4real.leap.rules.MoneyRules

/** ‘알려 줘’만으로 일반 잔액 조회를 가로채지 않는다. 불완전한 조건문도 서버로 보내지 않는다. */
private val conditional = Regex("미만|이하|초과|이상|보다적|보다낮|보다많|떨어지|넘으면|일전|규칙")
private val remind = Regex("알려|알림|말해|규칙")
fun ruleRequest(question: String): Boolean {
    if (MoneyRules.preview("", question).canAdd) return true
    val text = question.filterNot { it.isWhitespace() }
    return conditional.containsMatchIn(text) && remind.containsMatchIn(text) &&
        listOf("잔액", "현금", "지출", "구독", "월급", "급여일", "점검일", "자동화").any { it in text }
}

/** 검증 가능한 입력 초안만 로컬에서 채운다. 실행 권한이나 외부 AI 동의를 만들지 않는다. */
fun deviceBudget(question: String): BudgetDraft? =
    if (asksForBudgetDraft(question) && !ruleRequest(question)) localBudgetDraft(question) else null
