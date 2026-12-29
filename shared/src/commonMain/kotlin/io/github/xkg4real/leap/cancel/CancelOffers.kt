package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.objectMark
import io.github.xkg4real.leap.assistant.topicMark
import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.validTaskTitle
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.GUIDE_LABEL
import io.github.xkg4real.leap.followup.LedgerView
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.carrierSteps
import io.github.xkg4real.leap.followup.storeRoute
import io.github.xkg4real.leap.followup.subscriptionServices

/** 해지하려는 구독. [items]는 등록한 정기지출이고 계정이 여럿이면 모두 있다. 하나만 골랐으면 [accounts]가 더 크다. */
internal class CancelTarget(val name: String, val serviceId: String?, val items: List<SampleCharge>, val accounts: Int = items.size)

/**
 * 비서가 해지 카드를 띄울 때 부른다. 카드를 띄울 수 있으면 답에 [Reply.cancel]이 있고, 이미 신청했거나 끝난 상품이면 그렇다고 말하는 답이다.
 * [chargeId]를 알면 그 정기지출을, 모르면 [name]으로 찾는다. 등록하지 않은 이름도 된다.
 */
internal fun cancelAsk(ledger: LedgerView, today: LocalDate, name: String, chargeId: String? = null, channel: BillingChannel? = null): Reply =
    cancelAsk(target(ledger, today, name, chargeId), ledger.records, today, channel)

internal fun cancelOffer(ledger: LedgerView, today: LocalDate, name: String, chargeId: String? = null, channel: BillingChannel? = null): CancelOffer =
    cancelOffer(target(ledger, today, name, chargeId), ledger.records, channel)

private fun target(ledger: LedgerView, today: LocalDate, name: String, chargeId: String?): CancelTarget {
    val charges = MonthSchedule(ledger.expenses, today).charges
    val one = charges.find { it.id == chargeId }
    if (one != null) return CancelTarget(one.name, one.service.takeIf { it != CUSTOM_SERVICE }, listOf(one), charges.count { it.service == one.service })
    val key = IntentModel.compactQuery(name)
    val own = charges.filter { key == IntentModel.compactQuery(it.name) || key == IntentModel.compactQuery(it.title) }
    val id = own.firstOrNull { it.service != CUSTOM_SERVICE }?.service ?: knownService(key) ?: nicknamedService(name)
        ?: knownService(planWords.replace(key, "")).takeIf { own.isEmpty() && cancelPlace(name) == null }
    return when {
        id != null -> CancelTarget(subscriptionServices.first { it.id == id }.name, id, own.ifEmpty { charges.filter { it.service == id } })
        own.isNotEmpty() -> CancelTarget(own.first().name, null, own)
        else -> cancelPlace(name)?.target(charges) ?: CancelTarget(name, null, emptyList())
    }
}

private fun knownService(key: String): String? = subscriptionServices.find { IntentModel.compactQuery(it.name) == key }?.id
    ?: IntentModel.serviceAliases.entries.firstOrNull { key in it.value }?.key

/** "Spotify Premium"처럼 이름 뒤에 붙는 요금제와 구독이라는 말. */
private val planWords = Regex("(프리미엄|premium|스탠다드|standard|베이직|basic|광고형|구독|멤버십|이용권|요금제)+$")

/** 직접 "노션"이라고 적은 항목은 Notion이다. 지울 때 찾을 수 있게 적은 이름으로 부른다. */
internal fun CancelPlace.target(charges: List<SampleCharge>): CancelTarget {
    val own = charges.filter { it.service == CUSTOM_SERVICE && cancelPlace(it.name) == this }
    return CancelTarget(own.firstOrNull()?.name ?: name, null, own)
}

/** 무엇을 해지할지 모를 때. */
internal val askName = Reply("어떤 구독을 해지할까요?", "‘넷플릭스 해지해 줘’처럼 이름을 함께 말해 주세요.")

/** 해지하면 손해가 클 수 있어 이 카드로 다루지 않는 계약. */
internal val contract = Regex("적금|예금|청약|통장|계좌|카드|대출|보험|생명(?!의)|화재|실비|실손|펀드|주식|연금|상조|전세|월세|계약|약정")
/** 이름이 계약으로 끝날 때만 본다. "주식정보앱"은 구독이다. */
private val contractName = Regex("(${contract.pattern})(료|금)?$")
internal val notHere = Reply("그건 여기서 해지하지 않아요", "보험과 금융 상품, 카드, 약정은 해지하면 손해가 생길 수 있어요. 가입한 회사에 남은 기간과 돌려받을 돈을 먼저 물어보세요.")

/** 해지할지 묻는 답. 끝난 상품과 이미 신청했다고 적은 구독은 다시 묻지 않는다. [note]는 카드 위에 덧붙일 말이다. */
internal fun cancelAsk(target: CancelTarget, records: List<FollowUp>, today: LocalDate, channel: BillingChannel?, note: String = ""): Reply {
    val name = target.name
    if (name.isBlank()) return askName
    // 카탈로그에 없는 번호는 전기요금 같은 고정비다.
    if (subscriptionServices.none { it.id == target.serviceId } && (target.serviceId != null || contractName.containsMatchIn(name))) return notHere
    cancelPlace(name)?.let { place -> place.endedReply(today, target.items.firstOrNull()?.name) }?.let { return it }
    val open = records.filter { it.serviceId == target.serviceId && (it.outcome == Outcome.WAITING || it.outcome == Outcome.CHARGED) }
    // 계정이 둘이면 하나를 신청한 뒤에 나머지를 물을 수 있다. 기록에는 계정이 없어 확인할 날로 가린다.
    val last = if (open.size >= maxOf(1, target.accounts)) open.maxBy { it.requestedDay } else target.items.singleOrNull()?.next?.let { due -> open.find { it.dueDay == due } }
    if (last != null) {
        return Reply("$name${topicMark(name)} 이미 해지를 신청했다고 적어 뒀어요",
            "해지 신청일 ${fullDate(last.requestedDay)}\n확인할 날 ${fullDate(last.dueDay)}\n" +
                if (last.outcome == Outcome.CHARGED) "그 뒤에 또 결제됐다고 적은 기록이에요. 기록에서 문의할 문구를 볼 수 있어요." else "그날이 지나면 또 결제됐는지 확인해 주세요.",
            AssistantLink.Review(last.id), choices = listOf("$name 해지 방법 알려줘"))
    }
    return Reply("해지하기 전에 확인해 주세요", "고르기 전에는 아무 화면도 열지 않아요.$note", cancel = cancelOffer(target, records, channel))
}

/** 끝난 상품이라고 알리는 답. [registered]는 정기지출에 적어 둔 이름이다. */
internal fun CancelPlace.endedReply(today: LocalDate, registered: String?): Reply? = endedOn(today)?.let { title ->
    Reply(title, steps.joinToString("\n") + if (registered != null) "\n적어 둔 기록은 ‘$registered 지워줘’라고 말하면 지워 드려요." else "")
}

internal fun cancelOffer(target: CancelTarget, records: List<FollowUp>, said: BillingChannel?): CancelOffer {
    val one = target.items.singleOrNull()
    val rows = when {
        one == null -> target.items.map { it.title to it.cost }
        one.included -> listOf("금액" to one.cost)
        else -> listOfNotNull(("계정" to one.label).takeIf { one.label.isNotEmpty() }, "금액" to one.cost,
            one.next?.let { (if (one.trial) "체험이 끝나고 처음 결제되는 날" else "다음 결제일") to fullDate(it) },
            "1년에 줄어드는 금액" to one.currency.format(one.yearly))
    }
    val channel = said ?: records.filter { it.serviceId == target.serviceId }.map { it.channel }.distinct().singleOrNull()
        // 고정비로 적은 것과 파는 곳이 하나인 것은 스토어에서 결제하지 않는다.
        ?: BillingChannel.WEB.takeIf { cancelPlace(target.name)?.alone == true || target.serviceId == null && target.items.isNotEmpty() && target.items.all { it.fixed } }
    return CancelOffer(target.name, target.serviceId, one?.id, channel, rows, one?.next)
}

private val SampleCharge.cost get() = if (included) "다른 요금에 포함" else rate

/** 카드의 제목. 영어 이름 뒤에는 조사를 붙이지 않는다. */
val CancelOffer.question get() = name + (if (name.last() in '가'..'힣') objectMark(name) else "") + " 해지할까요?"

internal val CancelOffer.route get() = subscriptionServices.find { it.id == serviceId }?.routes?.find { it.channel == channel }

/** ‘해지하기’를 고르면 할 일. 결제처를 고르기 전에는 결제처를 찾는 순서다. */
fun cancelWay(offer: CancelOffer): CancelWay {
    val place = if (offer.serviceId == null) cancelPlace(offer.name) else null
    val route = offer.route ?: if (offer.channel == BillingChannel.GOOGLE_PLAY || offer.channel == BillingChannel.APPLE) storeRoute(offer.channel, offer.name) else null
    return when {
        route?.url != null -> CancelWay.Open(route.url, route.linkLabel, route.steps)
        // 앱이 화면을 모르면 사용자가 적은 사이트를 연다. 결제처를 바꿔도 적은 사이트는 남아 있다.
        route != null && (offer.channel != BillingChannel.WEB || offer.site == null) -> CancelWay.Guide(cancelRequest(offer), route.steps)
        offer.channel == BillingChannel.PARTNER -> CancelWay.Guide(cancelRequest(offer), carrierSteps(offer.name))
        offer.channel != BillingChannel.WEB -> CancelWay.Guide(cancelRequest(offer), listOf(
            "영수증이나 카드 명세서에서 실제로 청구한 곳을 찾으세요.",
            "Google Play나 Apple이 보이면 결제처를 그 스토어로 바꾸고, 아니면 가입한 곳에서 해지하세요."))
        place?.mail != null -> CancelWay.Mail(place.mail, "Cancel my ${offer.name} subscription", cancelRequestInEnglish(offer), place.steps)
        place?.url != null -> CancelWay.Open(place.url, place.label, place.steps)
        offer.site != null -> CancelWay.Open("https://${offer.site}/", "${offer.site} 열기", listOf(
            "${offer.site}에 로그인하세요.", "계정이나 내 정보, 결제 화면에서 구독이나 멤버십을 찾으세요.", "해지를 마쳤다는 화면이나 메일을 남겨 두세요."))
        else -> CancelWay.Guide(cancelRequest(offer), place?.steps ?: askingSteps)
    }
}

/** 서비스에 직접 결제했는데 해지할 화면을 모르는 구독인지. 이때만 결제한 사이트를 묻는다. */
val CancelOffer.lacksSite get() = channel == BillingChannel.WEB && cancelWay(copy(site = null)) is CancelWay.Guide

/** "https://www.Example.com/plans"처럼 적은 주소에서 사이트의 이름만 꺼낸다. 사이트의 이름이 아니면 null이다. */
fun siteIn(typed: String): String? {
    val host = typed.trim().lowercase().removePrefix("https://").removePrefix("http://").substringBefore('/').substringBefore('?').substringBefore('#').trimEnd('.')
    val labels = host.split('.')
    return host.takeIf { labels.size >= 2 && host.length <= 253 && labels.all(siteLabel::matches) && (labels.last().all { it in 'a'..'z' } && labels.last().length >= 2 || labels.last() == "한국") }
}

private val siteLabel = Regex("[a-z0-9가-힣]([a-z0-9가-힣-]{0,61}[a-z0-9가-힣])?")

/** 고르면 무엇이 일어나는지 한 줄로. */
val CancelWay.promise get() = when (this) {
    is CancelWay.Open -> if (label.endsWith(GUIDE_LABEL)) "공식 해지 안내를 열어요. 안내를 보고 직접 해지해 주세요."
        else "${label.removeSuffix(" 열기").removeSuffix(" 화면")} 화면을 열어요. 마지막 버튼은 직접 눌러 주세요."
    is CancelWay.Mail -> "해지 요청을 메일 앱에 써 둬요. 보내기는 직접 눌러 주세요."
    is CancelWay.Guide -> "해지하는 순서와 보낼 문구를 알려드려요. 신청은 직접 해 주세요."
}

/** 고객센터에 보낼 짧은 문구. 가입한 이메일은 사용자가 채우고, 계좌와 카드 번호는 묻지 않는다. */
private fun cancelRequest(offer: CancelOffer) = "안녕하세요. ${offer.name} 해지를 신청합니다. 더 결제되지 않게 처리해 주세요.\n" +
    (offer.due?.let { "다음 결제 예정일: ${fullDate(it)}\n" } ?: "") + "가입한 이메일: "

/** 메일을 받는 곳이 영어로만 답하는 회사다. */
private fun cancelRequestInEnglish(offer: CancelOffer) = "Hello. Please cancel my ${offer.name} subscription and stop all future charges.\n" +
    (offer.due?.let { "Next billing date: ${LocalDate.ofEpochDay(it)}\n" } ?: "") + "Account email: "

/**
 * 해지를 마쳤다고 했을 때 남길 기록. 카탈로그에 없는 구독과 결제처를 모르는 구독은 해지 기록에 담을 수 없어 확인할 일로 남긴다.
 * 다음 결제일을 물어야 하면 null이다.
 */
fun CancelOffer.record(today: LocalDate): Entry? {
    val day = today.toEpochDay()
    if (channel != null && channel != BillingChannel.UNKNOWN && route != null)
        return due?.let { Entry.Stop(checkNotNull(serviceId), channel, day, maxOf(it, day)) }
    // 결제일을 모르면 매달 내는 구독이 한 번 더 돌아올 때까지 기다린다.
    return Entry.Task(null, "$name 결제가 멈췄는지 확인".takeIf(::validTaskTitle) ?: "해지한 구독 결제가 멈췄는지 확인",
        maxOf(due ?: today.plusMonths(1).toEpochDay(), day), monthly = false)
}
