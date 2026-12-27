package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.storeRoute
import io.github.xkg4real.leap.followup.subscriptionServices

/** 지금 상황에서 먼저 살펴볼 일. 오늘 화면의 제안과 같은 것이고 대화는 순서를 다시 매기지 않는다. */
data class Advice(val id: String, val title: String, val reason: String, val action: String)

internal const val STATUS_QUESTION = "지금 재정 상태 어때?"
const val FIRST_QUESTION = "지금 뭐부터 챙겨야 해?"

private val stopping = Regex("해지|취소|끊|탈퇴|중지|정지|그만\\s*(쓰|보|듣|내|구독|두)|구독\\s*안\\s*(하|할)|자동\\s*(갱신|결제)[을를]?\\s*(끄|꺼|막)")
// 기록, 절약액, 재청구를 묻는 말은 따로 답한다.
private val otherStop = Regex("(두\\s*번|또|다시|재)\\s*\\S{0,8}\\s*(결제|청구|나갔|빠져|긁)|재청구|재결제|(해지|취소|탈퇴)\\s*(했나|했던가|했었나|한\\s*거\\s*(맞|같))|얼마|아껴|아낄|절약|기록|내역|언제|날짜|" +
    "(해지|취소|탈퇴)[가-힣]*(는데|지만)\\s.*(결제|청구|나갔|빠져|나가|긁)|초안|문구|문의")
private val bareStop = Regex("(그럼|그러면|그런데|그냥)?(그거|그것|그건|이거|이건|그서비스|그구독)?[은는을를도]?(좀|바로|지금|당장)?(어떻게|어디서)?(해지|취소|끊|탈퇴|중지|정지)[가-힣]*")
private val doForMe = Regex("(해지|취소|탈퇴|중지)\\s*(좀\\s*)?(해\\s*(줘|주|줄|라|달)|부탁|시켜)|끊어\\s*(줘|주)|대신")
private val refund = Regex("환불|위약금|환급")

private val steps = { list: List<String> -> list.withIndex().joinToString("\n") { (index, step) -> "${index + 1}. $step" } }

/**
 * 해지 방법. 금액이 아닌 정해진 안내라서 모르는 낱말이 섞여 있어도 서비스와 결제처를 알아들었으면 답한다.
 * "스포티파이를 구글 플레이로 구매했는데 어떻게 해지해?"처럼 결제처까지 말하면 그 순서를 바로 보여 준다.
 */
internal fun Assistant.cancelReply(asked: String, previous: Topic?): ConversationReply? {
    val text = IntentModel.everyday(asked)
    val waiting = previous as? Topic.Stopping
    if (waiting != null) channelIn(text, waiting.id)?.let { return guide(waiting.id, it, asked) }
    if (waiting != null && Regex("모르|모름|글쎄|기억").containsMatchIn(text)) return guide(waiting.id, BillingChannel.UNKNOWN, asked)
    if (!stopping.containsMatchIn(text) || "끊" in text && text.lowercase().money().isNotEmpty() || otherStop.containsMatchIn(text)) return null
    val found = dictation.servicesIn(asked)
    val channel = channelIn(text)
    if (found.size > 1) return ConversationReply(Reply("한 곳씩 알려드릴게요", "해지하는 곳이 서비스마다 달라요. 먼저 볼 서비스를 골라 주세요.",
        choices = found.take(3).map { id -> "${subscriptionServices.first { it.id == id }.name} 해지 방법 알려줘" }), null)
    // "그거 해지해 줘"는 바로 앞에서 물은 서비스를 가리킨다. 다른 이름이 섞이면 잇지 않는다.
    val id = found.singleOrNull() ?: (previous as? Topic.Service)?.id?.takeIf { bareStop.matches(IntentModel.compactQuery(text)) }
    if (id != null) return guide(id, channel ?: recorded(id), asked)
    // 직접 추가한 항목과 고정비는 원래 안내가 맡는다.
    if (names.mentioned(IntentModel.compactQuery(text)).names.isNotEmpty() || fixedBills.keys.any { it in text } || "고정비" in text) return null
    if (channel == BillingChannel.GOOGLE_PLAY || channel == BillingChannel.APPLE) return ConversationReply(Reply("${channel.label}에서 해지하는 방법",
        steps(storeRoute(channel, "해지할").steps) + "\n" + direct(text), AssistantLink.Services), null)
    val other = dictation.namesIn(asked).filterNot { name -> stopping.containsMatchIn(name) || name.split(" ").all(::plainWord) }.singleOrNull() ?: return null
    return ConversationReply(Reply("$other 해지 안내는 아직 없어요",
        "영수증이나 카드 명세서에서 결제처를 먼저 확인해 주세요. Google Play나 App Store로 결제했다면 그 스토어의 구독 목록에서, 아니면 가입한 곳의 계정 화면에서 해지해요.",
        AssistantLink.Services, choices = listOf("Google Play에서 해지하는 방법", "App Store에서 해지하는 방법")), null)
}

private fun direct(text: String) = if (doForMe.containsMatchIn(text)) "대신 해지할 수는 없어요. 위 순서대로 직접 신청해 주세요."
    else "해지는 결제처에서 직접 신청해야 해요. 앱 삭제만으로는 해지되지 않아요."

// "서비스 직접 결제"는 이미 결제라는 말로 끝난다.
private val BillingChannel.paid get() = label.removeSuffix(" 결제") + " 결제"

private fun Assistant.guide(id: String, channel: BillingChannel?, asked: String): ConversationReply {
    val service = subscriptionServices.first { it.id == id }
    val text = IntentModel.everyday(asked)
    val money = if (refund.containsMatchIn(text)) "\n환불과 위약금은 약관과 이용 기간에 따라 달라서 여기서 계산하지 않아요. 해지하기 전에 결제처에서 확인해 주세요." else ""
    val route = service.routes.find { it.channel == channel }
    if (route != null) return ConversationReply(Reply("${service.name} 해지 방법",
        (if (channel == BillingChannel.UNKNOWN) "" else "${route.channel.paid} 기준이에요.\n") + steps(route.steps) + "\n" + direct(text) + money,
        AssistantLink.Guide(id, channel)), Topic.Service(id))
    val lead = if (channel == null) "" else "${channel.paid} 안내는 따로 없어요. "
    return ConversationReply(Reply("${service.name} 해지 방법",
        "${lead}어디서 결제했는지에 따라 해지하는 곳이 달라요. 영수증이나 카드 명세서에 적힌 결제처를 알려 주세요. " + direct(text) + money,
        AssistantLink.Guide(id), choices = service.routes.mapNotNull { said[it.channel] }), Topic.Stopping(id))
}

internal val said = mapOf(BillingChannel.GOOGLE_PLAY to "Google Play에서 결제했어", BillingChannel.APPLE to "App Store에서 결제했어",
    BillingChannel.WEB to "서비스에서 직접 결제했어", BillingChannel.PARTNER to "통신사나 제휴사로 결제했어", BillingChannel.UNKNOWN to "어디서 결제했는지 모르겠어")

private val goalProgress = Regex("(이|내|나의|우리)?목표(의)?(진행상황|진행률|달성률|현황|진척도|상황)?[을를은는이가]?(어때|어떻게돼|어떻게돼가|어디까지왔어|얼마나왔어|얼마(나)?남았(어|지|나)|얼마(나)?모았(어|지|나)|알려줘|보여줘|알려주세요|보여주세요)?")
// 목표액과 기한은 목표 화면의 계산만 사용한다. 여러 목표가 있을 때 하나를 임의로 고르지 않는다.
private val goalPace = Regex(
    "(이|내|그)?목표(금액|액)?[을를]?(달성|이루|채우|모으|맞추)(하려면|려면|기위해|기위해서|하기위해|하기위해서)" +
        "((매월|매달|한달에|월)?얼마(나|를|씩)?|(매월|매달|한달에|월)얼마(나|를|씩)?)(저축|모아야|저금|넣어야)(해야|해)?(해|돼|하나요|되나요|할까|될까)?")
private val goalHow = Regex("목표[는은]?어떻게(계산|확인|재)(해|하는거야|돼)?")

/** 목표가 하나면 바로, 여러 개면 이름을 말한 것만 답한다. 이름이 없으면 모두 보여 주고 고르게 한다. */
internal fun Assistant.goalReply(asked: String, previous: Topic?): ConversationReply? {
    val text = IntentModel.compactQuery(asked)
    if (goalHow.matches(text)) return ConversationReply(Reply("목표 종류에 따라 기준이 달라요",
        "저축은 연결한 일정에서 직접 확인한 금액을, 지출과 구독 상한은 이번 달 등록한 금액이나 개수를 비교해요.", AssistantLink.Goals), previous as? Topic.Goal)
    val named = goals.filter { goal -> IntentModel.compactQuery(goal.title).let { it.length >= 2 && it in text } }
        .ifEmpty { if ("목표" in text || Regex("모으는(거|것|게|중)|(가려면|사려면|하려면|모으려면|채우려면).*(얼마|더|모자|부족|필요)").containsMatchIn(text)) goals.filter { goal -> goal.title.split(" ").any { it.length >= 2 && IntentModel.compactQuery(it) in text } } else emptyList() }
        .let { found -> found.filter { goal -> found.none { it !== goal && goal.title in it.title } } }
    val general = goalProgress.matches(text) || goalPace.matches(text) || "목표" in text && Regex("모자라|부족|얼마(나)?(남|더)|남은").containsMatchIn(text)
    val aboutNamed = named.isNotEmpty() && ("목표" in text || Regex("얼마(나)?(남|모았|모였|더)|남은|남았|진행|달성|현황|기한|언제까지|모으기로|어디까지|더있어야|더필요|모자라|부족|채우려면").containsMatchIn(text)) &&
        !names.items.any { it in text }
    if (!general && !aboutNamed) return null
    val goal = named.singleOrNull() ?: goals.singleOrNull() ?: goals.find { it.id == (previous as? Topic.Goal)?.id && named.isEmpty() }
    if (goal != null) return ConversationReply(Reply(goal.title, goal.detail, AssistantLink.Goal(goal.id)), Topic.Goal(goal.id))
    if (goals.isEmpty()) return ConversationReply(Reply("아직 정한 목표가 없어요",
        "‘내년 6월까지 여행 자금 300만원 모으고 싶어’처럼 말하면 목표로 적어 드려요.", AssistantLink.Goals), null)
    return ConversationReply(Reply("목표 ${goals.size}개가 있어요", goals.take(5).joinToString("\n") { "${it.title} · ${it.detail.substringAfterLast("\n")}" },
        AssistantLink.Goals, choices = goals.take(3).map { "${it.title} 목표 얼마나 남았어?" }), null)
}

private val statusQuestion = Regex("(재정|금융|돈|가계|지출|내)?\\s*(상태|상황|현황|형편)\\s*(은|는|이|가|을|를)?\\s*(어때|어떤|요약|정리|알려|보여|괜찮|한눈|분석|진단|좀|$)|한눈에|브리핑|요약\\s*(해|좀)|재정\\s*(요약|진단|점검)|잘\\s*(하고|쓰고|관리하고)\\s*있")
private val firstQuestion = Regex("(뭐|뭘|무엇|무엇을|어떤\\s*거|어떤\\s*것)\\s*(부터|먼저)|챙(겨야|길|기)|신경\\s*(써야|쓸)|급한\\s*(거|것|일)|제안|조언|(뭐|뭘|무엇을)\\s*(해야|하면|할까)|할\\s*일|놓친|주의할")

/** "뭐부터 챙겨야 해?"와 "재정 상태 어때?". 등록한 기록에서 계산한 값과 오늘 화면의 제안만 모은다. */
internal fun Assistant.adviceReply(asked: String): ConversationReply? {
    val text = asked.lowercase()
    if (text.money().isNotEmpty()) return null
    val status = statusQuestion.containsMatchIn(text)
    // "줄이려면 뭐부터 볼까", "확인할 구독"처럼 주제가 있는 말은 그 답이 맡는다.
    if (!status && !(firstQuestion.containsMatchIn(text) && !Regex("결제|나가|나갈|빠지|빠질|구독|고정비|통신비|줄이|줄일|아끼|아낄|절약|해지|목표|명세서|추천\\s*종목|투자|주식").containsMatchIn(text))) return null
    val first = advice.take(3)
    val lines = first.mapIndexed { index, it -> "${index + 1}. ${it.title}\n${it.reason}" }
    val more = if (advice.size > 3) "\n오늘 화면에서 나머지 ${advice.size - 3}건도 볼 수 있어요." else ""
    val link = first.firstOrNull()?.let { AssistantLink.Suggestion(it.id, it.title) }
    if (!status) return ConversationReply(if (first.isEmpty()) Reply("지금 급하게 챙길 일은 없어요",
        "등록한 결제일, 만기, ${if (access == DetectionAccess.NONE) "일정을" else "일정과 감지한 결제를"} 살펴봤어요. 기록이 늘어나면 더 자세히 알려드려요.", usesDetection = true)
    else Reply(first.first().title + if (first.size > 1) "부터 살펴보세요" else "", lines.joinToString("\n\n") + more, link, usesDetection = true), null)
    val facts = overview()
    if (facts.isEmpty() && first.isEmpty()) return ConversationReply(Reply("아직 살펴볼 기록이 없어요",
        "‘월급 300만원 25일’, ‘넷플릭스 17,000원 5일’처럼 말해 주세요. 기록하면 남는 돈과 챙길 일을 알려드려요."), null)
    return ConversationReply(Reply("지금까지 기록한 내용이에요", listOf(facts.joinToString("\n"),
        if (first.isEmpty()) "지금 급하게 챙길 일은 없어요." else "먼저 챙길 일\n" + first.joinToString("\n") { "${it.title} · ${it.reason}" },
        "직접 적은 금액과 일정 기준이에요. 실제 계좌 잔액은 읽지 않아요.").filter { it.isNotEmpty() }.joinToString("\n\n"), link, usesDetection = true), null)
}

private val registered = Regex("등록\\s*(된|돼|되어|했|한|해).*(있|거|어|나)|구독\\s*(중|하고).*(\\?|나|야)|있나")
private val confirming = Regex("맞아|맞나|맞지|맞는|이지\\?|인가\\?|아니야\\?|아냐\\?")

/** 이미 답할 수 있는 질문을 다르게 부른 말. */
internal fun renamed(text: String): String? = if (cardBill.matches(text)) "이번 달 지출 분류별로 보여줘" else null

/** "넷플릭스 17,000원 맞아?"처럼 등록한 금액을 확인하는 말. 말한 금액을 되풀이하지 않고 기록을 보여 준다. */
internal fun Assistant.checked(asked: String): String? {
    if (!registered.containsMatchIn(asked) && !(confirming.containsMatchIn(asked) && asked.lowercase().money().isNotEmpty())) return null
    return nearby(asked).first().takeIf { it.endsWith("얼마야?") && it != STATUS_QUESTION && "정기지출" !in it }
}

private val spentMuch = Regex("(너무|많이|왜\\s*이렇게|과소비|펑펑).{0,8}(쓴|썼|쓰는|나간|나갔|나가|나왔)|과소비")
private val short = Regex("(돈|월급|생활비|잔고|통장)\\S*\\s*.{0,8}(부족|모자라|모자란|빠듯|쪼들|없어|텅)|쪼들")
private val better = Regex("(돈|재정|가계|월급|소비|지출|자산)\\S*\\s*.{0,6}(관리|모으|모을|모아|불리|굴리)|(저축|저금|목돈)\\S*\\s*.{0,8}(늘리|늘려|늘릴|더\\s*하|더\\s*할|시작|하고\\s*싶|만들|마련|하려|방법|어떻)")
private val spare = Regex("(뭐|뭘|무엇|어디|어떻게).{0,8}(할까|하지|하면|쓸까|쓰지|넣을까|넣지|좋을까)")
private val cardBill = Regex("(이번달|이달)?(내)?카드(값|대금|청구액|요금)[은는이가]?(얼마|총|나왔|알려|보여)?.*")
private val who = Regex("(너|넌|니|당신|넌뭐|이거|이앱|leap|리프)?[은는이가]?(누구|뭐하는애|정체|ai|인공지능|챗봇|사람|로봇|챗gpt)[가-힣]*")
private val thanks = Regex("(정말|진짜|아주|너무)?(고마워|고맙|감사|땡큐|thankyou|thanks|수고|잘했어|최고|좋아|좋네|굿)[가-힣]*")

private val fixing = Regex("(잘못|틀리|틀린|틀렸|실수).{0,10}(적|쓴|입력|기록|등록|고치|수정|바꾸)|(고치|수정하|바꾸)(려면|는\\s*(법|방법)|고\\s*싶)|(기록|금액|날짜|적은\\s*거).{0,6}(고치|수정|바꾸).{0,4}(어떻|어케|방법|가능|돼)")
private val restoring = Regex("(방금|아까).{0,8}(취소|지워|없던)|복구|되돌|복원|(지우|삭제하)면.{0,12}(돼|되|살|돌아|없어)")
private val helping = Regex("(뭐라고|뭐라|어떻게|어케)\\s*(치|쳐|말하|말해|적으|적어|쓰|써|입력|물어)|사용법|쓰는\\s*(법|방법)|(여기|이거|이\\s*앱).{0,8}(뭐\\s*하는|어떻게)|예시|도움말|뭘\\s*할\\s*수")
private val tidying = Regex("(구독|정기|고정비|지출|나가는\\s*(거|돈|게)).{0,16}(정리|줄이|줄일|많|아까|부담|덜어|쳐내)|(뭐|뭘|뭔가|(어떤|어느|무슨)\\s*(거|걸|구독|것)).{0,8}(해지|끊|줄이|줄일|줄여|정리|없애|취소).{0,12}(좋|까|나아|낫|해야|하지)")

/** 직접 적은 항목을 그만두려는 말. 업체마다 조건이 달라 확인할 것만 알려 준다. */
private fun Assistant.leaving(text: String): ConversationReply? {
    val key = IntentModel.compactQuery(text)
    val name = names.mentioned(key).names.singleOrNull() ?: fixedBills.keys.singleOrNull { it in key } ?: return null
    return ConversationReply(Reply("$name 그만두기 전에 확인하세요", steps(listOf(
        "계약서나 앱에서 남은 기간과 위약금을 확인해요.", "이미 낸 돈을 돌려받을 수 있는지 물어봐요.",
        "다음 결제일 전에 신청하고, 접수됐다는 문자나 메일을 남겨 둬요.")) + "\n조건은 업체마다 달라요. 다 끝나면 ‘$name 지워줘’라고 말해 주세요."), null)
}

/** 정답이 없는 막연한 말. 조언을 지어내지 않고 등록한 기록에서 바로 볼 수 있는 것만 골라 보여 준다. */
internal fun Assistant.looseReply(asked: String): ConversationReply? {
    val text = asked.lowercase()
    val key = IntentModel.compactQuery(asked)
    val money = text.money().isNotEmpty()
    val leave = if (stopping.containsMatchIn(text) && !money) leaving(text) else null
    return when {
        fixing.containsMatchIn(text) -> ConversationReply(Reply("말로 바로 고칠 수 있어요",
            "이름과 바뀐 내용을 말해 주세요. 바뀌기 전과 후를 보여 드리고 확인을 받은 뒤 저장해요.\n넷플릭스 17,000원으로 바꿔줘\n통신비 결제일 25일로 바꿔줘\n멜론 지워줘",
            AssistantLink.Monthly), null)
        restoring.containsMatchIn(text) -> ConversationReply(Reply("저장한 바로 뒤에는 되돌릴 수 있어요",
            "카드의 되돌리기를 누르거나 ‘되돌려줘’라고 말해 주세요. 다른 기록을 바꾼 뒤에는 되돌릴 수 없어 다시 적어야 해요. 내 정보의 데이터 관리에서 백업 파일을 만들어 두면 그때의 기록으로 복원할 수 있어요."), null)
        helping.containsMatchIn(text) -> respond("무엇을 할 수 있어?", null, reading = true)
        leave != null -> leave
        tidying.containsMatchIn(text) -> respond("지출을 줄이려면?", null, reading = true)
        thanks.matches(key) -> ConversationReply(Reply("언제든 말해 주세요", "묻거나, 바뀐 금액을 말하면 돼요."), null)
        who.matches(key) -> ConversationReply(Reply("LEAP의 기기 안 도우미예요", "휴대폰 안에서만 작동하는 규칙과 작은 모델로 답해요. " +
            "외부 AI처럼 무엇이든 알지는 못하지만, 등록한 기록은 정확하게 계산해요."), null)
        cardBill.matches(key) -> null
        money && spare.containsMatchIn(text) -> ConversationReply(Reply("어디에 쓸지는 대신 정하지 않아요",
            "투자 상품이나 종목은 추천하지 않아요. 적어 둔 기록에서 먼저 챙길 일과 남는 돈은 알려드릴 수 있어요.",
            choices = listOf(FIRST_QUESTION, PLAN_QUESTION)), null)
        spentMuch.containsMatchIn(text) && !Regex("어디|뭐에|무엇에").containsMatchIn(text) && !otherTime.containsMatchIn(text) && !outsideTopic.containsMatchIn(text) -> respond(COMPARE_QUESTION, null)
        short.containsMatchIn(text) || better.containsMatchIn(text) -> ConversationReply(ways(), null)
        else -> null
    }
}

/** 월급에서 남는 돈, 금액이 큰 구독, 먼저 챙길 일. 적지 않은 값은 추측하지 않고 알려 달라고 한다. */
private fun Assistant.ways(): Reply {
    val plan = planned
    val steps = buildList {
        add(if (plan == null) "월급과 정기지출을 알려 주면 매달 남는 돈을 계산해요. ‘월급 300만원 25일’처럼 말해 주세요."
            else if (plan.unallocated < 0) "월급보다 등록한 지출과 저축이 ${won(-plan.unallocated)} 많아요. 줄이거나 미룰 항목부터 정해 보세요."
            else "월급에서 등록한 지출과 저축을 빼면 ${won(plan.unallocated)} 남아요. 생활비를 뺀 나머지가 더 모을 수 있는 돈이에요.")
        heaviest?.let { add("가장 큰 구독은 ${it.title} ${it.rate}이에요. 요즘 쓰지 않는다면 해지를 살펴보세요.") }
        advice.firstOrNull()?.let { add("${it.title} · ${it.reason}") }
    }
    return Reply("기록에서 지금 해 볼 수 있는 일이에요", steps.mapIndexed { index, step -> "${index + 1}. $step" }.joinToString("\n") +
        "\n직접 적은 금액 기준이에요.", choices = buildList {
            if (plan != null) add(PLAN_QUESTION)
            if (heaviest != null) add("지출을 줄이려면?")
            if (goals.isEmpty()) add("목표 진행 상황 보여줘")
        }, usesDetection = true)
}

/** 알아듣지 못한 말에서 아는 낱말을 찾아 가까운 질문을 보여 준다. 짐작한 답은 하지 않는다. */
internal fun Assistant.nearby(asked: String): List<String> {
    val text = IntentModel.compactQuery(IntentModel.everyday(asked))
    val service = dictation.servicesIn(asked).singleOrNull()?.let { id -> subscriptionServices.first { it.id == id }.name }
    val bill = fixedBills.keys.singleOrNull { it in text }
    val dear = text.includes("비싸", "비싼", "부담", "아까", "줄이", "줄여", "아끼")
    val own = names.items.firstOrNull { it in text }?.let { key -> names.mentioned(key).names.singleOrNull() }
    // 지난달과의 비교는 결제 알림을 읽을 때만 답한다.
    fun compared(question: String) = question.takeIf { access != DetectionAccess.NONE }
    return when {
        service != null && dear -> listOf("$service 줄이는 방법", "$service 해지 방법 알려줘", "$service 구독료 얼마야?")
        service != null -> listOf("$service 구독료 얼마야?", "$service 결제일 언제야?", "$service 해지 방법 알려줘")
        bill != null -> listOf("$bill 얼마야?", "$bill 결제일 언제야?")
        own != null -> listOf("$own 얼마야?", "$own 결제일 언제야?")
        text.includes("만기") -> listOf(MATURITY_QUESTION, "적금 납입일 알려줘")
        text.includes("모아야", "모으", "모을") -> listOf("목표 진행 상황 보여줘", PLAN_QUESTION)
        "월급" in text || "급여" in text -> listOf(PAY_QUESTION, PLAN_QUESTION)
        text.includes("적금", "저축", "저금", "cma") -> listOf("적금 납입일 알려줘", PLAN_QUESTION)
        text.includes("예금", "자산", "재산", "대출", "투자", "주식", "통장", "잔액", "현금") -> listOf(ASSET_QUESTION, ASSET_CHANGE_QUESTION)
        "목표" in text -> listOf("목표 진행 상황 보여줘")
        "고정비" in text -> listOfNotNull("이번 달 고정비 얼마야?", compared("고정비 지난달이랑 비교해줘"))
        text.includes("구독") -> listOf("이번 달 구독료 얼마야?", "지출을 줄이려면?", "해지 방법 알려줘")
        text.includes("이체", "입금", "출금") -> listOf(BANK_QUESTION)
        text.includes("결제", "지출", "소비", "썼", "쓴", "돈", "카드", "나가") -> listOfNotNull("이번 달 정기지출 얼마야?", compared(COMPARE_QUESTION), "다음 결제는 언제야?")
        else -> listOf(STATUS_QUESTION, FIRST_QUESTION)
    }
}
