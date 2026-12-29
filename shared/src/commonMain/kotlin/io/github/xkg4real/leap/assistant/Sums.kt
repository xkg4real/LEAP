package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/**
 * 날수와 몫을 묻는 말. 적어 둔 금액과 날짜를 나누거나 빼기만 하면 답이 하나로 정해진다.
 * 대상이 무엇인지 모르거나 다른 이름이 섞이면 null이고 다른 규칙과 모델이 맡는다.
 */
internal fun Assistant.reckoned(text: String, asked: String, previous: Topic?): ConversationReply? =
    startHere(text) ?: (if (dated(asked) != asked) paidOn(text) else null) ?: paidThereOn(text) ?: halfKnown(text) ?: putting(text) ?: deposited(text) ?: daysLeft(text) ?: payMinus(text) ?: payLeft(text) ?: untilDay(text) ?: byDay(text) ?: scaled(text) ?: monthlyBand(text) ?: weekOf(text) ?: twoMonths(text) ?: stillLastMonth(text, previous)

private val pair = Regex("^\\s*([가-힣a-z0-9+]{2,})(?:이랑|랑|하고|와|과|에)\\s+([가-힣a-z0-9+]{2,}?)(?:을|를|은|는|이|가)?\\s*(?:까지)?\\s+(?:다\\s*)?(?:합|더하|더해)")

/** "월세랑 통신비 합치면"에서 월세를 적어 두지 않았으면 통신비만 답하지 않고 월세가 빠졌다고 먼저 말한다. */
private fun Assistant.halfKnown(text: String): ConversationReply? {
    if (Regex("쓴|썼|긁|질렀|산\\s|샀").containsMatchIn(text)) return null
    val (one, other) = pair.find(text)?.destructured ?: return null
    val sides = listOf(one, other).map { it to subject(it, null)?.singleOrNull() as? About.Charges }
    val known = sides.singleOrNull { it.second != null }?.second?.takeUnless { it.group } ?: return null
    val name = sides.single { it.second == null }.first.takeIf { subject(it, null)?.isEmpty() != false && !plainWord(it) && nounLike(it) } ?: return null
    return ConversationReply(Reply("‘$name’ 기록이 없어 더하지 못했어요", charges(known.ids).filterNot { it.included }.joinToString("\n") { "${it.title} · ${it.rate}" } + "\n‘$name 1만원 매달 5일’처럼 금액과 날짜를 말해 주면 적어 드려요."),
        topic(Focus(known, Ask.AMOUNT)))
}

private val firstEntry = Regex("(뭐|뭘|무엇|무엇을|어떤\\s*(거|것)|어디)\\s*(부터|먼저)?\\s*(를|을)?\\s*(적|기록|입력|등록|써넣)[가-힣]*(면|야|지|까|나|니|어|돼)(\\s*(돼|되|될|좋|하|해)[가-힣]*)?\\s*[?.!~]*$")

/** "뭐부터 적으면 돼". 아직 적지 않은 것 가운데 셈에 필요한 것부터 말한다. */
private fun Assistant.startHere(text: String): ConversationReply? {
    if (!firstEntry.containsMatchIn(text) || Regex("뭐\\s*뭐|(놨|놓|놧|뒀|둬|둔|했|었|았)[가-힣]*\\s*[?.!~]*$").containsMatchIn(text) || subject(text, null)?.isEmpty() != true) return null
    if (blank) return ConversationReply(firstRecord, null)
    val open = listOfNotNull("매달 나가는 돈은 ‘통신비 55,000원 매달 25일’".takeIf { samples.orEmpty().isEmpty() }, "월급은 ‘월급 300만원 25일’".takeIf { plans.none { it.kind == BankKind.SALARY } },
        "모아 둔 돈은 ‘예금 500만원 있어’".takeIf { assets.none { it.amount > 0 } }, "목표는 ‘내년 6월까지 여행 자금 300만원 모으고 싶어’".takeIf { goals.isEmpty() })
    if (open.isEmpty()) return ConversationReply(sayToAdd, null)
    return ConversationReply(Reply("아직 적지 않은 것부터 적어 보세요", open.joinToString("\n") { "${it}처럼 말해 주세요." } + "\n맞는지 보여 드리고 확인을 받은 뒤 적어요."), null)
}

/** "적금 얼마나 넣어"는 모인 돈이 아니라 달마다 넣기로 한 돈이다. */
private fun Assistant.putting(text: String): ConversationReply? {
    if (!Regex("(적금|저축|청약|cma)\\S*\\s*(\\S+\\s+)?얼마(나|씩)?\\s*(넣|붓|부어|부으|내|저축)").containsMatchIn(text) || Regex("남|더|모|목표|면(\\s|$)|야\\s*(돼|되|해|하)").containsMatchIn(text)) return null
    val kinds = setOf(BankKind.SAVINGS, BankKind.CMA)
    val on = plans.filter { it.kind in kinds && ("cma" !in text || it.kind == BankKind.CMA) }.ifEmpty { return null }
    val named = on.filter { IntentModel.compactQuery(it.label) in IntentModel.compactQuery(text) }.ifEmpty { on }
    return compute(Focus(About.Plans(named.map { it.id }, named.singleOrNull()?.label ?: "적금"), Ask.AMOUNT), text)
}

/** "예금 만기되면 얼마 받아", "예금 깨면 손해야?". 이자는 셈하지 않지만 적어 둔 금액과 만기일은 말할 수 있다. */
private fun Assistant.deposited(text: String): ConversationReply? {
    val breaks = Regex("(예금|적금|저축)\\S*\\s*((지금|중간에|만기\\s*전에|그냥)\\s*)*(깨|해약|중도)").containsMatchIn(text) && Regex("손해|얼마|이자|괜찮|어떻|어떡|될까|되나|[?]\\s*$").containsMatchIn(text)
    if (!breaks && !(Regex("만기").containsMatchIn(text) && Regex("얼마(나)?\\s*(를\\s*)?(받|나와|나오|타|돌려|찾)").containsMatchIn(text)) || interestWord.containsMatchIn(text) && !breaks) return null
    val on = subject(text, null)?.filterIsInstance<About.Held>()?.singleOrNull() ?: if (breaks) return null else null
    val items = assets.filter { it.amount > 0 && it.maturity != null && (on == null || it.name in on.names) }.sortedBy { it.maturity }.ifEmpty { return null }
    return ConversationReply(Reply(if (breaks) "만기 전에 깨면 이자가 줄 수 있어요" else items.singleOrNull()?.let { "${it.name}${topicMark(it.name)} ${won(it.amount)}으로 적혀 있어요" } ?: "적어 둔 금액은 ${won(items.sumOf { it.amount })}이에요",
        items.take(3).joinToString("\n") { "${it.name} · ${won(it.amount)} · 만기 ${date(it.maturity!!)}" } + "\n이자는 금리와 세금에 따라 달라져서 계산하지 않아요. ${if (breaks) "깰 때 받는 금액은" else "받을 금액은"} 은행 앱에서 확인해 주세요.", AssistantLink.Assets), null)
}
private val interestWord = Regex("이자|금리|이율")

private val dayCount = Regex("며칠\\s*(이나|정도|쯤|더)?\\s*(남|뒤|후|있(으면|어야)|기다)|몇\\s*일\\s*(이나|정도|쯤)?\\s*(남|뒤|후)|(날|일)\\s*까지\\s*(얼마나?|좀)?\\s*(더\\s*기다|남)|디데이|(?<![a-z])d-?day")

/** "월급날까지 며칠 남았지", "넷플릭스 결제까지 며칠 남았나". 날짜와 함께 남은 날수를 센다. */
private fun Assistant.daysLeft(text: String): ConversationReply? {
    if (!dayCount.containsMatchIn(text) || Regex("돈|만기|자금|목표|체험|금액|지났").containsMatchIn(text)) return null
    val on = subject(text, null) ?: return null
    if (stranger(text, on) != null) return null
    fun left(date: LocalDate) = (date.toEpochDay() - now.toEpochDay()).let { if (it == 0L) "오늘이에요" else "${it}일 남았어요" }
    val savings = plans.filter { it.kind == BankKind.SAVINGS }.takeIf { it.isNotEmpty() && Regex("적금|저축").containsMatchIn(text) && Regex("넣|이체|나가|빠지|납입").containsMatchIn(text) }?.let { About.Plans(it.map { plan -> plan.id }, "적금") }
    return when (val about = savings ?: on.singleOrNull() ?: if (on.isEmpty() && "결제" in text) group("정기지출") else return null) {
        is About.Charges -> {
            val (date, item) = charges(about.ids).filterNot { it.included }.mapNotNull { item -> comingUp(item)?.let { it to item } }.minByOrNull { it.first } ?: return null
            ConversationReply(Reply("${if (about.group) "다음 " else "${item.title} "}결제${if (date == now) "가 " else "까지 "}${left(date)}", "${shortDate(date, now)} · ${item.title} · ${item.price}\n$BASIS", link(listOf(item))), topic(Focus(About.Charges(listOf(item.id), item.title), Ask.WHEN)))
        }
        is About.Plans -> {
            val month = YearMonth.from(now)
            fun coming(day: Int) = listOf(month, month.plusMonths(1)).map { it.atDay(minOf(day, it.lengthOfMonth())) }.first { it >= now }
            val plan = plans.filter { it.id in about.ids }.minByOrNull { coming(it.day) } ?: return null
            val date = coming(plan.day)
            ConversationReply(Reply("${if (plan.kind == BankKind.SALARY) "월급날" else "${plan.label} 넣는 날"}${if (date == now) "이 " else "까지 "}${left(date)}", "${shortDate(date, now)} · ${plan.label} · ${won(plan.amount)}\n직접 등록한 월별 일정이에요.", AssistantLink.BankPlans), topic(Focus(About.Plans(listOf(plan.id), plan.label), Ask.WHEN)))
        }
        else -> null
    }
}

/** "적금은 빼지 말고"처럼 빼지 않을 것을 말한 자리. */
internal val notTaken = Regex("\\S+\\s*((빼|제하|제외하|떼)지\\s*(는|를)?\\s*(말고|말구|않고|않으면|마시고)|안\\s*(빼|떼|제하)(고|면))")
private val taken = Regex("(빼|제하|제외하|떼|떼이|내|나가)(면|고|구)|뺀|뗀|떼인")

private val leftOver = Regex("(얼마|얼만)\\S*\\s*(가\\s*|나\\s*)?(\\S+\\s+)?남|남(는|은|을)\\s*(돈|게|건|거)")

/** "월급 받고 나면 얼마 남아". 뺄 것을 말하지 않았으면 적어 둔 정기지출과 저축을 모두 뺀다. */
private fun Assistant.payLeft(text: String): ConversationReply? {
    if (plans.none { it.kind == BankKind.SALARY } || !Regex("월급|급여|봉급").containsMatchIn(text) || !leftOver.containsMatchIn(text) || text.money().isNotEmpty() || timeOf(text) != false || farther.containsMatchIn(notTaken.replace(text, " "))) return null
    if (subject(text, null).orEmpty().any { it !is About.Plans } || stranger(text) != null) return null
    return canonical(Sense.MONEY_LEFT.question)?.unread()
}
private val farther = Regex("정기|고정|구독|적금|저축|예금|cma|까지|하루|다음\\s*달|지난\\s*달|작년|올려|오르|전에|날\\s")

/** "월급에서 구독만 빼면 얼마 남는데", "적금에 통신비까지 떼이면". 말한 것만 뺀다. 고정비나 정기지출 전부를 뺀 답은 다른 규칙에 있다. */
private fun Assistant.payMinus(text: String): ConversationReply? {
    if (!Regex("월급|급여|봉급").containsMatchIn(text) || !taken.containsMatchIn(notTaken.replace(text, " ")) || !Regex("얼마|얼만|남|[빼제]\\S*\\s*[?.!~]*$").containsMatchIn(text)) return null
    val said = notTaken.replace(text, " ")
    if (Regex("예금|전부|모두|싹|이것저것|이거저거|정기|고정적|나갈").containsMatchIn(said)) return null
    val all = subject(said, null) ?: return null
    if (all.any { it !is About.Charges && it !is About.Plans }) return null
    val named = all.filterIsInstance<About.Charges>().filterNot { it.group }
    val kinds = chargeGroups.filter { it.second.containsMatchIn(said) }.map { it.first }.filterNot { it == "구독" && named.isNotEmpty() && describes(said) }
    // 이름으로 짚은 적금이 있으면 그것만, "적금"이라고만 했으면 적어 둔 적금을 모두 뺀다. "저축"에는 CMA도 든다.
    val called = all.filterIsInstance<About.Plans>().flatMap { it.ids }.let { ids -> plans.filter { it.id in ids && it.kind != BankKind.SALARY } }
    val saved = called.ifEmpty { plans.filter { it.kind == BankKind.SAVINGS && Regex("적금|저축").containsMatchIn(said) || it.kind == BankKind.CMA && Regex("저축|cma").containsMatchIn(said) } }
    // 적금을 말했는데 적어 둔 적금이 없으면 뺄 것이 없다.
    if (saved.isEmpty() && Regex("적금|저축|청약|cma").containsMatchIn(said)) return null
    if (named.isEmpty() && saved.isEmpty() && kinds != listOf("구독")) return null
    val on = kinds.map { group(it) } + named
    if (stranger(said, on + About.Plans(saved.map { it.id }, "")) != null) return null
    val pay = plans.filter { it.kind == BankKind.SALARY }.sumOf { it.amount }.takeIf { it > 0 } ?: return null
    val items = charges(on.flatMap { it.ids }.distinct())
    if (on.isNotEmpty() && items.isEmpty() || items.any { it.currency != Currency.KRW }) return null
    val part = items.monthly()
    val put = saved.sumOf { it.amount }
    val rest = samples.orEmpty().monthly() - part
    val left = pay - part - put
    val name = (saved.map { it.label } + on.map { it.title }).joinToString(", ")
    val taken = saved.map { "${it.label} ${won(it.amount)}" } + if (on.isEmpty()) emptyList() else listOf("${on.joinToString(", ") { it.title }} ${won(part)}")
    return ConversationReply(Reply(if (left < 0) "$name 금액이 월급보다 ${won(-left)} 많아요" else "$name${objectMark(name)} 빼면 ${won(left)} 남아요",
        "월급 ${won(pay)} − ${taken.joinToString(" − ")}\n" + (if (rest > 0 && left >= 0) "${if (part > 0) "나머지 " else ""}정기지출 ${won(rest)}까지 빼면 ${won(left - rest)}이에요.\n" else "") +
            "이번 달 등록한 예정액 기준이에요. ${if (saved.isEmpty()) "적금과 생활비는" else "생활비는"} 빼지 않았어요.", AssistantLink.Monthly),
        topic(Focus(if (on.isEmpty()) About.Plans(saved.map { it.id }, name) else on.singleOrNull()?.takeIf { saved.isEmpty() } ?: About.Charges(items.map { it.id }, on.joinToString(", ") { it.title }), Ask.AMOUNT)))
}

/** "넷플릭스 구독 빼면"의 "구독"은 묶음이 아니라 바로 앞 이름을 꾸민다. */
private fun Assistant.describes(said: String): Boolean = Regex("(\\S+)\\s*(구독|멤버십)").findAll(said).any { found ->
    val before = found.groupValues[1]
    dictation.servicesIn(before).isNotEmpty() && !Regex("(랑|하고|과|와|,|에|및|까지)$").containsMatchIn(before)
}

private val byDate = Regex("(?:(1[0-2]|[1-9])월\\s*|(다음|담)\\s*달\\s*|(?:이번|요번|이)\\s*달\\s*)?(?<![0-9])([0-9]{1,2})일\\s*(까지|이전|전까지|되기\\s*전|전)(은|는|에|엔|에는|의)?(?![가-힣])")
private val toLeave = Regex("나갈|나가는|나가|빠질|빠지는|빠져|결제\\s*(될|되는|돼|할|예정|일정)|낼\\s|내야|이체될|예정|일정")

/** "1월 10일까지 나갈 거", "10일 전에 결제될 구독". 그날 하루가 아니라 오늘부터 그날까지를 모은다. */
private fun Assistant.untilDay(text: String): ConversationReply? {
    val found = byDate.find(text) ?: return null
    if (!toLeave.containsMatchIn(text) || Regex("알려\\s*(줘|주)|미리|알림|만기|했|썼|쓴|나간|나갔|부터|결제일\\s*[0-9]").containsMatchIn(text) && !Regex("(만|뭐|얼마|목록)\\S*\\s*(좀\\s*)?알려").containsMatchIn(text)) return null
    val (number, next, said, ending) = found.destructured
    val month = when {
        number.isNotEmpty() -> YearMonth.of(if (number.toInt() < now.monthValue) now.year + 1 else now.year, number.toInt())
        next.isNotEmpty() -> YearMonth.from(now).plusMonths(1)
        found.value.first().isDigit() && said.toInt() < now.dayOfMonth -> YearMonth.from(now).plusMonths(1)
        else -> YearMonth.from(now)
    }
    if (said.toInt() !in 1..month.lengthOfMonth()) return null
    val day = month.atDay(said.toInt()).let { if (ending == "까지" || ending == "전까지") it else it.minusDays(1) }
    // "3일 전에 결제된 거"처럼 지난 날을 말했을 수 있다.
    if (day < now || number.isEmpty() && next.isEmpty() && "달" !in found.value && ending != "까지" && !Regex("나갈|나가는|빠질|될|낼|내야|예정").containsMatchIn(text)) return null
    val rest = text.replaceRange(found.range, " ")
    val on = subject(rest, null)?.takeIf { all -> all.all { it is About.Charges } } ?: return null
    if (stranger(rest, on) != null) return null
    return agenda("${day.monthValue}월 ${day.dayOfMonth}일까지", now, day, on.flatMap { (it as About.Charges).ids }.distinct().takeIf { on.isNotEmpty() })
}

private val eachDay = Regex("하루\\s*(에|당|치|로)?\\s*(치면|따지면|나누면|계산하면)?\\s*(\\S+\\s+)?(얼마|얼만)")

/** "구독료로 하루에 얼마씩 쓰는 셈이야". 1년 금액을 날수로 나눈다. */
private fun Assistant.byDay(text: String): ConversationReply? {
    if (!eachDay.containsMatchIn(text) || !Regex("꼴|씩|셈|치면|따지면|나누면|계산하면|하루\\s*당").containsMatchIn(text) || Regex("써도|쓰면|써야|남|썼|평균").containsMatchIn(text)) return null
    val on = subject(text, null)?.singleOrNull() as? About.Charges ?: return null
    val items = charges(on.ids).filterNot { it.included }
    if (items.isEmpty() || items.any { it.currency != Currency.KRW } || stranger(text, listOf(on)) != null) return null
    val year = items.sumOf { it.yearly }
    return ConversationReply(Reply("${on.title}${topicMark(on.title)} 하루에 ${won(year / 365)}꼴이에요", "1년 ${won(year)}을 365일로 나눴어요.\n$BASIS", link(items)), topic(Focus(on, Ask.AMOUNT)))
}

private val half = Regex("(반값|절반|(?<![가-힣])반)\\s*(이|으로|만|만큼)?\\s*(되|돼|줄|내리|내려|떨어|깎|할인)[가-힣]*")
private val percent = Regex("(?<![0-9.])([0-9]{1,3})\\s*(%|퍼센트|퍼|프로)\\s*(나|를|을|만|정도|쯤|씩)?\\s*(오르|올리|올라|인상|뛰|내리|내려|할인|깎|싸|줄|떨어|비싸)[가-힣]*")

/** "헬스장이 반값이 되면", "넷플릭스 10% 오르면". 적어 둔 금액에서 그만큼 바꿔 셈한다. */
private fun Assistant.scaled(text: String): ConversationReply? {
    val found = half.find(text) ?: percent.find(text) ?: return null
    if (!Regex("[가-힣]면(\\s|$|\\?)").containsMatchIn(text)) return null
    val rate = if (found.groupValues.size == 5) found.groupValues[1].toInt().takeIf { it in 1..100 } ?: return null else 50
    val up = Regex("오르|올리|올라|인상|뛰|비싸").containsMatchIn(found.value)
    fun after(before: Long) = before + before * rate / 100 * if (up) 1 else -1
    val rest = text.replaceRange(found.range, " ").replace(Regex("(회비|이용료|이용권|요금|가격)(은|는|이|가|을|를|도|만)?(?=\\s)"), " ")
    val on = subject(rest, null)?.singleOrNull() ?: return null
    if (stranger(rest, listOf(on)) != null) return null
    val kept = "기록은 바꾸지 않았어요."
    if (on is About.Plans) {
        val plan = plans.singleOrNull { it.id in on.ids } ?: return null
        return ConversationReply(Reply("${plan.label}${subjectMark(plan.label)} ${won(after(plan.amount))}이 돼요", "지금은 ${won(plan.amount)}이에요. $kept", AssistantLink.BankPlans), topic(Focus(on, Ask.AMOUNT)))
    }
    val items = charges((on as? About.Charges ?: return null).ids).filterNot { it.included }
    if (items.isEmpty() || items.any { it.currency != Currency.KRW || it.every != 1 }) return null
    val before = items.sumOf { it.amount }
    val gap = kotlin.math.abs(after(before) - before)
    return ConversationReply(Reply("한 달에 ${won(gap)} ${if (up) "더 들어요" else "덜 들어요"}", "${on.title} 월 ${won(before)} → ${won(after(before))}\n1년이면 ${won(gap * 12)} 차이예요. $kept", link(items)), topic(Focus(on, Ask.AMOUNT)))
}

private val everyMonthPart = Regex("(매달|매월|다달이|달마다)\\s*(월\\s*)?(초순|초|중순|말)(쯤|께|경)?(에는|에|엔)?")

/** "매달 말쯤 나가는 건 뭐가 있어". 달마다 그 무렵에 드는 것만 모은다. */
private fun Assistant.monthlyBand(text: String): ConversationReply? {
    val found = everyMonthPart.find(text) ?: return null
    if (text.getOrNull(found.range.last + 1)?.let { it in '가'..'힣' } == true || Regex("썼|쓴|긁").containsMatchIn(text)) return null
    val rest = text.replaceRange(found.range, " ")
    val on = subject(rest, null)?.let { all -> if (all.isEmpty()) group("정기지출") else (all.singleOrNull() as? About.Charges)?.takeIf { it.group } } ?: return null
    if (stranger(rest, listOf(on)) != null) return null
    val part = found.groupValues[3]
    val days = when (part.first()) { '초' -> 1..10; '중' -> 11..20; else -> 21..31 }
    val items = charges(on.ids).filter { it.every == 1 && !it.included }.ifEmpty { return null }
    val hit = items.filter { it.registered in days }.sortedBy { it.registered }
    val moves = if (on.title != "정기지출") emptyList() else plans.filter { it.day in days }.sortedBy { it.day }
    val name = if (on.title == "정기지출") "결제" else on.title
    return ConversationReply(Reply("매달 ${part}에 나가는 $name${topicMark(name)} " + if (hit.isEmpty()) "없어요" else "${hit.size}건, ${hit.sums().text()}이에요",
        (hit.map { "${it.registered}일  ${it.title} · ${it.price}" } + listOfNotNull("입출금 일정".takeIf { moves.isNotEmpty() }) + moves.map { "${it.day}일  ${it.label} · ${won(it.amount)}" }).joinToString("") { "$it\n" } +
            "${days.first}일부터 ${if (days.last == 31) "말일" else "${days.last}일"}까지로 봤어요.\n$BASIS", AssistantLink.Monthly), if (hit.isEmpty()) null else topic(Focus(About.Charges(hit.map { it.id }, "매달 ${part}에 나가는 $name"), Ask.AMOUNT)))
}

private val weekNumber = Regex("(?:(?:(내년)\\s*)?(1[0-2]|[1-9])월|(이번|요번|다음|담|지난|저번)\\s*달)\\s*(첫|둘|두|셋|세|넷|네|마지막)\\s*(번\\s*)?(째)?\\s*주(에는|에|엔|는)?")

/** 말한 달의 몇째 주. 첫째 주는 1일부터 7일까지, 마지막 주는 말일까지 이레로 본다. */
internal fun Assistant.weekSpan(text: String): Triple<String, Pair<LocalDate, LocalDate>, IntRange>? {
    val found = weekNumber.find(text) ?: return null
    val (_, number, near, nth) = found.destructured
    val here = YearMonth.from(now)
    val month = when {
        number.isNotEmpty() -> YearMonth.of(now.year, number.toInt()).let { if (it >= here.minusMonths(1)) it else it.plusMonths(12) }
        near == "이번" || near == "요번" -> here
        near == "지난" || near == "저번" -> here.minusMonths(1)
        else -> here.plusMonths(1)
    }
    val last = month.lengthOfMonth()
    val days = when (nth.first()) { '첫' -> 1 to 7; '둘', '두' -> 8 to 14; '셋', '세' -> 15 to 21; '넷', '네' -> 22 to 28; else -> last - 6 to last }
    val name = when (nth.first()) { '첫' -> "첫째 주"; '둘', '두' -> "둘째 주"; '셋', '세' -> "셋째 주"; '넷', '네' -> "넷째 주"; else -> "마지막 주" }
    return Triple("${month.monthValue}월 $name", month.atDay(days.first) to month.atDay(days.second), found.range)
}

/** "1월 첫째 주에 나갈 거 있어?" */
private fun Assistant.weekOf(text: String): ConversationReply? {
    val (label, days, said) = weekSpan(text) ?: return null
    if (days.second < now || Regex("간\\s|썼|쓴|긁|냈|샀|갔").containsMatchIn(text)) return null
    val rest = text.replaceRange(said, " ")
    val on = subject(rest, null)?.takeIf { all -> all.all { it is About.Charges } } ?: return null
    return if (stranger(rest, on) != null) null else agenda(label, days.first, days.second, on.flatMap { (it as About.Charges).ids }.distinct().takeIf { on.isNotEmpty() })
}

/** "쿠팡 지난달이랑 이번달 얼마 차이나". 두 달을 더하지 않고 견준다. */
private fun Assistant.twoMonths(text: String): ConversationReply? {
    if ("차이" !in text || !lastMonth.containsMatchIn(text) || !thisMonth.containsMatchIn(text)) return null
    val on = subject(text, null) ?: return null
    return if (on.size > 1 || stranger(text, on) != null) null else compute(Focus(on.singleOrNull() ?: About.Spent, Ask.CHANGE), text)
}

/** "지난달 얼마 썼지" 다음의 "어디에 제일 많이 썼어"는 지난달 이야기다. 때를 새로 말하면 그때로 답한다. */
private fun Assistant.stillLastMonth(text: String, previous: Topic?): ConversationReply? {
    val before = focus(previous)?.takeIf { it.last && it.about == About.Spent } ?: return null
    if (!Regex("썼|쓴|긁|결제(?!일)|질렀|지른|샀").containsMatchIn(text) || Regex("정기|예정|나갈|남은|다음").containsMatchIn(text) || timeOf(text) != false || thisMonth.containsMatchIn(text) || monthNumber.containsMatchIn(text) || Regex("오늘|주말|주일|(이번|지난|저번)\\s*주|[0-9]+일|지금\\s*까지|최근|마지막|하루|보다|비교").containsMatchIn(text)) return null
    val on = subject(text, null)
    if (on?.isEmpty() != true && on?.singleOrNull() !is About.Shop) return null
    return respond("지난달 $text", null, reading = false).takeIf { it.reply.understood && it.reply.cards.isEmpty() && focus(it.topic)?.last != false && before.last }
}
