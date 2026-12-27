package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.subscriptionServices

sealed class Topic(val label: String, vararg val suggestions: String) {
    data object Allocation : Topic("자금 계획", "어떻게 계산했어?", "적금 납입일 알려줘", "자금 계획 다시 보여줘")
    data object Budget : Topic("월급과 정기지출", "적금과 CMA까지 빼면?", "어떻게 계산했어?")
    data class Goal(val id: String) : Topic("목표", "다음 점검 예약해 줘", "어떻게 계산했어?", "얼마 남았어?")
    /** 해지하려는데 결제처를 아직 모른다. */
    data class Stopping(val id: String) : Topic(subscriptionServices.first { it.id == id }.name)
    /** 확인을 기다리거나 빠진 값을 되묻는 기록. */
    @ConsistentCopyVisibility
    data class Talk internal constructor(internal val drafts: List<Draft>, internal val slot: Slot?) : Topic("기록")
    data object Recorded : Topic("기록", "되돌려줘", FIRST_QUESTION)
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
        is Topic.Stopping, is Topic.Talk, is Topic.Looked, is Topic.Lost, Topic.Recorded -> null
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
    val talk = previous as? Topic.Talk
    if (asked.length > IntentModel.MAX_LENGTH || holdsSecret(asked, previous)) {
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
    // 기록은 적은 그대로만 읽는다. 오타를 고쳐야 묻는 말이 되는 문장도 기록으로 읽지 않는다.
    val said = if (reading) asked else repaired(asked)
    if (previous !is Topic.Stopping && (said == asked || asked.money().isNotEmpty() || asking.containsMatchIn(asked) || !asking.containsMatchIn(said)))
        dictation.hear(asked, (previous as? Topic.Service)?.label ?: (previous as? Topic.Bill)?.name)?.let { return it }
    return understand(said, previous, reading)
}

private val upcoming = Regex("^(그럼|근데)?(다음|담)(카드)?결제")
private val asking = Regex("얼마|언제|며칠|몇\\s*(개|건|번|가지)|알려|보여|비교|목록")

/** 묻는 말에 답한다. [asked]는 오타를 바로잡은 말이라 여기서는 기록을 만들지 않는다. */
private fun Assistant.understand(asked: String, before: Topic?, reading: Boolean): ConversationReply {
    val question = everyday(asked)
    val text = IntentModel.compactQuery(question)
    // "다음 결제 언제야"는 그 자체로 온전한 질문이다. 한 항목을 말하던 중일 때만 이어서 읽는다.
    val previous = before.takeUnless { upcoming.containsMatchIn(text) && (focus(it)?.about as? About.Charges)?.let { about -> charges(about.ids).map { item -> item.service to item.name }.distinct().size } != 1 }
    if (!reading) (greeted(text) ?: counted(asked, previous))?.let { return it }
    cancelReply(asked, previous)?.let { return it }
    goalReply((previous as? Topic.Goal)?.let { resolve(text, it) } ?: asked, previous)?.let { return it }
    adviceReply(asked)?.let { return it }
    // 재청구 안내는 금액을 쓰지 않는다. 금액이 섞여 있어도 같은 안내를 한다.
    val claim = question.lowercase().let { said -> said.blank(said.money().map { it.range }) }.takeIf { it != question.lowercase() && "해지" in it && Regex("또|다시|재청구").containsMatchIn(it) }
    val resolved = resolve(text, previous) ?: checked(asked) ?: claim ?: renamed(text) ?: names.charge(text)?.let { "${it.name} ${if (it.fixed) "고정비" else "구독료"} 얼마야?" }
        ?: question
    // 물은 말을 고쳐 읽지 않았고 정해진 형식에도 맞지 않으면 대상과 물은 것을 나눠 읽는다.
    if (!reading && resolved == question && (exact(question)?.understood != true || picksOne(asked))) {
        othersReply(asked)?.let { return it }
        look(asked, previous)?.let { return it.unlessSame(asked) }
        offPeriod(asked)?.let { return it }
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
            "$calculation = ${won(plan.unallocated)}\n${reply.detail}"), next)
    }
    return if (reading || reply.understood && reply.title != WRONG_PERIOD) ConversationReply(reply, next) else lost(asked, previous, reply)
}

/** 정해진 말에도 대상에도 맞지 않은 말. 막을 까닭부터 보고, 없으면 느슨하게 읽고, 그래도 모르면 아는 만큼 말하고 되묻는다. */
private fun Assistant.lost(asked: String, previous: Topic?, plain: Reply): ConversationReply {
    smallTalk(asked)?.let { return it }
    if (previous is Topic.Talk) dictation.again(previous)?.let { return it }
    offTopic(asked)?.let { return it }
    missing(asked)?.let { return unrecorded(it) }
    reread(asked)?.let { read ->
        val result = respond(read.question, null, reading = true)
        if (result.reply.understood) return result.copy(reply = result.reply.copy(readAs = read.question.takeIf { IntentModel.compactQuery(it) != IntentModel.compactQuery(everyday(asked)) }))
    }
    looseReply(asked)?.let { return it }
    // 무엇을 비교할지 묻는 안내는 비교 화면으로 이어진다.
    if (plain.link == AssistantLink.Compare) return ConversationReply(plain, null)
    return guess(asked) ?: if (plain.understood) ConversationReply(plain, null) else askAgain(asked, previous)
}
