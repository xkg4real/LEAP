package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.cancelAnswer
import io.github.xkg4real.leap.cancel.cancelPicked
import io.github.xkg4real.leap.cancel.knownBiller
import io.github.xkg4real.leap.cancel.subject
import io.github.xkg4real.leap.followup.subscriptionServices

sealed class Topic(val label: String, vararg val suggestions: String) {
    data object Allocation : Topic("자금 계획", "어떻게 계산했어?", "적금 납입일 알려줘", "자금 계획 다시 보여줘")
    data object Budget : Topic("월급과 정기지출", "적금과 CMA까지 빼면?", "어떻게 계산했어?")
    data class Goal(val id: String) : Topic("목표", "다음 점검 예약해 줘", "어떻게 계산했어?", "얼마 남았어?")
    /** 해지하려는데 결제처를 아직 모른다. */
    data class Stopping(val id: String) : Topic(subscriptionServices.first { it.id == id }.name)
    /** 해지할지 묻는 카드가 단추를 기다린다. 비서의 답에 이 카드가 붙었을 때도 화면이 이 주제를 남긴다. */
    data class Ending(val offer: CancelOffer) : Topic(offer.name, *(if (offer.serviceId == null) emptyArray() else arrayOf("해지 방법은?")))
    /** 확인을 기다리거나 빠진 값을 되묻는 기록. */
    @ConsistentCopyVisibility
    data class Talk internal constructor(
        internal val drafts: List<Draft>, internal val slot: Slot?,
        /** 금액을 고쳐 말해도 한꺼번에 요청한 다음 회차 점검을 빠뜨리지 않는다. */
        internal val reviewCards: List<Card> = emptyList(),
    ) : Topic("기록")
    data object Recorded : Topic("기록", "되돌려줘", FIRST_QUESTION)
    /** 비서가 만든 제안이 확인을 기다린다. */
    data object Proposed : Topic("제안")
    /** 알아듣지 못해 되물었다. [times]번째라 같은 말로 다시 묻지 않는다. */
    @ConsistentCopyVisibility
    data class Lost internal constructor(internal val times: Int) : Topic("질문")
    data object Expenses : Topic("정기지출", "그중 구독료는?", "고정비는 얼마야?")
    data object Fees : Topic("구독료", "1년이면 얼마야?", "이번 달 구독료 얼마야?")
    data object Assets : Topic("자산", ASSET_CHANGE_QUESTION, MATURITY_QUESTION, ASSET_QUESTION)
    data class Service(val id: String) : Topic(
        subscriptionServices.first { it.id == id }.name, "해지하면 얼마나 아껴?", "결제일은 언제야?", "해지 방법은?",
    )
    data class Bill(val name: String) : Topic(name, "언제야?", "왜 올랐어?")
    data class Bank(val kind: BankTopic) : Topic(kind.title, "얼마야?", "언제야?")
    /** 상점, 계정 하나, 일정이나 자산처럼 위에 없는 대상. */
    @ConsistentCopyVisibility
    data class Looked internal constructor(internal val focus: Focus) : Topic(focus.about.title, *when (focus.about) {
        is About.Shop -> arrayOf(if (focus.last) "이번 달은?" else "지난달은?", TOP_QUESTION)
        is About.Next -> arrayOf("그다음은?", "이번 달 정기지출 얼마야?")
        is About.Charges -> arrayOf("언제 나가?", "1년이면 얼마야?")
        is About.Plans -> arrayOf("언제야?", "1년이면 얼마야?")
        is About.Held -> arrayOf(ASSET_QUESTION, MATURITY_QUESTION)
        About.Spent -> arrayOf(TOP_QUESTION, COMPARE_QUESTION)
    })
    /**
     * [topic]에 무엇을 물었는지([ask]), 어느 묶음에서 몇 번째를 골랐는지([among], [nth], [low]), 앞에서 차례로 말한 항목([with])을 더해 기억한다.
     * "헬스장은?"은 앞에서 물은 것을, "제일 싼 건?"은 그 묶음을, "둘이 합쳐서"는 차례로 말한 항목을 잇는다. 화면에서는 [topic]과 같다.
     */
    @ConsistentCopyVisibility
    data class Kept internal constructor(val topic: Topic, internal val ask: Ask, internal val among: About.Charges? = null, internal val with: List<About> = emptyList(), internal val nth: Int = 1, internal val low: Boolean = false, internal val sum: Boolean = false) :
        Topic(topic.label, *topic.suggestions)
}

private val prefix = Regex("^(?:(?:아|어|음|오|흠|엥|아니)(?=그럼|그러면|그런데|근데))?(그럼|그러면|그런데|근데|그중에서|그중)?(그거|그것|그건|이거|이건|그서비스|그구독)?[은는의]?")
private val amount = Regex("(월|매달|한달|이번달)?((금액|비용|요금|납입액|예정액)[은는이가]?)?얼마(야|죠|지|예요|인가요)?")
private val whenDue = Regex("((다음)?(결제일|결제|납입일|날짜|일정)[은는이]?)?(언제(야|지|예요|인가요)?|며칠(이야|이지)?)")
private val how = Regex("왜|왜그래|계산(식|근거|방법)[은는을]?(알려줘|보여줘)?|어떻게계산(해|했어|했지|했나요|한거야|된거야)")
private val checkRequest = Regex("(다음)?(목표)?점검(일정)?(을)?(예약|추가)(해줘|해줄래|해주세요)?")
private val assetChange = Regex("(지난달보다|지난달대비)?(얼마나)?(늘었어|줄었어|변했어)")
private val annual = Regex("(1년|일년|연간|12개월)(이면|에|은|는|동안)?(얼마(야|지|예요|인가요)?)?")
internal val namedCharge = Regex("(이번달)?(구독료|요금|결제금액)?[은는이가]?얼마(야|지|죠|인가요|예요)?")

// "disney" and "wow" are storage IDs, not names the classifier knows. Ask with a name a person would use.
private fun spokenName(id: String) = IntentModel.serviceAliases.getValue(id).first()

// An omitted subject may stand for one catalog item, but never for every service or account.
// Match the entire follow-up before substituting a fixed, read-only question. In particular,
// additional verbs, dates and unknown merchant names fall through to the regular safety checks.
private fun resolve(text: String, previous: Topic?): String? {
    val rest = text.replaceFirst(prefix, "")
    val service = IntentModel.serviceAliases.entries.firstOrNull { (_, aliases) ->
        aliases.any { alias -> rest.startsWith(alias) && namedCharge.matches(rest.removePrefix(alias)) }
    }
    if (service != null) return "${spokenName(service.key)} 구독료 얼마야?"
    if (previous == null) return null
    return when (previous) {
        Topic.Allocation -> when {
            how.matches(rest) || amount.matches(rest) || rest in setOf("얼마남아", "얼마남았어", "생활비도포함돼", "자금계획다시보여줘") -> PLAN_QUESTION
            rest in setOf("적금은", "적금은얼마야") -> "적금 납입액 얼마야?"
            rest in setOf("cma는", "cma는얼마야") -> "CMA 이체 얼마야?"
            else -> null
        }
        Topic.Budget -> when {
            rest in setOf("적금과cma까지빼면", "적금이랑cma도빼면") -> PLAN_QUESTION
            how.matches(rest) || amount.matches(rest) || rest == "얼마남아" -> PAY_QUESTION
            else -> null
        }
        is Topic.Goal -> when {
            how.matches(rest) -> "목표는 어떻게 계산해?"
            amount.matches(rest) || rest in setOf("얼마남았어", "얼마나남았어", "얼마남아", "진행률은") -> "목표 진행 상황 보여줘"
            else -> null
        }
        Topic.Expenses -> when {
            rest in setOf("구독료는", "구독료는얼마야", "구독은", "구독비는") -> "이번 달 구독료 얼마야?"
            rest in setOf("고정비는", "고정비는얼마야") -> "이번 달 고정비 얼마야?"
            whenDue.matches(rest) -> "다음 결제는 언제야?"
            amount.matches(rest) || how.matches(rest) -> "이번 달 정기지출 얼마야?"
            else -> null
        }
        Topic.Fees -> when {
            annual.matches(rest) -> YEAR_QUESTION
            amount.matches(rest) -> "이번 달 구독료 얼마야?"
            else -> null
        }
        Topic.Assets -> when {
            assetChange.matches(rest) -> ASSET_CHANGE_QUESTION
            rest in setOf("만기는", "만기일은") -> MATURITY_QUESTION
            rest in setOf("대출은", "예금은", "투자는", "적금은", "cma는", "현금은") -> "${rest.dropLast(1)} 잔액 얼마야?"
            amount.matches(rest) || rest in setOf("전부얼마야", "다합치면", "다합치면얼마야", "대출빼면") -> ASSET_QUESTION
            else -> null
        }
        is Topic.Stopping, is Topic.Ending, is Topic.Talk, is Topic.Looked, is Topic.Lost, is Topic.Kept, Topic.Recorded, Topic.Proposed -> null
        is Topic.Bank -> when {
            amount.matches(rest) || whenDue.matches(rest) || rest in setOf("납입일은", "일정은", "금액은") -> previous.kind.prompt
            else -> null
        }
        is Topic.Bill -> when {
            whenDue.matches(rest) || rest == "납부일은" -> "${previous.name} 다음 결제일은 언제야?"
            amount.matches(rest) || rest in setOf("왜", "왜올랐어", "왜늘었어") -> "${previous.name} 얼마야?"
            else -> null
        }
        is Topic.Service -> {
            val id = spokenName(previous.id)
            when {
                amount.matches(rest) || rest in setOf("월요금은", "한달이면") -> "$id 구독료 얼마야?"
                whenDue.matches(rest) || rest == "결제일은" -> "$id 다음 결제일은 언제야?"
                annual.matches(rest) -> "$id $YEAR_QUESTION"
                rest in setOf("해지방법은", "어떻게해지해", "해지방법알려줘", "해지하려면") -> "$id 해지 방법 알려줘"
                rest in setOf("해지하면", "해지하면얼마아껴", "해지하면얼마나아껴", "해지하면1년에얼마아껴", "끊으면얼마아껴") ->
                    "$id 해지하면 1년에 얼마 아껴?"
                rest in setOf("중복이야", "중복결제있어") -> "$id 중복 결제 있어?"
                else -> null
            }
        }
    }
}

/** Derive a topic only after the engine accepted the question. */
private fun subject(resolved: String, reply: Reply): Topic? {
    val link = reply.link ?: return null
    if (reply.plan != null) return Topic.Allocation
    if (link == AssistantLink.Assets) return Topic.Assets
    if (link == AssistantLink.BankPlans) {
        return BankTopic.entries.firstOrNull { it.matches(resolved) }?.let { Topic.Bank(it) }
    }
    if (payQuestion.matches(resolved) && link == AssistantLink.Monthly) return Topic.Budget
    val service = IntentModel.serviceAliases.filterValues { names -> names.any { it in resolved } }.keys.singleOrNull()
    if (service != null) return Topic.Service(service)
    fixedBills.keys.singleOrNull { it in resolved }?.let { return Topic.Bill(it) }
    if (link == AssistantLink.Monthly && "정기지출" in resolved && IntentModel.predict(resolved) == QuestionIntent.TOTAL) {
        return Topic.Expenses
    }
    return Topic.Fees.takeIf { link == AssistantLink.Subscriptions && resolved.includes("구독료", "구독비") }
}

data class ConversationReply(val reply: Reply, val topic: Topic?, val act: Act? = null)

private val undoRequest = Regex("(방금)?(기록|저장)?(한거|거)?(되돌려|되돌리기|취소|원래대로|실행취소|지워|삭제|잘못기록했어|잘못했어)(해|줘|해줘|주세요|해주세요|돌려줘)?")

/** 대화에 쓰면 안 되는 번호가 들어 있는지. 금액을 되물은 뒤에는 숫자만 적은 답도 받는다. */
fun holdsSecret(asked: String, topic: Topic?) = mayHoldSecret(asked, (topic as? Topic.Talk)?.slot == Slot.AMOUNT)

fun Assistant.respond(asked: String, previous: Topic?, reading: Boolean = false): ConversationReply {
    val kept = previous as? Topic.Kept
    val calm = asked.replaceFirst(exclaimed, "")
    // "아이고 이번 달도 거지네"처럼 감탄사까지 읽어야 뜻이 서는 말은 온 문장으로 다시 읽는다.
    val reply = replied(calm, kept?.topic ?: previous, kept, reading).let { if (calm != asked && !it.reply.understood) replied(asked, kept?.topic ?: previous, kept, reading) else it }
    return if (reading) reply else reply.copy(topic = kept(asked, previous, reply.topic))
}

/** 문장 앞의 감탄사. 갈래가 정해져 있어 모두 적는다. 이름이나 묻는 말로 읽지 않는다. */
private val exclaimed = Regex("^\\s*(워매|오메|옴마|어머나?|어머머|아이고|아이구|아이코|에고|에구|에휴|어휴|하이고|세상에|맙소사|우와|어우|아우|어이구|허걱|헐|헉|아놔|젠장|아차|아참|참나|거참)[.,!~ㅋㅎㅠㅜ]*\\s+(?=\\S)")

/** [topic]에 무엇을 물었는지와 앞에서 말한 항목을 더한다. 기억할 것이 없으면 [topic] 그대로다. */
private fun Assistant.kept(asked: String, previous: Topic?, topic: Topic?): Topic? {
    val fresh = topic as? Topic.Kept
    val plain = fresh?.topic ?: topic
    if (fresh?.sum == true) return topic
    // "고정비 얼마야", "구독은?" 다음의 "다 합치면"이나 두 가게를 차례로 물은 뒤의 "둘이 합치면"도 앞에서 말한 것을 더한다.
    paired(asked, previous, plain)?.let { return it }
    if (plain !is Topic.Service && plain !is Topic.Bill && plain !is Topic.Looked) return topic
    val on = focus(plain)?.about as? About.Charges ?: return topic
    val old = previous as? Topic.Kept
    val before = focus(previous)?.about as? About.Charges
    // 앞에서 말한 항목은 하나씩 따로 말했을 때만 잇는다. 합친 답이나 묶음을 물은 뒤에는 새로 센다.
    val with = if (before == null || before.group || on.group || on.ids.size > 1 && charges(on.ids).map { it.service }.distinct().size > 1) emptyList()
        else (old?.with.orEmpty().filterIsInstance<About.Charges>().filterNot { it.group } + before).filter { item -> item.ids.none { it in on.ids } }.takeLast(4)
    val ask = fresh?.ask ?: asksOnly(asked) ?: old?.ask?.takeIf { before != null && IntentModel.compactQuery(asked).length <= 14 } ?: Ask.AMOUNT
    val among = fresh?.among ?: old?.among?.takeIf { on.ids.all { id -> id in it.ids } && !on.group }
    if (on.group || plain is Topic.Looked && with.isEmpty() && among == null || with.isEmpty() && among == null && ask == Ask.AMOUNT) return topic
    return Topic.Kept(plain, ask, among, with, fresh?.nth ?: old?.nth?.takeIf { among != null } ?: 1, fresh?.low ?: (among != null && old?.low == true))
}

private fun Assistant.paired(asked: String, previous: Topic?, topic: Topic?): Topic? {
    val here = focus(topic) ?: return null
    val on = here.about
    val old = focus(previous) ?: return null
    val before = old.about
    val shops = on is About.Shop && before is About.Shop && here.last == old.last
    // 구독과 고정비처럼 묶음이 끼어 있어도 겹치는 항목이 없으면 더할 수 있다.
    val bills = on is About.Charges && before is About.Charges && (on.group || before.group) && on.title != before.title
    if (!shops && !bills) return null
    val with = ((previous as? Topic.Kept)?.with.orEmpty() + before).filter { it.title != on.title && (if (on is About.Charges) it is About.Charges && it.ids.none { id -> id in on.ids } else it is About.Shop) }.distinctBy { it.title }.takeLast(4)
    if (with.isEmpty()) return null
    return Topic.Kept(topic!!, asksOnly(asked) ?: here.ask, with = with)
}

private fun Assistant.replied(typed: String, previous: Topic?, kept: Topic.Kept?, reading: Boolean): ConversationReply {
    val asked = asksHowMuch(typed)
    val talk = previous as? Topic.Talk
    if (asked.length > IntentModel.MAX_LENGTH || holdsSecret(asked, previous)) {
        return ConversationReply(answer(asked), null)
    }
    // 제안에 한 "응"과 "아니"는 기기가 처리한다. 그 밖의 말은 앞에 아무 말도 없었을 때처럼 읽는다.
    if (previous == Topic.Proposed) return dictation.decide(asked) ?: replied(typed, null, null, reading)
    if (previous is Topic.Ending) return cancelAnswer(asked, previous) ?: knownBiller(replied(typed, subject(previous), null, reading), previous.offer, asked)
    if (talk != null) dictation.resume(asked, talk)?.let { return it }
    val question = everyday(asked)
    val text = IntentModel.compactQuery(question)
    if (previous == Topic.Recorded && undoRequest.matches(text)) return ConversationReply(Reply("되돌릴게요", ""), null, Act.UNDO)
    // A scheduling request can only open a review screen. Never infer dates from arbitrary text.
    if (checkRequest.matches(text.replaceFirst(prefix, ""))) {
        val goal = goals.find { it.id == (previous as? Topic.Goal)?.id } ?: goals.singleOrNull().takeIf { "목표" in text }
        return if (goal != null) ConversationReply(Reply("이 목표의 점검 일정을 확인하세요",
            "${goal.title}의 기존 예약이 있으면 먼저 보여 드려요. 새 일정은 날짜와 반복 여부를 확인하고 저장하세요.",
            AssistantLink.CheckSchedule(goal.id)), Topic.Goal(goal.id))
        else ConversationReply(Reply("점검할 날짜를 직접 정해 주세요",
            "일정을 저장하기 전에는 예약되지 않아요. 목표와 연결하려면 해당 목표의 진행 내역에서 예약하세요.",
            AssistantLink.CheckSchedule()), null)
    }
    // 기록은 적은 그대로만 읽는다. 오타를 고쳐야 묻는 말이 되는 문장도 기록으로 읽지 않는다.
    val said = if (reading) asked else fullNames(repaired(daysInDigits(monthsInDigits(respaced(asked)))))
    if (previous !is Topic.Stopping && (said == asked || asked.money().isNotEmpty() || asking.containsMatchIn(asked) || !asking.containsMatchIn(said)))
        dictation.hear(asked, (previous as? Topic.Service)?.label ?: (previous as? Topic.Bill)?.name)?.let { return it }
    val plain = understand(said, kept ?: previous, reading)
    val reply = (if (reading) plain.answer else meant(asked, said, previous, plain)).let { if (reading || it.reply.understood) it else oneByOne(asked, previous) ?: it }
    // 결제 알림을 읽지 않는 앱에서는 결제한 돈을 이어서 묻게 하지 않는다.
    return if (access == DetectionAccess.NONE && (reply.topic as? Topic.Looked)?.focus?.about == About.Spent) reply.copy(topic = null) else reply
}

/** "두 개 합치면 얼마야? 면접 준비하려고 결제한 건데"처럼 사정을 덧붙인 말. 문장마다 읽어 답이 하나만 나오면 그것으로 답한다. 기록은 만들지 않는다. */
private fun Assistant.oneByOne(asked: String, previous: Topic?): ConversationReply? {
    val parts = asked.split(Regex("(?<=[?!.\n])\\s+|\n+")).map { it.trim() }.filter { it.count { char -> char.isLetterOrDigit() } >= 3 }
    if (parts.size !in 2..4) return null
    // "내년에 결혼해. 얼마 모아야 돼?"의 앞말처럼 답할 수 없는 때를 말했으면 뒤만 떼어 답하지 않는다.
    if (parts.any { timeOf(plainly(it)) == null }) return null
    return parts.filter { asking.containsMatchIn(it) || it.endsWith("?") }.map { replied(it, previous, null, reading = false) }
        .filter { it.reply.understood && it.reply.cards.isEmpty() && it.topic !is Topic.Talk }.singleOrNull()
}

private val upcoming = Regex("^(그럼|근데)?(다음|담)(카드)?결제")
private val asking = Regex("얼마|언제|며칠|몇\\s*(개|건|번|가지)|알려|보여|비교|목록")

/** 답을 정한 규칙. 이름과 물은 것을 모두 알아들은 규칙과 어림잡은 규칙을 가린다. */
internal enum class Step(
    /** 모델이 다르게 읽었을 때 모델을 따르는 데 필요한 확률. 답이 갈린 문장을 작성자를 뺀 모델로 세어 골랐다. null이면 늘 규칙을 따른다. */
    val yields: Double?,
) {
    GREET(null), AGAIN(null),
    /** "그럼 얼마야?"처럼 앞에서 말한 것을 정해진 말로 이어 물었다. */
    FOLLOW(null),
    /** 기간, 견주기, 순위처럼 셈이 하나로 정해지는 말. 모델에는 이 뜻이 없다. */
    PRECISE(null),
    COUNT(FIRM), GOAL(FIRM), EXACT(FIRM), TALK(FIRM), OTHERS(SURE),
    LOOK(HALF), CANCEL(HALF), ADVICE(HALF), PERIOD(HALF), CLOSE(HALF), OFF(HALF),
    /** 모르는 낱말을 이름으로 의심했거나 어림잡았거나 못 알아들은 말. */
    UNCOUNTED(MAYBE), UNGUIDED(MAYBE), MISSING(MAYBE), REREAD(MAYBE), LOOSE(MAYBE), COMPARE(MAYBE), GUESS(MAYBE), LOST(MAYBE);
}
private const val FIRM = 0.8
private const val HALF = 0.5
/** 이보다 높으면 무엇으로 읽었는지 따로 말하지 않는다. */
private const val SURE = 0.7
/** 이보다 낮으면 답하지 않고 그럴듯한 뜻을 고르게 한다. */
private const val MAYBE = 0.4
private const val ALIKE = 0.55
private const val CLEAR = 0.9
internal class Answered(val answer: ConversationReply, val step: Step)

/** 묻는 말에 규칙으로 답한다. [asked]는 오타를 바로잡은 말이라 여기서는 기록을 만들지 않는다. */
internal fun Assistant.understand(asked: String, last: Topic?, reading: Boolean): Answered {
    val kept = last as? Topic.Kept
    val before = kept?.topic ?: last
    val question = everyday(asked)
    val text = IntentModel.compactQuery(question)
    fun ConversationReply.by(step: Step) = Answered(this, step)
    // "다음 결제 언제야"는 그 자체로 온전한 질문이다. 한 항목을 말하던 중일 때만 이어서 읽는다.
    val previous = before.takeUnless { upcoming.containsMatchIn(text) && (focus(it)?.about as? About.Charges)?.let { about -> charges(about.ids).map { item -> item.service to item.name }.distinct().size } != 1 }
    if (!reading) {
        greeted(text)?.let { return it.by(Step.GREET) }
        precise(asked, if (previous == null) null else last)?.let { return (cancelPicked(asked, it.topic) ?: it).by(Step.PRECISE) }
        counted(asked, previous)?.let { return it.by(if (countsDue(asked) || without.containsMatchIn(plainly(asked))) Step.PRECISE else if (!it.reply.understood) Step.UNCOUNTED else Step.COUNT) }
    }
    // 해지해 달라는 말은 규칙이 또렷하게 읽은 것만 카드가 되므로 모델이 다르게 읽어도 바꾸지 않는다.
    cancelReply(asked, previous)?.let { return it.by(if (it.guessedStop) Step.UNGUIDED else if (it.reply.cancel != null) Step.PRECISE else Step.CANCEL) }
    val continued = previous?.let { resolve(text, it) }
    goalReply(continued?.takeIf { previous is Topic.Goal } ?: asked, previous)?.let { return it.by(if (continued != null) Step.FOLLOW else Step.GOAL) }
    adviceReply(asked)?.let { return it.by(Step.ADVICE) }
    // 재청구 안내는 금액을 쓰지 않는다. 금액이 섞여 있어도 같은 안내를 한다.
    val claim = question.lowercase().let { said -> said.blank(said.money().map { it.range }) }.takeIf { it != question.lowercase() && "해지" in it && Regex("또|다시|재청구").containsMatchIn(it) }
    val resolved = continued ?: resolve(text, null) ?: checked(asked) ?: claim ?: renamed(text) ?: names.charge(text)?.let { "${it.name} ${if (it.fixed) "고정비" else "구독료"} 얼마야?" }
        ?: question
    val known = resolved != question || exact(question)?.understood == true
    // 물은 말을 고쳐 읽지 않았고 정해진 형식에도 맞지 않으면 대상과 물은 것을 나눠 읽는다.
    if (!reading && resolved == question && (!known || picksOne(asked))) {
        othersReply(asked)?.let { return it.by(Step.OTHERS) }
        look(asked, if (previous == null) null else last)?.let { return it.unlessSame(asked).by(if (visits(asked)) Step.PRECISE else Step.LOOK) }
        offPeriod(asked)?.let { return it.by(Step.PERIOD) }
    }
    val reply = answer(resolved)
    val next = subject(IntentModel.compactQuery(resolved), reply) ?: trace(asked, reply)
    val plan = reply.plan
    if (plan != null && how.matches(text.replaceFirst(prefix, ""))) {
        val calculation = buildList {
            add("월급 ${won(plan.salary)}")
            add("정기지출 ${won(plan.expenses)}")
            plan.savings?.let { add("적금 ${won(it)}") }
            plan.cma?.let { add("CMA ${won(it)}") }
        }.joinToString(" − ")
        return ConversationReply(Reply("자금 계획 계산 근거",
            "$calculation = ${won(plan.unallocated)}\n${reply.detail}"), next).by(if (continued != null) Step.FOLLOW else Step.EXACT)
    }
    return if (reading || reply.understood && reply.title != WRONG_PERIOD) ConversationReply(reply, next).by(if (continued != null) Step.FOLLOW else if (known) Step.EXACT else Step.CLOSE) else lost(asked, previous, reply)
}

/** 정해진 말에도 대상에도 맞지 않은 말. 막을 까닭부터 보고, 없으면 느슨하게 읽고, 그래도 모르면 아는 만큼 말하고 되묻는다. */
private fun Assistant.lost(asked: String, previous: Topic?, plain: Reply): Answered {
    smallTalk(asked)?.let { return Answered(it, Step.TALK) }
    if (previous is Topic.Talk) dictation.again(previous)?.let { return Answered(it, Step.AGAIN) }
    offTopic(asked)?.let { return Answered(it, Step.OFF) }
    missing(asked)?.let { return Answered(unrecorded(it), Step.MISSING) }
    reread(asked)?.let { read ->
        val result = respond(read.question, null, reading = true)
        if (result.reply.understood) return Answered(result.copy(reply = result.reply.copy(readAs = read.question.takeIf { IntentModel.compactQuery(it) != IntentModel.compactQuery(everyday(asked)) })), Step.REREAD)
    }
    looseReply(asked)?.let { return Answered(it, Step.LOOSE) }
    // 무엇을 비교할지 묻는 안내는 비교 화면으로 이어진다.
    if (plain.link == AssistantLink.Compare) return Answered(ConversationReply(plain, null), Step.COMPARE)
    return Answered(guess(asked) ?: if (plain.understood) ConversationReply(plain, null) else askAgain(asked, previous), if (plain.understood) Step.GUESS else Step.LOST)
}

/** 규칙과 모델이 다르게 읽었을 때 답을 고른다. 확실한 규칙은 모델이 아주 자신 있을 때만 바꾸고, 규칙이 모르거나 어림잡은 말은 모델이 읽은 뜻으로 답한다. */
private fun Assistant.meant(asked: String, said: String, previous: Topic?, plain: Answered): ConversationReply {
    val need = plain.step.yields ?: return plain.answer
    // 오타를 고친 말과 적은 그대로 가운데 모델이 더 자신 있는 쪽을 읽는다.
    val read = setOf(asked, said).map { if (previous == null) alone(it) else meanings(it) }.maxBy { it.firstOrNull()?.sure ?: 0.0 }
    val weak = need == MAYBE
    // 무엇을 물었는지는 갈려도 같은 기록을 보는 뜻이 대부분이면 그 기록으로 답한다.
    val top = (read.firstOrNull() ?: return plain.answer).let { first ->
        val plainly = if (weak && first.sure < SURE) certain(said) else null
        if (plainly != null) Guessed(plainly, SURE)
        else if (weak && first.sure < MAYBE && first.sense.family >= 0 && read.filter { it.sense.family == first.sense.family }.sumOf { it.sure } >= ALIKE) Guessed(first.sense, MAYBE) else first
    }
    val sense = top.sense.mended(said).let { if (it == Sense.THEN_LAST && previous == null && thisMonth.containsMatchIn(said) && !Regex("지난|저번|전달").containsMatchIn(said)) Sense.SPENT_AMOUNT else it }.let { if (it == Sense.NEXT_DUE && subject(plainly(said), null).let { on -> on == null || on.any { about -> about is About.Charges && !about.group } }) Sense.ITEM_DATE else it }
    val known = plain.answer.reply.understood
    if (sense == Sense.OUT && better(said) && plain.step in setOf(Step.LOOK, Step.EXACT, Step.CLOSE)) return tell(Sense.OUT, said, previous)?.answer ?: plain.answer
    if (previous == null || !sense.after) payShare(said)?.let { return it }
    strange(plain, sense, top.sense, top.sure, said, previous)?.let { return it }
    if (plain.step == Step.EXACT && top.sure >= SURE) foreign(sense, said, previous)?.let { return it.answer }
    if (known && plain.step != Step.UNGUIDED && settled(plain, sense, top.sure, said, previous)) return plain.answer
    // 기록하지 않는 답은 되묻는 것과 같아서 더 자신 있을 때만 쓴다.
    val floor = when {
        sense == Sense.RECORD -> 0.9
        sense == Sense.CHAT && plain.step == Step.LOST -> MAYBE
        sense.idle -> SURE
        else -> need
    }
    // 앞 대화가 없는데 "그중에 뭐가 제일 커"라고 했다. 아무 묶음이나 골라 답하지 않고 무엇에 대한 말인지 되묻는다.
    val unanchored = sense.after && previous == null && plain.step == Step.LOOK
    if (top.sure >= maxOf(need, floor) && !(sense == Sense.CHAT && !spoken(asked))) {
        if (!unanchored && keeps(plain, sense, said, previous) || top.sure < FIRM && plain.step == Step.LOOK && spelled(said, plain.answer.reply.title, sense)) return if (plain.step == Step.UNGUIDED) plain.answer.guiding(said) else plain.answer
        // "지갑 사정이 궁금해"처럼 잡담인지 묻는 말인지 갈리면 적어 둔 것을 한눈에 보여 준다.
        if (sense == Sense.CHAT && top.sure < SURE && Regex("돈|지갑|살림|통장|형편").containsMatchIn(said) && !tired.containsMatchIn(said)) return adviceReply(status = true)
        // 규칙이 이미 답했으면 되묻는 답으로 바꾸지 않는다.
        tell(sense, said, previous)?.takeIf { weak || sense.idle || it.answer.reply.understood || !known || unanchored }?.let { return it.shown(top.sure) }
    }
    if (!weak || known && plain.step !in setOf(Step.MISSING, Step.UNGUIDED, Step.COMPARE) || plain.step == Step.GUESS) return plain.answer
    val close = read.asSequence().filter { it.sure >= 0.05 && !it.sense.idle }.take(4).mapNotNull { tell(it.sense, said, previous)?.question }.filter { offers(it) }.distinct().take(3).toList()
    return if (close.isEmpty() && plain.step != Step.LOST) plain.answer else askAgain(said, previous, close)
}

/** 기록에 없는 이름을 물었을 때의 답. 이름인지 확인한 낱말만 되풀이하고, 이름 같지만 확실하지 않으면 전체 금액 대신 그것만의 기록이 없다고 말한다. */
private fun Assistant.strange(plain: Answered, sense: Sense, first: Sense, sure: Double, said: String, previous: Topic?): ConversationReply? {
    if (plain.step !in setOf(Step.MISSING, Step.COMPARE, Step.LOST) || previous != null && sense.after) return null
    val word = suspect(said) ?: return null
    // "와이프가 아껴 썼다는데"의 와이프는 돈을 쓴 사람이다.
    if (Regex("^$PEOPLE$").matches(word) && Regex(Regex.escape(word) + "(이|가)\\s").containsMatchIn(said)) return null
    // "통신비 지원금 얼마야"의 지원금은 통신비가 아니다.
    if (plain.step == Step.MISSING && sense == Sense.ITEM_AMOUNT && !feeWord.containsMatchIn(word) && subject(plainly(said), null).orEmpty().any { it is About.Charges && !it.group } &&
        Regex("[가-힣a-z+] " + Regex.escape(word) + "\\s*(요금|금액|값)?\\s*얼마").containsMatchIn(plainly(said))) return plain.answer
    // "수도 줄이는 방법"에 다른 항목의 금액을 보여 주지 않는다.
    if (sense == Sense.SAVE_HOW) return if (nounLike(word) && Regex(Regex.escape(word) + "(을|를|비|값|요금)?\\s*(좀|더|덜)?\\s*(줄이는|줄일|아끼는|아낄|절약하는|절약)\\s*(방)?법").containsMatchIn(plainly(said))) unsorted() else null
    // "월세 매달 나가는 거 다 더하면"은 월세를 묻는 말이다. 적어 두지 않았으면 전체 금액으로 바꿔 답하지 않는다.
    if (plain.step == Step.MISSING && nounLike(word) && leading.find(said)?.groupValues?.get(1) == word) return plain.answer
    val name = unknown(said)
    val broad = sense.screen == Screen.SPENT && sense != Sense.SPENT_LIST || first == Sense.SPENT_AMOUNT || sense == Sense.SPENT_CHANGE || sense == Sense.THEN_AMOUNT
    if (plain.step == Step.COMPARE) return if (!broad && sense != Sense.ITEM_CHANGE || word.length > 1 && !nounLike(word)) null
        else plain.answer.copy(reply = plain.answer.reply.let { it.copy(detail = (if (name == null) "" else "‘$name’ 기록을 찾지 못했어요. ") + it.detail) })
    return when {
        name == null -> if (broad && nounLike(word)) unsorted() else null
        // 이름 하나의 금액이나 날짜를 물었다.
        sense == Sense.NEXT_DUE -> unrecorded(Missing(name, false))
        sense.one -> tell(sense, said, previous)?.answer ?: plain.answer
        sure < SURE && payeeCategory(name) != PayeeCategory.OTHER && Regex("썼|썻|쓴|긁|냈").containsMatchIn(said) -> tell(Sense.SHOP_AMOUNT, said, previous)?.answer ?: plain.answer
        broad && nounLike(name) || sense.screen == Screen.SPENT && payeeCategory(name) != PayeeCategory.OTHER || sure < SURE ||
            sense == Sense.SUBS_AMOUNT && Regex(Regex.escape(name) + "\\s*(구독|요금)").containsMatchIn(said) -> if (plain.step == Step.MISSING) plain.answer.naming(name) else unrecorded(Missing(name, false))
        else -> null
    }
}

private val leading = Regex("^\\s*([가-힣a-zA-Z0-9]{2,})(?:은|는)?\\s+(?:매달|매월|다달이|달마다|한\\s*달에|자동으로)\\s")
private val feeWord = Regex("회비|료$|비$|요금|금액|유료|무료|이용권|구독권|멤버십|결제")

/** 앞 대화가 없는데 스스로 대상을 말한 문장은 이어 묻는 말이 아니다. */
private fun Assistant.alone(said: String): List<Guessed> = meanings(said).let { all ->
    val rest = all.filterNot { it.sense.after }
    val share = rest.sumOf { it.sure }
    val about = subject(plainly(said), null).orEmpty()
    if (all.firstOrNull()?.sense?.after != true || share <= 0 || if (about.isEmpty()) !itself.containsMatchIn(said) else about.any { it is About.Charges && !it.group }) all else rest.map { Guessed(it.sense, it.sure / share) }
}
private val itself = Regex("결제|지출|소비|구독|OTT|ott|카드|요금제|고정|정기|만기|월급|목표|대출|자산|적금|예금")

private fun Told.shown(sure: Double) = if (sure >= SURE || question.isEmpty() || !answer.reply.understood) answer.unread() else answer.copy(reply = answer.reply.copy(readAs = question))

/** "어도비 위약금 안 물고"에서 이름만 남긴다. */
private fun ConversationReply.guiding(said: String): ConversationReply {
    val name = reply.title.removeSuffix(NO_GUIDE)
    return if (name.count { it == ' ' } < 2) this else copy(reply = reply.copy(title = (calledIn(said, name) ?: name) + NO_GUIDE))
}

/** "‘하이패스 충전한 합쳐서’"처럼 길게 집은 말에서 이름만 남긴다. */
private fun ConversationReply.naming(name: String): ConversationReply {
    val said = Regex("^‘(.+?)’").find(reply.title)?.groupValues?.get(1)?.takeIf { it.count { char -> char == ' ' } > 1 } ?: return this
    return copy(reply = reply.copy(title = reply.title.replace(said, name), detail = reply.detail.replace(said, name)))
}

/** 내 것을 말했는지. "우리 아빠"나 "내 친구"는 아니다. */
private val ours = Regex("(?<![가-힣])(내|나|난|나는|내가|저|저는|제|제가|우리|우린)(?![가-힣])(?!\\s*(\\S+\\s+)?$PEOPLE)|등록|적어|적은|기록")

/** 규칙이 이미 모델이 읽은 것에 답했거나, 모델의 뜻만으로는 나타낼 수 없는 것까지 읽어 답했는지. */
private fun Assistant.settled(plain: Answered, sense: Sense, sure: Double, said: String, previous: Topic?): Boolean {
    val answer = plain.answer
    val title = answer.reply.title
    if (answer.tells(sense) || "체험" in said && "체험" in title || previous is Topic.Stopping && plain.step == Step.CANCEL ||
        answer.reply.link == AssistantLink.Assets && (sense == Sense.SPENT_CHANGE || sense == Sense.ITEM_CHANGE)) return true
    // "이번 달 구독료 올랐어?"는 지난달과 견줘 달라고 하지 않았다. 요금 인상을 감지한 내역에서 답한다.
    if (sense == Sense.ITEM_CHANGE && answer.reply.link == AssistantLink.Insights && Regex("이번\\s*달").containsMatchIn(said) && "올랐" in said && !Regex("지난|저번|전달|전월").containsMatchIn(said)) return true
    // "대출"처럼 직접 적은 항목의 이름을 말했고 그 항목으로 답했다.
    if (plain.step == Step.GOAL && goals.any { it.title in said } || title == access.settingsPrompt()?.title && sense in afterPaying) return true
    if (sense in Sense.PAY_AMOUNT..Sense.GOAL_TARGET && samples.orEmpty().any { it.name.length >= 2 && it.name in said && it.name in title }) return true
    if ((sense.item || sense in Sense.TOTAL_AMOUNT..Sense.FIXED_COUNT || sense.screen == Screen.SPENT || sense.screen == Screen.DUE) && pointed.any { (word, shown) -> word.containsMatchIn(said) && shown.containsMatchIn(title) }) return true
    if (plain.step !in setOf(Step.COUNT, Step.GOAL, Step.LOOK, Step.EXACT)) return false
    // 모델은 앞에서 무엇을 말했는지 모른다. 이어서 물은 말은 앞 대화를 아는 규칙을 따른다.
    // "또 뭐 있어"나 "그중 제일 큰 건"은 물은 것이 또렷하고, 대상은 앞 대화에서 이어받는다.
    if (previous != null && (sense == Sense.THEN_MAX || sense == Sense.THEN_MORE) && plain.step == Step.LOOK && sure >= CLEAR) return false
    if (previous != null && (sense.after || sense !in alwaysNew && !itself.containsMatchIn(said) && subject(plainly(said), null).orEmpty().isEmpty())) return true
    val without = Regex("^(.+?)(을|를) 빼면").find(title)?.groupValues?.get(1)
    return without != null && IntentModel.compactQuery(without.split(",", " ").first()) in IntentModel.compactQuery(said) || detailed.containsMatchIn(said)
}
/** 규칙은 알아듣지만 모델의 뜻에는 없는 것. 문장에서 짚은 말과 그것으로 답한 제목. */
private val pointed = listOf("대출|빚" to "대출", "적금|저축" to "넣었는지|적금", "제안|챙길" to "챙길", "체험" to "체험", "연간|1년에 한" to "다음은|매월이 아닌", "확인할|명세서" to "확인할",
    "분류" to "분류|구독료? .*고정비", "전에|지난|저번" to "남아 있지 않아요", "번|건|회" to "결제는 [0-9]+번", "왜" to "고정비").map { (word, shown) -> Regex(word) to Regex(shown) }
/** 결제 알림이 있어야 답할 수 있는 뜻. */
private val afterPaying = setOf(Sense.SPENT_AMOUNT, Sense.SPENT_LIST, Sense.SPENT_COUNT, Sense.SPENT_MAX, Sense.SPENT_PLACE, Sense.SPENT_CHANGE, Sense.SHOP_AMOUNT, Sense.ITEM_LAST, Sense.ITEM_PAID, Sense.ITEM_CHANGE, Sense.CHECK_CHARGE, Sense.HOW_DETECT)
/** 앞 대화와 상관없이 그 자체로 온전한 뜻. */
private val alwaysNew = setOf(Sense.MONEY_LEFT, Sense.ADVICE, Sense.SAVE_HOW, Sense.HOW_ADD, Sense.HOW_DETECT, Sense.HELP, Sense.PRIVACY, Sense.CHAT, Sense.DO_IT, Sense.RECORD, Sense.OUT)
/** 날짜나 몇 달, 함께 더할 것을 짚은 말. */
private val detailed = Regex("[0-9]+\\s*일(?!\\s*(주|마다))|부터.*까지|반년|[0-9두세네석넉]\\s*(달|개월)|떼면|둘이|둘\\s*다|(지난|이번)\\s*달.*(지난|이번)\\s*달.*(합|더하|더해)")
/** 사람이 건네는 말처럼 끝나거나 그런 낱말이 있는지. 뜻 없는 소리를 잡담으로 받지 않는다. */
private fun spoken(said: String): Boolean {
    if (casual.containsMatchIn(said)) return true
    val last = said.trimEnd { it !in '가'..'힣' }.lastOrNull() ?: return false
    // "먹어", "터져", "아침이야"처럼 받침 없이 ㅏ, ㅐ, ㅑ, ㅓ, ㅔ, ㅕ, ㅘ, ㅙ, ㅝ로 끝나는 말.
    return (last.code - 0xAC00) % 28 == 0 && (last.code - 0xAC00) / 28 % 21 in setOf(0, 1, 2, 4, 5, 6, 9, 10, 14)
}
private val casual = Regex("[ㅋㅎㅠㅜ]|안녕|안뇽|하이|고마|고맙|감사|땡|수고|오늘|진짜|너무|하하|허허|아이고|대박|최고|굿|나는|내가|너는|우리|인생|(요|지|냐|니|죠|까|임|음|함|줘|자|군|나|데|듯|셔|라|고|네|노|잉|염|용)[\\s.!?~^;,]*$")

/** 모델이 다르게 읽었어도 규칙의 답이 더 자세하거나 막아야 하는 말. */
private fun keeps(plain: Answered, sense: Sense, said: String, previous: Topic?): Boolean = when (plain.step) {
    Step.TALK -> sense in setOf(Sense.CHAT, Sense.HOW_ADD, Sense.HELP, Sense.RECORD)
    Step.CANCEL -> sense in setOf(Sense.CANCEL_HOW, Sense.DO_IT, Sense.RECORD)
    Step.UNGUIDED -> sense in setOf(Sense.CANCEL_HOW, Sense.DO_IT) && plain.answer.reply.title.removeSuffix(NO_GUIDE).let { nounLike(it) && namedIn(said, it) }
    Step.OFF -> sense.idle || Regex("구독자|유튜버|날씨|(주가|환율|시세|금리)(는|은|가|이)?\\s*(지금|요즘)?\\s*(얼마|어때|올랐|내렸|떨어)").containsMatchIn(said)
    Step.UNCOUNTED -> Regex("채널|구독자|팔로").containsMatchIn(said)
    Step.OTHERS -> sense.idle || !ours.containsMatchIn(said)
    // 지난 기간은 기록이 없다. 앞으로의 일정과 기간을 묻지 않은 말만 모델을 따른다.
    Step.PERIOD -> when {
        sense == Sense.CANCEL_LOG -> false
        yesterday.containsMatchIn(said) -> sense.screen != Screen.SPENT && !sense.item
        backward.containsMatchIn(said) -> true
        sense.screen in setOf(Screen.TOTAL, Screen.SUBS, Screen.FIXED) || sense == Sense.ITEM_AMOUNT -> !nextMonth.containsMatchIn(said)
        else -> sense !in setOf(Sense.NEXT_DUE, Sense.DUE_SOON, Sense.DUE_LEFT, Sense.PAY_AMOUNT, Sense.PAY_DATE, Sense.MONEY_LEFT, Sense.PLAN_LIST, Sense.SAVING_PLAN, Sense.MATURITY, Sense.CANCEL_LOG, Sense.GOAL_PROGRESS, Sense.GOAL_TARGET, Sense.OUT)
    }
    Step.COUNT, Step.GOAL, Step.LOOK, Step.EXACT, Step.CLOSE, Step.ADVICE -> sense.idle || sense.after && previous == null || sense == Sense.ADVICE && plain.step == Step.COUNT
    else -> false
}
/** "1년"이나 "날짜"를 말했고 규칙이 그것으로 답했으면, 모델이 웬만큼 확실하지 않고는 다른 것으로 바꾸지 않는다. */
private fun spelled(said: String, title: String, sense: Sense): Boolean = yearly.containsMatchIn(said).let { year ->
    year && "1년이면" in title && "YEAR" !in sense.name || !year && "YEAR" in sense.name || dated.containsMatchIn(said) && "매월" in title && "DATE" !in sense.name
}
private val dated = Regex("언제|며칠|날짜|몇\\s*일")
private val yesterday = Regex("어제|그제|그저께")
private val backward = Regex("작년|재작년|지난\\s*(주|해)|저번\\s*주|예전|옛날|[0-9]\\s*(년|달|개월)\\s*전")
