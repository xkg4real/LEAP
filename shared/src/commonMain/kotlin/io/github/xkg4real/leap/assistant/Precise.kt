package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.subscriptionServices

/**
 * 묶음의 금액으로 뭉뚱그려 답하면 물은 것이 아닌 말. 기간을 정해 쓴 돈, 두 항목 견주기, 몇 번째로 비싼지, 얼마가 넘는지, 적어 두었는지처럼
 * 셈이 하나로 정해지는 것만 답한다. 모르는 이름이나 다른 뜻이 섞이면 null이고 다른 규칙과 모델이 맡는다.
 */
internal fun Assistant.precise(asked: String, previous: Topic?): ConversationReply? {
    val text = plainly(asked)
    aboutApp(text)?.let { return it }
    howToEdit(text)?.let { return it }
    otherHow(text)?.let { return it }
    if (others(text)) return null
    measured(text, previous)?.let { return it }
    (saved(text) ?: allowed(text, asked) ?: perDay(text) ?: average(text) ?: usual(text) ?: invested(text))?.let { return it }
    if (outsideTopic.containsMatchIn(text)) return if (deliberating.containsMatchIn(text) && text.money().isNotEmpty()) matched(text) else null
    farMonth(text)?.let { return it }
    otherMoney(text)?.let { return it }
    // "Microsoft 365 비싼 거야?"의 365는 금액이 아니라 이름이다.
    if (text.money().any { numberInName(text, it) }) return null
    if (moneyBand.containsMatchIn(text)) return filtered(text)
    if (text.money().isNotEmpty()) return filtered(text) ?: confirmed(text) ?: whatIf(text) ?: text.money().singleOrNull()?.takeIf { changing.containsMatchIn(text) }?.let { supposed(text, it) } ?: matched(text)
    confirmedDay(text)?.let { return it }
    return reckoned(text, asked, previous) ?: bare(text, asked, previous) ?: today(text) ?: unwritten(text) ?: arrived(text) ?: twice(text) ?: written(text, asked) ?: otherPlan(text, asked) ?: begun(text) ?: allHeld(text) ?: endWhich(text) ?: spentWithin(text, previous) ?: lastPaid(text, previous) ?: oftenest(text) ?: onDay(text) ?: versus(text, previous) ?: endLargest(text) ?: raised(text) ?: shopsTogether(text, previous) ?: ranked(text, previous) ?:
        ahead(text, previous) ?: together(text, previous) ?: since(text, previous)
}

/** 단위 없이 말한 [figure]가 서비스 이름에 들었거나 낱말에 붙어 있으면 금액이 아니다. */
private fun Assistant.numberInName(text: String, figure: Money): Boolean {
    val digits = text.substring(figure.range).trim()
    if (figure.amount >= 1_000 || !digits.all { it in '0'..'9' }) return false
    val before = text.substring(0, figure.range.first)
    return before.lastOrNull()?.isLetter() == true || dictation.service(IntentModel.compactQuery(before.trimEnd().substringAfterLast(' ') + digits)) != null
}

// ---- 앱에 대한 말과 앱이 알지 못하는 것 ----

private val thisApp = Regex("(?<![가-힣a-z])(이|요|그)\\s*(앱|어플)|(?<![가-힣a-z])(앱|어플|리프|leap)(?![가-힣a-z]*\\s*(스토어|store))")
private val member = Regex("회원\\s*(을|를)?\\s*(탈퇴|가입)|계정\\s*(을|를)?\\s*(탈퇴|삭제|없애)|탈퇴|해지|로그인|가입")
private val priced = Regex("유료|무료(?!\\s*체험)|공짜|구독료|요금|이용료|돈\\s*(을|이)?\\s*(내|드|받)|얼마|결제\\s*해야")

/** "이 앱 유료야?", "회원 탈퇴는 어떻게 해". 적어 둔 구독이 아니라 LEAP을 묻는 말이다. */
private fun Assistant.aboutApp(text: String): ConversationReply? {
    if (text.length > 40 || dictation.servicesIn(text).isNotEmpty() || names.mentioned(IntentModel.compactQuery(text)).names.isNotEmpty()) return null
    val here = thisApp.containsMatchIn(text)
    // "가입된 앱들"이나 "안 쓰는 앱 해지"는 구독을 묻는 말이다.
    if (here && (member.containsMatchIn(text) && Regex("(이|요)\\s*(앱|어플)|리프|leap").containsMatchIn(text) || Regex("(앱|어플)\\s*(을|를)?\\s*(탈퇴|로그인)").containsMatchIn(text)) && !Regex("(앱|어플)(들|\\s*(안|에)?에서)").containsMatchIn(text) || Regex("회원\\s*(을|를)?\\s*탈퇴|계정\\s*(을|를)?\\s*(탈퇴|삭제)").containsMatchIn(text)) return ConversationReply(Reply("LEAP에는 회원 가입이 없어요",
        "가입한 계정이 없어서 탈퇴할 것도 없어요. 적은 기록은 이 휴대폰에만 있고, 내 정보의 데이터 관리에서 모두 지울 수 있어요."), null)
    // "앱에 얼마 썼어"나 "앱 구독료 얼마"는 앱 장터에 낸 돈을 묻는 말일 수 있다.
    if (here && priced.containsMatchIn(text) && Regex("(이|요)\\s*(앱|어플)|리프|leap").containsMatchIn(text) && !Regex("썼|쓴|적|등록|에서|으로|한도").containsMatchIn(text)) return ConversationReply(Reply("LEAP 안에서 결제하는 것은 없어요",
        "적어 둔 구독은 각 서비스에 내는 돈이에요. LEAP은 그 기록을 모아 계산만 해요."), null)
    return null
}

private val editHow = Regex("(어떻게|어케|어떠케|어디서|어디에서|어디\\s*가서)\\s*(고치|고쳐|수정|바꾸|바꿔|변경|지우|지워|삭제|없애)|(고치|수정하|바꾸|지우|삭제하|없애)는\\s*(법|방법|거\\s*(어떻게|어케))|(고치|수정하|지우|삭제하)려면(?!\\s*얼마)")
private val eraseWord = Regex("지우|지워|삭제|없애")
private val goalHow = Regex("목표\\S*\\s*(새로\\s*|하나\\s*|더\\s*|좀\\s*)*(만드|만들|추가|세우|세워|정하|정해|등록|적|넣|잡)\\S*\\s*(거\\s*|건\\s*|것\\s*)?(법|방법|어떻게|어케)|(어떻게|어케)\\s*(목표\\S*)\\s*(만들|추가|세우|세워|정하|정해|등록|적|넣|잡)|목표\\S*\\s*(어떻게|어케)\\s*(만들|추가|세우|세워|정하|정해|등록|적|넣|잡)")

/** "금액 어케 바꿔", "잘못 올린 구독은 어떻게 지워", "목표 만드는 법". 이름이 함께 있어도 그 항목의 금액이 아니라 쓰는 방법을 답한다. */
private fun Assistant.howToEdit(text: String): ConversationReply? {
    if (goalHow.containsMatchIn(text)) return ConversationReply(Reply("목표도 말로 만들 수 있어요", "‘내년 6월까지 여행 자금 300만원 모으고 싶어’처럼 이름, 금액, 기한을 말해 주세요. 맞는지 보여 드리고 확인을 받은 뒤 적어요.", AssistantLink.Goals), null)
    // 요금제나 결제 카드를 바꾸는 방법은 업체에 물을 일이다.
    if (editHow.containsMatchIn(text) && Regex("(요금제|결제\\s*(카드|수단|방법)|카드)\\s*(을|를|은|는)?\\s*((어떻게|어케|어디서)\\s*)?(바꾸|바꿔|변경)").containsMatchIn(text)) return ConversationReply(Reply("그건 가입한 곳에서 바꿔야 해요",
        "그 서비스의 계정이나 결제 정보 화면, 또는 고객센터에서 바꿔 주세요. 금액이 달라지면 ‘넷플릭스 17,000원으로 바꿔줘’처럼 말해 주세요. 적어 둔 기록을 고쳐 드려요."), null)
    if (!editHow.containsMatchIn(text) || text.money().isNotEmpty() || Regex("요금제|통신사|카드|비밀번호|계좌|은행|해지|습관|앱\\s*(을|를)?\\s*(삭제|지우)").containsMatchIn(text)) return null
    if (stranger(text, subject(text, null) ?: return null) != null) return null
    if (Regex("사진|동영상|영상|메일|문자|연락처|캐시|방문\\s*기록|검색\\s*기록|얼룩|스티커|문신|파일").containsMatchIn(text)) return declined()
    return ConversationReply(if (eraseWord.containsMatchIn(text)) eraseByWord else fixByWord, null)
}
private val eraseByWord = Reply("말로 바로 지울 수 있어요", "‘넷플릭스 지워줘’처럼 지울 이름을 말해 주세요. 무엇을 지우는지 보여 드리고 확인을 받은 뒤 지워요. 앱의 기록만 없어지고, 실제 결제는 결제처에서 따로 해지해야 멈춰요.", AssistantLink.Monthly)
internal val fixByWord = Reply("말로 바로 고칠 수 있어요", "이름과 바뀐 내용을 말해 주세요. 바뀌기 전과 후를 보여 드리고 확인을 받은 뒤 저장해요.\n넷플릭스 17,000원으로 바꿔줘\n통신비 결제일 25일로 바꿔줘\n멜론 지워줘", AssistantLink.Monthly)

private val howTo = Regex("([가-힣a-z]+)\\s*(법|방법|비결|레시피)\\s*(이|은|을|좀|도)?\\s*(알려|가르쳐|뭐|있|궁금|아는|아니|알아|설명|추천|[?.!~]*$)")
private val appVerb = Regex("해지|취소|탈퇴|끊|해약|적는|기록|등록|추가|입력|고치|바꾸|수정|지우|삭제|보는|쓰는|사용|이용|줄이|아끼|절약|모으|저축|관리|백업|복원|연결|켜|끄|설정|계산|확인|내보내|옮기|되돌리|정리|찾|묻|묶|나누|결제|구독|목표|알림|적금|예금|월급|고정비|지출|소비|환불|가입|말하|시작|계좌|통장|자산|대출|갚")

/** "김치찌개 끓이는 방법"처럼 앱과 상관없는 방법을 묻는 말. 해지하는 방법으로 읽지 않는다. */
private fun Assistant.otherHow(text: String): ConversationReply? {
    // 요금이나 결제처가 섞인 말은 모델이 읽는다.
    if (Regex("위약금|요금|카드|통장|은행|이자|결제|구독").containsMatchIn(text) || suspect(text)?.let { payeeCategory(it) != PayeeCategory.OTHER } == true) return null
    // "돈 모으는 방법", "저축 잘하는 법"은 줄일 곳을 묻는 말로 받는다.
    if (howTo.containsMatchIn(text) && Regex("(돈|목돈|종잣돈|저축)\\s*(을|를|도)?\\s*(잘|빨리|많이)?\\s*(모으|모아|불리|하)").containsMatchIn(text) && subject(text, null).orEmpty().none { it is About.Charges }) return canonical(Sense.SAVE_HOW.question)?.unread()
    if (!howTo.containsMatchIn(text) || adding.containsMatchIn(text) || appVerb.containsMatchIn(text) || dictation.servicesIn(text).isNotEmpty() || subject(text, null)?.isEmpty() != true) return null
    return declined()
}

private val howMuch = Regex("얼마나?\\s*(넣|끓|삶|굽|구워|걸리|걸려|자야|먹어야|마셔야|커|무거|멀|길|높|추|더워|익)")

/** "물 얼마나 넣어", "공항까지 얼마나 걸려". 돈이 아닌 양을 묻는 말이다. "적금 얼마나 넣어"는 적어 둔 이름이나 돈이 있어 다르다. */
private fun Assistant.measured(text: String, previous: Topic?): ConversationReply? {
    if (previous != null || !howMuch.containsMatchIn(text) || Regex("돈|적금|저축|통장|예금|계좌|자금|목표|매달|매월|한\\s*달|씩|주식|펀드|청약|연금|보험").containsMatchIn(text) || dictation.servicesIn(text).isNotEmpty() || subject(text, null)?.isEmpty() != true) return null
    return if (suspect(text) == null && stranger(text) == null) null else declined()
}
private fun declined() = ConversationReply(Reply("그건 제가 답할 수 있는 게 아니에요", "저는 적어 둔 구독, 고정비, 월급, 저축, 목표만 알고 있어요.", choices = listOf(TOTAL_ASK, FIRST_QUESTION), understood = false), null)

private val refund = Regex("(환불|환급|반품|취소)\\s*(받은|된|한|했던|됐던)?\\s*(거|것|게|건|돈|금액|액)|(환불|환급)(액|금)?(이|은|은요)?\\s*얼마")
private val discount = Regex("할인\\s*(받은|된|한)?\\s*(거|것|게|건|돈|금액|액)|할인(이|은)?\\s*얼마")
private val byOther = Regex("(?<![가-힣])$PEOPLE(이|가)\\s.*(쓴|산|썼|샀|긁은|긁었|시킨|시켰|결제)")

/** "쿠팡에서 환불받은 돈", "쿠팡에서 남편이 산 거". 결제한 금액과 다른 돈을 그 가게에 쓴 합계로 답하지 않는다. */
private fun Assistant.otherMoney(text: String): ConversationReply? {
    if (Regex("최저가(로|\\s*(찾|비교|보장|검색))").containsMatchIn(text)) return declined()
    val shop = subject(text, null)?.singleOrNull() as? About.Shop ?: return null
    fun reply(title: String, detail: String) = ConversationReply(Reply(title, detail, AssistantLink.Compare), topic(Focus(shop, Ask.SPENT)))
    return when {
        refund.containsMatchIn(text) -> reply("${shop.title}에서 돌려받은 돈은 따로 모으지 않아요", "취소 알림이 온 결제는 쓴 돈에서 빼고 더해요. 돌려받은 금액은 카드 명세서에서 확인해 주세요.")
        discount.containsMatchIn(text) -> reply("${shop.title}에서 할인받은 돈은 따로 모으지 않아요", "결제 알림에는 할인한 뒤 결제한 금액만 있어요.")
        else -> byOther.find(text)?.let { reply("${it.groupValues[1]}${subjectMark(it.groupValues[1])} 쓴 돈은 따로 모으지 않아요", "결제 알림에는 누가 샀는지가 없어요. ${shop.title}에 쓴 돈 전체는 바로 답할 수 있어요.") }
    }
}

private val yearSaid = Regex("(재작년|작년|지난\\s*해|올해|금년|(?<![0-9])(?:20)?[0-9]{2}\\s*년(?!\\s*(?:치|간|동안|뒤|후|전|이면|짜리)))\\s*(에)?\\s*(1[0-2]|[1-9])\\s*월(?!급)")

/** "2025년 12월 쿠팡"처럼 해까지 말한 달. 같은 달 이름이어도 올해 기록으로 바꿔 답하지 않는다. */
private fun Assistant.farMonth(text: String): ConversationReply? {
    val found = yearSaid.find(text) ?: return if (Regex("작년|지난\\s*해|재작년").containsMatchIn(text) && Regex("오늘|이맘때|어제").containsMatchIn(text)) away("작년") else null
    val named = found.groupValues[1]
    val year = when {
        named == "재작년" -> now.year - 2
        named == "작년" || named.startsWith("지난") -> now.year - 1
        named == "올해" || named == "금년" -> now.year
        else -> named.filter { it.isDigit() }.toInt().let { if (it < 100) 2000 + it else it }
    }
    val month = YearMonth.of(year, found.groupValues[3].toInt())
    // 지난달과 이번 달, 앞으로 올 달은 다른 규칙이 답한다.
    return if (month >= YearMonth.from(now).minusMonths(1)) null else away("${year}년 ${month.monthValue}월")
}
private fun Assistant.away(time: String) = ConversationReply(Reply("$time 기록은 가지고 있지 않아요",
    if (access == DetectionAccess.NONE) "정기지출은 이번 달 기준으로만 계산해요. 이번 달로 물어보시면 바로 답할게요." else "결제 알림은 지난달과 이번 달까지만 볼 수 있어요.", choices = listOf(TOTAL_ASK, "지난달 얼마 썼어?").filter { offers(it) }), null)

private val remind = Regex("(알림|알람|문자|푸시|톡)\\s*(을|를|좀|도)?\\s*(\\S+\\s+)?(줘|주라|주세요|줄래|보내|울려|해\\s*(줘|주)|맞춰|예약|설정\\s*해|켜\\s*(줘|주))|(전날|되면|오면|(하루|이틀|사흘|일주일|[0-9]+일)\\s*전에?|(결제|나가기|빠지기|들어오기|만기)\\s*(되기\\s*)?전에(\\s*미리)?|그날|때마다|까먹지\\s*않게)\\s*(에)?\\s*(좀\\s*)?(알려|말해|깨워|불러)\\s*(줘|주)")
private val putIn = Regex("(부었|부은|넣었|넣은|모였|모았|모은|쌓였|쌓인|받았|받은|들어왔|들어온|갚았|갚은)")
private val allTime = Regex("총|지금\\s*까지|여태|그동안|이제\\s*까지|다\\s*합|전부|합쳐|얼마나|누적")
private val payBack = Regex("갚아|갚을|갚는|갚나|상환|나가|내야|내는")

/** 적어 두지 않는 것을 물은 말. 비슷한 숫자를 대신 말하지 않고 없다고 답한 뒤 아는 것을 알려 준다. */
private fun Assistant.unwritten(text: String): ConversationReply? {
    // "잔고 얼마"는 계좌를 읽지 않는다고 답한다.
    if (Regex("^\\s*(지금\\s*)?(내\\s*)?(통장\\s*|계좌\\s*)?잔(고|액)(이|은|는)?\\s*(\\S+\\s+)?(얼마|얼만|알려|보여|확인)").containsMatchIn(text)) return compute(Focus(About.Held(assets.filter { it.amount > 0 && it.kind == AssetKind.CASH }.map { it.name }, AssetKind.CASH.label), Ask.AMOUNT), text)
    if (remind.containsMatchIn(text) && !Regex("온\\s*(거|적)|왔|읽|결제\\s*알림(이|을|은)?\\s*(왜|어떻)").containsMatchIn(text)) {
        val on = subject(text, null)?.singleOrNull()
        val day = when (on) {
            is About.Charges -> charges(on.ids).singleOrNull()?.let { item -> comingUp(item)?.let { "${item.title} 다음 결제는 ${shortDate(it, now)}이에요." } }
            is About.Plans -> plans.singleOrNull { it.id in on.ids }?.let { "${it.label}${topicMark(it.label)} 매월 ${if (it.day == 31) "말일" else "${it.day}일"}로 적혀 있어요." }
            else -> null
        }
        return ConversationReply(Reply("대화에서는 알림을 켤 수 없어요", listOfNotNull(day, "적어 둔 항목을 열어 알림을 켜면 예정일 오전 9시 무렵에 알려드려요.").joinToString("\n"),
            if (on is About.Plans) AssistantLink.BankPlans else AssistantLink.Monthly), on?.let { topic(Focus(it, Ask.WHEN)) })
    }
    if (cardDue.containsMatchIn(text) && samples.orEmpty().none { "카드" in it.name } && plans.none { "카드" in it.label }) return ConversationReply(Reply("카드값이 나가는 날은 적혀 있지 않아요",
        "카드사 앱에서 결제일을 확인해 주세요. ‘카드값 60만원 매달 14일’처럼 말하면 적어 드려요."), null)
    val on = subject(text, null)?.singleOrNull() ?: return null
    if (on is About.Plans && on.ids.isNotEmpty() && putIn.containsMatchIn(text) && allTime.containsMatchIn(text) && !Regex("이번\\s*달|지난\\s*달").containsMatchIn(text)) {
        val plan = plans.filter { it.id in on.ids }
        val salary = plan.all { it.kind == BankKind.SALARY }
        return ConversationReply(Reply(if (salary) "지금까지 받은 돈은 더해 두지 않아요" else "지금까지 넣은 돈은 더해 두지 않아요", plan.joinToString("\n") { "${it.label} · 매월 ${if (it.day == 31) "말일" else "${it.day}일"} ${won(it.amount)}" } +
            "\n모인 금액은 은행 앱에서 확인해 주세요. ‘적금 500만원 있어’처럼 말하면 자산으로 적어 드려요.".takeIf { !salary }.orEmpty(), AssistantLink.BankPlans), topic(Focus(on, Ask.AMOUNT)))
    }
    if (on is About.Held && interestAsked.containsMatchIn(text) && Regex("몇|얼마|프로|퍼|%").containsMatchIn(text)) return compute(Focus(on, Ask.AMOUNT), text)
    if (Regex("(대출|빚|부채|융자)\\S*\\s*(을|를)?\\s*(다|전부|모두)?\\s*(갚으려면|갚는\\s*데|갚을\\s*때까지|갚으면)").containsMatchIn(text) && Regex("걸|언제|몇").containsMatchIn(text)) {
        val held = assets.filter { it.kind.debt && it.amount > 0 }.ifEmpty { return null }
        return ConversationReply(Reply("언제 다 갚을지는 계산할 수 없어요", held.joinToString("\n") { "${it.name} · ${won(it.amount)} 남은 것으로 적혀 있어요." } + "\n매달 갚는 돈과 금리는 적혀 있지 않아요. 상환 일정은 금융사 앱에서 확인해 주세요.", AssistantLink.Assets), topic(Focus(About.Held(held.map { it.name }, AssetKind.LOAN.label), Ask.AMOUNT)))
    }
    if (on is About.Held && Regex("대출|빚|부채|융자").containsMatchIn(text) && payBack.containsMatchIn(text) && Regex("이번\\s*달|다음\\s*달|매달|한\\s*달|월|언제|며칠").containsMatchIn(text)) {
        val held = assets.filter { it.name in on.names && it.amount > 0 }.ifEmpty { return null }
        return ConversationReply(Reply("매달 갚는 돈은 적혀 있지 않아요", held.joinToString("\n") { "${it.name} · ${won(it.amount)} 남은 것으로 적혀 있어요." } + "\n‘대출 이자 20만원 매달 5일’처럼 말하면 나갈 돈에 넣어 드려요.", AssistantLink.Assets), topic(Focus(on, Ask.AMOUNT)))
    }
    return null
}

private val savedAsk = Regex("^\\s*((방금|지금|아까|이제|그럼|그러면|그거|그건|이거|이건|아까\\s*거|다|잘|제대로|벌써|혹시)\\s*)*(저장|기록|등록|추가|입력|반영)\\s*(은\\s*다|이|은)?\\s*(돼\\s*있|된|됐|되었|되어|한|했)[가-힣]*(\\s*(거|건|것)[가-힣]*)?(\\s*맞[가-힣]*)?\\s*[?.!~]*$")

/** "방금 저장한 거야?" 무엇을 적었는지는 화면의 카드가 말한다. 언제 저장되는지만 답한다. */
private fun Assistant.saved(text: String): ConversationReply? = if (!savedAsk.containsMatchIn(text) || !asksYesNo.containsMatchIn(text)) null
    else ConversationReply(Reply("‘기록하기’를 누른 것만 저장돼요", "확인 카드에서 기록하기를 누르면 이 휴대폰에 바로 저장해요. 누르지 않은 것은 적지 않아요.",
        choices = listOf(Sense.TOTAL_LIST.question, Sense.PLAN_LIST.question).filter { offers(it) }), null)

/** "헬스장 지워도 돼?" 지우라는 말이 아니라 지우면 어떻게 되는지를 묻는다. */
private fun Assistant.allowed(text: String, asked: String): ConversationReply? = if (mayErase.containsMatchIn(text) || Regex("(지우|삭제하|없애)면\\s*(어떻|어케|어떡|뭐|무슨|괜찮|문제)").containsMatchIn(text) || Regex("(지워|삭제)").containsMatchIn(text) && asksKept.containsMatchIn(text)) written(text, asked) else null

private val daily = Regex("하루(에|당|치)?\\s*(\\S+\\s+)?(얼마|얼만)")

/** "하루에 얼마까지 써도 돼". 월급에서 남는 돈을 이번 달 날수로 나눈다. */
private fun Assistant.perDay(text: String): ConversationReply? {
    if (!daily.containsMatchIn(text) || !Regex("써도|쓰면|써야|쓸\\s*(수|까)|쓰는\\s*게").containsMatchIn(text) || Regex("남(은|는|아)|여유").containsMatchIn(text) || text.money().isNotEmpty()) return null
    val plan = planned?.takeIf { it.unallocated > 0 } ?: return null
    val days = now.lengthOfMonth()
    return ConversationReply(Reply("하루에 ${won(plan.unallocated / days)}꼴이에요", "이번 달 월급에서 등록한 정기지출과 저축을 빼면 ${won(plan.unallocated)} 남아요. 그 돈을 ${days}일로 나눴어요.\n이번 달에 이미 쓴 돈은 빼지 않았어요.", AssistantLink.Monthly), Topic.Allocation)
}

/** "하루 평균 얼마 써", "한 달 평균 지출". 알림은 두 달치뿐이라 여러 달의 평균은 내지 않고 달마다 쓴 돈을 보여 준다. */
private fun Assistant.usual(text: String): ConversationReply? {
    if ("평균" !in text || !Regex("지출|소비|쓰|쓴|썼|씀|결제|긁").containsMatchIn(text) || Regex("남들|다른|사람|시중|국민|또래|보다|비교|가구|대한민국|직장인|[0-9]\\s*대").containsMatchIn(text) || subject(text, null)?.isEmpty() != true || stranger(text) != null) return null
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val last = lastMonth.containsMatchIn(text)
    val period = if (last) report.previous else report.current
    val spent = period.sums.entries.singleOrNull()?.takeIf { it.key == Currency.KRW }?.value ?: return null
    val topic = Topic.Looked(Focus(About.Spent, Ask.SPENT, last))
    if ("하루" in text) {
        val days = if (last) period.from.lengthOfMonth() else now.dayOfMonth
        return ConversationReply(Reply("${period.from.monthValue}월에는 하루 평균 ${won(spent / days)} 썼어요", "${won(spent)}을 ${days}일로 나눴어요.\n$RECEIPTS", AssistantLink.Compare, usesDetection = true), topic)
    }
    return ConversationReply(Reply("평균을 낼 만큼 알림이 쌓이지 않았어요", listOf(report.previous, report.current).filter { it.count > 0 }.joinToString("\n") { "${it.label} · ${it.sums.text()}" } + "\n알림은 지난달과 이번 달 것만 볼 수 있어요. $RECEIPTS", AssistantLink.Compare, usesDetection = true), topic)
}

private val putAway = Regex("투자\\s*(해\\s*둔|해\\s*놓은|한|금액|금|액)|(주식|코인|펀드)(에)?\\s*(넣은|넣어\\s*둔|산|투자한|들어간)|내\\s*(주식|코인|펀드)")

/** "투자한 거 얼마야". 투자로 적은 자산만 답한다. 예금을 투자한 돈으로 말하지 않는다. */
private fun Assistant.invested(text: String): ConversationReply? {
    if (!putAway.containsMatchIn(text) || !Regex("얼마|얼만|총|있어|있나|뭐").containsMatchIn(text) || text.money().isNotEmpty() || Regex("추천|오를|올랐|내렸|전망|팔|살까|수익|벌었|잃").containsMatchIn(text)) return null
    val held = assets.filter { it.amount > 0 && it.kind == AssetKind.INVEST }
    if (held.isNotEmpty()) return compute(Focus(About.Held(held.map { it.name }, AssetKind.INVEST.label), Ask.AMOUNT), text)
    return ConversationReply(Reply("투자로 적은 기록이 없어요", "‘주식 300만원 있어’처럼 말하면 자산으로 적어 드려요. 시세는 알 수 없어요.", AssistantLink.Assets), null)
}

private val upBy = Regex("^\\s*(원)?\\s*(만큼|정도|쯤|이|만)?\\s*(더\\s*)?(오르|올리|올라|올려|뛰|늘|인상|많아)")
private val downBy = Regex("^\\s*(원)?\\s*(만큼|정도|쯤|이|만)?\\s*(더\\s*)?(내리|내려|떨어지|줄|깎|낮추|낮아|인하|적어)")

/** "월급이 5만원 오르면"은 월급이 5만원이라는 말이 아니라 지금보다 5만원 많다는 말이다. "5만원으로 오르면"은 말한 금액이 된다. */
internal fun moved(text: String, figure: Money, before: Long): Long = text.substring(figure.range.last + 1).let { after ->
    // 13,500원짜리가 "17,000원 오르면"이라면 오른 폭이 아니라 새 요금이다.
    if (upBy.containsMatchIn(after)) (if (figure.amount > before) figure.amount else before + figure.amount) else if (downBy.containsMatchIn(after)) (before - figure.amount).coerceAtLeast(0) else figure.amount
}

/** "월급 250만원이면 얼마 남아", "적금 100만원으로 올리면 얼마 남아". 한 가지 금액만 바꿔 다시 셈한다. */
private fun Assistant.whatIf(text: String): ConversationReply? {
    val figure = text.money().singleOrNull()?.takeIf { it.currency == Currency.KRW } ?: return null
    val rest = text.blank(listOf(figure.range))
    if (Regex("이자|금리|이율").containsMatchIn(rest) && Regex("얼마|몇").containsMatchIn(rest)) return ConversationReply(Reply("이자는 계산하지 않아요", "금리와 세금에 따라 달라져요. 받을 금액이나 낼 이자는 금융사 앱에서 확인해 주세요.", AssistantLink.Assets), null)
    if (!Regex("[가-힣]면(\\s|$|\\?)").containsMatchIn(rest) || !Regex("남|여유|쓸\\s*수").containsMatchIn(rest)) return null
    val about = subject(rest, null) ?: return null
    // "헬스장 7만원으로 오르면 월급에서 얼마 남아"는 한 항목의 금액만 바꾼다.
    (about.filterIsInstance<About.Charges>().singleOrNull()?.takeIf { !it.group && (about.size == 2 && Regex("월급|급여|봉급").containsMatchIn(rest) || about.size == 1 && planned != null && "남" in rest) })?.let { on ->
        val item = charges(on.ids).singleOrNull()?.takeIf { it.every == 1 && it.currency == Currency.KRW && !it.included } ?: return null
        val then = moved(text, figure, item.amount)
        val left = (planned ?: return null).unallocated + item.amount - then
        return ConversationReply(Reply("${item.title}${subjectMark(item.title)} ${won(then)}이면 " + if (left < 0) "${won(-left)} 모자라요" else "${won(left)} 남아요",
            "지금은 ${item.title} ${won(item.amount)}이고, 월급에서 정기지출과 저축을 빼면 ${won(left - item.amount + then)}이에요.\n생활비와 등록하지 않은 지출은 빼지 않았어요. 기록은 바꾸지 않았어요.", AssistantLink.Monthly), null)
    }
    val on = about.singleOrNull() as? About.Plans ?: return null
    val changed = plans.filter { it.id in on.ids }.ifEmpty { return null }
    if (changed.any { it.kind != BankKind.SALARY && it.kind != BankKind.SAVINGS && it.kind != BankKind.CMA }) return null
    val kind = changed.first().kind
    // 월급 말고 적금은 하나만 바꾼다. 여러 개면 무엇을 바꾸는지 모른다.
    if (kind != BankKind.SALARY && changed.size != 1) return null
    val plan = planned ?: return null
    val before = if (kind == BankKind.SALARY) plan.salary else changed.single().amount
    val then = moved(text, figure, before)
    val after = if (kind == BankKind.SALARY) plan.unallocated - before + then else plan.unallocated + before - then
    val name = if (kind == BankKind.SALARY) "월급" else changed.single().label
    return ConversationReply(Reply("$name${subjectMark(name)} ${won(then)}이면 " + if (after < 0) "${won(-after)} 모자라요" else "${won(after)} 남아요",
        "지금은 $name ${won(before)}이고, 월급에서 정기지출과 저축을 빼면 ${won(plan.unallocated)}이에요.\n생활비와 등록하지 않은 지출은 빼지 않았어요. 기록은 바꾸지 않았어요.", AssistantLink.Monthly), null)
}

/** "통신비가 10만원으로 뛰면"처럼 금액이 바뀌는 것을 가정한 말. */
internal val changing = Regex("(바꾸|바뀌|올리|올라가|오르|뛰|내리|내려가|낮추|떨어지|줄이|줄|늘|되)[가-힣]*면")

private val endIt = Regex("(해지|취소|탈퇴|해약|정지)\\s*(좀\\s*)?(해\\s*)?(줘|주라|주세요|줄래|달라|시켜)|(끊어|없애)\\s*(줘|주)")

/** "제일 비싼 구독 해지해줘". 어느 것인지 알려 주고, 해지는 대신하지 않는다고 말한다. */
private fun Assistant.endLargest(text: String): ConversationReply? {
    if (!endIt.containsMatchIn(text) || !Regex("제일|가장|젤").containsMatchIn(text) || !bySize.containsMatchIn(text)) return null
    val pool = (subject(text, null) ?: return null).let { on -> if (on.isEmpty()) group("정기지출") else (on.singleOrNull() as? About.Charges)?.takeIf { it.group } ?: return null }
    val found = compute(Focus(pool, if (cheap.containsMatchIn(text)) Ask.LEAST else Ask.MOST), text) ?: return null
    return ConversationReply(Reply("해지는 결제처에서 직접 하셔야 해요", found.reply.title + "이에요.\n결제처를 말하면 해지 방법을 알려드려요.", found.reply.link), found.topic)
}

/** "구독료 오른 거 있어?" 합계가 아니라 요금이 오른 것으로 감지한 내역이다. */
private fun Assistant.raised(text: String): ConversationReply? {
    if (!Regex("(오른|올라간|비싸진|인상된|인상한)\\s*(거|것|게|건|곳|데|구독|요금|애)|올린\\s*(곳|데)").containsMatchIn(text) || !Regex("있|뭐|어떤|어디").containsMatchIn(text) || Regex("작년|지난|저번|물가|주가|월급|이유|왜").containsMatchIn(text)) return null
    if ((subject(text, null) ?: return null).let { on -> on.size != 1 || (on.single() as? About.Charges)?.group != true } || stranger(text) != null) return null
    return canonical(if (thisMonth.containsMatchIn(text)) "이번 달 구독료 올랐어?" else "가격 인상된 구독 있어?")?.takeIf { it.reply.link == AssistantLink.Insights }?.unread()
}

private val monthOnly = Regex("(그럼|그러면)?(지난|저번|이번|요번)달(은|엔|에는|에|거는|꺼는)?(요)?(얼마[가-힣]*)?")

/** "스타벅스랑 쿠팡 합치면". 두 가게에서 쓴 돈을 더한다. */
private fun Assistant.shopsTogether(text: String, previous: Topic?): ConversationReply? {
    // "저번 달은?"은 방금 더한 두 가게를 지난달로 바꿔 묻는 말이다.
    (previous as? Topic.Kept)?.takeIf { it.sum && monthOnly.matches(IntentModel.compactQuery(text)) }?.let { kept -> return shopSum(kept.with + (focus(kept)?.about ?: return null), spell(text, null) ?: return null) }
    val on = subject(text, null)?.takeIf { it.size > 1 && it.all { about -> about is About.Shop } } ?: return null
    if (!Regex("다\\s|얼마|얼만|총|합|더하").containsMatchIn(text) || moreOf.containsMatchIn(text) || Regex("각각|따로|빼|말고").containsMatchIn(text) || stranger(text, on) != null) return null
    return shopSum(on, spell(text, null) ?: return null)
}

/** 견주거나 더할 기간. */
private class Spell(val label: String, val spent: SpendPeriod, val last: Boolean)

/** 말한 날이나 주, 달. 때를 말하지 않았으면 앞에서 말하던 달이고, 그것도 없으면 이번 달이다. 답할 수 없는 때면 null이다. */
private fun Assistant.spell(text: String, previous: Topic?): Spell? {
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    stretch(text)?.let { period ->
        if (strayPeriod.containsMatchIn(text.replaceRange(period.said, " "))) return null
        return Spell(period.label.removeSuffix("에"), report.within(period.from ?: report.since ?: now, period.to), false)
    }
    dayIn(text)?.let { return if (it > now) null else Spell("${it.monthValue}월 ${it.dayOfMonth}일", report.within(it, it), false) }
    val said = thisMonth.containsMatchIn(text) || lastMonth.containsMatchIn(text) || monthNumber.containsMatchIn(text)
    val last = (timeOf(text) ?: return null) || !said && focus(previous)?.last == true
    return (if (last) report.previous else report.current).let { Spell("${it.from.monthValue}월", it, last) }
}

private fun Assistant.shopSum(on: List<About>, spell: Spell): ConversationReply? {
    notReady()?.let { return ConversationReply(it, null) }
    val each = on.map { it.title to spell.spent.where(receiptsOf(it) ?: return null) }
    val sums = each.flatMap { it.second.payments() }.sumByCurrency({ it.currency }, { it.amount })
    val last = spell.last
    if (sums.isEmpty()) return ConversationReply(Reply("${spell.label} ${on.joinToString(", ") { it.title }} 결제 알림이 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), null)
    return ConversationReply(Reply("${spell.label} ${on.joinToString(", ") { it.title }} 결제 ${sums.text()}", each.joinToString("\n") { (name, spent) -> "$name · " + if (spent.count == 0) "결제 알림 없음" else "${spent.sums.text()}(${spent.count}건)" } + "\n$RECEIPTS", AssistantLink.Compare, usesDetection = true),
        Topic.Kept(Topic.Looked(Focus(on.last(), Ask.SPENT, last)), Ask.SPENT, with = on.dropLast(1), sum = true))
}


private val dateAsk = Regex("^\\s*(오늘|지금)(이|은)?\\s*(날짜(가|는)?\\s*)?(며칠|몇\\s*(월|일)|무슨\\s*(요일|날)|날짜)\\S*(\\s*\\S{1,3})?\\s*[?.!~]*$")

/** "오늘 며칠이야". 결제일을 되묻지 않는다. */
private fun Assistant.today(text: String): ConversationReply? = if (!dateAsk.containsMatchIn(text) || Regex("결제|나가|나갈|들어").containsMatchIn(text)) null else
    // 1970년 1월 1일은 목요일이다.
    next(0).let { ahead -> ConversationReply(Reply("오늘은 ${date(now.toEpochDay())} ${"월화수목금토일"[(now.toEpochDay() + 3).mod(7L).toInt()]}요일이에요", ahead?.reply?.title?.takeIf { it.endsWith("원") }?.let { "${it}이에요." } ?: "결제일이 궁금하면 이름을 함께 말해 주세요.", ahead?.reply?.link), ahead?.topic) }

/** "어제 월급 들어왔어?", "이번 달 저축 했나". 어느 날을 말했든 이번 달에 확인했다고 적었는지를 답한다. */
private fun Assistant.arrived(text: String): ConversationReply? {
    if (!Regex("어제|오늘|그제|그저께|방금|아까|벌써|이번\\s*달").containsMatchIn(text) || !(checked.containsMatchIn(text) || Regex("(했|됐|들어왔)(나|니|어|냐|던가|는지|을까|지|나요|어요)\\s*[?.!~]*$").containsMatchIn(text)) || !asksYesNo.containsMatchIn(text) || Regex("얼마|얼만|몇|언제").containsMatchIn(text)) return null
    val on = subject(text, null)?.singleOrNull() as? About.Plans ?: return null
    return if (on.ids.isEmpty() || stranger(text, listOf(on)) != null) null else compute(Focus(on, Ask.CHECKED), text)
}

/** "챗지피티 두 번 등록돼 있냐". 결제가 겹쳤는지가 아니라 몇 개를 적었는지를 묻는다. */
private fun Assistant.twice(text: String): ConversationReply? {
    overlapping(text)?.let { return it }
    if (!Regex("(두|2)\\s*(번|개|군데)|중복|이중|겹쳐|겹치").containsMatchIn(text) || !Regex("등록|적혀|적어|기록|추가|입력").containsMatchIn(text)) return null
    val on = subject(text, null)?.singleOrNull() as? About.Charges ?: return null
    if (on.group || on.ids.isEmpty()) return null
    return tally(on).let { ConversationReply(Reply("${on.title}${topicMark(on.title)} ${it.count}개 적혀 있어요", it.shown, it.link), it.topic) }
}

/** "겹치는 구독 있어?". 결제 알림이 아니라 적어 둔 구독 가운데 이름이 같은 것을 찾는다. 비슷한 서비스인지는 판단하지 않는다. */
private fun Assistant.overlapping(text: String): ConversationReply? {
    // "OTT 같은 구독"은 빗댄 말이고 "금액이 같은 구독"은 이름이 겹친 것이 아니다.
    if (!Regex("(겹치|겹쳐|겹친|중복\\S*|똑같은|이름\\S*\\s*같은|^\\s*(혹시\\s*|나\\s*|내\\s*)?같은)\\s*(\\S+\\s+)?(구독|서비스|멤버십)|(구독|서비스|멤버십)\\S*\\s*(\\S+\\s+)?(겹치|겹쳐|겹친)").containsMatchIn(text) || Regex("결제|청구|알림|얼마|문의|나갔|빠졌|할인|같은\\s*(날|달|주|시기|가격|금액|요금|회사)|(금액|가격|요금|값|날짜|결제일)\\S*\\s*(똑)?같은").containsMatchIn(text)) return null
    if (dictation.servicesIn(text).isNotEmpty()) return null
    val items = samples.orEmpty().filterNot { it.fixed }
    if (items.isEmpty()) return null
    val same = items.groupBy { it.name }.filterValues { it.size > 1 }
    val hint = "이름이 같은 구독만 찾아요. 비슷한 서비스끼리 겹치는지는 목록에서 직접 확인해 주세요."
    if (same.isEmpty()) return ConversationReply(Reply("이름이 같은 구독은 없어요", "$hint\n" + items.bySize().take(8).joinToString("\n") { "${it.title} · ${it.rate}" }, AssistantLink.Subscriptions), Topic.Fees)
    val on = same.values.maxBy { it.size }
    return ConversationReply(Reply(same.entries.joinToString(", ") { (name, all) -> "$name${topicMark(name)} ${all.size}개" } + " 적혀 있어요",
        same.values.flatten().joinToString("\n") { "${it.title} · ${it.rate}" } + "\n$hint", AssistantLink.Subscriptions), topic(Focus(About.Charges(on.map { it.id }, on.first().name), Ask.AMOUNT)))
}

private val planWord = Regex("(가족|패밀리|광고형?|프리미엄|스탠다드|스탠더드|베이직|베이식|학생|연간|월간|듀오|개인|평생|라이트|플러스|프로)\\s*(요금제?|플랜|형|멤버십|버전|할인|이용권|으?로\\s*(바꾸|갈아|변경|내리|올리))")

/** "넷플릭스 가족 요금제 얼마", "광고형으로 바꾸면 얼마 아껴". 적어 둔 금액을 다른 요금제의 값처럼 말하지 않는다. */
private fun Assistant.otherPlan(text: String, asked: String): ConversationReply? {
    if (!Regex("얼마|얼만|금액|가격|비싸|싸|아끼|아껴|절약|차이").containsMatchIn(text) || Regex("(돼|되어|적혀|등록)\\s*(있|놨|해)").containsMatchIn(text)) return null
    val on = subject(text, null)?.singleOrNull() as? About.Charges ?: return null
    if (on.group || on.ids.isEmpty()) return null
    var rest = text
    for (name in spokenNames(listOf(on), dictation.servicesIn(asked)).filter { it in rest }) rest = rest.replace(name, " ")
    val word = planWord.find(rest)?.groupValues?.get(1) ?: return null
    if (charges(on.ids).any { word in it.label || word in it.name }) return null
    return ConversationReply(Reply("${on.title} 요금제별 금액은 알 수 없어요", charges(on.ids).joinToString("\n") { "${it.title} · ${it.rate}으로 적혀 있어요." } +
        "\n요금제 가격은 결제처에서 확인해 주세요. ‘${on.title} 9,900원으로 바꾸면 얼마 아껴?’처럼 물어보시면 차이를 계산해 드려요.", link(charges(on.ids))), topic(Focus(on, Ask.AMOUNT)))
}

/** "이번 달에 새로 시작한 구독 있어". 시작한 날은 적어 두지 않는다. */
private fun Assistant.begun(text: String): ConversationReply? {
    if (!Regex("새로\\s*(시작|가입|구독|추가|생긴|들어|늘어)|신규").containsMatchIn(text) || !Regex("있|뭐|몇|어떤").containsMatchIn(text)) return null
    val on = (subject(text, null) ?: return null).singleOrNull() as? About.Charges ?: return null
    if (!on.group || on.ids.isEmpty()) return null
    return tally(on).let { ConversationReply(Reply("언제 시작했는지는 적혀 있지 않아요", "지금 ${it.said}.\n${it.shown}", it.link), it.topic) }
}

/** "통장에 있는 거 빚까지 다 보여줘". 모은 돈과 갚을 돈을 함께 보여 준다. */
private fun Assistant.allHeld(text: String): ConversationReply? {
    if (!Regex("(빚|대출|부채)\\s*(까지|도|이랑|랑|하고|포함)").containsMatchIn(text) || !Regex("통장|예금|적금|자산|모아|모은|가진|있는\\s*(거|돈)").containsMatchIn(text) || !Regex("다\\s|보여|전부|싹|모두|얼마|뭐|정리").containsMatchIn(text)) return null
    val held = assets.filter { it.amount > 0 }.ifEmpty { return null }
    return if (Regex("얼마|합|총").containsMatchIn(text)) compute(Focus(About.Held(held.map { it.name }, NET), Ask.AMOUNT), text) else tally(About.Held(held.map { it.name }, NET)).let { ConversationReply(Reply(it.said, it.shown, it.link), it.topic) }
}

private val whichEnd = Regex("(정리|끊|해지|줄이|줄일|없애|버리|취소|포기).*(뭐|뭘|어떤|어느|추천|제일|가장|젤|낫|좋|먼저|부터)|(뭐|뭘|어떤|어느|추천|제일|가장|젤|중에|중).*(정리|끊|해지|줄이|줄일|없애|버리|취소|포기)")

/** "구독 중에 뭐 끊을까", "넷플릭스랑 헬스장 중에 뭐 정리하지". 말한 것 안에서만 금액이 큰 것부터 보여 준다. */
private fun Assistant.endWhich(text: String): ConversationReply? {
    if (!whichEnd.containsMatchIn(text) || !Regex("뭐|뭘|어떤|어느|어디").containsMatchIn(text) || endIt.containsMatchIn(text) || Regex("방법|어떻게|기록|얼마|(해지|정리|취소|탈퇴|포기)\\s*(했|한(?!\\s*다면)|해\\s*(놓|놨|둔|뒀))|끊은|끊었|없앤|줄인").containsMatchIn(text)) return null
    val on = subject(text, null)?.takeIf { it.isNotEmpty() && it.all { about -> about is About.Charges } }?.map { it as About.Charges } ?: return null
    if (on.size == 1 && (!on.single().group || on.single().title == "정기지출") || on.size > 1 && on.any { it.group } || stranger(text, on) != null) return null
    val items = charges(on.flatMap { it.ids }.distinct()).filter { !it.included }.bySize()
    if (items.size < 2 || items.any { it.currency != Currency.KRW }) return null
    val top = items.first()
    return ConversationReply(Reply("금액으로만 보면 ${top.title}${subjectMark(top.title)} 가장 커요", items.take(5).joinToString("\n") { "${it.title} · ${it.rate}" } + more(items.size) + "\n얼마나 자주 쓰는지는 알 수 없어요. 덜 쓰는 것부터 정리해 보세요.", link(items)), topic(Focus(About.Charges(listOf(top.id), top.title), Ask.AMOUNT)))
}

private val cardDue = Regex("카드\\s*(값|대금|비|요금|결제)\\s*(은|는|이|가)?\\s*(\\S+\\s+)?(언제|며칠|몇\\s*일)")

private val interestAsked = Regex("이자|금리|이율")

private val asWas = Regex("^\\s*(원)?\\s*(이|이었|였|아니)?\\s*(인가|인지|이던가|던가|아니었|이었|였|아닌가|아니야|이야|인\\s*거|지\\s*[?]|맞|이지|냐|이냐|이니|이랬)")

/** "넷플릭스 17000원이던가?" 말한 금액이 맞는지 묻는 말에는 적어 둔 금액으로 답한다. */
private fun Assistant.confirmed(text: String): ConversationReply? {
    val figure = text.money().singleOrNull() ?: return null
    if (!asWas.containsMatchIn(text.substring(figure.range.last + 1)) || Regex("바꿔|바꿨|올랐|올려|추가|등록|적어|면\\s|으면").containsMatchIn(text)) return null
    return recorded(text, figure)
}

private val apart = Regex("추가|바꿔|올려|적어\\s*줘|면\\s*(\\S+\\s+)?(남|얼마|몇|모)|지난|저번|작년|이자|모으|모아|이번\\s*달|다음\\s*달|쓴|썼|긁|남|써도|사도|더\\s*내|하루|합치|합해|전부")

/** "헬스장 6만원 넘나", "넷플릭스 17000원까지 올랐나", "월급 200만원밖에 안 되나". 말한 금액으로 바꾸려는 말이 아니라 적어 둔 금액을 묻는 말이다. */
private fun Assistant.matched(text: String): ConversationReply? {
    val figure = text.money().singleOrNull() ?: return null
    if (!doubting.containsMatchIn(text) && !asksYesNo.containsMatchIn(text) && !deliberating.containsMatchIn(text)) return null
    val rest = text.blank(listOf(figure.range))
    // 얼마인지를 묻는 말은 금액이 맞는지 묻는 말이 아니다.
    if (Regex("얼마|얼만|언제|며칠|몇").containsMatchIn(rest)) return null
    // "17000원으로 바꿔야 하나"는 지금 얼마로 적혀 있는지와 바꾸는 말을 알려 준다.
    val apart = apart.containsMatchIn(if (deliberating.containsMatchIn(text)) text.replace(Regex("추가|바꿔|올려"), " ") else text)
    if ("목표" in text && !Regex("남|모으|모아|면\\s").containsMatchIn(text)) return goalReply(rest, null, target = true)
    val about = subject(rest, null)
    // 적어 두지 않은 이름의 금액은 맞는지 알 수 없다.
    if (about.isNullOrEmpty()) return if (apart) null else (dictation.servicesIn(text).singleOrNull()?.let { id -> subscriptionServices.first { it.id == id }.name } ?: fixedBills.keys.firstOrNull { it in IntentModel.compactQuery(text) } ?: text.substring(0, figure.range.first).trim().takeIf { it.length in 2..10 && nounLike(it) && !Regex("구독|고정비|지출|결제|요금|한\\s*달|매달|매월|달에|하루|에$").containsMatchIn(it) && !Regex("줄이|줄였|아끼|아낄|절약|벌").containsMatchIn(text) })?.let { name ->
        ConversationReply(Reply("‘$name’ 기록은 없어요", "적어 두지 않은 금액은 알 수 없어요. 적으려면 ‘$name ${if (figure.currency == Currency.KRW) won(figure.amount) else text.substring(figure.range).trim()} 추가해줘’라고 말해 주세요."), null) }
    val on = about.singleOrNull() ?: return null
    // 적어 둔 것이 없으면 맞는지 견줄 금액도 없다.
    if (on is About.Plans && on.ids.isEmpty() || on is About.Held && on.names.isEmpty() || on is About.Charges && on.ids.isEmpty()) return if (apart && on !is About.Held) null else compute(Focus(on, Ask.AMOUNT), rest)
    if (on is About.Shop) return compute(Focus(on, Ask.SPENT, timeOf(text) ?: return null), text)
    if (on is About.Held) return if (Regex("써도|사도|더\\s*내|이자|모으|면\\s").containsMatchIn(text)) null else recorded(text, figure)
    // "통신비 55000원 나갔나"는 실제로 결제됐는지를 묻는다.
    if (Regex("(나갔|빠졌|빠져\\s*나갔|들어왔|넣었|결제\\s*(됐|되었|했)|청구\\s*됐)\\S*\\s*$").containsMatchIn(text)) return if (on is About.Charges && !on.group || on is About.Plans) compute(Focus(on, Ask.SPENT, timeOf(text) ?: return null), text) else null
    return if (apart) null else recorded(text, figure)
}

private val saidDay = Regex("(?<![0-9월])(?<![0-9월]\\s)(매달\\s*|매월\\s*)?([12][0-9]|3[01]|[1-9])\\s*일(?!\\s*(날\\s*부터|주|동안|마다|간|전|뒤|후|안(?!\\s)|내에|내로|치|부터))(날)?\\s*(에)?\\s*")

/** "통신비 3일 아닌가", "월급 매달 20일 맞지". 말한 날이 맞는지 묻는 말에는 적어 둔 날짜로 답한다. */
private fun Assistant.confirmedDay(text: String): ConversationReply? {
    val said = saidDay.find(text) ?: return null
    if (!doubting.containsMatchIn(text) && !asksYesNo.containsMatchIn(text) && !asWas.containsMatchIn(text.substring(said.range.last + 1)) || Regex("[0-9]\\s*월|얼마|뭐|몇|지난|저번|이번|다음|(결제|이체|납부|입금|송금)\\s*(했|됐|되었)|넣|들어왔|썼|쓴|긁|갔|빠졌|샀|추가|바꿔|남|주말|만기|목표").containsMatchIn(text)) return null
    val rest = text.replaceRange(said.range, " ")
    val on = subject(rest, null)?.singleOrNull() ?: return null
    if (on is About.Plans && on.ids.isEmpty()) return compute(Focus(on, Ask.WHEN), rest)
    val (name, day, link) = when (on) {
        is About.Charges -> charges(on.ids).singleOrNull()?.takeIf { !on.group && it.every == 1 && !it.included }?.let { Triple(it.title, it.registered, link(listOf(it))) }
        is About.Plans -> plans.singleOrNull { it.id in on.ids }?.let { Triple(it.label, it.day, AssistantLink.BankPlans) }
        else -> null
    } ?: return null
    val asked = said.groupValues[2].toInt()
    // "25일이었나 말일이었나"는 둘 가운데 무엇인지를 묻는다.
    val same = asked == day && saidDay.findAll(text).count() + (if ("말일" in text) 1 else 0) == 1
    val shown = if (day == 31) "말일" else "${day}일"
    return ConversationReply(Reply((if (same) "맞아요. " else "") + "$name${topicMark(name)} 매월 ${shown}로 적혀 있어요", "직접 적은 기록이에요." + if (same || asked == day) "" else " 날짜가 바뀌었으면 ‘$name ${asked}일로 바꿔줘’라고 말해 주세요.", link), topic(Focus(on, Ask.WHEN)))
}

/** 말한 금액과 적어 둔 금액을 견준 답. 이름이 하나로 정해지지 않으면 null이다. */
private fun Assistant.recorded(text: String, figure: Money): ConversationReply? {
    val on = subject(text.blank(listOf(figure.range)), null)?.singleOrNull() ?: return null
    if (on is About.Charges && !on.group && charges(on.ids).let { items -> items.size in 2..5 && items.all { it.every == 1 && it.currency == Currency.KRW && !it.included } }) return charges(on.ids).let { items ->
        ConversationReply(Reply("${on.title}${topicMark(on.title)} ${items.size}건이고 합하면 월 ${won(items.sumOf { it.amount })}이에요", items.joinToString("\n") { "${it.title} · ${it.rate}" } + "\n직접 적은 기록이에요.", link(items)), topic(Focus(on, Ask.AMOUNT))) }
    val (line, amount, link) = when (on) {
        is About.Charges -> charges(on.ids).singleOrNull()?.let { Triple(it.rate, it.amount.takeIf { _ -> it.every == 1 && it.currency == figure.currency && !it.included }, link(listOf(it))) }
        is About.Plans -> plans.singleOrNull { it.id in on.ids }?.let { Triple("매월 ${won(it.amount)}", it.amount, AssistantLink.BankPlans) }
        is About.Held -> assets.singleOrNull { it.name in on.names && it.amount > 0 }?.let { Triple(won(it.amount), it.amount, AssistantLink.Assets) }
        else -> null
    } ?: return null
    val same = figure.currency.format(figure.amount) in line
    // "월급 300 맞아?"처럼 단위 없이 말한 금액으로 바꾸라고 권하지 않는다.
    val sure = !(on is About.Charges && on.group) && !Regex("넘|보다|이상|이하|미만|초과|밖에|씩이나|비싼|비싸|적당|괜찮|많은|많이").containsMatchIn(text) && (figure.currency != Currency.KRW || Regex("[원천만억]").containsMatchIn(text.substring(figure.range)))
    return ConversationReply(Reply((if (same) "맞아요. " else "") + "${on.title}${topicMark(on.title)} ${line}으로 적혀 있어요", (if (amount == null || same || figure.range.last + 1 < text.length && figure.amount < 1_000 || figure.currency != Currency.KRW) "" else "${won(figure.amount)}보다 ${won(kotlin.math.abs(amount - figure.amount))} ${if (amount > figure.amount) "많아요" else "적어요"}.\n") + "직접 적은 기록이에요." + if (same || !sure) "" else " 금액이 바뀌었으면 ‘${on.title} ${if (figure.currency == Currency.KRW) won(figure.amount) else text.substring(figure.range).trim()}${if (figure.currency == Currency.USD && text.substring(figure.range).trim().endsWith("달러")) "" else "으"}로 바꿔줘’라고 말해 주세요.", link), topic(Focus(on, Ask.AMOUNT)))
}

// ---- 적어 두었는지 ----

private val asksKept = Regex("(등록|기록|추가|저장|입력|적어|적혀|지워|삭제|넣어)\\s*(해\\s*)?(진|졌|져|된|됐|되|돼|놨|놓|뒀|둔|둬|했|한|있)\\S*|지웠\\S*|(구독|가입)\\s*(하고\\s*있|한\\s*(적|거|게)|했|중)\\S*")
private val mayErase = Regex("(지워|삭제해|없애|빼)도\\s*(돼|되|될|괜찮)|(지워|삭제해)야\\s*(하|할|되|될|돼)|(지우|삭제하)는\\s*(게|것이|편이)|(지울|삭제할|지워\\s*버릴)(지\\s*말지|까)")
private val asksEnded = Regex("(해지|탈퇴|해약|취소|끊|그만\\s*뒀)\\S*\\s*(했|됐|된|되었|었|한|은)\\S*(\\s*(거|건|적)\\S*)?")
private val asksYesNo = Regex("\\?\\s*$|(나|냐|니|는지|던가|려나|을까|건가|거야|거지|거\\s*아냐|거\\s*아니야|죠|있음|있어)(요)?(\\s*(내가|나|제가|그거|이거))?\\s*[.!~]*$")
private val otherThing = Regex("얼마|얼만|언제|며칠|몇|뭐|뭘|무엇|어디|어떤|어떻|왜|방법|목록|비교|보다|전부|합|구독료|금액")

/** "월세 등록해놨나", "넷플 기록 지워진 거야?", "멜론 구독한 적 있나". 적은 것이 있는지만 묻는 말에 전체 금액이나 적는 방법으로 답하지 않는다. */
private fun Assistant.written(text: String, asked: String): ConversationReply? {
    val erase = mayErase.containsMatchIn(text)
    val ended = !erase && asksEnded.containsMatchIn(text)
    if (!erase && !(asksYesNo.containsMatchIn(text) && (ended || asksKept.containsMatchIn(text))) || otherThing.containsMatchIn(text) || Regex("또|다시|재청구|결제|청구|알림|비밀번호|볼\\s*수|보여|이번\\s*달|지난\\s*달").containsMatchIn(text) || bySize.containsMatchIn(text)) return null
    // 목표는 다른 기록과 따로 적혀 있다.
    goals.singleOrNull { goal -> IntentModel.compactQuery(goal.title) in IntentModel.compactQuery(text) || "목표" in text && goals.size == 1 }?.takeIf { !ended }?.let { goal ->
        return ConversationReply(if (erase) Reply("${goal.title} 목표를 지워도 모은 돈은 그대로예요", "앱의 목표만 없어져요.\n지우려면 ‘${goal.title} 목표 지워줘’라고 말해 주세요.", AssistantLink.Goal(goal.id))
        else Reply("${goal.title} 목표는 적혀 있어요", goal.detail.substringAfterLast("\n"), AssistantLink.Goal(goal.id)), Topic.Goal(goal.id)) }
    val about = subject(text, null)
    if (about != null && about.size > 1) return null
    val on = about?.singleOrNull()
    val name = on?.title ?: dictation.servicesIn(text).singleOrNull()?.let { id -> subscriptionServices.first { it.id == id }.name } ?: fixedBills.keys.firstOrNull { it in IntentModel.compactQuery(text) }
        ?: (calledIn(asked) ?: loan.find(text)?.value)?.takeIf { nounLike(it) } ?: return null
    if (ended) return if (on == null || on is About.Charges && !on.group) stopped(text, name) else null
    val line = when (on) {
        null -> null
        is About.Charges -> if (on.group || on.ids.isEmpty()) return null else charges(on.ids).joinToString("\n") { item -> "${item.title} · ${item.rate}" + (comingUp(item)?.let { " · 다음 결제 ${shortDate(it, now)}" } ?: "") }
        is About.Plans -> plans.filter { it.id in on.ids }.joinToString("\n") { "${it.label} · 매월 ${if (it.day == 31) "말일" else "${it.day}일"} ${won(it.amount)}" }.ifEmpty { null }
        is About.Held -> if (on.title == NET || on.title == "모아 둔 돈") return null else assets.filter { it.name in on.names && it.amount > 0 }.joinToString("\n") { "${it.name} · ${won(it.amount)}" }.ifEmpty { null }
        else -> return null
    }
    if (line == null) return ConversationReply(Reply("‘$name’ 기록은 없어요", (if ("적" in text && "있" in text || "구독" in text || "가입" in text) "예전에 쓴 적이 있는지는 알 수 없어요. " else "") +
        "‘$name 1만원 매달 5일’처럼 금액과 날짜를 말하면 적어 드려요."), null)
    if (erase) return ConversationReply(Reply("$name 기록을 지워도 실제 결제는 그대로예요", "앱의 기록만 없어져요. 합계와 알림에서도 빠져요.\n지우려면 ‘$name 지워줘’라고 말해 주세요."), on?.let { topic(Focus(it, Ask.AMOUNT)) })
    return ConversationReply(Reply("$name${topicMark(name)} 적혀 있어요", "$line\n직접 적은 기록이에요."), on?.let { topic(Focus(it, Ask.AMOUNT)) })
}
private val loan = Regex("월세|전세|보험료?|관리비|할부")

private fun Assistant.stopped(text: String, name: String): ConversationReply {
    val known = dictation.servicesIn(text).singleOrNull()
    if (known != null) return stops(text).let { if (it.topic == null) it.copy(topic = Topic.Service(known)) else it }
    return ConversationReply(Reply("$name 해지 기록은 아직 없어요", "해지했다면 ‘$name 지워줘’라고 말해 주세요. 실제로 해지됐는지는 결제처에서 확인할 수 있어요."), null)
}

// ---- 기간을 정해 쓴 돈 ----

/** [from]이 null이면 저장된 알림 전부다. */
private class Stretch(val label: String, val from: LocalDate?, val to: LocalDate, val said: IntRange)

private val spending = Regex("쓴|썼|긁|질렀|지른|지출|소비|결제\\s*(금액|내역|한|됐|했)|나갔|나간(?!당|다|대)|냈|낸|샀|시켰|시킨|털렸|털린")
private val farther = Regex("보다|비교|대비|차이|예정|나갈|나가는|나가|빠질|남은|남았|남아|한도|평균|하루")
/** "주문", "주유"의 "주"는 한 주가 아니다. 붙여 쓴 "전주"는 도시 이름일 수 있어 읽지 않는다. */
private const val NOT_WEEK = "(?!\\s*말|문|유|차|식|민|소|택|방|인|류|점|스|행|거지)"
private val pastWeek = Regex("(?<![가-힣])(지난|저번|전\\s)\\s*주$NOT_WEEK(에는|에도|에|엔|는|은|꺼|거|동안)?")
private val presentWeek = Regex("(?<![가-힣])(이번|요번)\\s*주$NOT_WEEK(에는|에도|에|엔|는|은|꺼|거|동안)?|(?<![가-힣])금주(?![가-힣]*(결심|중))")
private val pastWeekend = Regex("(지난|저번|이번|요번)?\\s*주말(에는|에도|에|엔|는|은|동안)?")
private val recentDays = Regex("(최근|지난)?\\s*(일주일|한\\s*주|보름|열흘|사흘|이틀|(?<![0-9])[1-9][0-9]?\\s*일)\\s*(동안|간|사이)(에)?|(최근|지난)\\s*(일주일|한\\s*주|보름|열흘|사흘|이틀|[1-9][0-9]?\\s*일)")
internal val fromTo = Regex("(?:(1[0-2]|[1-9])월\\s*)?([0-9]{1,2})일?\\s*(?:부터|에서|~|-)\\s*(?:(1[0-2]|[1-9])월\\s*)?([0-9]{1,2})일(까지)?")
private val monthPart = Regex("(지난\\s*달|저번\\s*달|이번\\s*달|(?:1[0-2]|[1-9])월)\\s*(초|중순|말)(쯤|께|경)?(에는|에만|에|엔)?(?![가-힣])")
/** "주말 빼고", "주말마다"처럼 말한 기간의 금액을 묻지 않은 말. */
private val notWithin = Regex("^\\s*(은|는|만|을|를|거|꺼|에)?\\s*(빼|말고|말구|제외|마다|외에)")
private val soFar = Regex("지금\\s*까지|여태(껏|까지)?|이제\\s*까지|여지껏|그동안|통틀어|누적(으로)?|전체\\s*기간")

private const val NEAR_MONTH = "(?<![0-9])(?:1[0-2]|[1-9])월(?!급)|(?:지난|저번|이번|요번|이)\\s*달"
/** "11월 12월 두 달 동안", "지난달이랑 이번 달 합쳐서". 두 달을 견주는 말은 아니다. */
private val twoMonths = Regex("($NEAR_MONTH)\\s*(?:에|이랑|랑|하고|과|와|,|이고)?\\s*($NEAR_MONTH)(?:에|에는|을|를|까지)?(?:\\s*(?:두|2)\\s*달)?(?:\\s*(?:동안|간|통틀어|합쳐서?|합해서?|합치면|다|모두|전부|치))*")
private val sideBySide = Regex("보다|비교|차이|더\\s*(많|적|썼|쓴|나)|중에|중\\s|어느\\s*달|늘|줄|달라|변")
private val bothHeld = Regex("(?:최근|지난|요)?\\s*(?<![가-힣0-9])(?:두|2)\\s*달\\s*(?:동안|간|치|새|사이)(?:에)?")
/** 가장 큰 결제 한 건을 묻는 말. "가장 크게 쓴 곳"은 가게를 묻는 말이다. */
private val largestOne = Regex("최고액|(제일|가장|젤)\\s*(큰|비싼|크게|비싸게)(\\s*(긁은|쓴|산|나간|결제한|낸|지른)\\s*(건|거|게|것)(이|은|을)?(?![가-힣]))?(?!.*(곳|데|가게|구독|고정비))")
private val visiting = Regex("갔|들렀|다녀|뜯긴|뜯겼|나간\\s*돈|몇\\s*(번|건|차례)")

private val Assistant.bothLabel get() = "${now.minusMonths(1).monthValue}월과 ${now.monthValue}월에"

private fun Assistant.stretch(text: String): Stretch? {
    // 1970년 1월 1일은 목요일이다.
    val monday = now.minusDays((now.toEpochDay() + 3).mod(7L))
    val month = YearMonth.from(now)
    fun of(number: Int) = YearMonth.of(if (number > now.monthValue) now.year - 1 else now.year, number)
    fromTo.find(text)?.let { found ->
        val (first, start, second, end) = found.destructured
        val opening = if (first.isNotEmpty()) of(first.toInt()) else if (lastMonth.containsMatchIn(text)) month.minusMonths(1) else month
        val closing = if (second.isNotEmpty()) of(second.toInt()) else opening
        if (start.toInt() !in 1..opening.lengthOfMonth() || end.toInt() !in 1..31) return null
        val from = opening.atDay(start.toInt())
        val to = closing.atDay(minOf(end.toInt(), closing.lengthOfMonth()))
        return if (to < from || from > now) null else Stretch("${shortDate(from, now)}부터 ${if (to.monthValue == from.monthValue) "${to.dayOfMonth}일" else shortDate(to, now)}까지", from, minOf(to, now), found.range)
    }
    weekSpan(text)?.let { (label, days, said) -> return if (days.first > now) null else Stretch("${label}에", days.first, minOf(days.second, now), said) }
    monthPart.find(text)?.let { found ->
        val (name, part) = found.destructured
        val on = if (name.first().isDigit()) of(name.takeWhile { it.isDigit() }.toInt()) else if (thisMonth.containsMatchIn(name)) month else month.minusMonths(1)
        val (from, to) = when (part) { "초" -> 1 to 10; "중순" -> 11 to 20; else -> 21 to on.lengthOfMonth() }
        return if (on.atDay(from) > now) null else Stretch("${on.monthValue}월 ${part}에", on.atDay(from), minOf(on.atDay(to), now), found.range)
    }
    twoMonths.find(text)?.let { found ->
        val (first, second) = found.destructured
        fun month(said: String) = if (said.first().isDigit()) of(said.takeWhile { it.isDigit() }.toInt()) else if (thisMonth.containsMatchIn(said)) month else month.minusMonths(1)
        return if (setOf(month(first), month(second)) != setOf(month, month.minusMonths(1)) || sideBySide.containsMatchIn(text)) null else
            Stretch(bothLabel, month.minusMonths(1).atDay(1), now, found.range)
    }
    bothHeld.find(text)?.takeUnless { sideBySide.containsMatchIn(text) }?.let { return Stretch(bothLabel, month.minusMonths(1).atDay(1), now, it.range) }
    pastWeek.find(text)?.let { return Stretch("지난주에", monday.minusDays(7), monday.minusDays(1), it.range) }
    presentWeek.find(text)?.let { return Stretch("이번 주에", monday, now, it.range) }
    pastWeekend.find(text)?.let { found ->
        val here = now >= monday.plusDays(5) && !Regex("지난|저번").containsMatchIn(found.value)
        if (!here && Regex("이번|요번").containsMatchIn(found.value)) return null
        val saturday = if (here) monday.plusDays(5) else monday.minusDays(2)
        return Stretch(if (here) "이번 주말에" else "지난 주말에", saturday, minOf(saturday.plusDays(1), now), found.range)
    }
    recentDays.find(text)?.let { found ->
        val days = when {
            Regex("일주일|한\\s*주").containsMatchIn(found.value) -> 7
            "보름" in found.value -> 15
            "열흘" in found.value -> 10
            "사흘" in found.value -> 3
            "이틀" in found.value -> 2
            else -> found.value.filter { it.isDigit() }.toInt()
        }
        return Stretch(if (days == 7) "최근 일주일에" else "최근 ${days}일에", now.minusDays(days - 1L), now, found.range)
    }
    // "이번 달 지금까지"는 이번 달이다.
    return soFar.find(text)?.takeIf { !thisMonth.containsMatchIn(text) && !lastMonth.containsMatchIn(text) && !monthNumber.containsMatchIn(text) }?.let { Stretch("지금까지", null, now, it.range) }
}

private fun Assistant.spentWithin(text: String, previous: Topic?): ConversationReply? {
    val before = focus(previous)?.about
    val going = before == About.Spent || before is About.Shop
    val asks = spending.containsMatchIn(text) || visiting.containsMatchIn(text) || largestOne.containsMatchIn(text)
    if (!asks && !going || farther.containsMatchIn(text)) return null
    val period = stretch(text) ?: return null
    if (notWithin.containsMatchIn(text.substring(period.said.last + 1))) return null
    val rest = text.replaceRange(period.said, " ")
    val plain = largestOne.replace(rest, " ")
    if (stretch(rest) != null || strayPeriod.containsMatchIn(rest)) return null
    val on = subject(rest, null) ?: return null
    if (period.label == bothLabel && Regex("각각|따로").containsMatchIn(text)) return if (on.size > 1 || stranger(plain, on) != null) null else bothMonths(on.singleOrNull() ?: About.Spent, apart = true)
    if (!asks && (on.isNotEmpty() || IntentModel.compactQuery(rest).length > 6) || stranger(plain, on) != null) return null
    val about = on.singleOrNull() ?: if (on.isEmpty()) (if (going && !asks || before is About.Shop && !Regex("총|전부|다\\s|전체").containsMatchIn(rest)) before else About.Spent) else return null
    val kind = (about as? About.Charges)?.takeIf { it.group }?.let { when (it.title) { "구독" -> SpendKind.SUBSCRIPTION; "고정비" -> SpendKind.FIXED; else -> null } ?: return null }
    val match = if (kind != null) { _ -> true } else receiptsOf(about) ?: return null
    // 넣은 적금이나 월급은 결제 알림에 없다. 등록한 항목의 알림이 하나도 없으면 다른 답이 맡는다.
    if (kind == null && about is About.Charges && receipts.none(match) && access != DetectionAccess.NONE) return null
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val since = report.since
    val found = report.within(period.from ?: since ?: now, period.to).where(match).let { if (kind == null) it else it.of(kind) }
    val name = if (kind != null) kind.label else about.title
    val at = if (about == About.Spent) "" else if (kind != null) "$name 결제로 " else "$name${if (about is About.Shop) "에" else "에"} "
    val days = "${shortDate(period.from ?: since ?: now, now)}~${if (period.from != null && period.from.monthValue == period.to.monthValue) "${period.to.dayOfMonth}일" else shortDate(period.to, now)}"
    val early = if (period.from != null && since != null && since > period.from) "저장된 알림은 ${date(since.toEpochDay())}부터 있어요.\n" else ""
    val topic = Topic.Looked(Focus(if (kind != null) About.Spent else about, Ask.SPENT))
    if (found.count == 0) return ConversationReply(Reply("${period.label} ${if (about == About.Spent) "" else "$name "}결제 알림이 없어요", "$days\n${early}알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), topic)
    val places = found.places()
    val top = places.first()
    val title = when {
        about == About.Spent && largestOne.containsMatchIn(rest) -> found.payments().filter { it.currency == top.currency }.maxBy { it.amount }.let { "${period.label} 가장 큰 결제는 ${shopBrand(it.displayMerchant)} ${it.currency.format(it.amount)}이에요" }
        about == About.Spent && Regex("제일|가장|젤|주로|어디|어느|많이").containsMatchIn(rest) && !Regex("얼마|얼만").containsMatchIn(rest) -> if (places.size > 1) "${period.label}는 ${top.name}에 가장 많이 썼어요" else "${period.label}는 ${top.name}에만 ${found.sums.text()} 썼어요"
        Regex("몇\\s*(번|건|차례)|횟수|건수").containsMatchIn(rest) -> "${period.label} ${at.replace(Regex("에 $"), "에서 ")}${found.count}번 결제했어요"
        else -> "${period.label} $at${found.sums.text()} 썼어요"
    }
    // 두 달에 걸친 기간은 달마다 얼마인지 함께 보여 준다.
    val months = found.payments().groupBy { YearMonth.from(LocalDate.ofEpochDay(it.day)) }.toList().sortedByDescending { it.first }
    val lines = if (about != About.Spent) found.dates() else if (found.count <= 5) found.payments().sortedByDescending { it.atMillis }.map { "${shortDate(LocalDate.ofEpochDay(it.day), now)}  ${shopBrand(it.displayMerchant)} · ${it.currency.format(it.amount)}" } else places.take(5).map { "${it.name} · ${it.currency.format(it.amount)}(${it.count}건)" } + listOfNotNull("외 ${places.size - 5}곳".takeIf { places.size > 5 })
    return ConversationReply(Reply(title, "$days · ${found.count}건\n" + (if (months.size > 1) months.joinToString(", ") { (month, items) -> "${month.monthValue}월 ${items.sumByCurrency({ it.currency }, { it.amount }).text()}" } + "\n" else "") +
        lines.joinToString("\n", postfix = "\n") + early + RECEIPTS, AssistantLink.Compare, usesDetection = true), topic)
}
/** 이 규칙이 읽지 않는 때. */
private val strayPeriod = Regex("작년|재작년|올해|내년|분기|반기|(두|세|석|네|몇|[0-9]+)\\s*(달|개월|년)|어제|그제|그저께|오늘|내일|시즌|봄|여름|가을|겨울|(?<![0-9])[0-9]{1,2}일")

// ---- 날짜 하나 ----

private val dayAsked = Regex("(?:(1[0-2]|[1-9])월\\s*|(다음|담)\\s*달\\s*)?(?<![0-9])([0-9]{1,2})일")
private val happening = Regex("(뭐|뭔|무슨|어떤|머)\\s*(가\\s*|일이?\\s*|거\\s*|게\\s*)?(있|날|예정|일정|들어)|일정|스케줄")

/** "25일에 뭐 있어?" 나갈 결제와 들어올 돈, 만기를 그날 것만 모은다. */
private fun Assistant.onDay(text: String): ConversationReply? {
    if (!happening.containsMatchIn(text) || spending.containsMatchIn(text) || fromTo.containsMatchIn(text)) return null
    val found = dayAsked.find(text) ?: return null
    val day = found.groupValues[3].toInt().takeIf { it in 1..31 } ?: return null
    if (subject(text, null)?.isEmpty() != true) return null
    val month = YearMonth.from(now)
    val ahead = when {
        found.groupValues[2].isNotEmpty() -> month.plusMonths(1)
        found.groupValues[1].isNotEmpty() -> found.groupValues[1].toInt().let { YearMonth.of(if (it < now.monthValue) now.year + 1 else now.year, it) }.takeIf { it != month }
        else -> null
    }
    return calendar(ahead, day, null, null)
}

// ---- 견주기 ----

private val moreOf = Regex("보다\\s*(비싸|비싼|싸|싼|커|큰|크)|더\\s*(비싸|비싼|싸|싼|많이|많|커|큰|크|적|저렴|나가|드|들)|(어느|어떤|뭐|머|어디)\\S*\\s*(더|비싸|비싼|싸|싼|커|큰)|차이|(?<![a-z])vs(?![a-z])")
private val cheaper = Regex("보다\\s*(싸|싼)|더\\s*(싸|싼|적|저렴)|(어느|어떤|뭐|머)\\S*\\s*(더\\s*)?(싸|싼|저렴)")

private val summed = Regex("\\s*((?:두|세|2|3)\\s*(?:개|건)\\s*)?(?:다\\s*)?(?:합친|합한|더한)\\s*(?:거|것|게|금액|값)\\s*(이?랑|하고|과|와|보다|이|가)(?=\\s)")
private val eachOne = Regex("(구독|고정비)\\s*(하나|한\\s*(개|건)|각각)|(제일|가장|젤)\\s*비싼")

/** "넷플이 더 비싸 챗지피티가 더 비싸", "쿠팡이랑 스타벅스 중에 어디에 더 썼어". 합계가 아니라 어느 쪽이 얼마나 더 큰지 답한다. */
private fun Assistant.versus(said: String, previous: Topic?): ConversationReply? {
    // "챗지피티 두 개 합친 거랑 헬스장"은 더하라는 말이 아니라 한쪽이 무엇인지 말한 것이다.
    val text = summed.replace(said, "$2 ")
    if (!moreOf.containsMatchIn(text) || Regex("보다\\s*더\\s*(썼|나)|합|빼|똑똑|좋").containsMatchIn(text)) return null
    val kept = previous as? Topic.Kept
    val groups = chargeGroups.filter { it.first != "정기지출" && it.second.containsMatchIn(text) }.map { group(it.first) }
    val on = subject(text, null) ?: return null
    val sides = when {
        on.size == 2 -> on
        on.size == 1 && groups.size == 2 -> groups
        // "통신비가 구독 하나보다 비싼가"는 가장 비싼 구독과 견준다.
        on.size == 1 && groups.size == 1 && (on.single() as? About.Charges)?.group == false -> on + if (eachOne.containsMatchIn(text)) extreme(groups.single(), Ask.MOST).firstOrNull()?.let { About.Charges(listOf(it.id), it.title) } ?: return null else groups.single()
        on.isEmpty() && Regex("두\\s*개|둘").containsMatchIn(text) && kept != null && kept.with.isNotEmpty() -> listOf(kept.with.last(), focus(kept)?.about ?: return null)
        else -> return null
    }
    if (stranger(text, sides) != null) return null
    if (sides.all { it is About.Shop }) {
        notReady()?.let { return ConversationReply(it, null) }
        val spell = spell(text, previous) ?: return null
        val each = sides.map { side -> side.title to spell.spent.where(receiptsOf(side)!!) }
        if (each.all { it.second.count == 0 }) return ConversationReply(Reply("${spell.label} ${sides.joinToString(", ") { it.title }} 결제 알림이 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), null)
        if (each.any { (_, spent) -> spent.sums.keys.any { it != Currency.KRW } }) return null
        return ConversationReply(more(each.map { it.first to it.second.won }, text, "${spell.label}에 ", "썼어요", each.map { (name, spent) -> "$name · ${won(spent.won)}(${spent.count}건)" }, RECEIPTS, AssistantLink.Compare), null)
    }
    if (Regex("지난|저번|전달|작년").containsMatchIn(text)) return null
    val items = sides.map { side -> charges((side as? About.Charges ?: return null).ids).filterNot { it.included }.ifEmpty { return null } }
    if (items.flatten().any { it.currency != Currency.KRW }) return null
    val monthly = items.flatten().all { it.every == 1 }
    fun cost(list: List<SampleCharge>) = if (monthly) list.sumOf { it.amount } else list.sumOf { it.yearly }
    return ConversationReply(more(sides.mapIndexed { at, side -> side.title to cost(items[at]) }, text, if (monthly) "한 달에 " else "1년에 ", "비싸요",
        sides.mapIndexed { at, side -> "${side.title} · ${if (monthly) "월" else "1년"} ${won(cost(items[at]))}" + if (items[at].size > 1) "(${items[at].size}건)" else "" }, BASIS, link(items.flatten())), null)
}

private fun more(sides: List<Pair<String, Long>>, text: String, per: String, ending: String, lines: List<String>, basis: String, link: AssistantLink): Reply {
    val (large, small) = sides.sortedByDescending { it.second }
    val gap = large.second - small.second
    val low = cheaper.containsMatchIn(text) && ending == "비싸요"
    val name = if (low) small.first else large.first
    return Reply(if (gap == 0L) "두 금액이 ${won(large.second)}으로 같아요" else "$name${subjectMark(name)} $per${won(gap)} 더 ${if (low) "싸요" else ending}", lines.joinToString("\n") + "\n$basis", link)
}

// ---- 몇 번째로 큰지, 얼마가 넘는지 ----

private val ordinal = Regex("(두|둘|2|세|셋|3|네|넷|4|다섯|5)\\s*번\\s*째|그\\s*다음")
internal val bySize = Regex("비싼|비싸|큰|많이|많은|싼|싸|저렴|작은|적은|적게")
internal val cheap = Regex("(?<!비)싼|(?<!비)싸|저렴|작은|적은|적게")

/** "두 번째로 비싼 구독은?", "그다음으로 비싼 건?". 금액이 같으면 같은 순위로 함께 답한다. */
private fun Assistant.ranked(text: String, previous: Topic?): ConversationReply? {
    val kept = previous as? Topic.Kept
    val before = focus(previous)
    if (text.length > 30 || Regex("결제일|언제|며칠|지난|저번|빼면|빼고|말고|제외").containsMatchIn(text)) return null
    val sized = bySize.containsMatchIn(text)
    val said = ordinal.find(text)?.value
    val pick = said == null && kept?.among != null && Regex("제일|가장|젤").containsMatchIn(text) && sized && subject(text, null)?.isEmpty() == true
    if (said == null && !pick || !sized && kept?.among == null) return null
    // "그다음은?"은 다음 결제를 이어 묻는 말일 수 있다.
    if (!sized && before?.about is About.Next) return null
    val at = if (pick) 1 else when (said!!.first()) { '두', '둘', '2' -> 2; '세', '셋', '3' -> 3; '네', '넷', '4' -> 4; '다', '5' -> 5; else -> (kept?.nth ?: 1) + 1 }
    val low = if (sized) cheap.containsMatchIn(text) else kept?.low == true
    val spent = Regex("쓴|썼|긁|결제한").containsMatchIn(text) || before?.about == About.Spent && subject(text, null)?.isEmpty() == true
    if (spent) {
        notReady()?.let { return ConversationReply(it, null) }
        val last = before?.last == true || lastMonth.containsMatchIn(text)
        val report = SpendingReport(receipts, samples.orEmpty(), now)
        val period = if (last) report.previous else report.current
        val places = period.places().filter { it.currency == Currency.KRW }.let { if (low) it.reversed() else it }
        val place = places.getOrNull(at - 1) ?: return ConversationReply(Reply("${period.from.monthValue}월에 쓴 곳은 ${places.size}곳뿐이에요", places.joinToString("\n") { "${it.name} · ${won(it.amount)}(${it.count}건)" } + "\n$RECEIPTS", AssistantLink.Compare), Topic.Looked(Focus(About.Spent, Ask.SPENT, last)))
        return ConversationReply(Reply("${period.from.monthValue}월에 ${NTH[at - 1]}로 ${if (low) "적게" else "많이"} 쓴 곳은 ${place.name} ${won(place.amount)}이에요",
            places.take(maxOf(at, 3)).joinToString("\n") { "${it.name} · ${won(it.amount)}(${it.count}건)" } + "\n$RECEIPTS", AssistantLink.Compare), Topic.Looked(Focus(About.Shop(place.name), Ask.SPENT, last)))
    }
    val about = subject(text, null) ?: return null
    val pool = (about.singleOrNull() as? About.Charges)?.takeIf { it.group } ?: if (about.isNotEmpty()) return null else kept?.among ?: (before?.about as? About.Charges)?.takeIf { it.group } ?: group("정기지출")
    val items = charges(pool.ids).filter { !it.included && it.currency == Currency.KRW }
    val values = items.map { it.yearly }.distinct().sortedDescending().let { if (low) it.reversed() else it }
    if (items.isEmpty()) return null
    val word = if (low) "작은" else "큰"
    val value = values.getOrNull(at - 1) ?: return ConversationReply(Reply("${pool.title}${topicMark(pool.title)} 금액이 ${values.size}가지뿐이에요", items.bySize().joinToString("\n") { "${it.title} · ${it.rate}" } + "\n$BASIS", link(items)), topic(Focus(pool, Ask.AMOUNT)))
    val hit = items.filter { it.yearly == value }
    val order = items.sortedBy { it.yearly }.let { if (low) it else it.reversed() }
    return ConversationReply(Reply("${pool.title} 가운데 ${if (at == 1) "가장" else "${NTH[at - 1]}로"} $word 금액은 ${hit.joinToString(", ") { it.title }} ${hit.first().rate}",
        "$word 금액부터\n" + order.take(5).joinToString("\n") { "${it.title} · ${it.rate}" } + more(order.size) + "\n$BASIS", link(items)),
        Topic.Kept(topic(Focus(About.Charges(hit.map { it.id }, hit.singleOrNull()?.title ?: hit.first().name), Ask.AMOUNT)), Ask.AMOUNT, pool, emptyList(), at, low))
}
private val NTH = listOf("첫 번째", "두 번째", "세 번째", "네 번째", "다섯 번째")

private val limit = Regex("^\\s*(원)?\\s*(이|을|를|보다|은|도)?\\s*(이상|넘|초과|이하|미만|안\\s*넘|안\\s*되|안쪽|이내|밑|아래|더|비싼|큰|싼|작은|적은|짜리)")
internal val moneyBand = Regex("(?:(?<![0-9])([0-9]{1,3})\\s*|(?<![가-힣])([일이삼사오육칠팔구십])?)(만|천)\\s*원?\\s*대(?![가-힣]*(출|신|비|략|충))")
private val below = Regex("이하|미만|안\\s*넘|안\\s*되|안쪽|이내|밑|아래|(?<!비)싼|작은|적은")

/** "5만원 넘는 결제 뭐 있어", "3만원 이하 구독만 보여줘". 금액으로 걸러 낸 것만 답한다. */
private fun Assistant.filtered(text: String): ConversationReply? {
    val band = moneyBand.find(text)
    val from = band?.let { if (it.groupValues[1].isNotEmpty()) it.groupValues[1].toLong() else 1L + "일이삼사오육칠팔구십".indexOf(it.groupValues[2].ifEmpty { "일" }) }?.let { it * if (band.groupValues[3] == "만") 10_000 else 1_000 }
    // "20만원대"는 20만원부터 30만원 전까지, "3만원대"는 3만원부터 4만원 전까지다.
    val step = from?.let { value -> generateSequence(1_000L) { it * 10 }.takeWhile { value % it == 0L }.last() }
    val said = band?.range ?: text.money().singleOrNull()?.takeIf { it.currency == Currency.KRW }?.range ?: return null
    val limitTo = if (band == null) text.money().single().amount else from!!
    val after = text.substring(said.last + 1)
    val word = if (band != null) "" else limit.find(after)?.value ?: return null
    if (Regex("목표|월급|적금|예금|대출|자산|모으|모아|남|바꾸|바꿔|올리|내리|(넘|되|하)(면|으면)|써도|사도|쓰면|넘지\\s*않|(1|일|한)\\s*(년|해)|연간").containsMatchIn(text)) return null
    if (!Regex("있|없|뭐|몇|보여|알려|얼마|어디|목록|만\\s|것|거|구독|결제|적").containsMatchIn(after)) return null
    val low = below.containsMatchIn(word)
    val exact = "짜리" in word
    val strict = Regex("넘|초과|미만|더|비싼|큰|싼|작은|적은").containsMatchIn(word) && !Regex("안\\s*넘").containsMatchIn(word)
    fun fits(value: Long) = if (band != null) value in from!!..<from + step!! else if (exact) value == limitTo else if (low) value < limitTo || !strict && value == limitTo else value > limitTo || !strict && value == limitTo
    val named = if (band != null) band.value.trim() else won(limitTo) + when { exact -> "짜리"; low && strict -> " 미만"; low -> " 이하"; strict -> " 초과"; else -> " 이상" }
    val rest = text.replaceRange(said.first, said.last + 1 + word.length, " ")
    val on = subject(rest, null) ?: return null
    if (stranger(rest, on) != null || on.size > 1) return null
    val about = on.singleOrNull()
    if (about is About.Shop || about == null && (spending.containsMatchIn(rest) || "카드" in rest || "결제" in rest && !Regex("정기|매달|자동").containsMatchIn(rest))) {
        notReady()?.let { return ConversationReply(it, null) }
        val report = SpendingReport(receipts, samples.orEmpty(), now)
        // 때를 말하지 않았으면 저장된 알림에서 모두 찾는다.
        val time = timeOf(rest) ?: return null
        val all = if (time) report.previous.payments() else if (thisMonth.containsMatchIn(rest)) report.current.payments() else PaymentDetector.settled(receipts)
        val hit = all.filter { it.currency == Currency.KRW && fits(it.amount) && (about == null || receiptsOf(about)!!(it)) }.sortedByDescending { it.atMillis }
        val label = (if (time) "지난달 " else if (thisMonth.containsMatchIn(rest)) "이번 달 " else "") + (about?.let { "${it.title} " } ?: "")
        val largest = all.filter { it.currency == Currency.KRW && (about == null || receiptsOf(about)!!(it)) }.maxByOrNull { it.amount }?.takeIf { hit.isEmpty() && !low && !exact }
        return ConversationReply(Reply(if (hit.isEmpty()) "$label$named 결제는 없어요" else "$label$named 결제는 ${hit.size}건이에요", (if (largest != null) "가장 큰 결제는 ${shortDate(LocalDate.ofEpochDay(largest.day), now)} ${shopBrand(largest.displayMerchant)} ${won(largest.amount)}이에요.\n" else "") + (if (hit.isEmpty()) "" else hit.take(8).joinToString("\n", postfix = "\n") { "${shortDate(LocalDate.ofEpochDay(it.day), now)}  ${shopBrand(it.displayMerchant)} · ${won(it.amount)}" }) +
            more(hit.size, 8).removePrefix("\n").let { if (it.isEmpty()) "" else "$it\n" } + "저장한 결제 알림에서 찾았어요. 알림이 오지 않은 결제는 알 수 없어요.", AssistantLink.Compare, usesDetection = true), null)
    }
    val pool = when (about) { null -> group("정기지출"); is About.Charges -> if (about.group) about else return null; else -> return null }
    val items = charges(pool.ids).filter { !it.included && it.currency == Currency.KRW }
    if (items.isEmpty()) return null
    val hit = items.filter { fits(it.amount) }.bySize()
    val top = hit.filter { it.yearly == hit.first().yearly }.takeIf { it.isNotEmpty() && Regex("(제일|가장|젤|최고|톱|탑)").containsMatchIn(rest) }
    return ConversationReply(Reply(if (top != null) "$named ${pool.title} 가운데 가장 큰 금액은 ${top.joinToString(", ") { it.title }} ${top.first().rate}" else "$named ${pool.title}${topicMark(pool.title)} " + if (hit.isEmpty()) "없어요" else "${hit.size}${if (pool.title == "구독") "개예요" else "건이에요"}",
        (if (hit.isEmpty()) "" else hit.take(8).joinToString("\n", postfix = "\n") { "${it.title} · ${it.rate}" }) + (if (hit.isEmpty() && (exact || band != null)) items.minBy { kotlin.math.abs(it.amount - limitTo) }.let { "가장 가까운 금액은 ${it.title} ${it.rate}이에요.\n" } else "") + BASIS, link(items)), if (hit.isEmpty()) null else topic(Focus(About.Charges(hit.map { it.id }, "$named ${pool.title}"), Ask.AMOUNT)))
}

private val newest = Regex("(제일|가장|젤)\\s*최근|맨\\s*마지막|마지막(에|으로)?|최근(에)?(?=\\s*(결제|산|쓴|긁|간|시킨).{0,8}(뭐|언제|어디|얼마))")
private val paying = Regex("결제|산\\s*(거|것|게)|간\\s*(게|날|거)|썼|쓴|긁|샀|갔|시켰|시킨|냈|낸|질렀|지른")

/** "제일 최근 결제가 뭐야", "스타벅스 마지막으로 언제 갔어". 가장 큰 결제나 한 달 합계가 아니라 마지막 한 건이다. */
private fun Assistant.lastPaid(text: String, previous: Topic?): ConversationReply? {
    val word = newest.find(text)
    // "헬스장 결제 알림 온 적 있어?"도 저장한 알림 가운데 있는지를 묻는다.
    val arrived = Regex("알림\\s*(이|은|도)?\\s*(\\S+\\s+)?(온\\s*(적|거|게)|뜬\\s*(적|거)|왔|떴|들어왔)").containsMatchIn(text)
    // "최근 결제한 거부터 차례로"는 한 건이 아니라 내역이다.
    if (Regex("부터|차례|순서|순으로|뭐\\s*뭐|목록|내역|리스트|것들|거들|전부|다\\s*보").containsMatchIn(text)) return null
    if (!arrived && (word == null || !paying.containsMatchIn(text)) || Regex("해지|등록|기록|적은|적었|구독\\s*(은|이|가)|(제일|가장|젤)\\s*(많|큰|비싼|싼)").containsMatchIn(text)) return null
    val on = subject(text, null) ?: return null
    if (stranger(if (word == null) text else text.replaceRange(word.range, " "), on) != null) return null
    val about = on.singleOrNull() ?: if (on.isNotEmpty()) return null else if (arrived) return null else focus(previous)?.about?.takeIf { it is About.Shop && IntentModel.compactQuery(text).length <= 14 } ?: About.Spent
    if (about is About.Plans || about is About.Held) return null
    if (timeOf(text) == null) return null
    return latest(about, text) ?: notReady()?.let { ConversationReply(it, null) } ?: ConversationReply(Reply("${monthNumber.find(text)?.let { "${it.value} " } ?: if (lastMonth.containsMatchIn(text)) "지난달 " else ""}${if (about == About.Spent) "" else "${about.title} "}결제 알림은 아직 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), topic(Focus(about, Ask.SPENT)))
}

/** "가장 자주 간 데가 어디야". 금액이 아니라 결제한 횟수로 센다. */
private fun Assistant.oftenest(text: String): ConversationReply? {
    if (!Regex("(제일|가장|젤)\\s*(자주|여러\\s*번)|(제일|가장|젤)\\s*많이\\s*(간|갔|들른|들렀)|단골").containsMatchIn(text) || subject(text, null)?.isEmpty() != true || stranger(text) != null) return null
    // "단골집 순위 돈 쓴 걸로"는 횟수가 아니라 금액으로 고른다.
    if (Regex("금액|돈|비싸|비싼|많이\\s*(쓰|쓴|썼|긁|갖다)").containsMatchIn(text)) return null
    val last = timeOf(text) ?: return null
    notReady()?.let { return ConversationReply(it, null) }
    val period = SpendingReport(receipts, samples.orEmpty(), now).let { if (last) it.previous else it.current }
    val places = period.places().sortedByDescending { it.count }
    if (places.isEmpty()) return null
    val top = places.filter { it.count == places.first().count }
    val month = "${period.from.monthValue}월"
    return ConversationReply(Reply(if (top.size == 1) "${month}에 가장 자주 결제한 곳은 ${top.single().name}, ${top.single().count}번이에요" else if (top.size == places.size) "${month}에는 ${top.size}곳에서 ${top.first().count}번씩 결제했어요" else "${month}에 가장 자주 결제한 곳은 ${top.joinToString(", ") { it.name }}, ${top.first().count}번씩이에요",
        places.take(5).joinToString("\n") { "${it.name} · ${it.count}번 · ${it.currency.format(it.amount)}" } + "\n$RECEIPTS", AssistantLink.Compare), Topic.Looked(Focus(About.Spent, Ask.SPENT, last)))
}

/** "구독 하나에 평균 얼마야". 다른 사람의 평균은 모른다. */
private fun Assistant.average(text: String): ConversationReply? {
    if ("평균" !in text || Regex("남들|다른|사람|시중|국민|또래|하루|보다|비교|한도|썼|쓴").containsMatchIn(text)) return null
    val about = subject(text, null)?.singleOrNull() as? About.Charges ?: return null
    val items = charges(about.ids).filter { !it.included }
    if (!about.group || items.size < 2 || items.any { it.currency != Currency.KRW }) return null
    return ConversationReply(Reply("${about.title}${topicMark(about.title)} 하나에 평균 월 ${won(items.sumOf { it.yearly } / 12 / items.size)}이에요", "${items.size}건을 더한 월 ${won(items.sumOf { it.yearly } / 12)}을 ${items.size}로 나눴어요.\n$BASIS", link(items)), topic(Focus(about, Ask.AMOUNT)))
}

private val years = Regex("(?<![0-9])([2-9]|10|두|세|네|다섯|이|삼|오|십)\\s*년\\s*(이면|치|동안|간|쓰면|내면|넣으면|부으면|모으면|유지하면|구독하면|다니면|보면|끊으면|등록하면|계약하면)")
private val nextYear = Regex("내년(에|엔|에는|은|까지|도)?(?!\\s*(1[0-2]|[1-9])\\s*월)")

/** "내년에 넷플릭스 총 얼마 내게 돼", "헬스장 3년이면". 지금 등록한 금액이 그대로일 때 앞으로 낼 돈. */
private fun Assistant.ahead(text: String, previous: Topic?): ConversationReply? {
    if (spending.containsMatchIn(text) || Regex("목표|만기|재계약|오를|오르|인상|갱신|월급|연봉|아끼|아껴|아낄|절약|굳").containsMatchIn(text)) return null
    val many = years.find(text)
    val next = nextYear.find(text)
    if ((many == null) == (next == null) || !Regex("얼마|총|합|금액|얼만|낼|나갈|나가|내|들어|드는").containsMatchIn(text)) return null
    val rest = text.replaceRange((many ?: next)!!.range, " ")
    val on = subject(rest, null) ?: return null
    if (stranger(rest, on) != null || nextYear.containsMatchIn(rest)) return null
    val about = on.singleOrNull() ?: if (on.isNotEmpty()) return null else focus(previous)?.about?.takeIf { it is About.Charges || it is About.Plans } ?: return null
    if (many != null) return forMonths(about, 12 * when (val said = many.groupValues[1]) { "두", "이" -> 2; "세", "삼" -> 3; "네" -> 4; "다섯", "오" -> 5; "십" -> 10; else -> said.toInt() })
    return if (about is About.Charges) compute(Focus(about, Ask.YEAR), "1년") else null
}

// ---- 앞에서 말한 것 ----

private val nameOnly = Regex("^(만|은|는|이|가|도|꺼|거|건|것|쪽)*(좀)?(따로)?(만)?(좀)?(보면|보자|봐|보여줘|치면)?(요|은요|는요)?$")
private val turning = Regex("^\\s*((아|어|음|오|흠|엥)\\s*)?(그럼|그러면|근데|그런데)\\s")

/** "헬스장은?", "쿠팡만 따로 보면?"처럼 이름만 바꾼 말. 앞에서 물은 것을 그 이름으로 다시 답한다. */
private fun Assistant.bare(text: String, asked: String, previous: Topic?): ConversationReply? {
    val before = focus(previous)
    if (text.length > 24) return null
    val about = subject(text, null)?.singleOrNull() ?: return null
    if (before == null && !turning.containsMatchIn(text) && !(about is About.Charges && !about.group && Regex("[가-힣a-z](은|는)요?[?!.~\\s]*$").containsMatchIn(text))) return null
    var rest = text.replace(turning, " ")
    for (name in spokenNames(listOf(about), dictation.servicesIn(asked)).filter { it in rest }) rest = rest.replace(name, " ")
    if (chargeGroups.any { it.first == about.title }) rest = rest.replace(Regex("${about.title}(료|비)?"), " ")
    if (!nameOnly.matches(IntentModel.compactQuery(rest))) return null
    val spent = before?.about == About.Spent || before?.about is About.Shop
    val ask = when (about) {
        is About.Shop -> Ask.SPENT
        is About.Charges -> if (spent && !about.group) Ask.SPENT else before?.ask?.takeIf { before.about is About.Charges && !(about.group && it == Ask.WHEN) } ?: Ask.AMOUNT
        is About.Plans -> if (before?.ask == Ask.WHEN) Ask.WHEN else Ask.AMOUNT
        is About.Held -> if (before?.ask == Ask.MATURITY) Ask.MATURITY else Ask.AMOUNT
        else -> return null
    }
    return compute(Focus(about, ask, before?.last == true), text, merged = true)?.unread()
}

/** "그럼 둘이 합쳐서 얼마". 바로 앞에 차례로 물은 항목을 더한다. */
private fun Assistant.together(text: String, previous: Topic?): ConversationReply? {
    // "구독까지 합치면 얼마야"는 앞에서 말한 고정비에 구독을 더한다.
    val first = focus(previous)?.about as? About.Charges
    if (first != null && joined.containsMatchIn(text) && !spending.containsMatchIn(text) && stranger(text) == null) {
        val more = subject(text, null)?.takeIf { it.isNotEmpty() && it.all { on -> on is About.Charges } }?.map { it as About.Charges }
        if (more != null && more.any { on -> on.ids.any { it !in first.ids } }) {
            val ids = (first.ids + more.flatMap { it.ids }).distinct()
            val about = if (ids.size == samples.orEmpty().size) group("정기지출") else About.Charges(ids, (listOf(first) + more).joinToString(", ") { it.title })
            return compute(Focus(about, if (Regex("년|연간").containsMatchIn(text)) Ask.YEAR else Ask.AMOUNT), text)?.unread()
        }
    }
    // "쿠팡 12월", "11월은?" 다음의 "둘이 합치면"은 두 달이다. 따로 물은 가게나 항목이 있으면 그것을 더한다.
    (focus(previous) ?: return null).takeIf { (previous as? Topic.Kept)?.with.isNullOrEmpty() && (it.about is About.Shop || it.about == About.Spent) && Regex("(두\\s*달|둘)(이|을|다)?\\s*(다\\s*)?(합|더하|더해)").containsMatchIn(text) && subject(text, null)?.isEmpty() == true }
        ?.let { return bothMonths(it.about, apart = false) }
    val kept = previous as? Topic.Kept ?: return null
    val count = if (Regex("세\\s*개|3\\s*개|셋").containsMatchIn(text)) 3 else if (Regex("두\\s*(개|가지)|2\\s*개|둘").containsMatchIn(text)) 2 else 0
    if (kept.with.isEmpty() || count > kept.with.size + 1 || !Regex("합|더하|더해|다\\s|총|같이|묶").containsMatchIn(text) || count == 0 && !Regex("^\\s*(그럼|그러면|근데)?\\s*(다|전부|모두|싹)?\\s*(합치|합쳐|합하|더하|더해)").containsMatchIn(text) || subject(text, null)?.isEmpty() != true) return null
    val here = focus(kept)?.about ?: return null
    val row = kept.with.takeLast(if (count == 0) kept.with.size else count - 1) + here
    if (row.all { it is About.Shop }) return shopSum(row, spell(text, previous) ?: return null)
    val all = row.map { it as? About.Charges ?: return null }
    val items = charges(all.flatMap { it.ids }.distinct()).filterNot { it.included }.ifEmpty { return null }
    val monthly = items.all { it.every == 1 }
    val name = all.joinToString(", ") { it.title }
    return ConversationReply(Reply("$name 합계 ${if (monthly) "월 ${items.sums().text()}" else "1년에 ${items.yearText()}"}", items.joinToString("\n") { "${it.title} · ${it.rate}" } + "\n$BASIS", link(items)),
        Topic.Looked(Focus(About.Charges(items.map { it.id }, name), Ask.AMOUNT)))
}

private val started = Regex("언제\\s*부터|언제\\s*(가입|시작)|(쓴|구독한|가입한|낸|본|다닌|된)\\s*지\\s*(는\\s*)?(얼마나|몇|오래)|얼마나\\s*오래")

/** "넷플 언제부터 냈더라". 시작한 날은 적어 두지 않으므로 저장한 알림에서 가장 이른 결제까지만 말한다. */
private fun Assistant.since(text: String, previous: Topic?): ConversationReply? {
    if (!started.containsMatchIn(text) || Regex("앞으로|알림|앱|리프").containsMatchIn(text)) return null
    val about = subject(text, null)?.let { on -> if (on.isEmpty()) focus(previous)?.about?.takeIf { IntentModel.compactQuery(text).length <= 16 } else on.singleOrNull() } ?: return null
    if (about is About.Charges && about.group || about !is About.Charges && about !is About.Shop) return null
    val match = receiptsOf(about)
    val first = if (match == null) null else PaymentDetector.settled(receipts).filter(match).minByOrNull { it.day }
    return ConversationReply(Reply("${about.title}${objectMark(about.title)} 언제 시작했는지는 적혀 있지 않아요", (if (first == null) "" else "저장한 결제 알림에서는 ${shortDate(LocalDate.ofEpochDay(first.day), now)} ${first.currency.format(first.amount)}이 가장 처음이에요. 그 전 결제는 알 수 없어요.\n") +
        "가입한 날은 결제처의 계정 화면이나 카드 명세서에서 확인할 수 있어요."), topic(Focus(about, Ask.AMOUNT)))
}
