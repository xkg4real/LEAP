package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.subscriptionServices

/** 바깥 통로가 맡는 대화. 둘러보는 중에 한 말이 실제 서비스로 나가거나, 예시만 다루는 통로로 내 기록의 말이 나가지 않게 한다. */
enum class Reach {
    EXAMPLES, RECORDS, BOTH;

    fun covers(demo: Boolean) = this == BOTH || demo == (this == EXAMPLES)
}

/**
 * 기기가 이해하지 못한 문장을 정해진 코드로 바꿔 주는 바깥 통로. 넘길 수 있는 것은 문장 하나뿐이고, 기록하려는 말은 금액과 날짜를 가린 뒤에만 넘긴다.
 * 인터넷 권한이 없는 앱은 이 통로를 연결하지 않으며, 연결하지 않으면 화면에도 나타나지 않는다.
 */
interface QuestionRouter {
    /** 문장을 받는 회사의 이름. 보내기 전에 화면에 표시한다. */
    val provider: String

    /** 맡을 수 있는 대화. 여기에 없는 대화에서는 보내기를 제안하지 않는다. */
    val reach: Reach get() = Reach.RECORDS

    /** 사용자가 넣은 API 키로 회사에 바로 보내는 통로. LEAP 서버를 거치지 않고 요금은 키의 주인이 낸다. */
    val ownKey: Boolean get() = false

    /** 보내기 전에 보여 줄 사실. 받는 곳과 나라, 목적, 보관 기간처럼 제목과 내용으로 적는다. */
    val terms: List<Pair<String, String>> get() = emptyList()

    /** 참이면 [terms]를 접지 않고 모두 보여 준 뒤 동의를 받는다. 동의하기 전에는 [prepare]도 부르지 않는다. */
    val needsConsent: Boolean get() = false

    /** 지금의 [terms]에 동의했다고 남긴다. */
    fun agree() {}

    /** 보내기 카드를 보여 줄 때 부른다. 정상 앱 확인처럼 오래 걸리는 준비만 하고 문장은 보내지 않는다. */
    suspend fun prepare() {}

    suspend fun route(question: String): RouteResult

    /** 참이면 기록하려는 말도 금액과 날짜를 가려 맡길 수 있다. */
    val takesRecords: Boolean get() = false

    /** [masked]는 [MaskedSentence.text]다. 금액, 날짜와 직접 붙인 이름은 번호로 바뀌어 있다. */
    suspend fun record(masked: String): RouteResult = RouteResult.Unavailable
}

/** 방금 한 말에서 바깥에 맡길 수 있는 것. 무엇이든 화면에 보여 주고 허락받은 뒤에만 보낸다. */
sealed interface Offer {
    /** 이 대화를 맡는 통로가 아니거나 보낼 수 없는 말이다. */
    data object None : Offer
    /** 묻는 말 그대로. 금액과 직접 지은 이름이 없다. */
    data object Question : Offer
    /** 기록하려는 말. 가린 문장만 나간다. */
    class Record(val masked: MaskedSentence) : Offer
    /** 묻는 말에 금액, 날짜나 직접 지은 이름, 알림에서 읽은 가맹점이 있다. 가려서도 보내지 않는다. */
    data object Private : Offer
    /** 다 가리지 못한 말이다. */
    data object Unmasked : Offer
    /** 감지 내역을 읽지 못해 어느 말이 가게의 이름인지 모른다. */
    data object Unread : Offer
}

sealed interface RouteResult {
    data class Found(val intent: String, val service: String, val period: String) : RouteResult
    /** 문장에서 고른 기록. 기록할 내용이 없는 말이면 비어 있다. */
    data class Records(val codes: List<RecordCode>) : RouteResult
    data object Limit : RouteResult
    data object Unavailable : RouteResult

    /** 이유를 그대로 보여 줘도 되는 실패. 키나 응답의 원문을 넣지 않는다. */
    data class Failed(val reason: String) : RouteResult
}

private val names = subscriptionServices.associate { it.id to it.name } + fixedBills.entries.associate { (name, id) -> id to name }

/**
 * 받은 코드를 기기가 이미 이해하는 질문으로 바꾼다. 답은 평소와 같은 경로에서 계산하므로 바깥에서 온 값이 금액이 되는 길이 없다.
 * 모르는 코드이거나 앱이 답하지 않는 조합이면 null이다. 가까운 다른 질문으로 바꾸지 않는다.
 * 코드에는 개수가 따로 없다. 물은 말이 개수였으면([count], [Assistant.asksCount]) 같은 묶음의 금액 대신 개수를 묻는다.
 * 이번 달을 말했으면 등록한 개수가 아니라 이번 달에 나가는 건수다.
 */
fun routedQuestion(route: RouteResult.Found, count: Boolean = false): String? {
    val (intent, service, period) = route
    val name = if (service == "none") null else names[service] ?: return null
    val month = when (period) {
        "none", "this_month" -> false
        "last_month" -> true
        else -> return if (intent == "REVIEW" && name == null && period == "today") "오늘 확인할 구독은?" else null
    }
    return when (intent) {
        "TOTAL", "SUBSCRIPTIONS", "FIXED" -> when {
            name != null -> if (month) "지난달 $name 얼마였지?" else "$name 요금 얼마야?"
            !month && count -> when (intent) {
                "TOTAL" -> if (period == "none") "정기지출 몇 개야?" else "이번 달에 몇 건 나가?"
                "SUBSCRIPTIONS" -> if (period == "none") "구독 몇 개야?" else "이번 달에 구독 몇 건 나가?"
                else -> if (period == "none") "고정비 몇 개야?" else "이번 달에 고정비 몇 건 나가?"
            }
            intent == "TOTAL" -> if (month) "지난달 정기지출 얼마였지?" else "이번 달 정기지출 얼마야?"
            intent == "SUBSCRIPTIONS" -> if (month) "지난달 구독료 얼마였지?" else "구독료 얼마야?"
            else -> if (month) "지난달 고정비 얼마였지?" else "고정비 얼마야?"
        }
        "PAID" -> when {
            month -> if (name != null) "지난달 $name 얼마였지?" else "지난달 얼마 썼어?"
            else -> if (name != null) "$name 결제됐어?" else "이번 달 지출 분류별로 보여줘"
        }
        "COMPARE_TOTAL" -> if (name != null) "$name 지난달이랑 비교해줘" else COMPARE_QUESTION
        "COMPARE_SUBSCRIPTIONS" -> if (name == null) "구독료 지난달이랑 비교해줘" else null
        "COMPARE_FIXED" -> if (name == null) "고정비 지난달이랑 비교해줘" else null
        "INSIGHTS" -> if (name == null) "${if (month) "지난달 " else ""}감지 내역 보여줘" else null
        else -> if (month) null else when (intent) {
            "UPCOMING" -> if (name != null) "$name 결제일 언제야?" else if (count) "이번 달 남은 결제 몇 건이야?" else "다음 결제는 언제야?"
            "REVIEW" -> if (name == null) "해지 기록 보여줘" else null
            "CANCEL" -> if (name == null) "구독 해지 방법 알려줘" else if (service in fixedBills.values) null else "$name 해지 방법 알려줘"
            // 중복 결제, 재청구와 문의 문구를 구별할 수 없는 코드다. 앱이 무엇인지 되묻는다.
            "INQUIRY" -> if (name == null) "문의 문구 써줘" else null
            "SAVINGS" -> if (name != null) "$name 줄이는 방법" else "지출을 줄이려면?"
            "BREAKDOWN" -> if (name == null) "이번 달 지출 분류별로 보여줘" else null
            "TOP_PLACES" -> if (name == null) TOP_QUESTION else null
            "HELP" -> if (name == null) "무엇을 할 수 있어?" else null
            else -> null
        }
    }
}
