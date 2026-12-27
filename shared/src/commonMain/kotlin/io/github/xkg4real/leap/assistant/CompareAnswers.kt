package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.merchantName
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate

const val COMPARE_QUESTION = "지난달보다 얼마나 더 썼어?"
internal const val PREVIOUS_QUESTION = "지난달 구독료 얼마였지?"
internal const val TOP_QUESTION = "이번 달 어디에 가장 많이 썼어?"

internal sealed interface Comparison {
    /** [kinds]가 비어 있으면 전체 지출이다. 정기지출은 구독과 고정비다. */
    data class Months(val kinds: Set<SpendKind> = emptySet()) : Comparison
    data class Item(val name: String) : Comparison

    /** 비교하지 않고 지난달 금액만 묻는 질문. */
    data class Previous(val kinds: Set<SpendKind> = emptySet()) : Comparison
    data class PreviousItem(val name: String) : Comparison
    data object Categories : Comparison
    data object Places : Comparison

    /** 지난달과 비교해 달라는 말은 분명하지만 대상을 모른다. 전체 지출로 바꿔 답하지 않고 화면으로 안내한다. */
    data object Unclear : Comparison
}

/**
 * 지난달과의 비교, 분류별 지출, 많이 쓴 곳만 묻는 질문인지 읽는다.
 * 비슷한 문장으로 짐작하지 않는다. 숫자로 답하려면 모든 글자가 아는 낱말이어야 한다.
 */
internal object CompareQuestion {
    private fun words(text: String) = text.trim().split(Regex("\\s+"))

    private val lastMonth = words("지난번달 지난달 저번달 전달 전월 한달전")
    private val thisMonth = words("이번달 요번달 이달 금월 당월 이번 요번")
    private val total = words("""총지출 총소비 정기지출 지출액 지출 소비액 소비 씀씀이 생활비 쓴돈 나간돈 쓴금액 쓴거 쓴게 쓴것 사용금액 사용액 사용한 카드값
        카드 결제금액 결제액 결제한거 결제건 결제 전체 총액 총합 총 돈 금액 비용 값 과소비 누적액 누적 지갑""")
    private val subscription = words("""섭스크립션 구독서비스 정기구독료 정기구독비 정기구독 구독요금 구독료 구독비 구독값 구독 정기결제 자동결제 월정액""")
    private val fixed = words("""숨만쉬어도나가는 매달고정으로나가는 매달고정적으로나가는 매월고정으로나가는 고정으로나가는 고정적으로나가는 고정적으로빠지는 고정적으로빠진
        고정으로빠지는 고정적으로 고정비용 고정지출 고정비 고정결제 고정""")
    private val regular = words("정기지출 매달나가는돈 매월나가는돈 다달이나가는돈")
    private val shops = words("일반결제 일반지출 일반")
    private val category = words("카테고리 카데고리 분류 종류 항목 유형 분야 구성 갈래 비중 비율")
    private val each = words("별로 별 각각 나눠서 나눠 나누면 나눈 쪼개서 쪼개 묶으면 묶어서 묶어 따로 마다")
    private val place = words("""어디에서 어디에다 어디다 어디에 어디서 어디로 어딘지 어딘가요 어딘 어디 가맹점 결제처 지출처 소비처 사용처 가게 상점 매장 곳 데 업체 뭐에다 뭐에 무엇에 어떤거에""")
    private val where = words("어디 뭐에 무엇에 어떤거에 곳별 처별 점별")
    private val largest = words("제일 가장 젤 최다 최고 최대 1위 일위 1등 일등 상위 top 탑 큰손 최애")
    private val most = largest + words("많이 많은 큰 크게 순위 랭킹 순서 순 얼마")
    private val versus = words("""비교 견줘 견주 대비 보다 보단 비해 비하면 비하 vs 차이 차액 변화 변동 변했 똑같 같은지 같아 같나 같은가 비슷 달라 다른 다르 더 덜 늘 줄었 줄어 줄은 올랐 오른
        올라 오름 내렸 내려 내림 증가 감소 많아졌 적어졌 커졌 작아졌 비싸 초과 넘었 증감 아꼈 아껴 빠른 빠르 견줘서 견줘보 견줘봐 전월비 많나 많아 적나 적어 적지 많지 플러스 마이너스""")
    // 비교할 달을 말하지 않아도 지난달과 견준다는 뜻이 분명한 표현.
    private val changed = words("늘었 늘어났 늘어난 줄어든 커졌 작아졌 늘은 늘음 줄었 줄어들었 줄은 줄음 올랐 내렸 증가했 감소했 많아졌 적어졌 증감")
    // "더 낼 돈"은 앞으로 나갈 돈이므로 이미 쓴 말일 때만 비교로 읽는다.
    private val moreSpent = Regex("(더|덜)(많이|적게)?(썼|쓴|씀|나갔|나간|나감|나왔|나온|나옴|빠졌|빠진|빠져나갔|빠져나간|냈|낸|긁었|긁은|결제했|결제됐|결제한|결제된|지출했|소비했|들었|들어갔|털렸)")
    private val verbs = words("""썼 썻 쓴 쓰고있 쓰 씀 긁었 긁은 긁 늘어났 늘어난 늘었 늘어 늘은 늘음 늘 줄어들었 줄어든 줄었 줄어 줄은 줄음 올랐 오른 올라 오름 내렸 내려갔
        내려 내린 내림 나갔 나간 나감 나가고있 나가는 나가 나왔 나온 나옴 빠졌 빠진 빠짐 빠지는 빠져나갔 빠져나간 가져갔 가져간 결제했 결제한 결제됐 결제된 결제함
        지출했 지출한 소비했 소비한 사용했 사용한 냈 낸 냄 들었 들어갔 들어간 변했 변한 달라졌 달라진 달라 바뀌었 바뀐 증가했 증가한 증가 감소했 감소한 감소 증감
        아꼈 아껴 많아졌 적어졌 커졌 작아졌 비싸졌 비싸 싸졌 초과했 초과 넘었 구독한 구독하는 구독중인 됐 된 인상됐 인상된 많 적 비슷한 비슷해 비슷 똑같이 똑같아 똑같 같아
        같나 같은 같 다르 다른 큰 크 작 털렸 털린 샜 질렀 지른 갖다바쳤 갖다바친 빨아간 빨아먹은 청구됐 청구된 청구한 로갔""")
    private val endings = words("""해주세요 해줘요 해줘 해줄래 해봐 하면 하니 해서 해보면 합치면 합쳐서 합친 합해서 합해 알려주세요 알려주십시오 줘 줄긴 알려줘요 알려줘 알려줄래 알려 보여주세요 보여줘요 보여줘
        보여줄래 봐줘 말해줘 말이야 말야 말하는거 궁금해요 궁금해 궁금합니다 부탁드립니다 부탁드려요 부탁해요 부탁해 부탁 줄수있어 줄수있나요 주실수있나요 주실래요 주시겠어요
        알고싶어요 알고싶어 보고싶어요 보고싶어 볼수있어 볼래 싶은데 알수있을까요 알수있을까 알수있어 했나 했니 했냐 했어 했는지 했지 확인 있어요 있어 있나요 있나 있는지 있는 있냐
        있음 뭐야 뭐 어때요 어때 어떰 어떤가요 됐어 돼요 돼 되나요 되나 한거야 거야 거지 거죠 거임 거 건가요 건가 건지 건 것들 것 게 편이야 편임 편
        이랑 랑 하고 과 와 은 는 이 가 을 를 의 에 에서 로 으로 도 만 들 야 이야 예요 이에요 인가요 인가 인지 인 임 어요 어 아요 아 나요 나 니 냐 지요 지 죠 네요 네 음 다
        까 을까요 을까 일까 는지 은지 은가요 은가 는가요 는가 는데 던데 던가 군 구나 습니까 습니다 였 었 더라 던지 요 ㄱㄱ ㄱ
        봐봐 해주실수있을까요 해주실수있나요 해주실래요 해주시겠어요 해주라 주실수있을까요 주시면 감사하겠습니다 감사합니다 고맙겠습니다 좋겠어요 좋겠는데 볼수있을까요 볼수있을까 볼수있나요 볼수있나
        보자 보면 봤는데 보니까 보니 따져보면 계산해 해서요 싶어서요 싶어서 싶은데요 궁금해서요 궁금해서 궁금한데 궁금하네
        같은데요 같은데 같아서요 같아서 느낌인데 느낌이 느낌 기분인데 기분이 맞나요 맞나 맞죠 맞는지 맞는가 확인좀 확인하고싶어요 확인하고싶어 확인하려고 싶어요 싶어 싶습니다 했는데 그런데 했더라 겠지 려나 을라나 을지 갔고 썼고 냈고 남나 나는지 나가는지 나가나 나가는것 맞음 젤큼 제일큼 더커 얼마나남 어때여 나뉘어 나뉘는지 나눠져 이루어져 이루어져있는지 돼있는지 되는지 해서보면
        걱정돼서요 걱정돼서 걱정돼 기억이안나서요 기억이안나서 알고싶어서요 알고싶어서 모르겠어요 모르겠어 모르겠네 알고싶습니다 보고싶은데요 많아짐 적어짐 줄어듦 늘어남""")
    private val fillers = words("""같은기간 같은날짜 같은시점 이시점 시점 날짜 이맘때 이때쯤 이때 동기 기간 까지 지금 현재 요즘 헤프게 얼마나 얼마씩 얼마 얼만큼 어느정도 정도 쯤 조금
        좀더 좀 훨씬 많이 많은 적게 적은 크게 왜이렇게 왜 이유 전부 모두 다 합계 맞지 맞아 정리 요약 메모 내역 현황 짜리 든 들어 순위 순서대로 순서 목록 결과 몇 퍼센트 프로 어떻게 어떤지
        어느 어떤 혹시 그냥 진짜 정확히 간단히 자세히 한번 이미 벌써 확실히 전체적으로 전반적으로 상황 추세 비중 비율 통계 기록 기준으로 기준 차액 때 꺼 한거 나온거 쪽 언제 중에 둘중
        내가 나는 나 내 제가 제 우리 그리고 근데 vs
        저기요 저기 있잖아 있지 그럼 그러면 아무튼 암튼 아이구 아이고 에휴 어휴 아니 설마 뭔가 요새 요즘들어 갑자기 월말인데 월초인데 왤케 왜케 이렇게 저렇게 은근 페이스 속도 차이나 차이나나 차이남
        도대체 대체 너무 그래서 실제로 매달나가는 매월나가는 다달이나가는 들어서 부터 놓고 한곳 3곳 5곳 10곳 다섯곳 세곳 top3 탑3 top5 탑5 top10 탑10 지난달보단 저번달보단 지난달엔 저번달엔 전달엔 이번달엔 새로 ㅋ ㅎ ㅠ ㅜ ㅡ ㅇㅇ ㄷㄷ ㅅㅂ ㄹㅇ""")
    // 낱말로 쪼개면 "지지난달"이 "지 + 지난달"로 읽힌다. 다른 기간과 대상은 먼저 걸러낸다.
    private val other = Regex(
        "지지난|저저번|전전|재작|작년|올해|금년|내년|내후년|다음|담달|익월|분기|상반기|하반기|최근|평균|예상|예측|예산|목표|나올|쓸|(이번|지난|저번|요번|다음|한|매)주(?!세)|" +
            "어제|오늘|내일|주말|평일|두달|세달|석달|몇달|[0-9]+(년|개월|주|일)|남들|또래|친구|사람|남편|아내|월급|급여|수입|소득|저축|적금|예금|잔액|잔고|통장|자산|투자|주식|대출|이자"
    )
    // "지난달하고 고정비 얼마"는 지난달 금액이 아니라 두 달을 견주는 말이다.
    private val joined = Regex("(지난번달|지난달|저번달|전달|전월|한달전)(이랑|랑|하고|과|와)")
    private val reasons = words("왜 이유")
    private val connective = Regex("(인|은|는|한|던|싶)데(?![가에서다를])")
    private val numbered = Regex("(?<![0-9])(1[0-2]|[1-9])월")

    // "전기세"나 "넷플"처럼 화면 이름과 다르게 부르는 항목.
    val spoken = fixedBills + mapOf("전기세" to "power", "전기료" to "power", "통신요금" to "mobile", "핸드폰통신비" to "mobile", "휴대폰통신비" to "mobile",
        "휴대폰요금" to "mobile", "핸드폰요금" to "mobile", "폰요금" to "mobile", "휴대폰비" to "mobile", "핸드폰비" to "mobile", "폰비" to "mobile",
        "보험비" to "insurance", "보험" to "insurance", "넷플" to "netflix", "유튭" to "youtube", "디플" to "disney", "쿠팡와우멤버십" to "wow", "와우멤버십" to "wow")

    private fun String.has(words: List<String>) = words.any { it in this }

    /** [names]는 서비스와 고정비, 직접 추가한 항목의 이름이다. 둘 이상 나오면 무엇을 비교할지 알 수 없다. */
    fun read(question: String, names: List<String>, today: LocalDate): Comparison? {
        // "12월"은 이번 달과 지난달일 때만 뜻이 분명하다.
        val strange = IntentModel.splitsUnknownWord(question, known, names)
        var text = numbered.replace(IntentModel.compactQuery(question)) {
            when (it.groupValues[1].toInt()) {
                today.monthValue -> "이번달"
                today.minusMonths(1).monthValue -> "지난달"
                else -> it.value
            }
        }
        val item = names.sortedByDescending { it.length }.firstOrNull { it in text }
        // "넷플릭스 요금"은 넷플릭스와 같은 말이다. 이름 없이 "요금"만 말하면 무엇인지 모른다.
        if (item != null) text = text.replace(item, "|").replace(Regex("\\|(프리미엄|premium)?(의)?(요금|가격|회비|이용료|구독료|구독비|멤버십)?"), "|")
        if (other.containsMatchIn(text) || names.any { it in text }) return null
        val last = text.has(lastMonth)
        // "전달 대비"의 "달"이나 "이달"의 "이"가 다른 낱말로 읽히지 않게 달 이름을 뺀 나머지에서 비교 표현을 찾는다.
        // "쓴 것 같은데"의 "데"는 장소가 아니다.
        val rest = connective.replace((lastMonth + thisMonth).fold(text) { value, word -> value.replace(word, " ") }, "$1 ")
        val kinds = listOf(SpendKind.SUBSCRIPTION to subscription + regular, SpendKind.FIXED to fixed + regular, SpendKind.SHOP to shops)
            .filter { text.has(it.second) }.map { it.first }.toSet()
        // "이번 달 구독료 올랐어?"는 요금 인상을 묻는 말이다. 결제 합계가 아니라 감지 내역에서 답한다.
        val price = rest.has(listOf("올랐", "내렸")) && (item != null || SpendKind.SUBSCRIPTION in kinds)
        // "얼마였더라"의 "더"는 비교가 아니다.
        val spoken = rest.replace("더라", " ")
        val subject = item != null || kinds.isNotEmpty() || text.has(total)
        val compares = if (last) spoken.has(versus) || joined.containsMatchIn(text) || "전월비" in text || text.has(thisMonth) && "얼마" in text
            // "고정비가 왜 늘었어"는 비교가 아니라 이유를 묻는 말이다.
            else (text.has(thisMonth) || subject && !text.has(reasons)) && (rest.has(changed) || text.has(thisMonth) && moreSpent.containsMatchIn(spoken)) && !price
        if (strange || !covered(text)) return if (last && rest.has(strong) && !rest.has(actions)) Comparison.Unclear else null
        return when {
            compares && item != null -> Comparison.Item(item).takeIf { !text.has(category) && !rest.has(place) }
            item != null -> Comparison.PreviousItem(item)
                .takeIf { last && !text.has(thisMonth) && !text.has(category) && !rest.has(place) }
            compares -> if (rest.has(place)) Comparison.Unclear else Comparison.Months(kinds)
            // "지난달"만으로는 무엇을 묻는지 알 수 없다. 지난달의 분류별 금액과 많이 쓴 곳은 화면에 없으므로 답하지 않는다.
            last -> if (kinds.isEmpty() && !text.has(total) && "얼마" !in text || text.has(thisMonth) || rest.has(place) ||
                text.has(category) || text.has(each) && kinds.size != 1) null else Comparison.Previous(kinds)
            // "구독 종류"나 "고정비 항목별로"는 그 분류의 목록을 묻는 말이다.
            kinds.size != 1 && text.has(category) && (text.has(each + total + largest + thisMonth) || "얼마" in text) ||
                text.has(each) && kinds.size > 1 -> Comparison.Categories
            // "가게 얼마야"는 많이 쓴 곳을 묻는 말이 아니다.
            kinds.isEmpty() && (rest.has(place) && (rest.has(most - "얼마") || "얼마" in rest && rest.has(where)) ||
                rest.has(largest) && text.has(total) && rest.has(listOf("큰", "많", "크", "최"))) -> Comparison.Places
            else -> null
        }
    }

    // 모르는 낱말이 섞여도 비교를 부탁한 것만은 분명한 표현. "많이"나 "더"만으로는 판단하지 않는다.
    private val strong = words("비교 견줘 대비 보다 비해 비하면 차이 달라졌 변했")
    private val actions = words("줄여 늘려 해지 취소 바꿔 옮겨 보내 방법 추천 삭제 등록 수정 예약 알림")

    private val known = (lastMonth + thisMonth + total + subscription + fixed + regular + shops + category + each + place + most + versus + changed +
        verbs + endings + fillers + IntentModel.requests + "|").distinct()
    private val vocabulary = known.groupBy { it.first() }

    private fun covered(text: String): Boolean {
        val reached = BooleanArray(text.length + 1)
        reached[0] = true
        for (start in text.indices) if (reached[start]) {
            for (word in vocabulary[text[start]].orEmpty()) if (text.startsWith(word, start)) reached[start + word.length] = true
        }
        return text.isNotEmpty() && reached.last()
    }
}

/** 감지한 결제 알림만으로 답한다. 등록한 예정 금액과 섞지 않는다. */
internal fun compareReply(
    question: String, receipts: List<Payment>, charges: List<SampleCharge>, own: OwnNames, access: DetectionAccess, now: LocalDate,
): Reply? {
    val names = IntentModel.serviceAliases.values.flatten() + CompareQuestion.spoken.keys + own.items
    val asked = CompareQuestion.read(question, names, now) ?: return null
    if (access == DetectionAccess.NONE) return access.settingsPrompt()
    if (asked == Comparison.Unclear) return Reply("무엇을 비교할지 확인하지 못했어요",
        "전체 지출, 구독, 고정비나 통신비 같은 항목 하나를 지난달과 비교할 수 있어요. ‘구독료 지난달보다 늘었어?’처럼 물어보거나 비교 화면에서 확인해 주세요.",
        AssistantLink.Compare, understood = false)
    when (access) {
        DetectionAccess.LOADING -> return Reply("알림을 확인하고 있어요", "잠시 뒤 다시 물어보세요.", usesDetection = true)
        DetectionAccess.FAILED -> return Reply("감지 기록을 읽지 못했어요", "다시 읽어 주세요.", AssistantLink.RetryDetection)
        else -> Unit
    }
    val report = SpendingReport(receipts, charges, now)
    val stopped = access.stopped?.let { "$it. 이전에 저장한 알림만 더했어요.\n" }.orEmpty()
    val basis = "저장한 결제 알림만 더하고 취소는 뺐어요. 실제 청구액은 명세서에서 확인해 주세요."
    val since = if (report.partial) "저장된 알림은 ${date(report.since!!.toEpochDay())}부터 있어요. 그 전 결제는 빠져 있을 수 있어요.\n" else ""
    if (report.current.count == 0 && report.previous.count == 0) return access.settingsPrompt() ?: Reply(
        if (asked is Comparison.Previous || asked is Comparison.PreviousItem) "지난달 결제 알림이 없어요"
        // "이번 달 얼마 썼어"는 견주어 달라는 말이 아니다.
        else if (asked == Comparison.Categories || asked == Comparison.Places) "저장한 결제 알림이 아직 없어요" else "비교할 결제 알림이 없어요",
        (if (asked == Comparison.Categories || asked == Comparison.Places) "결제 알림을 받으면 쓴 돈을 더해 드려요. " else "이번 달과 지난달에 저장된 결제 알림이 없어요. ") + "등록한 예정 금액은 ‘이번 달 정기지출 합계’로 물어보세요.", AssistantLink.Insights)
    return when (asked) {
        is Comparison.Item -> itemReply(asked.name, report, charges, stopped, since + basis)
        is Comparison.Months -> monthsReply(asked.kinds, report, stopped, since + basis)
        is Comparison.Previous -> previousReply(label(asked.kinds), asked.kinds.size != 1,
            if (asked.kinds.isEmpty()) report.previous else report.previous.of(asked.kinds), stopped, since, basis)
        is Comparison.PreviousItem -> {
            val picked = report.previous.item(asked.name, charges)
            previousReply(picked.places().firstOrNull()?.name ?: itemName(asked.name, charges), false, picked, stopped, since, basis)
        }
        Comparison.Unclear -> error("위에서 답했어요")
        Comparison.Categories -> {
            val lines = SpendKind.entries.joinToString("\n") { "${it.label} ${report.current.of(it).sums.text()}" }
            Reply("${now.monthValue}월 결제 ${report.current.sums.text()}", "$stopped$lines\n${report.current.label} · $basis", AssistantLink.Compare)
        }
        Comparison.Places -> {
            val places = report.current.places().take(5)
            if (places.isEmpty()) return Reply("이번 달 결제 알림이 아직 없어요", stopped + basis, AssistantLink.Compare)
            val lines = places.joinToString("\n") { "${it.name} · ${it.currency.format(it.amount)} · ${it.count}건" }
            Reply("${now.monthValue}월에는 ${places.first().name}에 가장 많이 썼어요", "$stopped$lines\n${report.current.label} · $basis", AssistantLink.Compare)
        }
    }
}

private fun label(kinds: Set<SpendKind>) = SpendKind.entries.filter { it in kinds }.joinToString("·") { it.label }
    .let { if (it.isEmpty() || it == SpendKind.SHOP.label) it.ifEmpty { "결제" } else "$it 결제" }

/** 지난달 한 달 전체. 끝난 달이므로 같은 날짜까지 자르지 않는다. [since]는 기록이 지난달 중간부터 시작됐을 때만 있다. */
private fun previousReply(subject: String, byKind: Boolean, period: SpendPeriod, stopped: String, since: String, basis: String): Reply {
    val month = "${period.from.monthValue}월"
    if (period.count == 0) return Reply("$month $subject 기록이 없어요",
        "$stopped${since}지난달에 저장된 알림이 없어요. 실제 청구액은 명세서에서 확인해 주세요.", AssistantLink.Compare)
    val places = period.places()
    val lines = if (byKind) SpendKind.entries.mapNotNull { kind ->
        period.of(kind).sums.takeIf { it.isNotEmpty() }?.let { "${kind.label} ${it.text()}" }
    } else places.take(5).map { "${it.name} · ${it.currency.format(it.amount)} · ${it.count}건" } +
        listOfNotNull("외 ${places.size - 5}곳".takeIf { places.size > 5 })
    return Reply("$month $subject ${period.sums.text()}",
        "$stopped${lines.joinToString("\n")}\n${since.ifEmpty { "$month 한 달 전체 · " }}$basis", AssistantLink.Compare)
}

private fun monthsReply(kinds: Set<SpendKind>, report: SpendingReport, stopped: String, basis: String): Reply {
    fun SpendPeriod.pick() = if (kinds.isEmpty()) this else of(kinds)
    val now = report.current.pick()
    val same = report.same.pick()
    val full = report.previous.pick()
    val subject = if (kinds.isEmpty()) "" else "${label(kinds)}가 "
    if (full.count == 0) return Reply("지난달 ${label(kinds)} 기록이 없어 비교할 수 없어요",
        "$stopped${now.label} ${now.sums.text()}\n$basis", AssistantLink.Compare)
    if (!report.comparable) return Reply("지난달 같은 기간의 ${label(kinds)} 기록이 없어 비교할 수 없어요",
        "$stopped${now.label} ${now.sums.text()}\n${full.from.monthValue}월 한 달 전체는 ${full.sums.text()}이에요.\n$basis", AssistantLink.Compare)
    val parts = if (kinds.size == 1) "" else SpendKind.entries.filter { kinds.isEmpty() || it in kinds }.mapNotNull { part ->
        val a = report.current.of(part).sums
        val b = report.same.of(part).sums
        if (a.isEmpty() && b.isEmpty()) null else "${part.label} ${a.text()} · ${changeText(a, b)}"
    }.joinToString("\n", postfix = "\n")
    // "왜 더 나갔지?"에 답할 수 있게 가장 많이 늘어난 곳을 함께 적는다.
    val before = same.places().associate { (it.name to it.currency) to it.amount }
    val most = now.places().filter { it.currency == Currency.KRW }.map { it.name to it.amount - (before[it.name to it.currency] ?: 0L) }.maxByOrNull { it.second }
        ?.takeIf { it.second > 0 }?.let { (name, rise) -> "가장 많이 늘어난 곳은 $name · ${won(rise)}\n" }.orEmpty()
    return Reply("${subject}지난달 같은 기간보다 ${changeText(now.sums, same.sums)}".replace("보다 같아요", "과 같아요"),
        "$stopped${now.label} ${now.sums.text()} · ${same.label} ${same.sums.text()}\n$parts$most" +
            "${full.from.monthValue}월 한 달 전체는 ${full.sums.text()}이에요.\n$basis", AssistantLink.Compare)
}

// 요금 한 건은 날짜가 며칠씩 밀린다. 같은 기간이 아니라 이번 달 청구와 지난달 청구를 견준다.
private fun serviceOf(name: String) = IntentModel.serviceAliases.entries.firstOrNull { name in it.value }?.key ?: CompareQuestion.spoken[name]
private fun customOf(name: String, charges: List<SampleCharge>) =
    charges.firstOrNull { it.service == CUSTOM_SERVICE && IntentModel.compactQuery(it.name) == name }

private fun itemName(name: String, charges: List<SampleCharge>) =
    serviceOf(name)?.let(::merchantName) ?: customOf(name, charges)?.name ?: name

private fun SpendPeriod.item(name: String, charges: List<SampleCharge>): SpendPeriod {
    val service = serviceOf(name)
    val custom = customOf(name, charges)
    return where { payment ->
        if (service != null) payment.merchantId == service
        else custom != null && payment.merchantId == "shop" && sameShop(custom.merchant.ifEmpty { custom.name }, payment.shop)
    }
}

private fun itemReply(name: String, report: SpendingReport, charges: List<SampleCharge>, stopped: String, basis: String): Reply {
    val now = report.current.item(name, charges)
    val before = report.previous.item(name, charges)
    val label = now.places().firstOrNull()?.name ?: before.places().firstOrNull()?.name ?: itemName(name, charges)
    val lines = "${now.from.monthValue}월 ${now.sums.text()}(${now.count}건) · ${before.from.monthValue}월 ${before.sums.text()}(${before.count}건)"
    return when {
        now.count == 0 && before.count == 0 -> Reply("$label 결제 알림이 없어요",
            "${stopped}이번 달과 지난달에 저장된 알림이 없어요. 실제 청구액은 명세서에서 확인해 주세요.", AssistantLink.Compare)
        before.count == 0 -> Reply("지난달 $label 기록이 없어 비교할 수 없어요", "$stopped$lines\n$basis", AssistantLink.Compare)
        now.count < before.count -> Reply("$label 비교는 아직 일러요",
            "${stopped}이번 달 결제 알림이 지난달보다 적어요.\n$lines\n$basis", AssistantLink.Compare)
        else -> Reply("$label 결제가 지난달보다 ${changeText(now.sums, before.sums)}".replace("보다 같아요", "과 같아요"),
            "$stopped$lines\n$basis", AssistantLink.Compare)
    }
}
