package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.Space
import io.github.xkg4real.leap.concept.balances
import io.github.xkg4real.leap.concept.context
import io.github.xkg4real.leap.concept.nextCheck
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.InquiryDraft
import io.github.xkg4real.leap.followup.Ledger

/** 답에서 바로 열 수 있는 화면. TASK는 이미 있는 점검, ADD_TASK는 새 점검을 정하는 화면이다. */
enum class AnswerScreen { GUIDE, RECORD, RECORDS, SERVICES, MONTH, ADD_EXPENSE, SUBSCRIPTIONS, FIXED, PLANS, ASSETS, GOALS, TASK, ADD_TASK }

/**
 * 답 하나와 다음에 할 수 있는 일. [target]은 [screen]이 여는 서비스나 기록의 식별자다. ADD_TASK에서는 연결할 목표다.
 * [plan]은 이번 달 자금 계획을 물었을 때만 있고, 화면은 항목별 금액을 카드로 보여 준다.
 */
data class LedgerAnswer(
    val title: String, val detail: String, val draft: InquiryDraft?,
    val screen: AnswerScreen?, val target: String?, /** 화면을 여는 단추에 적는 말. */ val linkLabel: String?,
    /** 이어서 물을 만한 질문. */
    val related: List<String>,
    /** 다음 질문에 그대로 넘기면 "언제야?"처럼 대상을 뺀 말도 알아듣는다. */
    val topic: Topic?, val understood: Boolean, val plan: MonthlyPlan?,
) {
    /** 이어서 물을 질문 위에 적는 말. */
    val relatedTitle get() = topic?.let { "${it.label} 이어서 묻기" } ?: "관련 질문"
}

/**
 * 직접 적은 기록만으로 답하는 창구. 결제 알림을 읽지 않는 아이폰 앱이 쓴다. 답은 이 앱에 없는 화면으로 보내지 않는다.
 * [scope]가 비어 있으면 전체 기록, `savings` 같은 [Space.key]면 그 공간, `goal:`로 시작하면 그 목표만 보고 답한다.
 */
class LedgerAssistant(private val ledger: Ledger, today: LocalDate, scope: String = "", private val demo: Boolean = false) {
    private val day = today.toEpochDay()
    private val schedule = MonthSchedule(ledger.expenses, today)
    private val goal = ledger.goals.find { scope == "goal:${it.id}" }
    private val context = AssistantContext(
        AssistantScope.from(scope), ledger.records, schedule.charges, signals = emptyList(), access = DetectionAccess.NONE,
        hiddenSignals = emptyList(), bankPlans = ledger.bankPlans,
        goalContext = goal?.context(schedule.month, ledger.bankPlans, ledger.expenses), assets = ledger.holdings.balances(today),
    )
    private val engine = context.engine(day, demo)
    /** 지금 답하는 범위의 이름. "목표 · 가족 여행"처럼 보여 준다. */
    val label = context.label
    val scoped = context.scope != AssistantScope.ALL

    fun ask(question: String, previous: Topic?): LedgerAnswer {
        val answer = engine.respond(question, previous)
        val reply = answer.reply
        val link = reply.link
        val check = goal?.let { ledger.nextCheck(it.id, day) }
        val screen = when (link) {
            is AssistantLink.Guide -> AnswerScreen.GUIDE
            is AssistantLink.Review -> AnswerScreen.RECORD
            AssistantLink.Records -> AnswerScreen.RECORDS
            AssistantLink.Services -> AnswerScreen.SERVICES
            AssistantLink.Monthly -> AnswerScreen.MONTH
            AssistantLink.AddExpense -> AnswerScreen.ADD_EXPENSE
            AssistantLink.Subscriptions -> AnswerScreen.SUBSCRIPTIONS
            AssistantLink.Fixed -> AnswerScreen.FIXED
            AssistantLink.BankPlans -> AnswerScreen.PLANS
            AssistantLink.Assets -> AnswerScreen.ASSETS
            AssistantLink.Goals -> AnswerScreen.GOALS
            is AssistantLink.CheckSchedule -> if (link.forGoal && check != null) AnswerScreen.TASK else AnswerScreen.ADD_TASK
            null, AssistantLink.Compare, is AssistantLink.Detection -> null
        }
        val target = when (link) {
            is AssistantLink.Guide -> link.serviceId
            is AssistantLink.Review -> link.recordId
            is AssistantLink.CheckSchedule -> if (link.forGoal) check?.id ?: goal?.id else null
            else -> null
        }
        return LedgerAnswer(reply.title, reply.detail, reply.inquiry, screen, target, link?.label.takeIf { screen != null },
            if (context.scope == AssistantScope.UNAVAILABLE) emptyList() else context.related(question, reply, answer.topic, demo),
            answer.topic, reply.understood, reply.plan)
    }

    /** 대화를 시작할 때 보여 줄 말과 질문. [topic]은 답에서 다른 화면에 다녀왔을 때 이어서 물을 주제다. */
    fun welcome(topic: Topic?) = context.welcome(topic, demo)

    companion object {
        const val MAX_LENGTH = IntentModel.MAX_LENGTH

        /** 번호나 이메일이 들어 있어 화면에도 남기지 않을 질문. */
        fun isSecret(question: String) = PrivateInput.mayContainSecret(question)
    }
}
