package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.followup.Outcome

/** 추천 질문 앞의 그림. */
enum class AskMark { WALLET, CALENDAR, CHART, CHECK, GUIDE, MESSAGE }

data class Ask(val mark: AskMark, val question: String)

/** 대화를 시작할 때 보여 줄 말과 질문. */
data class Welcome(val headline: String, val title: String, val asks: List<Ask>)

private fun fixedQuestion(demo: Boolean) = if (demo) "고정비가 왜 늘었어?" else "이번 달 고정비 얼마야?"

private const val TOTAL_QUESTION = "이번 달 정기지출 얼마야?"
private const val NEXT_QUESTION = "다음 결제는 언제야?"
private const val SAVE_QUESTION = "지출을 줄이려면?"
private const val REVIEW_QUESTION = "오늘 확인할 구독은?"
private const val INQUIRY_QUESTION = "재결제 문의 문구 써줘"
private const val GUIDE_QUESTION = "넷플릭스 해지 방법 알려줘"
private const val CHARGED_QUESTION = "해지했는데 또 결제됐어"

private val AssistantContext.charged get() = records.any { it.outcome == Outcome.CHARGED }
private val AssistantContext.spending get() = samples != null

/** [topic]은 답에서 다른 화면에 다녀왔을 때 이어서 물을 주제다. */
fun AssistantContext.welcome(topic: Topic?, demo: Boolean): Welcome = Welcome(
    headline = when {
        topic != null -> "${topic.label},"
        scope == AssistantScope.SAVINGS && plans.isEmpty() && assets.any { it.amount > 0 } -> "직접 적은 예·적금 ${assets.count { it.amount > 0 }}개,"
        scope == AssistantScope.SAVINGS -> "적금 납입 일정 ${plans.size}건,"
        scope == AssistantScope.ASSET && assets.isNotEmpty() -> "직접 적은 자산 ${assets.size}개,"
        scope == AssistantScope.ASSET -> "CMA 이체 일정 ${plans.size}건,"
        scope == AssistantScope.BANK -> "이번 달 수입·이체 일정,"
        scope == AssistantScope.GOAL -> "선택한 목표에 대해"
        scope == AssistantScope.UNAVAILABLE -> "위의 범위를 해제해 주세요."
        bankPrompts(plans).isNotEmpty() -> "이번 달 지출과 입출금,"
        spending -> "이번 달 지출과 구독,"
        else -> "구독 해지 후,"
    },
    title = if (topic == null) "추천 질문" else "이어서 묻기",
    asks = asks(topic, demo),
)

private fun AssistantContext.asks(topic: Topic?, demo: Boolean): List<Ask> = when {
    topic != null -> topic.suggestions.mapIndexed { index, question ->
        Ask(when (index) {
            0 -> AskMark.CHART
            1 -> AskMark.CALENDAR
            else -> AskMark.GUIDE
        }, question)
    }
    scope != AssistantScope.ALL -> prompts.mapIndexed { index, question -> Ask(if (index == 0) AskMark.CHART else AskMark.CALENDAR, question) }
    // 기록이 하나도 없으면 기록 없이도 답할 수 있는 질문을 먼저 보여 준다.
    spending && !demo && signals.isEmpty() && bankPrompts(plans).isEmpty() && records.isEmpty() && samples.isNullOrEmpty() &&
        receipts.isEmpty() && assets.isEmpty() ->
        listOf(Ask(AskMark.GUIDE, GUIDE_QUESTION), Ask(AskMark.MESSAGE, CHARGED_QUESTION), Ask(AskMark.WALLET, TOTAL_QUESTION))
    else -> buildList {
        if (charged) add(Ask(AskMark.MESSAGE, INQUIRY_QUESTION))
        if (spending) add(Ask(AskMark.WALLET, TOTAL_QUESTION))
        if (bankPrompts(plans).isNotEmpty()) add(Ask(AskMark.CALENDAR, BANK_QUESTION))
        if (!samples.isNullOrEmpty() && plans.any { it.kind == BankKind.SALARY }) add(Ask(AskMark.CHART, PAY_QUESTION))
        if (spending && !demo) add(Ask(AskMark.CHART, PLAN_QUESTION))
        if (assets.isNotEmpty()) add(Ask(AskMark.WALLET, ASSET_QUESTION))
        if (spending && receipts.isNotEmpty()) add(Ask(AskMark.CHART, COMPARE_QUESTION))
        if (signals.isNotEmpty() || spending && !demo) add(Ask(AskMark.CHART, SAVE_QUESTION))
        if (spending) {
            add(Ask(AskMark.CALENDAR, NEXT_QUESTION))
            add(Ask(AskMark.CHART, fixedQuestion(demo)))
        }
        add(Ask(AskMark.CHECK, REVIEW_QUESTION))
        add(Ask(AskMark.GUIDE, GUIDE_QUESTION))
        if (!spending && !charged) add(Ask(AskMark.MESSAGE, CHARGED_QUESTION))
    }
}

/** [question]에 [reply]로 답한 뒤 이어서 물을 만한 질문 두 개. */
fun AssistantContext.related(question: String, reply: Reply, topic: Topic?, demo: Boolean): List<String> {
    val bank = bankPrompts(plans)
    val review = if (charged) INQUIRY_QUESTION else "해지 방법 알려줘"
    val next = when {
        topic != null -> topic.suggestions.toList()
        prompts.isNotEmpty() -> prompts
        reply.link == AssistantLink.BankPlans && bank.isNotEmpty() -> bank + listOf(BANK_QUESTION, TOTAL_QUESTION)
        reply.link == AssistantLink.Monthly && bank.isNotEmpty() -> listOf(NEXT_QUESTION, BANK_QUESTION, SAVE_QUESTION)
        reply.link == AssistantLink.AddExpense -> listOf(GUIDE_QUESTION, CHARGED_QUESTION)
        !spending -> listOf(REVIEW_QUESTION, review, "내 해지 기록 보여줘")
        reply.link == AssistantLink.Subscriptions -> listOf(YEAR_QUESTION, TOTAL_QUESTION, SAVE_QUESTION)
        // 알림을 읽지 않는 앱에서는 물어도 답할 수 없는 질문을 권하지 않는다.
        reply.usesDetection && access != DetectionAccess.NONE -> listOf("정기결제 감지 내역 보여줘", "가격 인상된 구독 있어?", "중복 결제 있어?")
        !demo && reply.link == AssistantLink.Monthly -> listOf(NEXT_QUESTION, YEAR_QUESTION, SAVE_QUESTION)
        reply.link == AssistantLink.Monthly -> listOf(NEXT_QUESTION, fixedQuestion(demo), "구독료는 얼마야?")
        reply.link == AssistantLink.Records || reply.link is AssistantLink.Review -> listOf(review, REVIEW_QUESTION, NEXT_QUESTION)
        else -> listOf(TOTAL_QUESTION, REVIEW_QUESTION, "구독료는 얼마야?")
    }
    return next.filterNot { it == question }.take(2)
}

/** 답 아래의 단추에 적는 말. */
val AssistantLink.label get() = when (this) {
    is AssistantLink.Guide -> "해지 방법 보기"
    is AssistantLink.Review -> "기록 확인하기"
    AssistantLink.Services -> "서비스 선택하기"
    AssistantLink.Records -> "내 기록 보기"
    AssistantLink.Monthly -> "정기지출 보기"
    AssistantLink.AddExpense -> "정기지출 추가하기"
    is AssistantLink.CheckSchedule -> "점검 일정 열기"
    AssistantLink.BankPlans -> "입출금 일정 보기"
    AssistantLink.Goals -> "목표 보기"
    AssistantLink.Assets -> "자산 보기"
    AssistantLink.Compare -> "지난달과 비교 보기"
    AssistantLink.Subscriptions -> "구독 보기"
    AssistantLink.Fixed -> "고정비 보기"
    AssistantLink.Insights -> "감지 내역 보기"
    AssistantLink.DetectionSettings -> "자동 감지 설정 보기"
    AssistantLink.RetryDetection -> "감지 기록 다시 읽기"
    AssistantLink.RestoreDetection -> "숨긴 내역 복원하기"
    is AssistantLink.SignalDetail -> when (kind) {
        SignalKind.RECHARGE -> "$name 재청구 확인하기"
        SignalKind.DUPLICATE -> "$name 중복 결제 확인하기"
        SignalKind.SEPARATE -> "$name 따로 결제 확인하기"
        SignalKind.INCREASE -> "$name 가격 인상 확인하기"
        SignalKind.RECURRING -> "$name 정기결제 확인하기"
    }
}
