package io.github.xkg4real.leap.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.followup.subscriptionServices

/** 확인 카드가 지금 어디까지 왔는지. */
internal enum class CardState { WAITING, SAVING, SAVED, UNDONE, DECLINED, REPLACED, FAILED }

/** 답을 만들 때의 기록. 지금 기록과 다르면 화면에서 알려 준다. */
internal data class Seen(val ledger: List<Any?>, val detected: List<Any?>)

/** Each turn owns its draft selection, even if the same question is repeated. */
internal class Turn(
    val question: String, val reply: Reply, val seen: Seen, val previous: Topic?,
    /** 바깥에서 해석한 답이면 그 회사와, 어떤 질문으로 읽었는지. 답하지 않는 주제로 읽었으면 [readAs]가 없다. */
    val provider: String? = null, val readAs: String? = null,
) {
    var state by mutableStateOf(CardState.WAITING)
    var problem by mutableStateOf<String?>(null)
    var undo: (((Boolean) -> Unit) -> Unit)? = null
}

/**
 * The one conversation of the app. It lives in memory only: never in a Bundle, a file or a log.
 * Leaving the screen keeps it, so an answer can be read next to the records it came from.
 */
class AssistantSession {
    internal val history = mutableStateListOf<Turn>()
    internal var topic by mutableStateOf<Topic?>(null)
    internal var input by mutableStateOf("")
    /** 답을 받지 못했어도 문장은 나갔을 수 있다. 지울 때까지 기기에서만 처리했다고 표시하지 않는다. */
    internal var sentOut by mutableStateOf(false)
    internal var openedPlan: Any? = null
    internal var generation by mutableIntStateOf(0)
        private set
    private var day: Long? = null
    private var demo: Boolean? = null

    /** 날짜가 바뀌면 "그건 언제야?"의 대상이 달라질 수 있어 이어 묻지 않는다. 둘러보기와 내 기록의 대화는 섞지 않는다. */
    internal fun enter(today: Long, example: Boolean) {
        if (demo != null && demo != example) clear()
        else if (day != null && day != today) topic = null
        demo = example
        day = today
    }

    internal fun add(turn: Turn) {
        if (history.size >= 30) history.removeAt(0)
        history.add(turn)
    }

    fun clear() {
        history.clear()
        topic = null
        input = ""
        sentOut = false
        generation++
    }
}

internal sealed class Topic(val label: String, vararg val suggestions: String) {
    data object Allocation : Topic("자금 계획", "어떻게 계산했어?", "적금 납입일 알려줘", "자금 계획 다시 보여줘")
    data object Budget : Topic("월급과 정기지출", "적금과 CMA까지 빼면?", "어떻게 계산했어?")
    data class Goal(val id: String) : Topic("목표", "다음 점검 예약해 줘", "어떻게 계산했어?", "얼마 남았어?")
    /** 해지하려는데 결제처를 아직 모른다. */
    data class Stopping(val id: String) : Topic(subscriptionServices.first { it.id == id }.name)
    /** 확인을 기다리거나 빠진 값을 되묻는 기록. */
    data class Talk(val drafts: List<Draft>, val slot: Slot?) : Topic("기록")
    data object Recorded : Topic("기록", "되돌려줘", FIRST_QUESTION)
    data object Expenses : Topic("정기지출", "그중 구독료는?", "고정비는 얼마야?")
    data object Fees : Topic("구독료", "1년이면 얼마야?", "이번 달 구독료 얼마야?")
    data object Assets : Topic("자산", ASSET_CHANGE_QUESTION, MATURITY_QUESTION, ASSET_QUESTION)
    data class Service(val id: String) : Topic(
        subscriptionServices.first { it.id == id }.name, "해지하면 얼마나 아껴?", "결제일은 언제야?", "해지 방법은?",
    )
    data class Bill(val name: String) : Topic(name, "언제야?", "왜 올랐어?")
    data class Bank(val kind: BankTopic) : Topic(kind.title, "얼마야?", "언제야?")
    /** 상점, 계정 하나, 일정이나 자산처럼 위에 없는 대상. */
    data class Looked(val focus: Focus) : Topic(focus.about.title, *when (focus.about) {
        is About.Shop -> arrayOf(if (focus.last) "이번 달은?" else "지난달은?", TOP_QUESTION)
        is About.Next -> arrayOf("그다음은?", "이번 달 정기지출 얼마야?")
        is About.Charges -> arrayOf("언제 나가?", "1년이면 얼마야?")
        is About.Plans -> arrayOf("언제야?", "1년이면 얼마야?")
        is About.Held -> arrayOf(ASSET_QUESTION, MATURITY_QUESTION)
        About.Spent -> arrayOf(TOP_QUESTION, COMPARE_QUESTION)
    })
}

private val prefix = Regex("^(그럼|그러면|그런데|그중에서|그중)?(그거|그것|그건|이거|이건|그서비스|그구독)?[은는의]?")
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
        is Topic.Stopping, is Topic.Talk, is Topic.Looked, Topic.Recorded -> null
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

internal data class ConversationReply(val reply: Reply, val topic: Topic?, val act: Act? = null)

private val undoRequest = Regex("(방금)?(기록|저장)?(한거|거)?(되돌려|되돌리기|취소|원래대로|실행취소|지워|삭제|잘못기록했어|잘못했어)(해|줘|해줘|주세요|해주세요|돌려줘)?")

internal fun Assistant.respond(asked: String, previous: Topic?, reading: Boolean = false): ConversationReply {
    val talk = previous as? Topic.Talk
    if (asked.length > IntentModel.MAX_LENGTH || mayHoldSecret(asked, talk?.slot == Slot.AMOUNT)) {
        return ConversationReply(answer(asked), null)
    }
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
    if (previous !is Topic.Stopping) dictation.hear(asked, (previous as? Topic.Service)?.label ?: (previous as? Topic.Bill)?.name)?.let { return it }
    cancelReply(asked, previous)?.let { return it }
    goalReply((previous as? Topic.Goal)?.let { resolve(text, it) } ?: asked, previous)?.let { return it }
    adviceReply(asked)?.let { return it }
    // 재청구 안내는 금액을 쓰지 않는다. 금액이 섞여 있어도 같은 안내를 한다.
    val claim = question.lowercase().let { said -> said.blank(said.money().map { it.range }) }.takeIf { it != question.lowercase() && "해지" in it && Regex("또|다시|재청구").containsMatchIn(it) }
    val resolved = resolve(text, previous) ?: checked(asked) ?: claim ?: renamed(text) ?: names.charge(text)?.let { "${it.name} ${if (it.fixed) "고정비" else "구독료"} 얼마야?" }
        ?: question
    // 물은 말을 고쳐 읽지 않았고 정해진 형식에도 맞지 않으면 대상과 물은 것을 나눠 읽는다.
    if (!reading && resolved == question && exact(question)?.understood != true) look(asked, previous)?.let { return it.unlessSame(asked) }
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
            "$calculation = ${won(plan.unallocated)}\n${reply.detail}"), next)
    }
    // 막다른 답으로 끝내지 않는다. 짐작한 답 대신 가까운 질문을 고르게 한다.
    if (!reply.understood) {
        looseReply(asked)?.let { return it }
        if (talk != null) dictation.again(talk)?.let { return it }
        // 이미 한 번 바꿔 읽은 질문은 다시 바꾸지 않는다.
        if (!reading) reread(asked)?.let { read ->
            val result = respond(read.question, null, reading = true)
            if (result.reply.understood) return result.copy(reply = result.reply.copy(readAs = read.question.takeIf { IntentModel.compactQuery(it) != text }))
        }
        missing(asked)?.let { return ConversationReply(if (it.spent) Reply("‘${it.name}’에 쓴 돈은 따로 모으지 않아요",
            "저장한 결제 알림은 결제처별로 볼 수 있어요. 매달 나가는 돈이라면 ‘${it.name} 1만원 매달 5일’처럼 말해 주세요.",
            choices = listOf(TOP_QUESTION, "이번 달 지출 분류별로 보여줘"))
        else Reply("‘${it.name}’ 기록이 없어요", "적어 두지 않은 금액은 알 수 없어요. ‘${it.name} 1만원 매달 5일’처럼 금액과 날짜를 말해 주면 적어 드려요.",
            choices = listOf("이번 달 정기지출 얼마야?")), null) }
        val near = nearby(asked)
        if (otherTime.containsMatchIn(asked) && !outsideTopic.containsMatchIn(asked)) return ConversationReply(Reply("그 기간은 아직 답할 수 없어요",
            "이번 달과 지난달 기록으로만 답해요. 기간을 바꿔 다시 물어봐 주세요.", choices = near, understood = false), null)
        return ConversationReply(if (STATUS_QUESTION in near) reply.copy(choices = near) else
            reply.copy(title = "이렇게 물어보신 건가요?", detail = "말을 다 알아듣지 못했어요. 비슷한 질문을 고르거나 다르게 말해 주세요.", choices = near), next)
    }
    return ConversationReply(reply, next)
}
