package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.ReviewRequest
import io.github.xkg4real.leap.agent.proposalCard
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording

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

private val bundleCorrection = Regex("정정|방금|앞서")
private val nextReview = Regex("다음(?:예정일|납입일|이체일|출금일|입금일|회차)")
private val outsideBundle = Regex("취소|해지|삭제|지워|송금|이름변경|경우|라면|만원씩더|하지말고|점검없이|점검은빼|[0-9]+일|달러|유로|엔화|퍼센트")
private val correctionStart = Regex("^(아니야|아니|다시|정정)")
private val implicitAmount = Regex("(적금|일정)?(금액|납입액)?(만|을|은)?")
private val correctionEnd = Regex("(으로|로)?(바꿔|고쳐|정정해|해)?(줘|주세요)?")
private val bankCommand = Regex("(은행|계좌|자동이체|이체|결제|송금).{0,6}(실행|진행|보내|이체해|이체도해|대신해)")

/** 모델과 통신하지 않는 앱도 원문의 금액과 점검을 빠짐없이 대조한다. */
internal fun Assistant.ledgerReply(question: String, previous: Topic?, ledger: Ledger, today: LocalDate): ConversationReply {
    if (question.length > IntentModel.MAX_LENGTH || holdsSecret(question, previous)) return respond(question, previous)
    ledger.readOnlyReply(question)?.let { return it }
    val prior = (previous as? Topic.Talk)?.reviewCards.orEmpty()
    if (prior.isNotEmpty()) dictation.decide(question)?.let { return it }

    val key = IntentModel.compactQuery(question)
    val correction = prior.isNotEmpty() && "점검" in key && bundleCorrection.containsMatchIn(key)
    fun clarify() = ConversationReply(Reply("일정과 점검을 다시 확인해 주세요",
        "각 일정의 정확한 이름과 바꿀 금액, 다음에 점검할 일정을 말해 주세요. 기존 점검과 겹치거나 일부만 알아들으면 기록하지 않아요.",
        AssistantLink.BankPlans), null)
    val entries: List<Entry>
    val revising: Boolean
    if (correction || requestsPlanReview(question)) {
        // ‘일정마다’의 ‘마다’는 뒤에 따로 요청한 송금을 정기 일정으로 바꾸는 근거가 아니다.
        dictation.moneyMove(question, allowSchedule = false)?.let { return ConversationReply(it, null) }
        if (bankCommand.containsMatchIn(key)) return ConversationReply(
            Reply("이체는 은행 앱에서 직접 해 주세요", "LEAP의 기록은 바꾸지 않았어요. 금액과 다음 점검만 따로 요청해 주세요."), null)
        val figures = question.money().filter { it.sure }
        if (figures.isEmpty()) return respond(question, if (prior.isEmpty()) previous else null).takeIf { it.reply.cards.isEmpty() } ?: clarify()
        if (figures.any { it.currency != Currency.KRW } || outsideBundle.containsMatchIn(key) || '%' in question ||
            !correction && !nextReview.containsMatchIn(key)) return clarify()
        val request = ReviewRequest.read(question, ledger, prior, onDevice = true) ?: return clarify()
        entries = request.deviceEntries(today) ?: return clarify()
        if (correction && !sameTargets(prior, entries)) return clarify()
        revising = correction
    } else if (prior.isNotEmpty()) {
        // ‘아니 62만 원’은 바꿀 항목이 하나일 때만 그 항목을 정정한다.
        val figure = question.money().singleOrNull() ?: return if (correctionStart.containsMatchIn(key)) clarify() else respond(question, null)
        val prefix = IntentModel.compactQuery(question.substring(0, figure.range.first)).replaceFirst(correctionStart, "")
        val suffix = IntentModel.compactQuery(question.substring(figure.range.last + 1))
        val short = implicitAmount.matches(prefix)
        if (!short && !correctionStart.containsMatchIn(key)) return respond(question, null)
        if (!figure.sure || figure.currency != Currency.KRW || figure.amount <= 0L ||
            !correctionEnd.matches(suffix) || short && prior.size != 2) return clarify()
        val change = prior.map { it.entry }.filterIsInstance<Entry.Plan>().singleOrNull {
            val name = IntentModel.compactQuery(it.label)
            short || prefix in listOf(name, name + "은", name + "는", name + "만")
        } ?: return clarify()
        entries = prior.map { if (it.entry == change) change.copy(amount = figure.amount) else it.entry }
        revising = true
    } else {
        return distinguishBalance(question, respond(question, previous), ledger)
    }

    val cards = mutableListOf<Card>()
    var before = ledger
    try {
        // 원장을 통째로 바꾸기 전에 저장과 같은 검사를 한다. 점검에는 바로 앞에서 바뀐 금액이 보인다.
        for (i in entries.indices) {
            var serial = 0
            val after = ledger.recording(entries.take(i + 1), today.toEpochDay(), false) {
                var id: String
                do { id = "preview-" + serial++ } while (ledger.tasks.any { it.id == id })
                id
            }
            cards += proposalCard(entries[i], before, after, today) ?: return clarify()
            before = after
        }
    } catch (problem: LedgerProblem) {
        return ConversationReply(Reply("일정과 점검을 기록할 수 없어요", problem.message, AssistantLink.BankPlans), null)
    }
    val title = cards.size.toString() + "건을 이렇게 기록할까요?"
    val detail = "금액 변경과 다음 점검을 함께 기록해요. 실제 이체는 은행 앱에서 변경해 주세요."
    return ConversationReply(Reply(title, detail, cards = cards), Topic.Talk(emptyList(), null, reviewCards = cards),
        Act.REVISE.takeIf { revising })
}

private fun sameTargets(prior: List<Card>, entries: List<Entry>): Boolean {
    fun target(entry: Entry) = when (entry) {
        is Entry.Plan -> "plan" to entry.id
        is Entry.Charge -> "charge" to entry.id
        is Entry.Task -> "review" to entry.planId
        else -> null
    }
    return prior.size == entries.size && prior.map { target(it.entry) }.toSet() == entries.map(::target).toSet()
}
