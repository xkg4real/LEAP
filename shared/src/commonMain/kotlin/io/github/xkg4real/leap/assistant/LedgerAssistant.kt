package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.BudgetDraft
import io.github.xkg4real.leap.agent.asksForBudgetDraft
import io.github.xkg4real.leap.agent.declinesBudgetDraft
import io.github.xkg4real.leap.agent.localBudgetDraft
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.renewed
import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.asShown
import io.github.xkg4real.leap.concept.balances
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.concept.nextCheck
import io.github.xkg4real.leap.concept.pendingTasks
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.goalViews

/** 답에서 바로 열 수 있는 화면. TASK는 이미 있는 점검, ADD_TASK는 새 점검을 정하는 화면이다. */
enum class AnswerScreen { GUIDE, RECORD, RECORDS, SERVICES, MONTH, ADD_EXPENSE, SUBSCRIPTIONS, FIXED, PLANS, ASSETS, GOALS, GOAL, TASK, ADD_TASK, IDEA }

/**
 * 답 하나와 다음에 할 수 있는 일. [target]은 [screen]이 여는 서비스나 기록의 식별자다. ADD_TASK에서는 연결할 목표다.
 * [act]는 앞의 확인 카드에 대한 대답이고, 저장하거나 되돌리는 일은 화면이 한다.
 */
data class LedgerAnswer(
    val reply: Reply, val screen: AnswerScreen?, val target: String?,
    /** 화면을 여는 단추에 적는 말. */
    val linkLabel: String?,
    /** 이어서 물을 만한 질문. */
    val related: List<String>,
    /** 다음 질문에 그대로 넘기면 "언제야?"처럼 대상을 뺀 말도 알아듣는다. */
    val topic: Topic?,
    val act: Act?,
    /** 해지 방법을 물을 때 이미 말한 결제처. 있으면 다시 고르지 않고 그 순서를 연다. */
    val channel: BillingChannel?,
    /** 기기에서 읽은 이번 질문의 입력 조건. 확인 카드·원장 저장과 별개다. */
    val budget: BudgetDraft? = null,
) {
    val fromLedger get() = reply.fromLedger
    /** 확인 카드의 단추에 적는 말. */
    val confirmLabel get() = reply.cards.confirmLabel
    /** 읽은 값을 채워 입력 화면에서 고칠 수 있는 기록. */
    val editable get() = reply.cards.singleOrNull()?.entry?.takeIf { it.editable }
}

/** 직접 적은 기록만으로 답하는 창구. 결제 알림을 읽지 않는 아이폰 앱이 쓴다. 답은 이 앱에 없는 화면으로 보내지 않는다. */
class LedgerAssistant(private val ledger: Ledger, private val today: LocalDate, private val demo: Boolean = false) {
    private val day = today.toEpochDay()
    private val engine = Assistant(
        ledger.records, day, MonthSchedule(ledger.expenses, today).charges, demo, access = DetectionAccess.NONE,
        bankPlans = ledger.bankPlans, assets = ledger.holdings.balances(today), goals = ledger.goalViews(day),
        advice = ledger.ideas(day, emptyList(), emptyList(), demo).asShown().map { Advice(it.key, it.title, it.reason, it.action) },
    )
    val welcome get() = engine.welcome(writes = true)

    /** 답에 쓰는 기록이 [other]와 같은지. 제안을 숨기거나 점검을 예약한 것은 답을 바꾸지 않는다. */
    fun sees(other: LedgerAssistant) = day == other.day && demo == other.demo && facts == other.facts
    private val facts = ledger.run { listOf(records, expenses, bankPlans, holdings, goals) }

    fun ask(question: String, previous: Topic?): LedgerAnswer {
        if (question.length <= MAX_LENGTH && asksForBudgetDraft(question) && !holdsSecret(question, previous)) {
            if (declinesBudgetDraft(question)) return answered(question, Reply("초안을 만들지 않았어요", "기록은 바뀌지 않았어요."), null)
            val draft = localBudgetDraft(question) ?: return answered(question,
                Reply("입력 조건을 다시 알려주세요", "금액마다 용도와 원 단위를 적어 주세요. 예측 기간은 3개월, 6개월, 12개월 중 하나를 선택할 수 있어요. 기록 변경은 따로 요청해 주세요."), null)
            return answered(question, Reply("입력 조건을 확인해 주세요", draft.summary), null).copy(budget = draft)
        }
        val answer = engine.ledgerReply(question, previous, ledger, today)
        if (answer.reply.cards.any { it.entry is Entry.Check } && outsideCheckMonth(question, today)) {
            return answered(question, Reply("이번 달 입출금만 확인할 수 있어요",
                "다른 달의 내역은 이번 달 확인으로 기록하지 않아요. 입출금 일정에서 확인해 주세요.", AssistantLink.BankPlans), null)
        }
        return answered(question, answer.reply, answer.topic, answer.act)
    }

    /** 말로 확인한 카드를 저장한 결과. [problem]은 저장하지 못한 까닭이다. 이어서 되돌리거나 물을 말도 고른다. */
    fun recorded(question: String, problem: String?) =
        answered(question, recordedReply(problem), if (problem == null) Topic.Recorded else null)
    fun undone(question: String, problem: String?) = answered(question, undoneReply(problem), null)
    /** [cards]는 되돌린 카드다. 지금 기록이 어떤지까지 말한다. */
    fun undone(question: String, cards: List<Card>, problem: String?) = answered(question, takenBackReply(cards, problem), null)
    /** 확인을 기다리는 사이에 기록이 바뀌었다. 말하던 주제는 그대로 둔다. */
    fun expired(question: String, topic: Topic?) = answered(question, expiredReply, topic)

    /** 이어서 물을 만한 질문. [topic]은 답한 때가 아니라 지금의 주제다. 되돌리거나 거절해 주제가 없어지면 달라진다. */
    fun related(question: String, reply: Reply, topic: Topic?): List<String> = engine.related(question, reply, topic)

    /** 해지 카드가 떠 있는 사이 정기지출을 고쳤거나 결제일이 지났으면 지금 값으로 바꾼 것. 고른 결제처와 사이트는 그대로다. */
    fun renewed(offer: CancelOffer): CancelOffer = offer.renewed(engine.samples.orEmpty())

    private fun answered(question: String, reply: Reply, topic: Topic?, act: Act? = null): LedgerAnswer {
        val (screen, target) = when (val link = reply.link) {
            is AssistantLink.Guide -> AnswerScreen.GUIDE to link.serviceId
            is AssistantLink.Review -> AnswerScreen.RECORD to link.recordId
            is AssistantLink.Goal -> AnswerScreen.GOAL to link.goalId
            is AssistantLink.Suggestion -> AnswerScreen.IDEA to link.id
            is AssistantLink.CheckSchedule -> link.goalId?.let { ledger.nextCheck(it, day) }?.let { AnswerScreen.TASK to it.id }
                ?: (AnswerScreen.ADD_TASK to link.goalId)
            AssistantLink.Tasks -> ledger.pendingTasks(day).firstOrNull()?.let { AnswerScreen.TASK to it.id } ?: (null to null)
            AssistantLink.Records -> AnswerScreen.RECORDS to null
            AssistantLink.Services -> AnswerScreen.SERVICES to null
            AssistantLink.Monthly -> AnswerScreen.MONTH to null
            AssistantLink.AddExpense -> AnswerScreen.ADD_EXPENSE to null
            AssistantLink.Subscriptions -> AnswerScreen.SUBSCRIPTIONS to null
            AssistantLink.Fixed -> AnswerScreen.FIXED to null
            AssistantLink.BankPlans -> AnswerScreen.PLANS to null
            AssistantLink.Assets -> AnswerScreen.ASSETS to null
            AssistantLink.Goals -> AnswerScreen.GOALS to null
            null, AssistantLink.Compare, is AssistantLink.Detection -> null to null
        }
        return LedgerAnswer(reply, screen, target, reply.link?.label.takeIf { screen != null },
            engine.related(question, reply, topic), topic, act, (reply.link as? AssistantLink.Guide)?.channel)
    }

    companion object {
        const val MAX_LENGTH = IntentModel.MAX_LENGTH
    }
}
