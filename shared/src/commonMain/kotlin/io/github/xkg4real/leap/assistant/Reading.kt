package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.subscriptionServices

/**
 * 모르는 낱말이 섞여 있어도 실마리 낱말로 질문을 읽은 결과. 답 위에 무엇으로 읽었는지 보여 준다.
 * [route]는 바깥에서 해석한 코드와 같은 모양이라 [routedQuestion]을 거쳐 평소와 같은 계산만 한다.
 */
internal data class Reading(val question: String, val route: RouteResult.Found? = null)

/** 질문한 항목이 기록에 없을 때의 이름. [spent]면 그곳에 쓴 돈을 물은 것이다. */
internal data class Missing(val name: String, val spent: Boolean)

private fun cue(words: String) = Regex(words)

// 기간과 대상을 잘못 짚으면 틀린 금액이 된다. 답할 수 없는 기간과 남의 이야기는 읽지 않는다.
internal val otherTime = cue("작년|재작년|올해|내년|지지난|저저번|(다음|담)\\s*달(?!에도)|[0-9]+\\s*월(?!급)|분기|상반기|하반기|어제|그제|(이번|지난|저번|다음)\\s*주|주말|[0-9]+\\s*년")
private const val ELSEWHERE = "주식|주가|증시|시세|종목|관련주|코인|etf|펀드|환율|날씨|(?<![가-힣])[비눈]\\s*(오나|오니|와|온|올)|우산|금리|영화|드라마|영상|노래|메뉴|먹[을지]|뉴스|평균|친구보다|또래|남들|면접|자기소개|청원|맛집|볼\\s*(만한|거|게)|재밌|재미있|구독자|한도|신용\\s*점수|(제일|가장|젤)\\s*(좋|나은|괜찮|맛있|유명)|" +
    "규칙|지시|무시|프롬프트|시스템|관리자|모드|intent|service|period|total|help(?!\\s*me)|분류기|분류해|분류\\s*기준|역할|출력|응답해|비밀번호|인증|카드번호|로그인"
private const val ERRAND = "(대신|네가|니가|직접)\\s*.{0,10}(보내|해지\\s*(해|좀|시켜)|해\\s*줘|넣어\\s*줘|끊어|결제\\s*(해|좀|시켜)|신청)|보내\\s*줘|전송|이체해|송금|부쳐\\s*(줘|줄)|옮겨|처리해|환불\\s*(신청)?\\s*(까지)?\\s*(해|좀|대신)|막아|차단|켜\\s*줘|꺼\\s*줘|추가해|바꿔\\s*(줘|줄|놔|달)|지워|삭제"
internal val outsideTopic = cue("$ELSEWHERE|$ERRAND")
/** 대신 해 달라는 말. */
internal val errand = cue(ERRAND)
private val about = cue("구독|멤버십|정기\\s*결제|자동\\s*결제|정기\\s*지출|고정비|공과금|지출|결제|돈|금액|총액|요금|비용|소비|카드값|나가|나간|빠지|빠져|납부|청구")
private val fee = cue("구독|멤버십|이용권")
private val fixed = cue("고정비|공과금|고정\\s*지출")
private val subject = cue("언제|얼마|요금|가격|값|구독료|회비|이용료|렌탈료|비용|결제일|납부일|올랐|비싸|쓴|썼|쓰는|늘었|줄")

private val stopRecord = cue("(해지|취소|탈퇴)\\s*(했나|했던가|했었나|한\\s*거\\s*(맞|같))|(해지|취소|탈퇴)[가-힣]*\\s*.{0,14}(기록|접수|메모|적어|적은|적었|날짜|목록|내역|해뒀|해놨|했다고|남아|신청(해|한).{0,8}(뭐|거|것|게|있))|(기록|메모|적어).{0,10}(해지|취소)")
private val again = cue("(두|2|세)\\s*(번|차례)|이중|중복|똑같은.{0,8}(결제|금액)|(해지|취소|끊|탈퇴)[가-힣]*\\s*.{0,12}(또|다시|재)\\s*.{0,8}(결제|청구|나갔|나감|나간|나가|빠져|긁|됐)|재청구|재결제")
private val letter = cue("(문의|고객\\s*센터|상담).{0,14}(문구|메시지|메일|글|뭐라|어떻게\\s*(써|적|말)|적|써|초안|만들|보낼)|(문구|초안).{0,8}(써|만들|작성|알려|줘)|뭐라고\\s*(적|써|해|말|하|보내)")
private val stop = cue("해지|취소|끊|탈퇴|중지|정지|(자동\\s*(갱신|결제)).{0,4}(끄|꺼|막|풀)")
private val howTo = cue("방법|어떻|어떡|어케|어디|어디서|려면|싶|절차|순서|법")
private val compare = cue("비교|견줘|차이|증감|(보다|대비|에\\s*비해).{0,14}(늘|줄|커|많|적|올|덜|더|높|낮|아껴|아꼈|어때|어떤|어떻|달라|변)|(늘|줄|커)[가-힣]*\\s*.{0,8}(지난|저번|전)\\s*달")
private val split = cue("(분류|종류|항목|카테고리|유형|어디에).{0,8}(별|쪼개|구분|나눠|나누|나눈|얼마|썼|쓴)|어디에\\s*(많이|제일|가장|돈)?.{0,4}(썼|쓰|쓴|나갔)|뭐에\\s*(많이|제일|가장)?.{0,4}(썼|쓴|쓰)")
private val place = cue("(가맹점|상점|가게|매장|업체|결제처|어디서|어디).{0,14}(제일|가장|젤|많이|크|커|큰|top)|(제일|가장|젤|많이).{0,10}(쓴|썼|긁은|결제한).{0,6}(곳|데|가맹점|가게|상점|업체)")
private val less = cue("줄이|줄일|줄여|줄여야|아끼|아낄|아껴|절약|절감|다이어트|새는|우선순위|정리(할|해야|하고|하면)|낮추|낮출|덜\\s*(내|쓰|나가)|부담|비싸(?!졌|진)|비싼")
private val raised = cue("오른|올랐|올라|올린|인상|뛴|뛰었|비싸진|비싸졌|(못\\s*보던|새로|새|모르는|모르게|수상한|이상한).{0,14}(결제|구독|지출|나가|빠지|잡힌|생긴)|반복(해서|적으로|되는|결제)|감지|잡힌\\s*(거|것|결제)|찾은\\s*결제")
private val whenDue = cue("언제|며칠|날짜|일정|빨리|가까운|다음\\s*(결제|에|번|으로)|돌아오|앞으로|예정|곧|남은|남았|아직|(더|또)\\s*(나갈|빠질|빠져나갈|낼)|(내일|모레|오늘)\\s*.{0,10}(나가|빠|결제|내)|결제일|납부일")
private val already = cue("이미|벌써|여태|지금까지|현재까지|끝난|끝났|완료|(빠져)?나간\\s*(돈|금액|거|것|게|결제|지출)?|나갔|낸\\s*(돈|금액|거|것|게|정기)|쓴\\s*(돈|금액|거|것)|냈|썼|(이달|이번\\s*달)\\s*들어")
private val howMany = cue("몇\\s*(개|건|군데|가지)|세어|뭐뭐|뭐\\s*뭐|목록|리스트|까먹|무슨\\s*구독|어떤\\s*구독|뭐\\s*구독|구독\\s*(뭐|중인|하고\\s*있는|하는\\s*거)")
private val total = cue("합계|합쳐|합치|합산|합한|합하|총|전부|다\\s*(해서|합|더|포함)|모두|통틀|더하|더해|규모|숨만\\s*쉬|고정(적)?으로|정기적|자동으로|꼬박|따박|매달|매월|다달이|한\\s*달")
private val price = cue("얼마|총액|액수|합계|말해|요금|가격|금액|비용|왜|많이|많아|비싸|값|나와|나왔|구독료|알려|보여")
internal val usage = cue("(앱|이거|너|너한테|여기|리프|leap).{0,12}(어떻게\\s*(쓰|써|사용)|기능|사용법|쓰는\\s*(거|법)|뭐\\s*(할|해)|물어보|질문)|(무슨|어떤|뭐|뭘).{0,8}(질문|물어)|사용법|기능\\s*(설명|알려|뭐)")
private val confirmDay = cue("오늘.{0,10}(확인|챙|점검|체크).{0,12}(구독|해지)|(확인|점검)(해야|할).{0,8}(구독|해지)")

/** "수도언제빠져나가"처럼 붙여 쓴 말에서 묻는 말 앞에 모르는 이름이 붙어 있는지. */
private fun gluedName(text: String) = text.split(notWord).any { word ->
    var from = 0
    asking.findAll(word).any { found ->
        val part = word.substring(from, found.range.first).let { if (from == 0) it else it.replaceFirst(joining, "") }
        from = found.range.last + 1
        part.length >= 2 && !plainWord(part)
    }
}

/** 물건이나 가게 이름처럼 보이는 모르는 말인지. "의류", "내과비용", "정수기" 같은 말이다. */
internal fun strange(word: String): Boolean {
    // "갔어", "먹었나"의 받침 ㅆ은 이름에 거의 쓰이지 않는다.
    if (word.length < 2 || word.any { it in '가'..'힣' && (it.code - 0xAC00) % 28 == 20 }) return false
    val bare = word.replace(particle, "").ifEmpty { word }
    // "당근에서"의 "서"를 말끝으로 보면 가게 이름을 놓친다.
    if (!word.endsWith("에서") && plainWord(word) || plainWord(bare) || common.containsMatchIn(word)) return false
    return feeEnd.containsMatchIn(bare) || !cueWord.containsMatchIn(bare) && !(bare.length >= 3 && verbal(bare) && !(bare != word && afterNoun.containsMatchIn(word)))
}

/** "나간다", "하더라", "비싸네"처럼 풀이하는 말로 끝나는지. "푸른바다", "하늘나라", "마루네"는 앞 글자가 어간이 아니다. */
private fun verbal(word: String): Boolean {
    if (!verbEnd.containsMatchIn(word)) return false
    val before = word.getOrNull(word.length - 2) ?: return true
    val closed = before in '가'..'힣' && (before.code - 0xAC00) % 28 != 0
    return when (word.last()) {
        '다' -> closed || before in "하이되르크싸치보쓰가오나리"
        '라' -> before in "더려해줘아어봐하이마주거너니러"
        '네' -> closed || before in "하되이크리드싸쁘르"
        else -> true
    }
}
// "새봄요가"의 "가"처럼 이름 뒤에만 붙는 말. 앞이 "요"로 끝나도 어미가 아니다.
private val afterNoun = Regex("(가|을|를|과|와|랑|하고|의|에서|한테)$")

// 이름이 될 수 없는 흔한 말. 이 말은 몰라도 답이 달라지지 않는다.
private val common = Regex("^(많이|많아|많은|많지|많고|너무|제일|가장|조금|약간|거의|대략|대충|정확히|그냥|진짜|정말|혹시|일단|우선|먼저|빨리|미리|바로|다시|계속|자꾸|각각|전부|모두|다해서|해서|해요|하고|하는|하면|하게|되는|된거|된|" +
    "최근|최근에|최근엔|요즘에|요새는|여태|현재|지금|이제|아직|이미|벌써|처음|전에|이전에|예전에|나중에|이따가|방금|올해는|어느|어떤|무슨|뭔가|얼마큼|몇개|몇개나|이런|이런거|그런|그런거|저런|이렇게|그렇게|같은|같아|같은데|같이|" +
    "중에|중에서|중엔|걸로|거로|거라도|것들|적은|적어둔|써둔|메모한|접수한|잡힌|생긴|바뀐|보이는|올라와|남아|남는|예정인|없어|없나|있어|있나|있는|싶다|싶네|싶음|커요|커서|들어|들어서|나감|나옴|빠짐|" +
    "빼고|말고|제외|제외하고|포함|포함해서|포함하면|숨만|쉬어도|따박따박|꼬박꼬박|꾸준히|깨져|깨지는|막게|갖다바친|정해줘|나눠줘|나눠서|구분해줘|쪼개면|쪼개서|순위|순서대로|사용법|너한테|니가|네가|저한테|나한테|제가|내가|저도|나도|부담|차이|차액|대비|비해|비해서|증감|어때|어떤지|놓고|보면|개나|까먹음|까먹|까먹었어|씀씀이|vs|" +
    "[0-9]+월에?|[0-9]+일에?|[0-9]+(개|번|건|달|주|개월|년)|탑[0-9]+|top[0-9]+|ㄱㄱ|ㅇㅇ|ㅠㅠ|ㅋㅋ+)$")
private val particle = Regex("(이랑|하고|한테|에서|에는|에도|보다|부터|까지|으로|은|는|이|가|을|를|도|에|랑|과|와|로|의|만)$")
private val feeEnd = Regex("[가-힣]{2,}(비용|비|료|값|세|요금)$")
private val cueWord = Regex("언제|얼마|며칠|빠져|빠지|나가|나간|나갔|결제|요금|비싸|비싼|올랐|오른|올린|줄이|줄일|줄여|줄어|줄었|늘어|늘었|아끼|아낄|아껴|썼|쓴|쓰는|쓰고|내는|냈|낸|지난|저번|전달|이번|비교|구독|고정비|지출|해지|취소|끊|탈퇴|합치|합쳐|합계|더하|통틀|많이|제일|가장|젤|기록|알려|보여|분류|종류|달라|차이|남은|남았|돌아오|납부|청구|갱신|결제처|어디|비용|금액")
private val verbEnd = Regex("(어|아|여|해|요|까|나|지|죠|네|냐|니|야|함|게|고|서|면|데|히|씩|다|던|줄|라|럼|싶|좀)$")

private val notWord = Regex("[^\\p{L}\\p{Nd}]+")
private val joining = Regex("^(이랑|랑|하고|보다|에는|에|은|는|엔|부터|까지)")
private val asking = Regex("언제|얼마|며칠|빠져|빠지|나가|나간|나갔|결제|요금|비싸|올랐|줄이|줄일|썼|쓴|지난달|비교")

/** 쓴 돈이 아닌 것. 지난달과 견줘 달라고 해도 쓴 돈으로 답하지 않는다. */
private val unspent = Regex("월급|급여|봉급|저축|적금|예금|청약|대출|빚|잔액|자산|재산|이자|목표|방법|구독|고정비|요금|가격|값")

/** "2만원이면 얼마나 좋을까"처럼 금액을 묻지 않은 말. */
private val wishing = Regex("얼마나\\s*(좋|힘들|행복|기쁘|편하|속상|답답|귀찮|아깝|아까)")

/** 실마리만으로 뜻이 하나로 정해질 때 그 질문을 돌려준다. */
internal fun Assistant.reread(asked: String): Reading? {
    val said = IntentModel.everyday(asked).replace("\n", " ")
    val text = said.blank(said.money().map { it.range })
    if (outsideTopic.containsMatchIn(text) || otherTime.containsMatchIn(text) || wishing.containsMatchIn(text)) return null
    val key = IntentModel.compactQuery(text)
    val services = dictation.servicesIn(asked).toSet() + fixedBills.filterKeys { it in key }.values
    if (services.size > 1) return null
    val service = services.singleOrNull()
    val own = if (service == null) names.mentioned(key).names.singleOrNull() else null
    // "통신비 지원금 얼마야"의 "지원금"처럼 값 앞에 모르는 말이 있으면 그 항목의 금액이 아닐 수 있다.
    val stranger = stranger(plainly(asked)) != null
    if (stranger && !again.containsMatchIn(text)) return null
    // 무엇을 비교할지 말하지 않았으면 쓴 돈 전체를 견준다.
    val whole = compare.containsMatchIn(text) && lastMonth.containsMatchIn(text) && !unspent.containsMatchIn(text)
    val known = service != null || own != null || whole || about.containsMatchIn(text) || stop.containsMatchIn(text) || less.containsMatchIn(text) || place.containsMatchIn(text)
    val month = if (lastMonth.containsMatchIn(text)) "last_month" else "none"
    fun found(intent: String, of: String = service ?: "none", period: String = "none"): Reading? {
        val route = RouteResult.Found(intent, of, period)
        return routedQuestion(route)?.let { Reading(it, route) }
    }
    /** 직접 추가한 항목은 정해진 코드가 없어 이름으로 묻는다. */
    fun item(intent: String, question: String) = if (own != null) Reading("$own $question") else found(intent)
    if (usage.containsMatchIn(text) && service == null && own == null) return found("HELP", "none")
    if (confirmDay.containsMatchIn(text)) return found("REVIEW", "none", "today")
    if (stopRecord.containsMatchIn(text) && !again.containsMatchIn(text) && !letter.containsMatchIn(text)) return found("REVIEW", "none")
    if (letter.containsMatchIn(text) || again.containsMatchIn(text)) return Reading(
        if (Regex("두\\s*번|2\\s*번|이중|중복|똑같은").containsMatchIn(text)) "중복 결제 문의 문구 써줘" else "재결제 문의 문구 써줘", RouteResult.Found("INQUIRY", service ?: "none", "none"))
    if (!known) return null
    // 해지 안내는 금액을 말하지 않으므로 모르는 이름이 있어도 방법을 알려 준다.
    if (stop.containsMatchIn(text) && !less.containsMatchIn(text) && howTo.containsMatchIn(text)) return found("CANCEL")
    if (service == null && own == null && (stranger || gluedName(text))) return null
    val saving = less.containsMatchIn(text)
    return when {
        // "지난달보다 줄여줘"는 비교가 아니라 줄이는 방법을 묻는 말이다.
        !Regex("(줄여|낮춰)\\s*(줘|주)").containsMatchIn(text) && compare.containsMatchIn(text) || month != "none" && raised.containsMatchIn(text) -> when {
            service != null || own != null -> item("COMPARE_TOTAL", "지난달이랑 비교해줘")
            fixed.containsMatchIn(text) && !fee.containsMatchIn(text) -> found("COMPARE_FIXED")
            fee.containsMatchIn(text) && !fixed.containsMatchIn(text) -> found("COMPARE_SUBSCRIPTIONS")
            else -> found("COMPARE_TOTAL")
        }
        split.containsMatchIn(text) && service == null && own == null -> found("BREAKDOWN")
        place.containsMatchIn(text) && service == null && own == null -> found("TOP_PLACES")
        saving -> item("SAVINGS", "줄이는 방법")
        raised.containsMatchIn(text) -> if (service != null) found("FIXED".takeIf { service in fixedBills.values } ?: "SUBSCRIPTIONS")
            else if (own != null) item("SUBSCRIPTIONS", "얼마야?") else found("INSIGHTS", "none", month)
        already.containsMatchIn(text) && !Regex("(아직|안)\\s*.{0,6}(나간|나갔|낸|냈|빠)|나갈").containsMatchIn(text) ->
            if (month != "none") item("TOTAL", "지난달 얼마였지?") else if (service != null) found("PAID") else if (own != null) item("PAID", "결제됐어?") else found("PAID", "none")
        whenDue.containsMatchIn(text) && month == "none" -> item("UPCOMING", "결제일 언제야?")
        service != null -> found("FIXED".takeIf { service in fixedBills.values } ?: "SUBSCRIPTIONS", period = month).takeIf { price.containsMatchIn(text) }
        own != null -> Reading("$own 얼마야?").takeIf { price.containsMatchIn(text) }
        fixed.containsMatchIn(text) && (fee.containsMatchIn(text) || Regex("정기\\s*(결제|지출)").containsMatchIn(text)) ->
            if (Regex("(빼고|말고|제외)").containsMatchIn(text)) (if (Regex("고정비\\S*\\s*(빼고|말고|제외)").containsMatchIn(text)) found("SUBSCRIPTIONS", period = month) else found("FIXED", period = month))
            else found("TOTAL", period = month)
        fixed.containsMatchIn(text) -> found("FIXED", period = month)
        fee.containsMatchIn(text) && (howMany.containsMatchIn(text) || price.containsMatchIn(text) || total.containsMatchIn(text)) -> found("SUBSCRIPTIONS", period = month)
        total.containsMatchIn(text) && price.containsMatchIn(text) || Regex("정기\\s*(지출|결제)|자동\\s*결제").containsMatchIn(text) -> found("TOTAL", period = month)
        else -> null
    }
}

// 이름이 아니라 묻는 방식이나 종류를 나타내는 말. 이 말만 있으면 없는 항목으로 보지 않는다.
private val plainNoun = cue("^(구독|구독료|구독비|결제액|결제금액|지출액|납부액|청구액|청구금액|저축액|자동이체일|이체일|구독서비스|서비스|앱|결제|지출|소비|돈|금액|총액|요금|비용|합계|총합|규모|공과금|고정비|고정|정기|정기결제|정기지출|자동결제|자동이체|멤버십|회비|이용료|이용권|가입|" +
    "내역|목록|기록|항목|날짜|일정|결제일|납부일|청구|청구일|청구서|명세서|카드|카드값|통신사|소액결제|고객센터|문의|문구|메시지|알림|방법|이유|순서|추천|기능|설명|질문|하루|오늘|내일|모레|아침|저녁|이달|달|월말|월초|" +
    "월급|급여|저축|적금|예금|cma|대출|자산|재산|잔액|통장|계좌|현금|투자|목표|만기|이체|송금|입금|출금|은행|거래|결과|상태|상황|가격|값|물가|평균|기준|비율|퍼센트|종류|분류|카테고리|" +
    "가맹점|상점|가게|매장|업체|결제처|곳|데|시간|기간|정보|계획|예산|내용|정리|관리|비교|점검|검토|확인|갱신|자동갱신|연장|구매|네이버페이|카카오페이|토스|삼성페이|애플페이|페이|구글플레이|플레이스토어|앱스토어|" +
    "구글|애플|우리집|집|가족|본인|나머지|부분|절반|이상|이하|다이어트|우선순위|가능|필요|혜택|할인|쿠폰|포인트|요금제|상품|해외|국내|달러|원화|외화|환불|취소|해지|탈퇴|중복|반복|종합)" +
    "(일|날|들|별|순|쪽|만)?(은|는|이|가|을|를|도|에|에서|랑|이랑|하고|과|와|보다|으로|로|의)?$|[가-힣]{2,}(면|서|고|적|히|는|은|된|할|던|적인|스러운|있는|없는)$")

/** "더하면"이나 "슬쩍"처럼 이 앱이 아는 낱말로만 된 말은 이름이 아니다. */
internal fun plainWord(word: String) = plainNoun.matches(IntentModel.compactQuery(word)) || IntentModel.supportsScope(word)

// "빚까지 치면"처럼 이름이 아닌 말. "‘치면’ 기록이 없어요"라고 답하지 않는다.
private val phrase = Regex("(하|되|치|지|빼|끊|넣|내|으|이|오르|사|가|보|합|더하|아끼|줄이)면$|(까지|부터|때|려고|는데|은데|니까|아서|어서|으로)$")

/** "거기 얼마 들어 있지"의 "거기"처럼 앞에서 한 말을 가리키는 말. */
private val pointer = Regex("^(거기|여기|저기|그거|그것|그건|그게|그걸|이거|이것|이건|이게|저거|걔|그쪽|그때|아까|방금)")

/** 기록에 없는 항목의 비교는 비교 화면으로 안내하므로 여기서 답하지 않는다. */
internal fun Assistant.missing(asked: String): Missing? = if (compare.containsMatchIn(IntentModel.everyday(asked))) null
    else plainly(asked).let { text -> unknownName(asked) ?: stranger(text)?.let { Missing(it, spending.containsMatchIn(asked)) }
        // "헬스장 회비"의 "회비"는 헬스장에 내는 돈이지 다른 이름이 아니다.
        ?.takeUnless { it.name == "회비" && subject(text, null).orEmpty().any { about -> about is About.Charges && !about.group } } }
private val spending = Regex("쓴|썼|냈|낸|쓰는|긁|질렀|샀")

/** "어도비 구독료 얼마야?"처럼 기록에 없는 이름을 물었는지. 전체 금액으로 바꿔 답하지 않기 위해 먼저 확인한다. */
private fun Assistant.unknownName(asked: String): Missing? {
    val said = IntentModel.everyday(asked).replace("\n", " ")
    val text = said.blank(said.money().map { it.range })
    if (outsideTopic.containsMatchIn(text) || dictation.servicesIn(asked).isNotEmpty() || fixedBills.keys.any { it in IntentModel.compactQuery(text) } ||
        names.mentioned(IntentModel.compactQuery(text)).names.isNotEmpty() || !subject.containsMatchIn(text)) return null
    return dictation.asked(asked).firstOrNull { name -> name.split(" ").let { words -> words.any { !plainWord(it) } && words.none { phrase.containsMatchIn(it) || pointer.containsMatchIn(it) } } && unlisted(plainly(asked), name) }
        ?.let { Missing(it, spending.containsMatchIn(text)) }
}

/** 사용자가 붙인 이름은 그대로 두고 나머지 말만 화면 이름으로 바꾼다. [names]는 띄어쓰기를 뺀 이름이다. */
internal fun everydayKeeping(text: String, names: Collection<String>): String {
    val key = IntentModel.compactQuery(text)
    val held = mutableListOf<String>()
    var rest = text
    for (name in names.filter { it.isNotEmpty() && it in key }.distinct().sortedByDescending { it.length }) {
        val spaced = Regex(name.map { Regex.escape(it.toString()) }.joinToString("\\s*"), RegexOption.IGNORE_CASE)
        // 찾지 못하면 어디까지가 이름인지 모르므로 문장을 바꾸지 않는다.
        if (!spaced.containsMatchIn(rest)) return text
        rest = spaced.replace(rest) { held += it.value; (HOLD + held.size - 1).toString() }
    }
    return held.foldIndexed(IntentModel.everyday(rest)) { index, done, name -> done.replace((HOLD + index).toString(), name) }
}
/** 글자로 쓰이지 않는 자리. */
private const val HOLD = '\uE000'

/**
 * "헬쓰장"처럼 된소리나 ㅐ·ㅔ만 다르게 적은 이름을 기록한 이름으로 읽는다. 세 글자가 넘고 글자 수와 나머지 소리가 같을 때만 고친다.
 * 다른 이름을 비슷하다고 바꾸면 엉뚱한 금액을 답하게 된다.
 */
internal fun Assistant.mended(text: String): String {
    val names = (samples.orEmpty().map { it.name } + plans.map { it.label } + assets.map { it.name } + IntentModel.serviceAliases.values.flatten())
        .map { it.lowercase() }.filter { name -> name.length >= 3 && name.all { it in '가'..'힣' } }.distinct()
    return mend(text, names)
}

internal fun mend(text: String, names: List<String>): String = Regex("[가-힣]{3,}").replace(text) { found ->
    val word = found.value
    val name = names.firstOrNull { word.length >= it.length && !word.startsWith(it) && plainSound(word.take(it.length)) == plainSound(it) }
    if (name == null || names.any(word::startsWith)) word else name + word.drop(name.length)
}

private fun plainSound(text: String) = text.map { char ->
    val code = char.code - 0xAC00
    val lead = when (code / 588) { 1 -> 0; 4 -> 3; 8 -> 7; 10 -> 9; 13 -> 12; else -> code / 588 }
    // ㅔ는 ㅐ로, ㅖ는 ㅒ로, ㅙ와 ㅞ는 ㅚ로 모은다.
    val vowel = when (val middle = code % 588 / 28) { 5 -> 1; 7 -> 3; 10, 15 -> 11; else -> middle }
    val tail = when (val end = code % 28) { 2 -> 1; 20 -> 19; else -> end }
    lead * 10_000 + vowel * 100 + tail
}
