package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.followup.Ledger

private val refuseWrite = Regex("(?:(?:저장|기록|변경|수정|등록|추가|삭제)(?:은|을|도)?하|바꾸|고치|지우|적|기록에남기)지(?:는|도)?(?:마|말)")
private val keepField = Regex("(?:목표|날짜|일자|납입일|이체일)(?:는|은|를|을|도)?(?:수정하|변경하|바꾸)지(?:마|말)")
private val bankAccess = Regex("(?:자동이체|계좌이체|송금|실제출금|실제입금).*(?:할수있|바꿀수있|가능한지|가능해|해줄수있)")
private val pairStart = Regex("^(?:leap(?:의|에)?|내|등록한|등록된|이번달|기존|월급에서)*")
private val pairJoin = Regex("과|와|랑|하고|및")
private val pairEnd = Regex("(?:의|두)?(?:일정(?:을|의|만)?(?:조회해|확인해)?(?:서)?)?(?:각각의|각|두)?(?:금액|예정액|납입액)?(?:과|와|하고|및)?")

/** 금액이 포함된 조회·거절도 새 기록이나 앞선 제안의 금액 정정으로 해석하지 않는다. */
internal fun Ledger.readOnlyReply(question: String): ConversationReply? {
    val key = IntentModel.compactQuery(question)
    // ‘목표는 바꾸지 마’는 요청한 일정 변경과 점검까지 거절하는 말이 아니다.
    val refusal = refuseWrite.containsMatchIn(if (requestsPlanReview(question)) key.replace(keepField, "") else key)
    if (bankAccess.containsMatchIn(key)) return ConversationReply(
        Reply("은행 자동이체를 바꾸거나 실제 입출금을 확인할 수 없어요",
            "은행 앱에서 직접 확인해 주세요. LEAP에 적은 일정도 바꾸지 않았어요."), null)

    // 두 일정의 합계와 월급에서 이 둘만 뺀 결과를 같이 물었다. 월급 자체를 합산 대상에 넣지 않는다.
    if ("월급에서" in key && key.includes("일정", "두건", "두개") && key.includes("합계", "총액") &&
        key.includes("빼", "뺀", "제외")) {
        return ConversationReply(pairBalance(key), null)
    }
    if (refusal) return ConversationReply(Reply("기록하지 않았어요", "바뀐 내용은 없어요."), null, Act.DECLINE)
    return null
}

private fun Ledger.pairBalance(key: String): Reply {
    fun clarify() = Reply("이번 달에 뺄 일정 두 개를 확인해 주세요",
        "금액 대신 입출금 일정에 적은 이름 두 개를 알려주세요.", AssistantLink.BankPlans)
    if (key.any { it.isDigit() } || key.includes("지난달", "저번달", "다음달", "작년", "내년", "실제", "년간", "연간")) return clarify()
    val names = key.substringBefore("합계").substringBefore("총액").replaceFirst(pairStart, "")
    val plans = bankPlans.filter { it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT }
        .groupBy { IntentModel.compactQuery(it.label) }.filterKeys { it.isNotEmpty() }
    val (first, second) = pairJoin.findAll(names).mapNotNull { join ->
        val left = plans[names.substring(0, join.range.first)]?.singleOrNull() ?: return@mapNotNull null
        val right = names.substring(join.range.last + 1)
        val match = plans.entries.singleOrNull { (name, _) ->
            right.startsWith(name) && pairEnd.matches(right.removePrefix(name))
        }?.value?.singleOrNull() ?: return@mapNotNull null
        if (left != match) left to match else null
    }.singleOrNull() ?: return clarify()
    val pay = bankPlans.filter { it.kind == BankKind.SALARY }.sumOf { it.amount }
    if (pay == 0L) return Reply("월급 일정이 없어요", "월급을 먼저 등록해 주세요.", AssistantLink.BankPlans)
    val total = first.amount + second.amount
    val title = if (pay < total) "두 일정의 합계가 월급보다 ${won(total - pay)} 많아요" else "두 일정만 빼면 ${won(pay - total)} 남아요"
    return Reply(title, "${first.label} ${won(first.amount)} + ${second.label} ${won(second.amount)} = 합계 ${won(total)}\n" +
        "이번 달 월급 ${won(pay)}에서 두 일정만 뺀 예정액이에요. 기록은 바꾸지 않았어요.", AssistantLink.BankPlans)
}
