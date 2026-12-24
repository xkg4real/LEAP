package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.subscriptionServices

/**
 * One navigation entry owns this object. Only a catalog topic can survive opening a detail
 * and going back. No messages, replies, labels from the ledger or amounts go into saved state.
 */
class AssistantSession {
    private var scope: String? = null
    private var day: Long? = null
    private var demo = false
    private var topic: Topic? = null
    internal var openedPlan = false

    internal fun current(key: String, today: Long, example: Boolean): Topic? {
        if (scope != key || day != today || demo != example) clear()
        return topic
    }

    internal fun rememberTopic(key: String, today: Long, example: Boolean, value: Topic?) {
        scope = key
        day = today
        demo = example
        topic = value
    }

    internal fun clear() { topic = null }
}

internal sealed class Topic(val label: String, vararg val suggestions: String) {
    data object Allocation : Topic("자금 계획", "어떻게 계산했어?", "적금 납입일 알려줘", "자금 계획 다시 보여줘")
    data object Budget : Topic("월급과 정기지출", "적금과 CMA까지 빼면?", "어떻게 계산했어?")
    data object Goal : Topic("목표", "다음 점검 예약해 줘", "어떻게 계산했어?", "얼마 남았어?")
    data object Expenses : Topic("정기지출", "그중 구독료는?", "고정비는 얼마야?")
    data object Fees : Topic("구독료", "1년이면 얼마야?", "이번 달 구독료 얼마야?")
    data object Assets : Topic("자산", ASSET_CHANGE_QUESTION, MATURITY_QUESTION, ASSET_QUESTION)
    data class Service(val id: String) : Topic(
        subscriptionServices.first { it.id == id }.name, "해지하면 얼마나 아껴?", "결제일은 언제야?", "해지 방법은?",
    )
    data class Bill(val name: String) : Topic(name, "언제야?", "왜 올랐어?")
    data class Bank(val kind: BankTopic) : Topic(kind.title, "얼마야?", "언제야?")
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
        Topic.Goal -> when {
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

/** Derive a topic only after the scoped engine accepted the question. */
private fun Assistant.subject(resolved: String, reply: Reply): Topic? {
    if (scope == AssistantScope.GOAL) {
        if (!hasGoal) return null
        return Topic.Goal.takeIf { goalProgress.matches(resolved) || goalPace.matches(resolved) || resolved == "목표는어떻게계산해" }
    }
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

internal data class ConversationReply(val reply: Reply, val topic: Topic?)

internal fun Assistant.respond(asked: String, previous: Topic?): ConversationReply {
    if (asked.length > IntentModel.MAX_LENGTH || PrivateInput.mayContainSecret(asked)) {
        return ConversationReply(answer(asked), null)
    }
    val question = everyday(asked)
    val text = IntentModel.compactQuery(question)
    // A scheduling request can only open a review screen. Never infer dates from arbitrary text.
    if (checkRequest.matches(text.replaceFirst(prefix, ""))) {
        if (scope == AssistantScope.GOAL && hasGoal) {
            return ConversationReply(Reply("이 목표의 점검 일정을 확인하세요",
                "기존 예약이 있으면 먼저 보여 드려요. 새 일정은 날짜와 반복 여부를 확인하고 저장하세요.",
                AssistantLink.CheckSchedule(forGoal = true)), Topic.Goal)
        }
        if (scope == AssistantScope.ALL && "목표" !in text) {
            return ConversationReply(Reply("점검할 날짜를 직접 정해 주세요",
                "일정을 저장하기 전에는 예약되지 않아요. 목표와 연결하려면 해당 목표의 진행 내역에서 예약하세요.",
                AssistantLink.CheckSchedule(forGoal = false)), null)
        }
    }
    val resolved = resolve(text, previous) ?: names.charge(text)?.let { "${it.name} ${if (it.fixed) "고정비" else "구독료"} 얼마야?" }
        ?: question
    val reply = answer(resolved)
    val next = subject(IntentModel.compactQuery(resolved), reply)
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
    return ConversationReply(reply, next)
}
