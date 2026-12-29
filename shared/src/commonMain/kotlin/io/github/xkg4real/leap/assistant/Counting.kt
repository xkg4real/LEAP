package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.subscriptionServices

private val howMany = Regex("몇이(나|야|냐|지|죠|예요|에요)|몇\\s*(개(?!월)|갠|갭|갤|건|가지|종류|군데|곳|번(?!째|호)|차례|회(?!사))|개수|갯수|가짓수|건수|(구독|고정비|지출|결제|목표|자산|서비스)\\S?\\s*(수|숫자)(?![가-힣])|(구독|고정비|지출|결제|목표|자산|서비스)\\S?\\s*(수|숫자)(가|는|를|만|도)|구독[을를]?\\s*얼마나\\s*(많이\\s*)?(하|있)")
/** "구독료가 몇이야"는 몇 개인지가 아니라 얼마인지를 묻는다. */
private val howMuch = Regex("(료|비|세|금액|요금|월급|급여|봉급|가격|값|돈|잔액|총액|합계|보험)(이|가|은|는|을|를|도|만)?\\s*(총|다|전부|모두|대략|대체|도대체)?\\s*몇이(나|야|냐|지|죠|예요|에요)")
/** 금액을 "몇"으로 물은 말을 "얼마"로 바꾼다. */
internal fun asksHowMuch(asked: String) = howMuch.replace(asked) { it.value.replace("몇이", "얼마") }
private val times = Regex("몇\\s*(번|차례|회)")
private val list = Regex("뭐\\s*뭐|뭐가?\\s*(들어|등록|있|나가|빠지)|뭘\\s*(구독|내고|쓰고)|(무슨|어떤)\\s*(구독|고정비|서비스)|목록|어디\\s*어디|리스트|나열|이름(들)?\\s*(좀\\s*)?(알려|말해|보여|뭐)|(뭐|무엇|어디)\\S*\\s*(돈\\s*(을|이)?\\s*)?(내고|나가고|빠지고|빠져나가고)\\s*있|쭉\\s*(불러|말해|알려|보여)|읊|(다|전부|모두|싹)\\s*(좀\\s*)?(보여|불러|알려|말해)|볼\\s*(수|래)|" +
    "뭐(임|야|지|예요|에요|냐|니|죠|더라|였지|였죠|였나|였더라|였어)?(요)?\\s*[?.!~]*$|(구독|고정비|목표|정기\\s*(지출|결제)|자산|(세운|정한|세워\\s*둔|적은|적어\\s*둔|등록한|등록해\\s*둔|가입한)\\s*(거|것|게))\\S?\\s*(하나라도\\s*|아직\\s*|좀\\s*)?있(어|나|니|냐|지|는지|을까|었)")
/** 목록이 아니라 다른 것을 물은 말. */
private val otherAsk = Regex("얼마|얼만|언제|며칠|몇\\s*일|결제일|비싼|비싸|싼|큰|크게|많이|제일|가장|젤|적은\\s*(게|거|것)|작은|순서|순위|줄이|줄일|줄여|아끼|아낄|아껴|절약|끊는|끊을|끊어|끊으|해지\\s*(방법|하는|하려|하면|할)|비교|보다|합계|총액|금액|요금|구독\\s*(료|비)|" +
    "방법|어떻게|추천|겹치|중복|만기|감지|확인할|올랐|오른|인상|안\\s*(쓰|보|듣)|쓸데|필요|연간|[1일]\\s*년|분기|체험|무료")
/** 센 다음에 할 일을 묻는 말. 개수로 답하면 물은 것이 아니다. */
private val beyond = Regex("줄이|줄일|줄여|끊는|끊을|끊어야|끊으면|해지하면|해지해야|정리\\s*(할|하면|하는|하고|하려|해야)|확인할|중복|두\\s*번\\s*(결제|빠|나)|감지|적당|적정|평균")
/** "뭐에 돈 내고 있어", "돈 나갈 데가 몇 곳이야"처럼 묶음 이름 없이 정기지출을 가리키는 말. */
private val paying = Regex("(뭐|무엇|어디)\\S*\\s*(돈\\s*(을|이)?\\s*)?(내고|나가고|빠지고|빠져나가고)\\s*있")
private val outgoing = Regex("(나가는|나갈|빠지는|빠질|내는|낼)\\s*(데|곳|거|것|게)")
private val stopped = Regex("(해지|취소|탈퇴)\\s*(한|했던|된)\\s*(구독|서비스|거|것|게|곳|적)|끊(은|었던)\\s*(구독|서비스|거|것|게|적)")
private val stopping = Regex("(해지|취소|탈퇴)\\s*(했|한|됐|된|신청)|끊(은|었)|그만둔")
private val grew = Regex("늘었|늘어났|늘어난|줄었|줄어들|추가(했|한|됐|된)|새로\\s*(생|늘|구독)")
private val moving = Regex("나가|나갈|빠지|빠질|빠져|결제|내야|낼|출금|긁히|긁힐|돈")
/** 앞으로 나갈 것만 가리키는 말. "결제"나 "돈"은 이미 낸 것일 수도 있다. */
private val leaving = Regex("나가(?!던)|나갈|빠지|빠질|내야|낼|긁힐|예정")
private val paid = Regex("몇\\s*(건|번|개)\\s*(이나\\s*)?(했|긁)|썼|쓴|긁었|긁은|샀|결제\\s*(했|한|됐|된)|시켰|시킨|나갔|나간|빠져나갔|빠져나간")
private val advised = Regex("챙(길|겨|기)|제안|신경\\s*쓸|급한\\s*(일|거|것)|할\\s*일|해야\\s*(할|되는|될|하는)\\s*(일|거|것)")
private val moves = Regex("입출금|들어오고\\s*나가|이체\\s*(일정|되는|하는)|일정")
private val written = Regex("등록|기록|적어|적은|넣어|넣은|입력|저장|말한|알려준")
private val together = Regex("뭐고|합쳐|합치|합해|통틀|포함|총|전부|모두|다\\s")
private val kinds = Regex("(ott|음악|영상|스트리밍|영화|게임|클라우드|운동|ai|인공지능|뉴스|쇼핑|업무)[^\\s]{0,2}\\s*(구독|서비스|멤버십)")

/** 개수를 물은 말. 횟수를 묻거나 센 다음에 할 일을 묻는 말은 뺀다. */
fun Assistant.asksCount(said: String) = plainly(said).let { howMany.containsMatchIn(it) && !times.containsMatchIn(it) && !beyond.containsMatchIn(it) }

/** "구독 몇 개 해지했어?"처럼 해지한 것을 물은 말. 바깥의 코드에는 이 뜻이 없어 맡기면 지금 구독 수로 바뀐다. */
fun Assistant.asksStopped(said: String) = plainly(said).let { stopped.containsMatchIn(it) || howMany.containsMatchIn(it) && stopping.containsMatchIn(it) }

/** 개수로 답할 수 있는 묶음 하나. [topic]은 이어서 "금액은?"이라고 물었을 때 가리킬 대상이다. */
internal class Tally(val name: String, val lines: List<String>, val link: AssistantLink, val topic: Topic? = null,
    val unit: String = "개", val note: String = "", val empty: String = "", val none: String = "적어 둔 $name${topicMark(name)} 아직 없어요") {
    val count = lines.size
    val counted = "$name${topicMark(name)} $count$unit"
    val said = if (count == 0) none else counted + if (unit == "개" || unit == "가지") "예요" else "이에요"
    val shown = if (count == 0) empty else listOf(lines.take(8).joinToString("\n") + more(count, 8), note).filter { it.isNotEmpty() }.joinToString("\n")
}

/**
 * "몇 개"를 물었으면 제목이 개수다. 목록을 물어도 몇 개인지부터 말하고 하나씩 적는다.
 * 세는 대상은 앱이 아는 묶음뿐이라 둘레에 모르는 낱말이 있어도 답이 달라지지 않는다.
 */
internal fun Assistant.counted(said: String, previous: Topic?): ConversationReply? {
    val text = plainly(said)
    val counting = howMany.containsMatchIn(text)
    if (!counting && !(list.containsMatchIn(text) && !otherAsk.containsMatchIn(text)) && !stopped.containsMatchIn(text)) return null
    val kind = kinds.find(text)
    if (text.money().isNotEmpty() || kind == null && outsideTopic.containsMatchIn(text) || others(text)) return null
    if (stopped.containsMatchIn(text) || counting && stopping.containsMatchIn(text))
        return if (Regex("또|다시|재청구|언제|얼마|방법|어떻게|기록|내역").containsMatchIn(text)) null else stops(said)
    if (counting && sameOnce.containsMatchIn(text)) return distinct(text)
    if (counting && beyond.containsMatchIn(text)) return null
    // "넷플릭스랑 헬스장 빼고 몇 개"에서 무엇을 뺐는지 모르면 빼지 않은 개수를 말하지 않는다.
    if (counting && removing.containsMatchIn(text) && cutGroup(text) == null && cutOut(text) == null) return ConversationReply(Reply("무엇을 빼고 셀지 못 찾았어요",
        "적어 둔 이름으로 말해 주세요. ‘${samples.orEmpty().firstOrNull()?.name ?: "넷플릭스"} 빼고 몇 개야’처럼 물어보시면 바로 세어 드릴게요.", choices = listOf(COUNT), understood = false), null)
    if (counting && times.containsMatchIn(text)) return timesOf(text, previous)
    if (counting && !advised.containsMatchIn(text)) countsOther(text)?.let { return ConversationReply(Reply("‘$it’${topicMark(it)} 몇 개인지 알 수 없어요", "구독, 고정비, 정기지출, 목표, 자산은 바로 세어 드릴게요.",
        choices = listOf(COUNT), understood = false), null) }
    if ((paid.containsMatchIn(text) || Regex("카드\\s*결제|결제\\s*(문자|알림)").containsMatchIn(text)) && !Regex("구독|고정비|정기").containsMatchIn(text)) return spentList(text, counting)
    val span = span(text)
    if (counting && span != null && moving.containsMatchIn(text)) return dueCount(span, text)
    if (!counting && span != null) return null
    val tallies = tallies(text, previous, counting)?.ifEmpty { null } ?: return null
    val only = tallies.singleOrNull()
    if (!timeKnown(text)) return countThen()
    if (only == null) return ConversationReply(Reply(tallies.joinToString(", ") { it.counted } + if (tallies.last().unit == "개") "예요" else "이에요",
        tallies.filter { it.count > 0 }.joinToString("\n") { "${it.name}\n" + it.lines.take(5).joinToString("\n") + more(it.count) }, AssistantLink.Monthly), null)
    val asides = listOf(if (grew.containsMatchIn(text)) "언제 늘고 줄었는지는 적어 두지 않아요." else "", if (kind != null) "‘${kind.groupValues[1]}’처럼 종류로는 나누지 못해 모두 세었어요." else "")
    return ConversationReply(Reply(only.said, (asides + only.shown).filter { it.isNotEmpty() }.joinToString("\n"), only.link), only.topic)
}

private val removing = Regex("빼고|말고|제외하고|제외한|뺀|뺐을")
private val largest = Regex("제일|가장|젤")
private val sameOnce = Regex("(똑같은|겹치는|겹친|중복\\S*|이름\\S*\\s*같은)\\s*(거|것|건|애|게|구독)?\\S*\\s*(빼|말고|제외|하나로)")

/** "구독 말고"처럼 통째로 뺀 묶음. "제일 비싼 구독 빼고"는 하나만 뺀 것이다. */
private fun Assistant.cutGroup(text: String): String? = without.find(text)?.takeIf { !largest.containsMatchIn(text.substring(0, it.range.last + 1)) }
    ?.let { cut -> chargeGroups.filter { it.first != "정기지출" && it.second.containsMatchIn(cut.groupValues[1]) } }?.singleOrNull()?.first?.takeIf { cutOut(text) == null }

/** "넷플릭스랑 헬스장 빼고", "제일 비싼 거 빼고"에서 뺀 항목. 무엇인지 모르면 null이다. */
private fun Assistant.cutOut(text: String): Set<String>? {
    val said = text.substring(0, (without.find(text) ?: return null).range.last + 1)
    val named = subject(said, null) ?: return null
    if (named.isNotEmpty() && named.all { it is About.Charges && !it.group }) return if (stranger(said, named) != null) null else named.flatMap { (it as About.Charges).ids }.toSet()
    if (!largest.containsMatchIn(said) || !bySize.containsMatchIn(said) || named.size > 1) return null
    val pool = (named.singleOrNull() as? About.Charges) ?: if (named.isEmpty()) group(chargeGroups.firstOrNull { it.first != "정기지출" && it.second.containsMatchIn(text) }?.first ?: "정기지출") else return null
    return extreme(pool, if (cheap.containsMatchIn(said)) Ask.LEAST else Ask.MOST).map { it.id }.toSet().ifEmpty { null }
}

/** "구독 똑같은 거 빼고 몇 개야". 이름이 같은 것은 하나로 센다. */
private fun Assistant.distinct(text: String): ConversationReply? {
    val pool = group(chargeGroups.firstOrNull { it.first != "정기지출" && it.second.containsMatchIn(text) }?.first ?: "정기지출")
    val names = charges(pool.ids).bySize().groupBy { it.name }
    if (names.isEmpty()) return null
    return ConversationReply(Reply("이름이 같은 것을 하나로 세면 ${pool.title}${topicMark(pool.title)} ${names.size}${if (pool.title == "정기지출") "건이에요" else "개예요"}",
        names.entries.take(8).joinToString("\n") { (name, items) -> if (items.size == 1) name else "$name · ${items.size}개" } + more(names.size, 8) + "\n$BASIS", link(charges(pool.ids))), topic(Focus(pool, Ask.AMOUNT)))
}

private const val HOW = "‘넷플릭스 17,000원 매달 5일’처럼 말하면 적어 드려요."

internal fun Assistant.tally(about: About.Charges, name: String = about.title): Tally {
    val items = charges(about.ids).bySize()
    val due = items.filterNot { it.included }
    // 구독 개수 목표는 따로 내는 것만 센다. 두 숫자가 다른 까닭을 여기서 말한다.
    val apart = if (due.isEmpty() || due.size == items.size) "" else "따로 내는 것은 ${due.size}${if (about.title == "정기지출") "건이에요" else "개예요"}. "
    val sum = apart + if (due.size < 2) "" else if (due.all { it.every == 1 }) "모두 더하면 월 ${due.sums().text()}이에요. " else "모두 더하면 1년에 ${due.yearText()}이에요. "
    return Tally(name, items.map { "${it.title} · ${if (it.included) "다른 요금에 포함" else it.rate}" }, if (items.isEmpty()) AssistantLink.AddExpense else link(items),
        if (items.isEmpty()) null else topic(Focus(about, Ask.AMOUNT)), if (about.title == "정기지출") "건" else "개", sum + BASIS, HOW)
}

internal fun Assistant.tally(plans: List<String>): Tally {
    val items = this.plans.filter { it.id in plans }.sortedBy { it.day }
    val name = when (items.map { it.kind }.distinct().singleOrNull()) { BankKind.SALARY -> "월급"; BankKind.SAVINGS -> "적금"; BankKind.CMA -> "CMA"; else -> "입출금 일정" }
    return Tally(name, items.map { "${it.label} · ${if (it.day == 31) "매월 말일" else "매월 ${it.day}일"} · ${won(it.amount)}" }, AssistantLink.BankPlans,
        if (items.isEmpty()) null else Topic.Looked(Focus(About.Plans(items.map { it.id }, items.singleOrNull()?.label ?: name), Ask.AMOUNT)),
        note = "등록한 월별 일정이에요. 실제 입출금은 은행에서 확인해 주세요.", empty = "‘월급 300만원 25일’처럼 말하면 적어 드려요.")
}

internal fun Assistant.tally(about: About.Held): Tally {
    val items = assets.filter { it.amount > 0 && it.name in about.names }.sortedByDescending { it.amount }
    return Tally(if (about.title == NET) "자산" else about.title, items.map { "${it.name} · ${won(it.amount)}" }, AssistantLink.Assets,
        if (items.isEmpty()) null else if (about.title == NET) Topic.Assets else Topic.Looked(Focus(about, Ask.AMOUNT)),
        note = (if (items.any { it.kind.debt } && items.any { !it.kind.debt }) "대출도 함께 세었어요. " else "") + "직접 적은 금액이에요. 실제 잔액은 금융사 앱에서 확인해 주세요.", empty = "‘예금 500만원 있어’처럼 말하면 적어 드려요.")
}

internal fun Assistant.goalTally() = Tally("목표", goals.map { "${it.title} · ${it.detail.substringAfterLast("\n")}" }, AssistantLink.Goals, goals.singleOrNull()?.let { Topic.Goal(it.id) },
    empty = "‘내년 6월까지 여행 자금 300만원 모으고 싶어’처럼 말하면 목표로 적어 드려요.")

internal fun asksCount(text: String) = howMany.containsMatchIn(text)

/** 물은 묶음마다 하나씩. 등록하지 않은 서비스를 물었으면 null이고 원래 답이 안내한다. */
private fun Assistant.tallies(text: String, previous: Topic?, counting: Boolean): List<Tally>? {
    // "챗지피티 몇 개 구독해"는 구독 전체가 아니라 그 서비스의 계정 수를 묻는 말이다.
    if (counting && !without.containsMatchIn(text)) {
        val named = subject(text, null)
        if (named == null && dictation.servicesIn(text).isNotEmpty()) return null
        (named?.singleOrNull() as? About.Charges)?.takeIf { !it.group }?.let { return listOf(tally(it)) }
    }
    val hit = chargeGroups.filter { it.second.containsMatchIn(text) }.map { it.first }
        .ifEmpty { if (paying.containsMatchIn(text) || counting && outgoing.containsMatchIn(text)) listOf("정기지출") else emptyList() }
    if (counting && hit.isEmpty() && "목표" !in text && advised.containsMatchIn(text)) return listOf(Tally("지금 챙길 일", advice.map { "${it.title} · ${it.reason}" },
        advice.firstOrNull()?.let { AssistantLink.Suggestion(it.id, it.title) } ?: AssistantLink.Monthly, unit = "가지", empty = "기록이 늘어나면 챙길 일을 알려드려요.", none = "지금 급하게 챙길 일은 없어요"))
    val goals = if ("목표" in text) listOf(goalTally()) else emptyList()
    if (goals.isEmpty() && hit.isEmpty() && moves.containsMatchIn(text) && "결제" !in text) return listOf(tally(plans.map { it.id }))
    if (samples == null) return goals
    // "구독 말고 매달 나가는 거 뭐야"는 말한 묶음을 뺀 나머지다.
    cutGroup(text)?.let { gone -> return listOf(tally(group(if (gone == "구독") "고정비" else "구독"))) }
    // "통신비 빼고 몇 개"는 그 항목을 뺀 나머지다.
    cutOut(text)?.let { gone ->
        val whole = group(hit.firstOrNull { it != "정기지출" } ?: "정기지출")
        val rest = whole.ids - gone
        return listOf(if (rest.size == whole.ids.size) tally(whole) else tally(About.Charges(rest, "나머지 ${whole.title}")))
    }
    if ("구독" in hit && "고정비" in hit && (Regex("각각|씩|따로").containsMatchIn(text) || !together.containsMatchIn(text))) return listOf(tally(group("구독")), tally(group("고정비")))
    if (hit.isNotEmpty()) {
        val wanted = group(hit.first { it != "정기지출" || hit.size == 1 || together.containsMatchIn(text) }.let { if (hit.size > 1 && together.containsMatchIn(text)) "정기지출" else it })
        // "회사 구독"처럼 계정 이름을 말했으면 그 계정만 센다.
        val labelled = charges(wanted.ids).filter { it.label.length >= 2 && Regex("(?<![가-힣])" + Regex.escape(it.label.lowercase())).containsMatchIn(text) }
        return goals + if (labelled.isEmpty()) tally(wanted) else tally(About.Charges(labelled.map { it.id }, labelled.singleOrNull()?.title ?: wanted.title), "${labelled.first().label} ${wanted.title}")
    }
    val about = (subject(text, null) ?: return null).ifEmpty { if (counting && goals.isEmpty()) listOfNotNull(focus(previous)?.about) else emptyList() }
    if (about.size > 1 && about.all { it is About.Plans }) return listOf(tally(about.flatMap { (it as About.Plans).ids }))
    val found = goals + about.map { when (it) {
        is About.Charges -> if (counting) tally(it) else return emptyList()
        is About.Plans -> tally(it.ids)
        is About.Held -> tally(it)
        is About.Shop, About.Spent, is About.Next -> return emptyList()
    } }
    if (found.isNotEmpty() || !written.containsMatchIn(text) && !Regex("서비스").containsMatchIn(text)) return found
    if ("서비스" in text) return listOf(tally(group("구독")))
    // "지금까지 몇 개 적었지"는 기록 전체를 묻는 말이다.
    return listOf(tally(group("정기지출")), tally(plans.map { it.id }), tally(About.Held(assets.map { it.name }, NET)), goalTally()).let { all -> all.filter { it.count > 0 }.ifEmpty { all.take(1) } }
}

/** 해지했다고 직접 적은 기록. 지금 구독 수로 바꿔 답하지 않는다. */
internal fun Assistant.stops(said: String): ConversationReply {
    val id = dictation.servicesIn(said).singleOrNull()
    val found = records.filter { id == null || it.serviceId == id }.sortedByDescending { it.requestedDay }
    if (found.isEmpty()) return ConversationReply(Reply(if (id == null) "해지했다고 적은 구독은 아직 없어요" else "${subscriptionServices.first { it.id == id }.name} 해지 기록은 아직 없어요",
        "‘${subscriptionServices.firstOrNull { it.id == id }?.name ?: "넷플릭스"} 해지 신청했어’처럼 말하면 적어 두고, 다음 결제일에 또 나갔는지 확인할 날을 알려드려요.", AssistantLink.Services), null)
    return ConversationReply(Reply("해지했다고 적은 구독은 ${found.size}개예요", found.take(5).joinToString("\n") { "${it.service.name} · ${date(it.requestedDay)} 신청" + if (it.outcome == Outcome.CHARGED) " · 추가 결제 기록" else "" } +
        more(found.size) + "\n직접 적은 해지 기록 기준이에요.", AssistantLink.Records), null)
}

/** 넣은 횟수는 적어 두지 않는다. 결제 알림에 남은 횟수만 센다. */
private fun Assistant.timesOf(text: String, previous: Topic?): ConversationReply? {
    if (removing.containsMatchIn(text)) return null
    val about = (subject(text, null) ?: return null).ifEmpty { listOfNotNull(focus(previous)?.about) }.singleOrNull()
    return when {
        about is About.Plans || about is About.Held -> {
            val plan = plans.firstOrNull { it.id in (about as? About.Plans)?.ids.orEmpty() }
            ConversationReply(Reply("몇 번 ${if (plan?.kind == BankKind.SALARY) "들어왔는지는" else "넣었는지는"} 적어 두지 않아요",
                (plan?.let { "${it.label}${topicMark(it.label)} 매월 ${if (it.day == 31) "말일" else "${it.day}일"} ${won(it.amount)}으로 적혀 있어요. " } ?: "") + "횟수는 은행 앱의 거래 내역에서 확인해 주세요.",
                if (about is About.Plans) AssistantLink.BankPlans else AssistantLink.Assets), Topic.Looked(Focus(about, Ask.AMOUNT)))
        }
        about is About.Charges && about.group -> tally(about).let { ConversationReply(Reply(it.said, it.shown, it.link), it.topic) }
        about == null || about is About.Next -> if (paid.containsMatchIn(text) || Regex("카드|결제").containsMatchIn(text)) spentList(text, counting = true) else null
        else -> {
            val said = timeOf(text) ?: return null
            // "지난달은?" 다음의 "몇 번 갔어?"는 지난달의 횟수다.
            spentTimes(about, said || !thisMonth.containsMatchIn(text) && !monthNumber.containsMatchIn(text) && focus(previous)?.last == true)
        }
    }
}

/** "스타벅스 몇 번 갔어?" 결제 알림에 남은 횟수. */
internal fun Assistant.spentTimes(about: About, last: Boolean): ConversationReply? {
    val mine = receiptsOf(about) ?: return null
    notReady()?.let { return ConversationReply(it, null) }
    val period = SpendingReport(receipts, samples.orEmpty(), now).let { if (last) it.previous else it.current }.where(mine)
    val label = "${period.from.monthValue}월 ${about.title}"
    return ConversationReply(if (period.count == 0) Reply("$label 결제 알림이 없어요", "알림이 오지 않은 결제는 알 수 없어요. 명세서에서 확인해 주세요.", AssistantLink.Compare)
        else Reply("$label 결제는 ${period.count}번이에요", "모두 더하면 ${period.sums.text()}이에요.\n" + period.dates().joinToString("\n") + "\n$RECEIPTS", AssistantLink.Compare),
        Topic.Looked(Focus(about, Ask.SPENT, last)))
}

/** "어디어디에 썼어?", "이번 달에 몇 번 긁었어?" 저장한 결제 알림을 곳마다 모은다. */
private fun Assistant.spentList(text: String, counting: Boolean): ConversationReply? {
    // "약국에서 쓴 거 뭐뭐야"처럼 모르는 곳을 말했으면 전체를 말하지 않는다.
    if (subject(text, null)?.isEmpty() != true || stranger(text) != null) return null
    val last = timeOf(text) ?: return null
    if (Regex("오늘|어제|그제|[0-9]+일").containsMatchIn(text)) return null
    return spentPlaces(last, counting) { period, places -> "${period.from.monthValue}월" + if (!counting) "에는 ${places.size}곳에서 ${period.sums.text()} 썼어요"
        else if (Regex("몇\\s*(군데|곳)").containsMatchIn(text)) "에 쓴 곳은 ${places.size}곳이에요" else " 결제는 ${period.count}건이에요" }
}

/** 그 달에 저장한 결제 알림을 곳마다 모은 답. */
internal fun Assistant.spentPlaces(last: Boolean, counting: Boolean = true, title: (SpendPeriod, List<SpendPlace>) -> String): ConversationReply {
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val period = if (last) report.previous else report.current
    val places = period.places()
    val month = "${period.from.monthValue}월"
    if (places.isEmpty()) return ConversationReply(Reply("$month 결제 알림이 아직 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare), null)
    return ConversationReply(Reply(title(period, places), places.take(8).joinToString("\n") { "${it.name} · ${it.currency.format(it.amount)}(${it.count}건)" } + more(places.size, 8) + "\n" +
        (if (counting) "모두 더하면 ${period.sums.text()}이에요. " else "") + RECEIPTS, AssistantLink.Compare), Topic.Looked(Focus(About.Spent, Ask.SPENT, last)))
}

/** 기간과 나갈 것을 함께 말해 등록한 일정에서만 셀 수 있는 말. 이미 낸 결제의 수로 바꿔 읽지 않는다. */
internal fun Assistant.countsDue(said: String) = plainly(said).let { howMany.containsMatchIn(it) && leaving.containsMatchIn(it) && !paid.containsMatchIn(it) && span(it) != null }

internal class Span(val label: String, val from: LocalDate, val to: LocalDate, val left: Boolean = false)

internal fun Assistant.span(text: String): Span? {
    val month = YearMonth.from(now)
    val end = month.atDay(month.lengthOfMonth())
    // 1970년 1월 1일은 목요일이다.
    val sunday = now.plusDays(6 - (now.toEpochDay() + 3).mod(7L))
    weekend(text)?.let { (label, from, to) -> return Span("${label}에", from, to) }
    return when {
        "오늘" in text -> Span("오늘", now, now)
        "내일" in text -> Span("내일", now.plusDays(1), now.plusDays(1))
        "모레" in text -> Span("모레", now.plusDays(2), now.plusDays(2))
        Regex("(?<![0-9])(1[0-2]|[1-9])월(?!급)").containsMatchIn(text) -> {
            // 지나간 달의 예정은 남아 있지 않다. "3월에 뭐 나가?"처럼 나갈 것을 물었으면 멀리 있는 달도 달력처럼 센다.
            val number = Regex("(1[0-2]|[1-9])월").find(text)!!.groupValues[1].toInt()
            val there = generateSequence(month) { it.plusMonths(1) }.take(if (leaving.containsMatchIn(text) && !paid.containsMatchIn(text)) 11 else 3).firstOrNull { it.monthValue == number } ?: return null
            Span("${number}월에", there.atDay(1), there.atDay(there.lengthOfMonth()))
        }
        Regex("주일|7일").containsMatchIn(text) && thisWeek.containsMatchIn(text) -> Span("일주일 안에", now, now.plusDays(6))
        thisWeek.containsMatchIn(text) -> Span("이번 주에", now, sunday)
        nextWeek.containsMatchIn(text) -> Span("다음 주에", sunday.plusDays(1), sunday.plusDays(7))
        nextMonth.containsMatchIn(text) -> month.plusMonths(1).let { Span("다음 달에", it.atDay(1), it.atDay(it.lengthOfMonth())) }
        Regex("남은|남았|아직").containsMatchIn(text) -> Span("이번 달에 남은", now, end, left = true)
        thisMonth.containsMatchIn(text) -> Span("이번 달에", month.atDay(1), end)
        else -> null
    }
}

/** "오늘 결제 몇 건이야?" 등록한 일정에서 그 기간에 드는 것만 센다. */
internal fun Assistant.dueCount(span: Span, text: String): ConversationReply? {
    val all = samples ?: return null
    if (all.isEmpty()) return ConversationReply(Reply("적어 둔 결제가 아직 없어요", HOW, AssistantLink.AddExpense), null)
    if (removing.containsMatchIn(text)) cutOut(text)?.let { gone ->
        val dates = dueBetween(all.filter { it.id !in gone }, span.from, span.to)
        val names = charges(gone.toList()).map { it.name }.distinct().joinToString(", ")
        return ConversationReply(Reply("${span.label} ${if (span.left) "" else "나갈 "}나머지 결제는 " + if (dates.isEmpty()) "없어요" else "${dates.size}건이에요", "$names${objectMark(names)} 빼고 세었어요.\n" +
            dates.take(8).joinToString("") { (date, item) -> "${shortDate(date, now)} ${item.title} · ${item.price}\n" } + (if (dates.isEmpty()) "" else "모두 더하면 ${dates.map { it.second }.sums().text()}이에요. ") + BASIS, AssistantLink.Monthly), null)
    }
    val about = (subject(text, null) ?: return null).filterIsInstance<About.Charges>()
    val dates = dueBetween(if (about.isEmpty()) all else charges(about.flatMap { it.ids }.distinct()), span.from, span.to)
    val what = "${span.label} ${if (span.left) "" else "나갈 "}${about.singleOrNull()?.title?.takeIf { it != "정기지출" }?.let { "$it " } ?: ""}결제는"
    if (dates.isEmpty()) return ConversationReply(Reply("$what 없어요", nearest(all, span.to) + BASIS, AssistantLink.Monthly), null)
    val gone = dates.count { it.first < now }
    return ConversationReply(Reply("$what ${dates.size}건이에요", dates.take(8).joinToString("\n") { (date, item) -> "${shortDate(date, now)} ${item.title} · ${item.price}" } + more(dates.size, 8) +
        "\n모두 더하면 ${dates.map { it.second }.sums().text()}이에요. " + (if (gone > 0) "이미 날짜가 지난 ${gone}건도 세었어요. " else "") + BASIS, AssistantLink.Monthly), null)
}
