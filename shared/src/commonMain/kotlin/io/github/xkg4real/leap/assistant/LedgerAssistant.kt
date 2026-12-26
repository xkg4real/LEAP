package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.balances
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome

/** 답에서 바로 열 수 있는 화면. */
enum class AnswerScreen { GUIDE, RECORD, RECORDS, SERVICES, MONTH, ADD_EXPENSE, EXPENSES, PLANS, ASSETS }

/** 답 하나와 다음에 할 수 있는 일. [target]은 [screen]이 여는 서비스나 기록의 식별자다. */
data class LedgerAnswer(
    val title: String, val detail: String, val draft: String?, val screen: AnswerScreen?, val target: String?,
    /** 이어서 물을 만한 질문. */
    val related: List<String>,
    /** 다음 질문에 그대로 넘기면 "언제야?"처럼 대상을 뺀 말도 알아듣는다. */
    val topic: Topic?, val understood: Boolean,
)

/**
 * 직접 적은 기록만으로 답하는 창구. 결제 알림, 목표, 점검 일정이 아직 없는 아이폰 앱이 쓴다.
 * 답과 추천 질문은 이 앱에 없는 화면으로 보내지 않는다.
 */
class LedgerAssistant(private val ledger: Ledger, today: LocalDate) {
    private val schedule = MonthSchedule(ledger.expenses, today)
    private val engine = AssistantContext(
        AssistantScope.ALL, ledger.records, schedule.charges, signals = emptyList(), access = DetectionAccess.NONE,
        hiddenSignals = emptyList(), bankPlans = ledger.bankPlans, goalContext = null, assets = ledger.holdings.balances(today),
    ).engine(today.toEpochDay(), demo = false)

    fun ask(question: String, previous: Topic?): LedgerAnswer {
        val answer = engine.respond(question, previous)
        val reply = when (answer.reply.link) {
            AssistantLink.Goals, is AssistantLink.CheckSchedule -> missing
            else -> answer.reply
        }
        // 없는 기능을 물었으면 그 이야기를 이어 가지 않는다.
        val topic = answer.topic.takeIf { reply !== missing }
        val link = reply.link
        val screen = when (link) {
            is AssistantLink.Guide -> AnswerScreen.GUIDE
            is AssistantLink.Review -> AnswerScreen.RECORD
            AssistantLink.Records -> AnswerScreen.RECORDS
            AssistantLink.Services -> AnswerScreen.SERVICES
            AssistantLink.Monthly -> AnswerScreen.MONTH
            AssistantLink.AddExpense -> AnswerScreen.ADD_EXPENSE
            AssistantLink.Fixed, AssistantLink.Subscriptions -> AnswerScreen.EXPENSES
            AssistantLink.BankPlans -> AnswerScreen.PLANS
            AssistantLink.Assets -> AnswerScreen.ASSETS
            null, AssistantLink.Goals, is AssistantLink.CheckSchedule, AssistantLink.Compare, is AssistantLink.Detection -> null
        }
        val target = when (link) {
            is AssistantLink.Guide -> link.serviceId
            is AssistantLink.Review -> link.recordId
            else -> null
        }
        return LedgerAnswer(reply.title, reply.detail, reply.draft, screen, target, related(question, topic, screen), topic, reply.understood)
    }

    /** 대화를 시작할 때 보여 줄 질문. 적은 기록으로 답할 수 있는 것부터 보여 준다. */
    val suggestions: List<String> = buildList {
        val spending = schedule.active.isNotEmpty()
        if (ledger.records.any { it.outcome == Outcome.CHARGED }) add(INQUIRY)
        if (spending) {
            add(TOTAL)
            add(NEXT)
        }
        if (ledger.bankPlans.isNotEmpty()) add(BANK_QUESTION)
        if (spending && ledger.bankPlans.any { it.kind == BankKind.SALARY }) add(PLAN_QUESTION)
        if (ledger.holdings.isNotEmpty()) add(ASSET_QUESTION)
        if (spending) add(SAVE)
        if (ledger.records.isNotEmpty()) add(REVIEW)
        add(GUIDE)
        if (size == 1) addAll(listOf("해지했는데 또 결제됐어", TOTAL))
    }.take(5)

    /** [question]에 답한 뒤 이어서 물을 만한 질문. */
    private fun related(question: String, topic: Topic?, screen: AnswerScreen?): List<String> {
        val next = if (topic != null) topic.suggestions.toList() else when (screen) {
            AnswerScreen.RECORD, AnswerScreen.RECORDS, AnswerScreen.SERVICES, AnswerScreen.GUIDE -> listOf(REVIEW, NEXT, INQUIRY)
            AnswerScreen.PLANS -> listOf(BANK_QUESTION, TOTAL)
            AnswerScreen.MONTH, AnswerScreen.EXPENSES -> listOf(NEXT, YEAR_QUESTION, SAVE)
            else -> suggestions
        }
        return next.filterNot { it == question }.take(2)
    }

    private companion object {
        const val TOTAL = "이번 달 정기지출 얼마야?"
        const val NEXT = "다음 결제는 언제야?"
        const val SAVE = "지출을 줄이려면?"
        const val REVIEW = "오늘 확인할 구독은?"
        const val INQUIRY = "재결제 문의 문구 써줘"
        const val GUIDE = "넷플릭스 해지 방법 알려줘"
        val missing = Reply("목표와 점검 일정은 아직 없어요",
            "지금은 정기지출, 해지 기록, 입출금 일정, 자산에 관해 답할 수 있어요.")
    }
}
