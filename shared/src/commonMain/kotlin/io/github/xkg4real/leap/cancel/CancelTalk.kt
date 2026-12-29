package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.About
import io.github.xkg4real.leap.assistant.Act
import io.github.xkg4real.leap.assistant.Ask
import io.github.xkg4real.leap.assistant.Assistant
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.ConversationReply
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.Focus
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.Topic
import io.github.xkg4real.leap.assistant.channelIn
import io.github.xkg4real.leap.assistant.charges
import io.github.xkg4real.leap.assistant.fixedBills
import io.github.xkg4real.leap.assistant.focus
import io.github.xkg4real.leap.assistant.likely
import io.github.xkg4real.leap.assistant.namedIn
import io.github.xkg4real.leap.assistant.nounLike
import io.github.xkg4real.leap.assistant.respond
import io.github.xkg4real.leap.assistant.topic
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.subscriptionServices

private const val HELP = "((좀|바로|지금|당장|대신|네가|니가|너가|알아서|다|싹)\\s*)*"
/** 해지해 달라거나 하겠다는 말. */
private val ending = Regex(
    "(해지|해약|탈퇴|취소|중지|정지|중단)\\s*(을|를|도)?\\s*$HELP(신청|처리|요청|버튼|전화)?\\s*(을|를|도)?\\s*$HELP" +
        "(해\\s*(줘|조|주|줄|줬으면|달|놔|버려|버리|야겠|야지)|해라?\\s*[.!~]*$|시켜|부탁|눌러\\s*(줘|주|줄)|넣어\\s*(줘|주|줄)|할래|할게|할께|할\\s*거|하고\\s*싶|하고파|하려고|하려는|할라고|하자|하겠|할란다|신청할|하고\\s*(환불|돌려))" +
        "|끊어\\s*(줘|주|줄|조|라|버|야겠|야지|부러)|끊을래|끊을게|끊을께|끊을\\s*거|끊고\\s*싶|끊으려고|끊으려는|끊을라고|끊자|끊겠" +
        "|그만\\s*((볼|쓸|들을|구독할|이용할|할|둘|낼)\\s*(래|게|께|거|란다)|(보|쓰|듣|하|두|내|구독하|이용하)고\\s*싶|(보|쓰|듣|하|두|구독하|이용하)(려고|자|겠))" +
        "|구독\\s*안\\s*(할래|할\\s*거|하고\\s*싶)|자동\\s*(결제|갱신)\\s*(을|를|도)?\\s*(좀\\s*)?(꺼|막아|풀어)\\s*(줘|주|줄)|자동\\s*(결제|갱신)\\s*(을|를|도)?\\s*(좀\\s*)?끄고\\s*싶" +
        "|(해지|탈퇴|구독\\s*취소)\\s*[.!~]*$")
/** 하는 방법이나 할 수 있는지를 묻는 말. */
private val asking = Regex("어떻|어케|어캐|어떡|어찌|방법|(하|끊)는\\s*(법|데|곳|거야|건)|절차|순서|경로|링크|메뉴|어디|뭘|뭐부터|무엇|모르겠|몰라|찾겠|찾아|안\\s*보(여|이|임)|알려|설명|가르쳐|려면|할라면|(해지|취소|탈퇴|끊)\\S*면(?!\\s*좋)|되나|되냐|가능|할\\s*수\\s*(있|없)|어렵|까(요)?\\s*[?.!~]*$")
/** 하지 않겠다거나, 이미 했다거나, 남의 이야기인 말. */
private val declining = Regex("(하지|끊지|두지)\\s*(마|말|않)|안\\s*(해지|취소|탈퇴|끊)|(해지|취소|탈퇴|해약)\\s*(는|은|도|를)?\\s*안\\s*(할|하|해)|안\\s*끊|(하|끊)기\\s*싫|못\\s*(하|해|끊)|(게|것이|건|거)\\s*아니|싶대|싶다(는|고)|(해지|취소|탈퇴|해약)\\s*(했|됐|되었)|끊었|(해지|취소|탈퇴)\\s*말고")
/** 구독이 아니라 결제나 예약, 앱의 기록을 물리는 말. "정기결제 취소"는 구독이다. */
private val purchase = Regex("(결제|주문|예약|배송|승인|구매|환불|일정|알림|알람|기록|입력|저장|등록|회의|약속|이체)\\s*(한\\s*거|된\\s*거|내역|건)?\\s*(을|를|도)?\\s*(좀\\s*)?(취소|중지|정지|중단)")
private val regular = Regex("(정기|자동|구독|유료)\\s*결제")
/** "헬스장 3개월 끊을래"는 새로 등록하겠다는 말이다. */
private val signingUp = Regex("([0-9]+|한|두|세|석|네|넉|여섯|반)\\s*(개월|달|년|회|번|장)(권|치)?\\s*(을|를|만|로|더|씩)?\\s*끊")
/** 이름을 모르는 곳은 이 말이 있어야 구독으로 본다. "담배 끊고 싶어"는 구독이 아니다. */
private val surely = Regex("해지|해약|탈퇴|구독|멤버십|이용권|정기\\s*결제|자동\\s*(결제|갱신)|월정액")
/** 해지하면 손해가 클 수 있어 이 카드로 다루지 않는 계약. */
internal val contract = Regex("적금|예금|청약|통장|계좌|카드|대출|보험|펀드|주식|연금|상조|전세|월세|계약|약정")
/** 이름과 해지해 달라는 말뿐인 문장. */
private val alone = Regex("(.{2,20}?)\\s*(구독|멤버십|이용권|정기\\s*결제|회원권)?\\s*(을|를|은|는|도)?\\s*(좀\\s*)?(해지|해약|탈퇴|(구독|멤버십)\\s*취소)\\s*(좀\\s*)?(해\\s*(줘|주세요|줄래|주라)(요)?|할래(요)?|할게(요)?|하고\\s*싶어(요)?|부탁\\S*)?\\s*[.!~]*")
/** 이름이 아니라 가리키거나 재촉하는 말. */
private val vague = Regex("(거|것|게|걸|앱|서비스|구독)$|^(그|저|이|안|다|좀|또|빨리|당장|얼른|어서|바로|몰래|진짜|정말|제발|우리|내|제|엄마|아빠|다른|전부|모두|싹|무료|체험|ott)(\\s|$)")
/** 이미 해지했다는 말. */
internal val finished = Regex("(해지|취소|탈퇴|해약)\\s*(신청|처리)?\\s*(했|햇|됐|됬|되었|완료)|끊었|끊음")

/** 방법을 묻는 말이 아니라 해지하려는 말인지. */
internal fun wantsCancel(said: String): Boolean {
    val text = said.lowercase()
    return ending.containsMatchIn(text) && !asking.containsMatchIn(text) && !declining.containsMatchIn(text) && !signingUp.containsMatchIn(text) &&
        !purchase.containsMatchIn(regular.replace(text, "구독"))
}

/** 해지 카드가 있는 앱인지. 아이폰 앱은 아직 없어서 순서를 글로 알려 준다. */
internal val Assistant.asksToCancel get() = access != DetectionAccess.NONE

/** 방법을 알려 준 답 아래에 두어 해지 카드로 가는 말. 말한 결제처는 다시 묻지 않게 함께 적는다. */
internal fun Assistant.cancelChoice(name: String, channel: BillingChannel? = null): List<String> = if (!asksToCancel) emptyList() else listOf(when (channel) {
    BillingChannel.GOOGLE_PLAY -> "Google Play에서 결제한 "
    BillingChannel.APPLE -> "App Store에서 결제한 "
    BillingChannel.WEB -> "직접 결제한 "
    BillingChannel.PARTNER -> "통신사로 결제한 "
    BillingChannel.UNKNOWN, null -> ""
} + "$name 해지해 줘")

/** 말에서 찾은 카탈로그의 서비스. 카탈로그의 이름이 없으면 줄여 부르는 말도 본다. "쿠팡 결제 취소"의 쿠팡은 가게다. */
internal fun Assistant.cancelServicesIn(asked: String): List<String> = dictation.servicesIn(asked).ifEmpty { listOfNotNull(nicknamedService(asked).takeUnless { purchase.containsMatchIn(asked) }) }

/** 해지하려는 말이면 해지할지 묻는 카드나, 물을 것이 없는 까닭을 답한다. 구독이 아닌 것과 방법을 묻는 말은 null이다. */
internal fun Assistant.cancelTalk(asked: String, text: String, previous: Topic?): ConversationReply? {
    if (!asksToCancel || !wantsCancel(text)) return null
    // "넷플릭스 말고 티빙 해지해 줘"는 뒤의 이름만 해지하려는 말이다.
    val said = asked.substringAfterLast("말고")
    val key = IntentModel.compactQuery(text.substringAfterLast("말고"))
    val note = if (Regex("환불|위약금|환급").containsMatchIn(text)) " 환불과 위약금은 약관과 이용 기간에 따라 달라서 결제처에서 확인해야 해요." else ""
    fun ask(target: CancelTarget, channel: BillingChannel?) = ask(target, channel, note)

    val services = cancelServicesIn(said)
    val mention = names.mentioned(key)
    val own = samples.orEmpty().filter { it.service == CUSTOM_SERVICE && it.name in mention.names }
    if (services.size + own.map { it.name }.distinct().size > 1) return ConversationReply(Reply("한 곳씩 해지할게요", "해지하는 곳이 서로 달라요. 먼저 해지할 구독을 골라 주세요.",
        choices = (services.map(::serviceName) + own.map { it.name }.distinct()).take(3).flatMap { cancelChoice(it) }), null)
    services.singleOrNull()?.let { id -> return ask(target(id, samples.orEmpty()).run { CancelTarget(name, id, mention.select(items)) }, channelIn(text)) }
    // "한빛웹툰"의 웹은 결제처가 아니다.
    fun paid(name: String) = channelIn(text.replace(name, " ", ignoreCase = true))
    if (own.isNotEmpty()) return own.first().name.let { ask(CancelTarget(it, null, own), paid(it)) }
    // 통신비와 보험료처럼 구독이 아닌 고정비는 원래 안내가 맡는다.
    if (fixedBills.keys.any { it in text } || "고정비" in text) return null
    cancelPlaceIn(said)?.let { (place, rest) -> return ask(CancelTarget(place.name, null, emptyList()), channelIn(rest)) }
    if (contract.containsMatchIn(said)) return ConversationReply(Reply("그건 여기서 해지하지 않아요", "보험과 금융 상품, 카드, 약정은 해지하면 손해가 생길 수 있어요. 가입한 회사에 남은 기간과 돌려받을 돈을 먼저 물어보세요."), null)
    val named = dictation.namesIn(said).filterNot { name -> surely.containsMatchIn(name) || IntentModel.compactQuery(name) in stores || name.endsWith(" 수") }
    fun sureOf(name: String) = likely(asked, name) ?: 0.0
    if (named.isEmpty()) before(previous)?.let { return ask(it, channelIn(text)) }
    if (!surely.containsMatchIn(text)) return null
    // 이름인지 확실하지 않은 말은 카드에 적지 않고 되묻는다.
    (alone.matchEntire(said.trim())?.groupValues?.get(1)?.takeIf { !vague.containsMatchIn(it) && !PrivateInput.mayContainSecret(it) && sureOf(it) >= 0 }
        ?: named.singleOrNull()?.takeIf { !vague.containsMatchIn(it) && namedIn(asked, it) && (nounLike(it) || sureOf(it) >= 2.5) })
        ?.let { return ask(CancelTarget(it, null, emptyList()), paid(it)) }
    return whichToCancel(channelIn(text))
}

private fun Assistant.ask(target: CancelTarget, channel: BillingChannel?, note: String = "") =
    cancelAsk(target, records, now, channel, note).let { ConversationReply(it, it.cancel?.let(Topic::Ending) ?: target.topic(this)) }

/** "제일 비싼 구독 해지해줘"처럼 셈으로 고른 구독 하나를 해지할지 묻는다. 고른 것이 없으면 null이다. */
internal fun Assistant.cancelPicked(asked: String, picked: Topic?): ConversationReply? =
    if (!asksToCancel || !wantsCancel(asked)) null else before((picked as? Topic.Kept)?.topic ?: picked)?.let { ask(it, null) }

/** 해지하려는 것은 알지만 무엇인지 모를 때. 해지 카드가 없는 앱이면 null이다. */
internal fun Assistant.whichToCancel(channel: BillingChannel? = null): ConversationReply? {
    if (!asksToCancel) return null
    val mine = samples.orEmpty().filter { !it.fixed }.map { it.name }.distinct()
    return ConversationReply(Reply("어떤 구독을 해지할까요?", if (mine.isEmpty()) "‘넷플릭스 해지해 줘’처럼 이름을 함께 말해 주세요." else "아래에서 고르거나 이름을 말해 주세요. 적어 두지 않은 구독도 돼요.",
        AssistantLink.Services, choices = mine.take(4).flatMap { cancelChoice(it, channel) }), null)
}

private val stores = setOf("구글", "구글플레이", "플레이스토어", "구글플레이스토어", "googleplay", "애플", "앱스토어", "애플앱스토어", "appstore", "아이폰")
/** 이름 없이 해지를 마쳤다고만 하는 말. */
private val doneIt = Regex("(응|네|다|방금|이미|이제|지금)*(해지|취소)?(다)?(했|마쳤|끝냈|끝났)(어|어요|습니다|음|다|지)")
/** 결제처를 고르는 말이 아닌 것. "구글 플레이에서 해지했어"는 기록하려는 말이다. */
private val notPaidAt = Regex("해지|해약|취소|탈퇴|끊|얼마|언제|며칠|몇")

/** 해지 카드가 나온 뒤의 말. "응"으로는 시작하지 않고, 결제처를 말하면 카드에 담는다. 다른 말이면 null이다. */
internal fun Assistant.cancelAnswer(asked: String, ending: Topic.Ending): ConversationReply? {
    when (dictation.decide(asked)?.act) {
        Act.ACCEPT -> return ConversationReply(Reply("카드에서 골라 주세요", "해지는 되돌리기 어려워서 말로는 시작하지 않아요. 카드의 ‘해지하기’를 눌러 주세요."), ending)
        Act.DECLINE -> return ConversationReply(kept, null)
        else -> Unit
    }
    val offer = ending.offer
    if (Regex("되돌려|되돌리|원래대로").containsMatchIn(asked)) return ConversationReply(Reply("카드에서 되돌릴 수 있어요", "해지 기록을 남긴 카드의 ‘되돌리기’를 눌러 주세요."), ending)
    if (doneIt.matches(IntentModel.compactQuery(asked))) return respond("${offer.name} 해지했어", null)
    if (declining.containsMatchIn(asked) && !finished.containsMatchIn(asked)) return ConversationReply(kept, null)
    val channel = channelIn(asked)
    if (channel == null || notPaidAt.containsMatchIn(asked) || asking.containsMatchIn(asked) || cancelPlaceIn(asked) != null) return null
    return offer.copy(channel = channel).let { ConversationReply(Reply("결제처를 바꿨어요", "고르기 전에는 아무 화면도 열지 않아요.", cancel = it), Topic.Ending(it)) }
}

private val kept = Reply("그대로 둘게요", "해지하지 않았고 기록도 그대로예요.")

/** 해지 카드 다음에 이어 묻는 말의 주제. */
internal fun Assistant.subject(ending: Topic.Ending): Topic? = ending.offer.let { offer ->
    offer.serviceId?.let(Topic::Service) ?: samples.orEmpty().find { it.id == offer.chargeId }?.let { topic(Focus(About.Charges(listOf(it.id), it.name), Ask.AMOUNT)) }
}

private fun serviceName(id: String) = subscriptionServices.first { it.id == id }.name
private fun target(id: String, items: List<SampleCharge>) = CancelTarget(serviceName(id), id, items.filter { it.service == id })
private fun CancelTarget.topic(assistant: Assistant): Topic? = serviceId?.let(Topic::Service)
    ?: items.takeIf { it.isNotEmpty() }?.let { assistant.topic(Focus(About.Charges(it.map { item -> item.id }, name), Ask.AMOUNT)) }

/** "그거 해지할래"가 가리키는, 바로 앞에서 말한 구독 하나. 고정비 묶음이나 결제처를 가리키면 null이다. */
private fun Assistant.before(previous: Topic?): CancelTarget? {
    val id = (previous as? Topic.Service)?.id ?: (previous as? Topic.Stopping)?.id
    if (id != null) return target(id, samples.orEmpty())
    val about = (focus(previous)?.about as? About.Charges)?.takeIf { !it.group } ?: return null
    val items = charges(about.ids)
    val first = items.map { it.service to it.name }.distinct().singleOrNull() ?: return null
    return if (first.first == CUSTOM_SERVICE) CancelTarget(first.second, null, items) else if (first.first in IntentModel.serviceAliases) target(first.first, items) else null
}
