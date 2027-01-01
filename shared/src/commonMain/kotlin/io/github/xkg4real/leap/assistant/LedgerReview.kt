package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.proposalCard
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording

private val changeThenReview = Regex(
    "(?:으로|로)?(?:올리고|내리고|바꾸고|변경하고|수정하고|바꿔주고)" +
        "다음(?:납입일|이체일|출금일)에?(?:확인할일|점검|확인)(?:도|을|를)?(?:챙겨|추가해|예약해|만들어)(?:줘|주세요)?",
)

private val changeAmount = Regex("(?:으로|로)?(?:바꿔|수정해|변경해|올려|내려)(?:줘|주세요)?")

/** ‘여행 적금’처럼 자산과 일정의 이름이 같으면 잔액과 납입액을 구별한 경우만 고친다. */
private fun Assistant.distinguishBalance(question: String, answer: ConversationReply, ledger: Ledger): ConversationReply {
    val entry = answer.reply.cards.singleOrNull()?.entry as? Entry.Asset ?: return answer
    val name = entry.before?.let(IntentModel::compactQuery) ?: return answer
    val plans = ledger.bankPlans.filter { IntentModel.compactQuery(it.label) == name }
    val key = IntentModel.compactQuery(question)
    if (plans.isEmpty() || name !in key || listOf("자산", "잔액", "모은돈", "잔고", "만기").any { it in key }) return answer
    val money = question.money().singleOrNull()?.takeIf { it.sure && it.currency == Currency.KRW }
    val plan = plans.singleOrNull()
    if (money != null && plan != null && changeAmount.matches(IntentModel.compactQuery(question.substring(money.range.last + 1)))) {
        val prefix = IntentModel.compactQuery(question.substring(0, money.range.first))
        if (prefix in listOf(name + "매달", name + "매월", name + "납입액을", name + "납입액", "매달" + name, "매월" + name)) {
            return dictation.present(listOf(Draft(Shelf.PLAN, plan.label, target = plan.id, bank = plan.kind, amount = money.amount)))
        }
    }
    return ConversationReply(Reply("같은 이름의 자산과 입출금 일정이 있어요",
        "지금 모은 돈은 ‘잔액’, 매달 넣을 돈은 ‘납입액’이라고 구분해서 다시 말해 주세요."), null)
}

/** 기기에서 두 요청을 모두 알아본 경우만 한 번에 확인받는다. 일정마다 점검은 하나만 둔다. */
internal fun Assistant.ledgerReply(question: String, previous: Topic?, ledger: Ledger, today: LocalDate): ConversationReply {
    if (question.length > IntentModel.MAX_LENGTH || holdsSecret(question, previous)) return respond(question, previous)
    fun clarify() = ConversationReply(Reply("일정과 점검을 다시 확인해 주세요",
        "일정 하나의 이름과 금액, 다음 점검을 함께 말해 주세요. 예를 들어 ‘여행 적금을 70만 원으로 바꾸고 다음 납입일에 점검도 예약해 줘’처럼요.",
        AssistantLink.BankPlans), null)

    val id: String
    val answer: ConversationReply
    if (requestsPlanReview(question)) {
        val figures = question.money()
        // ‘다음 점검 일정 예약해 줘’처럼 금액을 말하지 않은 경우에는 원래의 점검 화면을 연다.
        if (figures.isEmpty()) return respond(question, previous).takeIf { it.reply.cards.isEmpty() } ?: clarify()
        val money = figures.singleOrNull()?.takeIf { it.sure && it.currency == Currency.KRW } ?: return clarify()
        val tail = IntentModel.compactQuery(question.substring(money.range.last + 1))
        if (!changeThenReview.matches(tail)) return clarify()
        val name = IntentModel.compactQuery(question.substring(0, money.range.first))
        val plan = ledger.bankPlans.singleOrNull {
            val label = IntentModel.compactQuery(it.label)
            label.isNotEmpty() && name.startsWith(label) && name.removePrefix(label) in listOf("", "을", "를", "은", "는")
        } ?: return clarify()
        id = plan.id
        // 같은 이름으로 적은 자산 잔액도 있을 수 있다. 납입일을 지정한 요청은 찾은 일정에만 적용한다.
        answer = dictation.present(listOf(Draft(Shelf.PLAN, plan.label, target = id, bank = plan.kind, amount = money.amount)))
    } else {
        answer = respond(question, previous)
        id = (previous as? Topic.Talk)?.reviewPlanId ?: return distinguishBalance(question, answer, ledger)
        if (answer.act != Act.REVISE) return answer
    }

    val talk = answer.topic as? Topic.Talk ?: return clarify()
    val change = answer.reply.cards.singleOrNull()?.entry as? Entry.Plan ?: return clarify()
    if (change.id != id || change.amount == null || change.day != null) return clarify()
    val plan = ledger.bankPlans.singleOrNull { it.id == id } ?: return clarify()
    if (ledger.tasks.any { !it.done && it.ideaKey == plan.reviewKey }) return ConversationReply(
        Reply("이미 이 일정에 점검이 있어요", "금액도 바꾸지 않았어요. 기존 점검을 확인해 주세요.", AssistantLink.Tasks), null)

    val current = YearMonth.from(today)
    val month = if (plan.confirmed(current) || plan.on(current) < today.dayOfMonth) current.plusMonths(1) else current
    val due = month.atDay(plan.on(month)).toEpochDay()
    val review = Entry.Task(null, "입출금 일정 확인", due, false, basis = ledger, planId = id)
    // 저장과 같은 규칙으로 두 건을 미리 적용한다. 화면에는 적용 전후에 실제로 달라지는 값만 쓴다.
    val entries = listOf(change, review)
    val after = try {
        ledger.recording(entries, today.toEpochDay(), false) {
            generateSequence(1) { it + 1 }.map { "preview-$it" }.first { key -> ledger.tasks.none { it.id == key } }
        }
    } catch (problem: LedgerProblem) {
        return ConversationReply(Reply("일정과 점검을 기록할 수 없어요", problem.message, AssistantLink.BankPlans), null)
    }
    // 점검의 ‘확인할 일정’에도 바뀐 금액이 보여야 한다.
    val changed = after.copy(tasks = ledger.tasks)
    val cards = listOf(proposalCard(change, ledger, changed, today) ?: return clarify(),
        proposalCard(review, changed, after, today) ?: return clarify())
    return ConversationReply(Reply("2건을 이렇게 기록할까요?", "예정 금액과 다음 점검 한 번을 함께 기록해요. 실제 이체는 은행 앱에서 변경해 주세요.",
        cards = cards), talk.copy(reviewPlanId = id), answer.act)
}
