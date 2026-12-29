package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.text

/**
 * 답하지 않거나 되묻는 말. 막는 까닭은 네 가지뿐이고, 여기에 걸리지 않으면 모르는 낱말이 섞여 있어도 아는 만큼 답한다.
 * 기록에 없는 이름(unrecorded), 답할 수 없는 기간(offPeriod), 앱의 주제가 아닌 말과 대신 해 달라는 말(offTopic), 남의 기록(othersReply)이다.
 */
internal const val PEOPLE = "(친구|엄마|어머니|아빠|아버지|부모님|동생|언니|누나|오빠|남편|아내|와이프|동료|팀장님?|사장님|상사|옆집|남자\\s*친구|여자\\s*친구|남친|여친|애인|룸메이트|룸메|걔네?|다른\\s*사람|남들|사람|아들|딸|며느리|사위|손주|손자|손녀|시댁|처가|사돈네?|시어머니|시아버지|장모님?|장인|할머니|할아버지|삼촌|이모|고모|조카|사촌|선배|후배|이웃)(들)?"
private val theirs = Regex("(?<![가-힣])$PEOPLE(이|가|은|는|네|의|꺼|거)?\\s+(\\S+(한|된|는|은|둔)\\s+)?(구독|고정비|정기|월급|적금|예금|대출|빚|자산|재산|목표|지출)")

/** 남의 구독이나 돈을 물은 말. 내 기록으로 답하면 안 된다. "엄마 용돈"처럼 내가 적은 이름이면 내 기록이다. */
internal fun Assistant.others(text: String) = theirs.containsMatchIn(text) &&
    (samples.orEmpty().flatMap { listOf(it.name, it.label) } + plans.map { it.label } + assets.map { it.name } + goals.map { it.title }).none { it.length >= 2 && Regex(PEOPLE).containsMatchIn(it) && it.lowercase() in text }

internal fun Assistant.othersReply(asked: String): ConversationReply? = if (!others(plainly(asked))) null
    else ConversationReply(Reply("다른 분의 기록은 볼 수 없어요", "이 휴대폰에 직접 적은 내 기록만 알고 있어요. 내 구독이나 지출이 궁금하면 바로 알려드릴게요.",
        choices = listOf(TOTAL_ASK, COUNT), understood = false), null)

internal const val TOTAL_ASK = "이번 달 정기지출 얼마야?"
internal const val COUNT = "내 구독 몇 개야?"

private val season = Regex("(지난|저번|작년|올)\\s*(봄|여름|가을|겨울)")
private val farTime = Regex("$YEARS_AGO|재작년|작년|올해|내후년|내년|지지난\\s*(달|주|해)?|저저번\\s*(달|주)?|(이번|지난|저번)?\\s*(상|하)?반기|(이번|지난|저번)?\\s*분기|그제|그저께|어제|(이번|지난|저번|다음)\\s*주말?|([0-9]+|두|세|석|네|넉|다섯|여섯|몇)\\s*(년|달|개월)\\s*전|(20)?[0-9]{2}\\s*년(?!\\s*(치|간|동안|뒤|후|모|넣|부))|(1[0-2]|[1-9])월|(다음|담)\\s*달|예전|옛날")
/** "5년 동안 낸 돈"처럼 지난 몇 해를 모아 달라는 말. 앞으로 낼 돈은 지금 금액으로 계산할 수 있다. */
internal val longPast = Regex("[0-9]+\\s*년\\s*(동안|간|치)?(?=.*(쓴|썼|낸|냈))|((?<![가-힣])(세|석|넉|네|다섯|여섯|일곱|여덟|아홉|열|열두|몇)|(?<![0-9])([3-9]|1[0-9]))\\s*(달|개월)\\s*(동안|간|치)(?=.*(쓴|썼|낸|냈|나갔|긁))|((?<![가-힣])(일|한|이|삼|몇)\\s*|반)년\\s*(동안|간)(?=.*(쓴|썼|낸|냈|나갔|긁))")
private val notThen = Regex("(재작년|작년|지난\\s*해|내년|올해)\\s*(거|꺼|건|것)?\\s*(말고|빼고)")
private val aboutMoney = Regex("얼마|얼만|금액|총|합계|돈|지출|썼|쓴|구독|고정비|결제|냈|나갔|자산|몇")

/** 기록이 닿지 않는 기간을 물은 말. 답할 수 있는 기간을 말하고, 그 기간으로 바꿔 물을 수 있게 한다. */
internal fun Assistant.offPeriod(asked: String): ConversationReply? {
    // "작년 말고 지난달 거"는 지난달을 물은 말이다.
    val text = plainly(asked).replace(notThen, " ")
    if (timeOf(text) != null && !season.containsMatchIn(text) && !Regex("[0-9]+\\s*(년|달|개월)\\s*전|예전|옛날").containsMatchIn(text) && !longPast.containsMatchIn(text)) return null
    // "2025년 쿠팡"처럼 금액을 묻는 말이 없어도 이름을 함께 말했으면 그때의 기록을 물은 것이다. "어제 월급 들어왔나"는 일정을 묻는다.
    if (!aboutMoney.containsMatchIn(text) && !Regex("작년|재작년|[0-9]\\s*년|$YEARS_AGO").containsMatchIn(text) && subject(text, null).orEmpty().none { it is About.Charges || it is About.Shop } || outsideTopic.containsMatchIn(text) || Regex("만기|(?<!년)까지|해지|취소").containsMatchIn(text)) return null
    if (Regex("(모으|넣으|부으|저축하)면|모을|모아질").containsMatchIn(text)) return null
    // "넷플 예전 그거"는 언제의 무엇인지 정해지지 않았다. 되물어 고르게 한다.
    if (!aboutMoney.containsMatchIn(text) && Regex("예전|옛날").containsMatchIn(text)) return null
    val found = season.find(text) ?: farTime.find(text) ?: longPast.find(text) ?: return null
    val named = found.value.trim()
    // "내년까지 일 년 동안 나갈 돈"은 지금 등록한 금액으로 셀 수 있다.
    if (named.startsWith("내년") && Regex("(1|일|한)\\s*(년|해)|연간|열두\\s*달|12\\s*(달|개월)").containsMatchIn(text)) return null
    val title = when {
        Regex("올해|반기|분기|올").containsMatchIn(named) -> "$named 전체는 모아 두지 않았어요"
        Regex("내년|내후년|다음|담|주말").containsMatchIn(named) && !Regex("지난|저번").containsMatchIn(named) -> "$named 금액은 아직 알 수 없어요"
        Regex("주").containsMatchIn(named) -> "${named}만 따로 모으지는 않아요"
        Regex("(동안|간|치)$").containsMatchIn(named) -> "${named}의 기록은 가지고 있지 않아요"
        else -> "$named 기록은 가지고 있지 않아요"
    }
    // 기간만 바꿔 다시 물을 수 있게 한다. 두 기간을 견준 말은 바꾸면 뜻이 달라진다.
    val rest = text.replaceRange(found.range, " ").replace(Regex("(?<=\\s)(에는|에서|에|은|는|엔|의|동안|말에?|초에?|까지)(?=\\s)"), " ").replace(Regex("\\s+"), " ").trim().takeIf { farTime.find(it) == null && !Regex("보다|비교|이맘때").containsMatchIn(it) }
    val periods = if (rest == null || access == DetectionAccess.NONE) emptyList() else listOf("지난달", "이번 달")
    return ConversationReply(Reply(title, if (access == DetectionAccess.NONE) "정기지출은 이번 달 기준으로만 계산해요. 이번 달로 물어보시면 바로 답할게요."
        else "지난달과 이번 달까지만 볼 수 있어요. 그 안에서 물어보시면 바로 답할게요.", choices = periods.map { "$it $rest" }.filter { answers(it) }.ifEmpty { listOf(TOTAL_ASK) }), null)
}

/** 눌렀을 때 답이 나오는 말만 고르게 한다. */
internal fun Assistant.answers(question: String) = question.length <= 30 && respond(question, null, reading = true).reply.let { it.understood && it.cards.isEmpty() }

/** 앱의 주제가 아니거나 대신 해 달라는 말. */
internal fun Assistant.offTopic(asked: String): ConversationReply? {
    val text = everyday(asked).lowercase()
    if (!outsideTopic.containsMatchIn(text)) return null
    val choices = listOf(TOTAL_ASK, FIRST_QUESTION)
    return ConversationReply(if (errand.containsMatchIn(text)) Reply("그건 제가 대신 해 드릴 수 없어요", "보내기, 결제, 해지는 은행이나 결제처에서 직접 해 주세요. 저는 적어 둔 기록을 보여 드리고, 말한 내용을 확인받아 적기만 해요.", choices = choices, understood = false)
        else Reply("그건 제가 답할 수 있는 게 아니에요", "저는 적어 둔 구독, 고정비, 월급, 저축, 목표만 알고 있어요.", choices = choices, understood = false), null)
}

/** 한 글자를 잘못 누르거나 덜 적은 이름이 가리킬 만한 기록 하나와, 그것이 가게인지. 짧은 이름은 다른 이름일 수도 있어 바로 답하지 않고 고르게 한다. */
private fun Assistant.likeRecorded(name: String): Pair<String, Boolean>? {
    val said = IntentModel.compactQuery(name)
    fun like(all: List<String>) = all.distinct().filter { IntentModel.compactQuery(it).let { key -> key != said && (key.length == said.length && key.length >= 2 && gap(said, key) == 1 || said.length >= 3 && key.startsWith(said) && key.length - said.length <= 2) } }
    val mine = like(samples.orEmpty().map { it.name })
    val shops = like(receipts.filter { it.merchantId == "shop" }.map { shopBrand(it.displayMerchant) }) - mine.toSet()
    return if (mine.size + shops.size != 1) null else mine.firstOrNull()?.let { it to false } ?: (shops.first() to true)
}

/** 기록에 없는 이름의 금액이나 날짜. */
internal fun Assistant.unrecorded(missing: Missing): ConversationReply {
    val name = missing.name
    likeRecorded(name)?.let { (right, shop) -> return ConversationReply(Reply("‘$name’ 기록이 없어요", "적어 둔 이름 가운데 $right${objectMark(right)} 말한 것이라면 눌러 주세요.",
        choices = listOf(if (shop) "이번 달 $right 얼마 썼어?" else "$right 얼마야?")), null) }
    // 이름난 가게는 결제처별로 모은다. 알림이 없었다고 말한다.
    if (missing.spent && access != DetectionAccess.NONE && payeeCategory(name).let { kind -> kind != PayeeCategory.OTHER && receipts.none { payeeCategory(it.displayMerchant) == kind } }) return ConversationReply(notReady() ?: Reply("$name 결제 알림은 아직 없어요",
        "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), null)
    return ConversationReply(if (missing.spent) Reply("‘$name’에 쓴 돈은 따로 모으지 않아요",
        (if (access == DetectionAccess.NONE) "" else "저장한 결제 알림은 결제처별로 볼 수 있어요. ") + "매달 나가는 돈이라면 ‘$name 1만원 매달 5일’처럼 말해 주세요.",
        choices = if (access == DetectionAccess.NONE) listOf(TOTAL_ASK) else listOf(TOP_QUESTION, "이번 달 지출 분류별로 보여줘"))
    else Reply("‘$name’ 기록이 없어요", "적어 두지 않은 금액은 알 수 없어요. ‘$name 1만원 매달 5일’처럼 금액과 날짜를 말해 주면 적어 드려요.", choices = listOf(TOTAL_ASK)), null)
}

/** 무엇에 대한 말인지는 알지만 무엇을 물었는지 모를 때. 묶음이면 아는 값을 먼저 말하고, 이름 하나면 무엇이 궁금한지만 되묻는다. */
internal fun Assistant.guess(asked: String): ConversationReply? {
    val text = plainly(asked)
    val service = dictation.servicesIn(asked).singleOrNull()?.let { id -> Topic.Service(id) }
    if (service != null && samples.orEmpty().none { it.service == service.id }) return ConversationReply(Reply("${service.label}의 무엇이 궁금하세요?",
        "아직 적어 둔 기록은 없어요. 해지 방법은 바로 알려드릴 수 있어요.", choices = listOf("${service.label} 해지 방법 알려줘"), understood = false), service)
    val about = subject(text, null)?.singleOrNull() ?: return if ("목표" in text && goals.isNotEmpty()) ConversationReply(Reply("목표의 무엇이 궁금하세요?", "얼마나 모였는지, 언제까지인지 알려드릴 수 있어요.",
        choices = listOf("목표 진행 상황 보여줘"), understood = false), goals.singleOrNull()?.let { Topic.Goal(it.id) }) else null
    val name = about.title
    val topic = topic(Focus(about, Ask.AMOUNT))
    fun which(vararg choices: String) = ConversationReply(Reply("${name}의 무엇이 궁금하세요?", "금액이나 날짜를 물어보시면 바로 알려드려요.", choices = choices.toList(), understood = false), topic)
    return when (about) {
        is About.Charges -> {
            val items = charges(about.ids).filterNot { it.included }
            if (items.isEmpty()) null
            else if (!about.group) which("$name 얼마야?", "$name 결제일 언제야?")
            else ConversationReply(Reply("$name${topicMark(name)} ${charges(about.ids).size}${if (name == "정기지출") "건" else "개"}, " + if (items.all { it.every == 1 }) "한 달에 ${items.sums().text()}이에요" else "1년에 ${items.yearText()}이에요",
                "더 궁금한 게 있으세요? 목록이나 결제일, 줄일 만한 것도 알려드릴 수 있어요.", link(items), choices = listOf("$name 뭐뭐 있어?", "다음 결제는 언제야?", "지출을 줄이려면?"), understood = false), topic)
        }
        is About.Plans -> if (about.ids.isEmpty()) null else which("$name 얼마야?", "$name 언제야?")
        is About.Held -> if (about.names.isEmpty()) null else if (name == NET) which(ASSET_QUESTION) else which("$name 얼마야?")
        is About.Shop -> which("이번 달 $name 얼마 썼어?", "지난달 $name 얼마 썼어?")
        About.Spent, is About.Next -> null
    }
}

/** 이름처럼 쓴 말이 있는데 무엇인지 확실하지 않을 때. 그 말을 이름이라고 하지 않고, 전체 금액으로 바꿔 답하지도 않는다. */
internal fun Assistant.unsorted() = ConversationReply(Reply("그것만 따로 모은 기록은 없어요", "가게 이름이나 적어 둔 이름으로 물어보시면 바로 답할게요.",
    choices = listOf("이번 달 얼마 썼어?", TOTAL_ASK).filter { offers(it) }.take(2)), null)

/** 눌렀을 때 바로 답이 나오는 질문만 권한다. 결제 알림을 읽지 않는 앱에서는 결제한 돈을 권하지 않는다. */
internal fun Assistant.offers(question: String): Boolean = question.isNotEmpty() && ruled(question)?.reply.let { it != null && (access != DetectionAccess.NONE || it.title != access.settingsPrompt()?.title) }

/** 끝내 모를 때. 알아들은 데까지 말하고, 거듭되면 다른 말로 되묻는다. [close]는 모델이 그럴듯하다고 본 물음이다. */
internal fun Assistant.askAgain(asked: String, previous: Topic?, close: List<String> = emptyList()): ConversationReply {
    val times = (previous as? Topic.Lost)?.times ?: 0
    val near = close.ifEmpty { when {
        Regex("얼마|얼만|금액").containsMatchIn(asked) -> listOf(TOTAL_ASK, "이번 달 구독료 얼마야?")
        Regex("언제|며칠|날짜").containsMatchIn(asked) -> listOf("다음 결제는 언제야?", "월급 언제 들어와?")
        else -> emptyList()
    }.filter { answers(it) }.ifEmpty { nearby(asked).take(3) } }
    val (title, detail) = when {
        Regex("얼마|얼만|금액").containsMatchIn(asked) -> "어떤 금액이 궁금하세요?" to "구독이나 통신비처럼 이름을 함께 말해 주시면 바로 알려드릴게요."
        Regex("언제|며칠|날짜").containsMatchIn(asked) -> "무엇의 날짜가 궁금하세요?" to "결제일, 월급날, 만기처럼 이름을 함께 말해 주세요."
        times == 0 && close.isNotEmpty() -> "어떤 걸 알려드릴까요?" to "이 중에 있으면 눌러 주세요. 조금 다르게 말해 주셔도 돼요."
        times == 0 -> "무슨 말씀인지 잘 모르겠어요" to "조금만 다르게 말해 주시겠어요? 구독, 결제, 월급, 저축은 바로 답할 수 있어요."
        times == 1 -> "제가 또 못 알아들었네요" to "‘구독 몇 개야?’나 ‘이번 달 얼마 나가?’처럼 짧게 말해 주시면 잘 알아들어요."
        else -> "이건 제가 답하기 어려운 말 같아요" to "저는 적어 둔 기록만 알고 있어요. 이 중에 궁금한 게 있으면 눌러 주세요."
    }
    return ConversationReply(Reply(title, detail, choices = near, understood = false), if (title.endsWith("궁금하세요?")) null else Topic.Lost(times + 1))
}
