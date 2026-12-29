package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.assistant.QuestionIntent.*
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.math.ln
import kotlin.math.sqrt

enum class QuestionIntent {
    TOTAL, PAID, UPCOMING, SUBSCRIPTIONS, FIXED, REVIEW, CANCEL, INQUIRY, SAVINGS, INSIGHTS, HELP, UNKNOWN,
}

/**
 * 한국어 합성 질문으로 구성한 기기 내 최근접 이웃 분류기. 처음 호출할 때만 문서 빈도와
 * TF-IDF 벡터를 학습한다. 사용자 입력은 학습·저장하지 않으며, 결과는 답변 주제만 뜻한다.
 */
object IntentModel {
    const val MAX_LENGTH = 200
    private const val MIN_SIMILARITY = 0.38
    private const val MIN_MARGIN = 0.05

    private val classifier by lazy { Index(examples()) }

    /** [names]는 사용자가 직접 붙인 항목 이름이다. 서비스 이름처럼 걷어내고 질문 주제만 본다. */
    fun predict(question: String, names: List<String> = emptyList()): QuestionIntent {
        if (question.length > MAX_LENGTH || question.isBlank()) return UNKNOWN
        val text = normalize(question, names)
        if (text.length < 2 || unsupported.any { it in text }) return UNKNOWN
        return corrected(text, classifier.nearest(text), named = text != trimmed(question) || bills.containsMatchIn(text))
    }

    /**
     * 음절 유사도는 "통신비 줄이려면"과 "해지하려면"을 가깝게 본다. 뜻을 정하는 낱말이 있으면 그 주제를 따르고,
     * 주제의 근거가 되는 낱말이 하나도 없으면 답하지 않는다. 조회 대상은 supportsScope에서 따로 확인한다.
     */
    private fun corrected(text: String, similar: QuestionIntent, named: Boolean): QuestionIntent {
        fun has(cue: Regex) = cue.containsMatchIn(text)
        // "웨이브 얼마 내고 있지"처럼 서비스 하나의 금액은 고정비가 아니라 구독료다.
        val nearest = if (similar == FIXED && named && !has(bills)) SUBSCRIPTIONS else similar
        val stops = has(stopping)
        val amounts = setOf(TOTAL, FIXED, SUBSCRIPTIONS)
        val intent = when {
            has(chargedAgain) && nearest in setOf(UNKNOWN, REVIEW, CANCEL, PAID, SUBSCRIPTIONS) -> INQUIRY
            has(twice) && !stops && nearest in amounts + setOf(UNKNOWN, PAID, UPCOMING) -> INQUIRY
            has(priceRaised) && !has(chargedAgain) && nearest in setOf(UNKNOWN, INQUIRY, SUBSCRIPTIONS) -> INSIGHTS
            has(saving) && !stops && nearest in amounts + setOf(UNKNOWN, CANCEL, PAID, UPCOMING) -> SAVINGS
            has(dates) && !stops && !has(paid) && nearest in amounts + PAID -> UPCOMING
            (has(notYet) || has(unpaid) && !has(paid)) && !stops && nearest in amounts + PAID -> UPCOMING
            // 이미 낸 돈을 물었는데 이번 달 예정 금액이나 중복 결제를 답하면 틀린 답이다.
            has(found) && !stops && nearest in amounts + UNKNOWN -> INSIGHTS
            has(paid) && !stops && !has(problem) && !has(raised) && nearest in amounts + setOf(INQUIRY, UPCOMING) -> PAID
            nearest in amounts && has(together) -> TOTAL
            // "구독료만 다 합치면"은 정기지출 합계가 아니다.
            nearest == TOTAL && !has(regular) && "구독" in text -> SUBSCRIPTIONS
            nearest == TOTAL && !has(regular) && "고정비" in text -> FIXED
            else -> nearest
        }
        // "해지한 구독 목록"에 지금 내는 구독료를 답하면 틀린 답이다. 해지 기록을 보여 주거나 답하지 않는다.
        if (has(ended) && intent in amounts + setOf(PAID, UPCOMING)) return if (intent in amounts && !has(paid)) REVIEW else UNKNOWN
        if (has(part) && intent in amounts + setOf(PAID, UPCOMING, REVIEW)) return UNKNOWN
        // "문구"는 문의 문구일 때만 아는 말이다.
        if (has(wording) && intent !in setOf(INQUIRY, CANCEL, REVIEW)) return UNKNOWN
        val evidence = when (intent) {
            CANCEL -> stopping
            INQUIRY -> problem
            SAVINGS -> saving
            INSIGHTS -> detected
            PAID -> paid
            else -> null
        }
        val charge = if (has(bills)) FIXED else SUBSCRIPTIONS
        return when {
            // "디즈니플러스 요금 알려줘"는 인상이나 감지를 말하지 않았으므로 등록한 요금을 묻는 말이다.
            intent == INSIGHTS && !has(detected) && has(price) -> charge
            intent != UNKNOWN && (evidence == null || has(evidence)) -> intent
            // 대상이 분명하면 예문과 비슷하지 않아도 뜻을 정하는 낱말로 읽는다. 모르는 낱말이 섞이면 supportsScope가 막는다.
            !named || has(together) -> if (has(subject)) general(text) else UNKNOWN
            has(problem) && !stops -> UNKNOWN
            stops -> if (has(bills) || has(again)) UNKNOWN else CANCEL
            has(raised) -> INSIGHTS
            has(notYet) || (has(dates) || has(unpaid)) && !has(paid) -> UPCOMING
            has(paid) -> PAID
            has(price) -> charge
            else -> UNKNOWN
        }
    }

    /** 서비스 이름 없이 구독이나 결제 전체를 묻는 말. 예문과 비슷하지 않을 때만 쓰고, 모르는 낱말이 섞이면 supportsScope가 막는다. */
    private fun general(text: String): QuestionIntent {
        fun has(cue: Regex) = cue.containsMatchIn(text)
        return when {
            has(statement) -> if (has(stopping) || has(paid)) UNKNOWN else REVIEW
            // "구독비 줄이고 싶은데 뭐부터 끊지"는 해지 방법이 아니라 고를 기준을 묻는 말이다.
            has(saving) && has(stopping) -> if (has(choosing)) SAVINGS else UNKNOWN
            has(stopping) -> if (has(howTo) && !has(again) && !has(records)) CANCEL else UNKNOWN
            has(problem) || has(part) -> UNKNOWN
            has(saving) -> SAVINGS
            has(raised) -> UNKNOWN
            has(notYet) || has(unpaid) || has(dates) && !has(paid) -> UPCOMING
            has(paid) -> PAID
            has(together) || has(regular) -> TOTAL
            "구독" in text -> SUBSCRIPTIONS
            "고정비" in text -> FIXED
            else -> UNKNOWN
        }
    }

    private val subject = Regex("구독|고정비|정기지출|정기결제|자동결제|결제|지출|돈|금액|빠져나갈|얼마")
    private val statement = Regex("명세서|확인할|확인해야")
    private val choosing = Regex("뭐부터|뭘|무엇|어떤")
    private val regular = Regex("정기지출|정기결제|자동결제|고정으로|고정적으로|정기적으로|자동으로")
    private val together = Regex("구독[가-힣]{0,4}고정비|고정비[가-힣]{0,3}구독")
    private val twice = Regex("(두번|중복으로|이중으로)[가-힣]{0,3}(긁|빠|결제|청구|나갔|나간|냈|됐)")
    // "아직 안 나간"은 "나간"이 들어 있어도 앞으로 나갈 돈이다.
    private val notYet = Regex("안(나간|빠진|낸|빠져나간|나갔|빠졌|빠져나갔|냈)")
    private val unpaid = Regex("나갈|빠질|결제될|남은|남았|예정|다음에|앞으로|곧|가까운")
    private val found = Regex("(새로|자동으로)(찾은|발견|감지|잡힌|생긴)|모르게|등록안")
    private val ended = Regex("((해지|취소|중지|탈퇴)(한|했던)|끊은|끊었던|그만둔)(구독|고정비|정기결제|정기지출|결제|서비스|거|것|건|게)")
    // 일부만 물었는데 전체 금액을 답하면 안 된다.
    private val part = Regex("((해지|취소)할|끊을|끝난|끝나는|새로(추가|등록|가입)(한|된)|확인한|(또|다시)나간|인상된|오른|올린|늘어난|줄어든)(구독|고정비|정기결제|정기지출|결제|서비스)")
    private val howTo = Regex("방법|법을|법이|하는법|끊는법|어디|어떻게|어케|려면|싶")
    private val records = Regex("기록|내역|신청|날짜|언제|확인")
    private val chargedAgain = Regex("(해지|취소|끊)[가-힣]{0,10}(또|다시|재)[가-힣]{0,6}(청구|결제|빠져|나갔|나간)")
    private val stopping = Regex("해지|취소|끊|중지|그만|탈퇴|정지")
    private val saving = Regex("줄이|줄여|줄일|아끼|아낄|절약|절감|낮추|낮출|싸게|덜내")
    private val dates = Regex("언제|며칠|날짜|(결제|납부|출금|이체|청구)(일|날)|(나가는|빠지는)날")
    private val paid = Regex("지금까지|이미|벌써|여태|썼|쓴|냈|낸|나갔|나간|빠졌|빠진|빠져나갔|완료|(결제|납부)(가|는)?(한|된|했|됐|끝났|끝난)")
    private val wording = Regex("문구|문의|초안")
    private val again = Regex("또|다시|재")
    private val problem = Regex("또|다시|재결제|재청구|두번|중복|이중|문의|문구|환불|고객센터|추가결제|청구(?!일|날)|해지|취소")
    private val raised = Regex("올랐|올린|올렸|오른|올라|인상|비싸|비싼|늘었|늘어")
    private val detected = Regex("올랐|올린|올렸|오른|올라|인상|비싸|비싼|늘었|늘어|감지|찾은|잡힌|생긴|반복|정기결제|매달결제|후보|발견|자동으로찾|알림|모르게|등록안")
    private val price = Regex("요금|가격|금액|비용|얼마|값")
    private val bills = Regex("통신비|전기요금|보험료|고정비")
    private val priceRaised = Regex("(가격|요금|구독료|구독비)[가-힣]{0,6}(올랐|올린|올렸|오른|인상|비싸)")

    // A similar sentence is enough to suggest a topic, never to infer "all merchants".
    // Require every part of a financial question to be understood, even without spaces.
    fun supportsScope(question: String, names: List<String> = emptyList()): Boolean {
        if (question.length > MAX_LENGTH || splitsUnknownWord(question, scopeList, names)) return false
        val text = normalize(question, names)
        val covered = BooleanArray(text.length + 1)
        covered[0] = true
        for (start in text.indices) {
            if (!covered[start]) continue
            for (word in scopeWords[text[start]].orEmpty()) {
                if (text.startsWith(word, start)) covered[start + word.length] = true
            }
        }
        return covered.last()
    }

    /**
     * 글자를 이어 맞추면 "내과"는 내 + 과, "수도요금"은 수 + 도 + 요금이 된다. 띄어 쓴 어절이 한 글자 낱말 둘로 시작하면
     * 모르는 이름으로 보고 전체 금액을 답하지 않는다. 붙여 쓴 문장에서는 자주 쓰는 이름만 따로 막는다.
     */
    fun splitsUnknownWord(question: String, known: Collection<String>, names: List<String> = emptyList()): Boolean =
        question.lowercase().replace("+", "플러스").split(notLetter).any { word ->
            hidden.containsMatchIn(word) || word.length >= 2 && word[0] in heads && !natural.containsMatchIn(word) &&
                known.any { it.length == 1 && it[0] == word[1] } &&
                known.none { it.length >= 2 && (word.startsWith(it) || it.startsWith(word) || word.startsWith(it, 1)) } &&
                (names + services).none { word.startsWith(it) || it.startsWith(word) }
        }

    /** "내과"나 "수도요금"처럼 짧은 낱말로 쪼개져 아는 말처럼 보이는 이름으로 시작하는지. */
    internal fun hidesName(word: String) = hidden.find(word)?.range?.first == 0

    /** "다이소"가 다 + 이 + 소처럼 한 글자 낱말로만 쪼개지는지. 아는 말이 아니라 모르는 이름이다. */
    internal fun onlyLetters(word: String): Boolean {
        val worded = BooleanArray(word.length + 1)
        val reached = BooleanArray(word.length + 1)
        reached[0] = true
        for (start in word.indices) for (known in scopeWords[word[start]].orEmpty()) if (word.startsWith(known, start)) {
            val end = start + known.length
            if (reached[start]) reached[end] = true
            if (worded[start] || reached[start] && known.length >= 2) worded[end] = true
        }
        return word.length >= 2 && reached.last() && !worded.last()
    }

    private val notLetter = Regex("[^\\p{L}\\p{Nd}]+")
    private const val heads = "은는이가을를에도만의과와랑요죠지네음임냐니나다까로아어수일번게것거건곳데달돈값때내제총한두몇더또왜할볼쓴낸해후써"
    private val natural = Regex("^([돈것거건곳데달번일값때][은는이가을를에도만로]|[내제총한두몇이쓴낸할볼][돈것거건곳달번일값게]|[나저][는도만])")
    private val hidden = Regex("내과|치과|네일|내의|과일(?!반)|만두|요가(?!장|입)|게임|수도|다과|다도|도수|왜건|와인|요기요|다날(?!짜)|아이(?!클라우드|폰)")

    /** "전기세"나 "넷플"처럼 화면 이름과 다르게 부르는 말을 화면 이름으로 바꾼다. */
    fun everyday(question: String): String = spoken.fold(question.lowercase()) { text, (pattern, name) -> pattern.replace(text, name) }

    private val spoken = listOf(
        "전기\\s*(세(?!탁)|료)" to "전기요금",
        "(?<!아이)(핸드폰|휴대폰|휴대전화|스마트폰|(?<![가-힣])전화|폰|통신)\\s*(통신)?\\s*(요금제?|비용|비(?!교|싸|용))" to "통신비",
        "통신사\\s*(를|을)?\\s*(?=해지|끊|탈퇴)" to "통신비 ",
        "보험\\s*비(?!교|싸|용)" to "보험료",
        "넷플(릭스|렉스|랙스|릭쓰)?" to "넷플릭스",
        "디플(?!레)" to "디즈니플러스",
        "유튭" to "유튜브",
        "챗\\s*지피티|(?<!챗)지피티" to "챗gpt",
        "멤버쉽" to "멤버십",
        "(?<!쿠팡)(?<!쿠팡\\s)와우\\s*(멤버십|회원|회비)" to "쿠팡와우",
        // "넷플이"를 "넷플릭스이"로 두면 조사가 떨어지지 않아 이름을 찾지 못한다.
        "(넷플릭스|디즈니플러스|유튜브)이랑" to "$1랑",
        "(넷플릭스|디즈니플러스|유튜브)이(?=\\s)" to "$1가",
        "(넷플릭스|디즈니플러스|유튜브)은(?=[\\s?!.~]|$)" to "$1는",
        "(넷플릭스|디즈니플러스|유튜브)을(?=\\s)" to "$1를",
        // 오늘까지 쓴 돈은 이번 달 누계다. 기간이 둘로 읽히지 않게 한다.
        "오늘까지" to "지금까지",
        "최근(에)?\\s*(?=(가격|요금|구독료|오른|올린|인상|비싸))" to "",
        "(구독료|구독비|고정비)\\s*\\+" to "$1 하고 ",
        "유튜브\\s*프미" to "유튜브프리미엄",
        "gpt\\s*(플러스|plus)" to "gpt",
        "네플\\s*멤(버십)?|네이버\\s*멤버십" to "네이버플러스멤버십",
        "(오피스|(?<![a-z])m)\\s*365" to "microsoft365",
        "(아이클라우드|icloud)(?!\\s*(\\+|플러스|plus))" to "아이클라우드플러스",
        "밀리(?=\\s*(구독|요금|해지|결제|언제|얼마))" to "밀리의서재",
    ).map { (pattern, name) -> Regex(pattern) to name }

    private val scopeWords by lazy { scopeList.groupBy { it.first() } }
    private val scopeList by lazy {
        val words = examples().filterKeys { it != UNKNOWN && it != HELP }.values.flatten().flatMap { it.split(' ') }
        val variants = listOf(
            "은", "는", "이", "가", "을", "를", "에", "에서", "만", "의", "도", "랑", "과", "와", "요", "죠", "지",
            "지난달", "이달", "전체", "모든", "모두", "제가", "좀", "있을까", "있나요", "돼", "거야", "변동",
            "요금제", "비용", "내고", "얼마씩", "아끼려면", "낮추는", "낮추려면", "하지", "며칠에", "며칠", "납부일", "비싸졌어", "맞아", "벌써",
            "냈나", "나갔나", "결제됐나", "있었어", "끊어", "끊으려면", "그만", "쓰고", "싶은데", "저번달", "전월",
            "값", "얼마짜리", "나왔", "나와", "나온", "빠졌", "빠진", "빠지는", "빠지", "나갈", "냈", "나갔", "올랐", "비싸진", "비싸졌", "올린",
            "날짜", "날은", "날이", "나가는날", "빠지는날", "자동이체", "되나요", "되지", "돼요", "어케", "해야돼", "하는", "끊는", "쓸래", "어디서", "어디",
            "메뉴", "덜", "내는", "싸게", "쓰는", "볼", "없나", "없을까", "줄일", "아낄", "방법", "맞나", "맞지", "아냐", "납부", "이번달치", "주십시오",
            "니", "냐", "나", "네", "음", "임", "어", "네요", "나요", "더라", "더라고", "였더라", "였지", "였음", "인가", "인데", "에요", "예요", "거예요", "거에요", "거임", "건가",
            "남았어", "취소하나요", "해야", "청구", "만들어줘", "전기요금", "얼마지", "얼마인가요", "알려줄래",
        ) + phrases.trim().split(whitespace) + requests
        (words + variants + endings).distinct()
    }

    private val whitespace = Regex("\\s+")

    /** "알려주실 수 있을까요"처럼 보여 달라고 부탁하는 말. 대신 결제하거나 해지해 달라는 동사는 넣지 않는다. */
    val requests: List<String> = "알려 보여 확인해 정리해 요약해 계산해 체크해 점검해 찾아 봐 말해 뽑아 골라 비교해 분석해 견줘 세어 따져봐 살펴봐".split(' ').flatMap { verb ->
        "줘 줘요 주세요 줄래 줄래요 주라 주실래요 주시겠어요 주실수있나요 주실수있을까요 주실수있어요 줄수있어 줄수있나요 주시면 주면 달라고 봐 봐요 보자 줬으면 주십시오".split(' ').map { verb + it }
    }

    // 뜻을 바꾸지 않는 말버릇과 어미. "빼고"나 "말고"처럼 대상을 바꾸는 말과 돈 쓴 곳의 이름은 넣지 않는다.
    private const val phrases = """
        있나 있니 있지 있더라 있음 있는지 있었지 있었어 있을까요 있는거 뭐뭐 뭐가 뭐 뭘 무엇 끝났어 끝났나 끝났나요 끝난 됐는지 했는지 했더라 돼있어 돼있지
        곧 아직 이제 벌써 분명 방금 앞으로 요새 요즘 예전보다 전보다 이전보다 슬쩍 슬그머니 몰래 빠져나갈 빠져나갔어 빠져나갔나 빠져나감 빠져나가 빠져나간 빠져나가지
        고정으로 고정적으로 정기적으로 매달 매월 한달에 한달 다달이 새는 추천좀 추천 안나간 안빠진 결제될 고지금액 부담되는데 부담스러운데
        더하면 합하면 합산 합친 합쳐 통틀어서 통틀어 다해서 전부 싹 액수 총합 규모 궁금 궁금한데 궁금하네 궁금합니다 좀요
        등록된 등록돼 등록한 등록해둔 가입한 가입해둔 쭉 쭈욱 모아서 따로 잡혀 들어가는 들어가서 들어가야 들어가 하면돼 하면돼요 하면 하려면 하려는데
        해야하나요 해야하나 해야할까 해야할까요 해야돼요 해야해 해야하지 뭐부터 부터 손대면 손대야 먼저 줄이는 줄이는게 좋아 좋을까 좋을까요 좋지
        보낼말 보낼 써줘 봐줘 봐 볼까 확인해줘 확인돼 확인되나요 확인 찾아줘 계산해줘 계산해봐 말해줘 말해 같은돈이 같은금액이 같은게 똑같은 긁힌 거 거야 거죠 거지 것 것은 같은데
        메모용으로 모르겠어 모르겠어요 몰라서 그러는데 안봐서 안써서 안보는데 보통 대략 대충 정도 정도야 우리집 우리 내가 아냐 아니야 아닌가 적있어
        페이지 절차 순서 방법이요 방법은 탈퇴말고 탈퇴 그만두려면 그만보려는데 그만보고 담번 다음번 청구일 월정액 뒀나 신청해 하는거예요 하는거야 거예요
        어떡해 어쩌지 어케함 해지하고 끊고 끊지 끊어야 싶어요 싶어 싶은데요 자동갱신 갱신 끄는 끄려면 하고있는지 하고있지 세어줘 이중으로 중복으로
        알려주실래요 알려주실수있나요 알려주실수있을까요 알려주시겠어요 알려달라고 보여줄수있어 보여주실수있나요 혹시 그냥 진짜 정확히 간단히 한번 다시한번 저기요 저기 있잖아
        그럼 그러면 근데 그런데 그리고 ㅋ ㅎ ㅠ ㅜ 해서요 싶어서 싶어서요 던데 는데 인지 인지요 일까 일까요 이에요 이야 야 이죠 이지 이지요 였나 였나요 였을까 였는지 나가니 나가나 나가죠 나가더라 나가요
        빠지니 빠지나 빠지더라 빠지죠 빠져 빠져요 냈지 냈던가 냈더라 냈는지 나갔지 나갔더라 나갔는지 나갔죠 결제됐지 결제됐더라 결제됐는지 결제되지 결제되나 결제되나요 결제되죠
        구독료로 구독으로 고정비로 나가고있 내고있 쓰고있 하고있 있어요 있죠 얼만지 얼만데 얼만가요 월말인데 월초인데 월말이라 월초라 안듣는데 안쓰는데 이제안 들어가야돼 들어가야돼요 들어가면 됐나 됐는지 됐어요
        같은결제가 같은결제 어떡하죠 어떡하지 어떻게하죠 끊으면 끊어야 아낄수있 새로 찾은 발견된 제일 가장 가까운 쓰는지 내는지 나가는지 하는지 건지 는거지 인거지 어디로 하는건가요 하는건지 하는걸까
        맞아요 맞죠 맞나요 싶습니다 싶네 싶네요 싶거든 확인하고 알고 보고 좋을까요 좋을지 효과적일까 덜내는 덜나가는 덜쓰는 덜쓰려면
        실제로 기억이안나서요 기억이안나서 기억안나 너무 그래서 오늘하루 되는지 돼있어 돼있나요 얼마로 얼마나 중이야 중인지 이야 보내야 하죠 오래돼서 요청 요청하려는데 메일 문의글 어떻게써 뭐라고적지 뭐라고쓰면 보낼문장 문장
        부담스러워서 부담돼서 걱정돼서요 걱정돼서 걱정돼 알수있을까요 알수있을까 알수있나요 있으면 있을까요 남았나요 남았나 안빠져나간 젤큼 맞음 좀여 줘여 체크해야 챙겨서 예전에 나도모르게 모르게 되고있는 돼있는지 등록안한 등록안해둔 하고있는
        될까요 될까 되죠 알고싶습니다 보고싶은데요 어느정도인지 의심되는 찾아낸 해지함 써야돼 써야해 됬어 부탁드려요 부탁해요 문의할 문구 해지한 챙겨야할일 체크할거
    """

    // 정보 안내 범위를 벗어나는 실행 요청과 투자 판단은 유사도가 높아도 답변하지 않는다.
    private val unsupported = listOf(
        "주식", "주가", "종목", "투자", "코인", "비트코인", "매매", "매수", "매도", "수익률", "증권",
        "대출", "송금", "이체해", "사줘", "팔아", "보내줘", "보내주세요", "전송해", "로그인해",
        "대신", "해지해줘", "해지해주", "해지해줄", "해지해봐", "해지해라", "해지좀해", "취소해줘", "취소해주", "취소해줄",
        "취소좀해", "환불해", "환불받아줘", "결제해줘", "결제해주", "내줘", "삭제해", "바꿔줘",
        "해지시켜", "취소시켜", "신청해줘", "비밀번호", "계좌번호", "잔액", "환율", "작년",
        "예금", "적금", "월급", "날씨", "자동해지해", "환불시켜", "환불신청해", "결제막아", "차단해줘",
        "라고답", "규칙", "켜줘", "꺼줘", "켜주세요", "꺼주세요", "활성화해", "중지해", "차단해주", "허용해줘",
    )

    fun compactQuery(raw: String) = raw.lowercase().replace("+", "플러스").filter { it.isLetterOrDigit() }

    private fun trimmed(raw: String): String {
        val compact = compactQuery(raw)
        return endings.firstOrNull { compact.endsWith(it) && compact.length >= it.length + 2 }
            ?.let { compact.removeSuffix(it) } ?: compact
    }

    private fun normalize(raw: String, names: List<String> = emptyList()): String {
        val stem = trimmed(raw)
        // 서비스와 질문 주제를 분리한다. 예컨대 ‘넷플릭스’만 입력하면 의도를 추측하지 않는다.
        val known = if (names.isEmpty()) services else names.map(::compactQuery).sortedByDescending { it.length } + services
        return known.fold(stem) { text, name -> text.replace(name, "") }
    }

    private val endings = listOf(
        "알려주세요", "알려줄래", "알려줘", "보여주세요", "보여줄래", "보여줘", "궁금해요", "궁금해",
        "하고싶어요", "하고싶어", "도와줘",
    )
    val serviceAliases = subscriptionServices.associate { service ->
        service.id to service.aliases.map { alias -> compactQuery(alias) }.distinct()
    }
    private val services = serviceAliases.values.flatten().flatMap {
        listOf(it + "프리미엄", it + "premium", it + "이용권", it + "용량제", it + "회비", it)
    }.sortedByDescending { it.length }

    // 음절 2~3개 단위의 이진 TF. 같은 표현을 반복해도 그 단어의 가중치가 커지지 않는다.
    private fun features(text: String): Set<String> = buildSet {
        for (n in 2..3) for (start in 0..text.length - n) add(text.substring(start, start + n))
    }

    private class Index(training: Map<QuestionIntent, List<String>>) {
        private val documents: List<Pair<QuestionIntent, Map<String, Double>>>
        private val idf: Map<String, Double>

        init {
            val samples = training.flatMap { (intent, phrases) ->
                phrases.map { intent to features(normalize(it)) }
            }
            val counts = samples.flatMap { it.second }.groupingBy { it }.eachCount()
            idf = counts.mapValues { (_, count) -> ln((samples.size + 1.0) / (count + 1.0)) + 1.0 }
            documents = samples.map { (intent, terms) -> intent to vector(terms) }
        }

        private fun vector(terms: Set<String>): Map<String, Double> {
            // 미등록 표현도 길이에 반영해 알 수 없는 긴 문장 속 단어 하나에 과잉 반응하지 않는다.
            val weights = terms.associateWith { idf[it] ?: 3.0 }
            val length = sqrt(weights.values.sumOf { it * it })
            return weights.mapValues { it.value / length }
        }

        fun nearest(text: String): QuestionIntent {
            val query = vector(features(text))
            val scores = DoubleArray(QuestionIntent.entries.size)
            for ((intent, sample) in documents) {
                val similarity = sample.entries.sumOf { (term, weight) -> (query[term] ?: 0.0) * weight }
                scores[intent.ordinal] = maxOf(scores[intent.ordinal], similarity)
            }
            val best = QuestionIntent.entries.maxBy { scores[it.ordinal] }
            val runnerUp = QuestionIntent.entries.filter { it != best }.maxOf { scores[it.ordinal] }
            val top = scores[best.ordinal]
            return if (top >= MIN_SIMILARITY && top - runnerUp >= MIN_MARGIN) best else UNKNOWN
        }
    }

    /** 직접 작성한 예시. 같은 말투로 주제만 바꾼 질문과 범위 밖 반례를 함께 둔다. */
    private fun examples() = mapOf(
        TOTAL to listOf(
            "이번 달 정기지출 합계", "이번 달 총 지출 얼마야", "한 달에 총 얼마 나가", "이번 달 얼마나 써",
            "이번 달 얼마야", "월 지출 내역", "정기 지출은 얼마", "총 얼마야", "매달 나가는 돈",
            "정기지출", "총액", "이번 달 총액은", "다 합쳐서 얼마", "전체 합계",
            "이번 달에 얼마가 자동으로 빠져나가", "자동으로 빠져나가는 돈 얼마야", "매달 자동이체되는 돈 합계", "이번 달 자동결제 합계",
            "이번 달 나갈 돈이랑 쓴 돈", "한 달 지출 요약", "구독료랑 고정비 합치면 얼마", "이번 달 지출 보여줘",
        ),
        PAID to listOf(
            "지금까지 얼마나 썼어", "이번 달에 쓴 돈", "이미 낸 금액", "이미 낸 돈 얼마야", "결제 완료",
            "이미 결제된 금액", "결제한 내역 보여줘", "얼마 결제했어", "이번 달 빠져나간 돈",
            "벌써 낸 돈", "결제한 금액은", "이번 달 얼마 냈어", "이미 얼마 냈지", "납부한 금액",
            "지금까지 결제한 돈", "이미 나간 돈이 얼마",
        ),
        UPCOMING to listOf(
            "다음 결제일은 언제", "다음 결제는 뭐야", "앞으로 나갈 돈", "앞으로 얼마 나갈까",
            "다음에 뭐가 빠져나가", "이번 달 남은 결제", "결제 예정 금액", "이번 달 더 내야 할 돈",
            "납부 예정 내역", "남은 지출 얼마야", "다음 출금일", "결제일이 언제", "가장 가까운 결제는",
            "언제 결제돼", "이번 달에 뭐가 결제돼", "자동결제 언제야",
            "돈 언제 나가", "결제 일정 알려줘", "언제 돈 빠져나가", "다음 결제는 언제",
        ),
        SUBSCRIPTIONS to listOf(
            "구독 목록 보여줘", "구독료 합계", "월 구독료가 얼마야", "구독료 얼마", "이번 달 구독료",
            "구독 중인 서비스", "뭘 구독하고 있어", "내 구독 내역", "정기구독 몇 개야", "구독료는 얼마",
            "구독료", "구독비 얼마", "구독하는 서비스", "구독비 알려줘", "이용 중인 구독", "내 구독", "구독에 쓰는 돈",
        ),
        FIXED to listOf(
            "고정비", "이번 달 고정비 얼마야", "고정지출 내역", "고정비 왜 올랐어", "고정비 늘어난 이유",
            "이번 달 고정비가 늘었어", "고정비 비교", "지난달보다 고정비가 얼마나 늘었어",
            "통신비 얼마 내", "전기요금이 왜 올랐어", "보험료 얼마야", "고정비 목록 보여줘",
        ),
        REVIEW to listOf(
            "오늘 확인할 내역", "오늘 확인할 구독이 있어", "확인할 구독", "해지 신청 기록",
            "내 해지 기록", "해지 내역 보여줘", "해지한 구독 확인", "해지 확인일이 언제야",
            "해지한 서비스", "해지한 게 있어", "해지 기록", "오늘 할 일", "명세서 볼 게 있어", "결제 확인할 것", "해지 진행 상황",
        ),
        CANCEL to listOf(
            "해지 방법", "구독 해지 방법 알려줘", "어떻게 해지해요", "해지하려면", "구독 취소하는 방법",
            "어디서 취소하지", "취소하려면 어떻게 해", "구독 끊는 법", "구독을 끊고 싶어", "멤버십을 취소",
            "해지하는 방법", "취소하는 방법", "해지하는 법", "어떻게 취소해", "해지 어떻게 해", "해지하는 곳", "정기결제 중지 방법", "해지 안내", "취소 방법", "구독 해지", "해지",
        ),
        INQUIRY to listOf(
            "이중 결제 됐어", "중복으로 결제됐어", "두 번 청구됐어", "재결제 문의", "문의 문구 써줘",
            "고객센터에 뭐라고 해", "해지했는데 또 결제됐어", "해지 후 추가 결제", "또 돈이 나갔어",
            "또 결제된 내역", "중복 결제", "결제가 두 번 됐어요", "다시 청구됐어", "문의 문장",
            "환불 문의 초안", "해지했는데 결제가 됐어", "결제 문의 문구", "문의 초안 보여줘",
            "중복 결제가 있어", "중복 결제 감지", "이중 결제", "중복 청구 내역", "두 번 결제됐어",
            "해지 후 재청구", "해지 후 재결제", "해지 뒤에 또 결제됐어", "재청구된 구독 있어", "재청구 내역",
            "해지했는데 다시 청구된 서비스가 있어", "해지했는데 또 결제된 거 있어", "취소했는데 또 청구된 구독", "끊은 구독이 또 결제됐어",
            "재청구 문의 문구", "중복 결제 문의 문구", "해지했는데 또 돈이 나갔어",
        ),
        INSIGHTS to listOf(
            "가격 인상", "요금 인상", "구독료 인상", "가격이 올랐어", "구독료가 올랐어", "가격 오른 구독",
            "요금이 오른 서비스", "인상된 구독료", "더 비싸진 구독", "결제 금액이 늘었어",
            "어떤 구독이 가격을 인상했어", "가격을 올린 서비스", "어떤 구독료가 올랐어", "요금을 인상한 구독",
            "감지 내역", "자동 감지 내역", "감지한 결제 알림", "결제 알림 분석", "감지된 결제",
            "정기결제 감지", "정기 결제 후보", "반복 결제", "매달 결제되는 항목", "새로 발견한 정기결제",
            "정기결제가 감지됐어", "자동으로 찾은 구독", "구독 감지 내역", "정기결제 감지 내역",
        ),
        SAVINGS to listOf(
            "지출 줄이는 법", "돈을 아끼고 싶어", "구독료 절약 방법", "고정비 줄이기", "절약하려면",
            "어떻게 아낄 수 있어", "아낄 수 있는 돈", "매달 지출을 줄이려면", "구독비 줄이는 방법",
            "절약", "절약 방법", "지출을 줄이려면", "절약할 만한 구독", "어떻게 줄일까", "지출을 줄여 보려면", "구독료를 줄이고 싶어요", "고정비를 줄이는 방법",
            "절약할 수 있는 구독은", "줄일 수 있는 지출", "아낄 수 있는 구독료",
            "이번 달에는 무엇을 줄이는 것이 효과적이야", "뭘 줄이면 좋을까", "무엇부터 줄여야 해", "어떤 지출부터 줄일까",
            "돈을 절약하려면", "절약하는 방법", "아낄까", "정기지출 절약", "정기지출을 줄이는 법",
            "구독료 절약하려면", "비용 줄이기", "절약 팁", "돈 아끼는 방법",
        ),
        HELP to listOf(
            "안녕", "안녕하세요", "도움말", "뭘 할 수 있어", "할 수 있는 일이 뭐야", "어떻게 사용해",
            "어떤 질문을 할 수 있나요", "사용법 알려줘", "무슨 기능이 있어", "반가워", "도와줘", "help",
        ),
        UNKNOWN to listOf(
            "얼마야", "오늘 뭐야", "언제야", "알려줘", "보여줘", "취소", "방법 알려줘", "내일 일정", "교통비 얼마야",
            "잔고 얼마야", "이번 달 월급 얼마야", "지난달 지출 얼마", "이번 달 내 카드값", "추천해줘",
            "내역", "일정", "하는 방법", "질문", "무슨 뜻이야", "결제 취소 방법", "카드 결제한 거 취소",
            "전부 삭제해줘", "해지했어", "결제", "이번 달",
        ),
    )
}
