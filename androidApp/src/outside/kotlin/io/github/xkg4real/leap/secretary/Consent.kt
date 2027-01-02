package io.github.xkg4real.leap.secretary

import android.content.Context
import io.github.xkg4real.leap.concept.CHECK_SENT
import io.github.xkg4real.leap.concept.HISTORY_SENT
import io.github.xkg4real.leap.concept.RELAY_HISTORY
import io.github.xkg4real.leap.concept.SAVED_IS_MINE
import io.github.xkg4real.leap.outside.LockedFile
import org.json.JSONObject

internal const val SHOPS = "결제한 곳까지 보내기"
internal const val DAILY = "매일 먼저 살펴보기"
internal const val LAPSED = "안내하는 글이 바뀌어 비서를 껐어요. 읽고 다시 켜 주세요. 더 맡긴 것이 있으면 다시 골라 주세요."
/** 선택 항목을 모두 꺼도 알림에서 읽은 것 가운데 나가는 것. */
internal const val FROM_NOTICES = "결제는 종류와 업종, 달마다 더한 금액과 건수를 보내요. " +
    "‘해지 신청 뒤에 결제된 것 1건’처럼 알림에서 찾은 신호의 종류와 건수도 보내요."

/** 선택 항목의 두 칸에 붙는 말. 켜기 전에도 켠 뒤에도 맞는 말이다. */
internal const val WHEN_ON = "켜면 나가는 것"
internal const val KNOW = "알아 둘 점"

/** 더 맡기는 일 하나. [gain]은 얻는 것, [sends]는 켰을 때 더 나가는 것, [caution]은 고르기 전에 알아 둘 것이다. */
internal class Extra(val title: String, val gain: String, val sends: String, val caution: String)

/**
 * 비서를 켜기 전에 보여 주는 글 가운데 제목과 단추를 뺀 전부. 받는 곳이 다른 앱마다 하나씩 둔다.
 * 동의하면 [text]를 그대로 남긴다. 글이 곧 동의의 판이라 한 글자라도 고치면 다시 묻는다.
 */
internal abstract class SecretaryTerms {
    abstract val opening: String
    /** 맨 위에 두는 글. 알림에서 읽은 것을 어디까지 보내는지다. */
    open val change = "전과 달라지는 점" to "알림 읽기를 켰다면 꼭 확인해 주세요. 전에는 알림에서 읽은 정보를 외부 AI에 보내지 않는다고 안내했어요. " +
        "동의하면 $FROM_NOTICES"
    /** 알림에서 읽은 것을 보내는 앱인지. 회사 서버를 거치는 앱은 보내지 않는다 (docs/company-key.md 6번). */
    open val notices get() = true
    /** 보내는 것의 끝에 붙는 말. 연결에 필요한 정보는 앱마다 다르다. */
    protected abstract val along: String
    val sends get() = listOf(
        "보내는 것" to "질문과 앞의 대화(여섯 마디, 곧 주고받은 세 번까지)를 보내요. ${if (notices) HISTORY_SENT else RELAY_HISTORY} " +
            "비서가 찾아본 기록의 이름, 금액, 날짜, 주기와 앱이 계산한 합계, 제안도 보내요. $CHECK_SENT $along",
        "그대로 나가는 이름" to "‘엄마 용돈’처럼 직접 적은 이름은 바꾸지 않고 보내요. 넷플릭스처럼 누구나 아는 구독의 이름과 줄여 적은 가게 이름도 그대로 나갈 수 있어요." +
            if (notices) " $SAVED_IS_MINE" else "",
        "보내지 않는 것" to if (notices) "알림의 원문, 계좌번호, 카드번호, 비밀번호와 인증번호는 보내지 않아요. 결제한 곳의 이름, 결제나 입출금 한 건의 금액과 날짜는 아래에서 켤 때만 보내요. 켜지 않으면 질문에 적은 가게 이름도 번호로 바꿔 보내요."
            else "알림의 원문, 계좌번호, 카드번호, 비밀번호와 인증번호는 보내지 않아요. 알림에서 읽은 가게 이름을 질문에 적으면 번호로 바꿔 보내요.",
    )
    val more = "더 맡길 수 있어요" to "켜지 않아도 비서를 쓸 수 있어요."
    val shops = Extra(SHOPS, "가게마다 얼마 썼는지 물어볼 수 있어요.", "알림에서 읽은 결제와 입출금 한 건마다의 가게 이름, 금액, 날짜",
        "병원처럼 건강이나 생활을 짐작하게 하는 이름도 나가요. 감지 설정의 ‘일반 결제처도 기록’을 켠 뒤에 읽은 가게만 답할 수 있어요.")
    /** 매일 살펴보기를 켰을 때 알아 둘 것. 요금과 키는 앱마다 다르다. */
    protected abstract val dailyCaution: String
    val daily get() = Extra(DAILY, "묻지 않아도 오늘 할 일을 골라 줘요.", "켠 날에는 바로, 다음 날부터는 앱을 처음 열 때 하루 한 번 내 기록의 이름, 금액, 날짜", dailyCaution)
    abstract val receiver: List<Pair<String, String>>
    abstract val rest: List<Pair<String, String>>
    /** [rest]의 끝에 적는다. */
    protected val made = "AI가 답을 만들어요" to "AI의 답은 틀릴 수 있어요. 제안한 기록은 카드에서 확인을 누르거나 “응”이라고 답하면 바뀌어요. 비서는 송금이나 결제를 못 해요."

    val facts get() = listOf(change) + sends + more + receiver + rest
    val extras get() = listOfNotNull(shops.takeIf { notices }, daily)
    /** 직접 골라야 켤 수 있는 한 줄. 앱의 나머지 기능은 만 14세부터 쓸 수 있다. */
    val adult = "만 19세 이상이에요" to "비서는 만 19세 이상만 쓸 수 있어요. LEAP의 다른 기능은 그대로 쓸 수 있어요."
    val text get() = opening + facts.joinToString("") { (title, body) -> "\n$title: $body" } +
        extras.joinToString("") { "\n${it.title}: ${it.gain} $WHEN_ON: ${it.sends}. $KNOW: ${it.caution}" } + "\n${adult.first}: ${adult.second}"
}

/** 두 회사가 한국 이용자에게 알리는 방침에 적힌 문의처다. 2026-12-29에 확인했다. */
internal val contacts = mapOf("OpenAI" to "privacy@openai.com", "Anthropic" to "privacy@anthropic.com")

/** 비서에 한 동의. [text]는 그때 보여 준 글이다. */
internal data class AiConsent(
    val company: String, val text: String, val at: Long = 0,
    val shops: Boolean = false, val daily: Boolean = false, /** 꼼꼼한 모델을 쓴다. 모델을 고를 수 있는 앱에만 있다. */ val careful: Boolean = false,
)

/** 동의한 글과 고른 것을 둔 파일. Android 백업에도 LEAP의 백업 파일에도 들어가지 않는다. [now]는 그 회사에 지금 보여 주는 글이다. */
internal class KeptConsent(context: Context, private val now: (company: String) -> String) {
    private val file = LockedFile(context, "ai-consent.v1", "leap.consent.v1")

    /** 동의하지 않았거나 그 뒤로 글이 바뀌었으면 null이다. */
    @Synchronized
    fun read(): AiConsent? = kept()?.takeIf { it.text == now(it.company) }

    /**
     * 살아 있지 않은 동의를 치운다. 글이 바뀌어 없는 것이 된 동의였으면 참이고, 다시 동의하거나 거둘 때까지 그렇게 답한다.
     * 글은 비워 둔다. 두면 글이 되돌아갔을 때 묻지 않고 되살아난다.
     */
    @Synchronized
    fun lapse(): Boolean {
        val old = runCatching(::kept).getOrNull()?.takeIf { it.text != now(it.company) }
        if (old == null) clear() else write(AiConsent(old.company, ""))
        return old != null
    }

    private fun kept(): AiConsent? = file.read()?.let { JSONObject(it.decodeToString(throwOnInvalidSequence = true)) }?.let {
        AiConsent(it.getString("company"), it.getString("text"), it.getLong("at"), it.getBoolean("shops"), it.getBoolean("daily"), it.getBoolean("careful"))
    }

    @Synchronized
    fun write(consent: AiConsent) {
        file.clear()
        file.write(JSONObject().put("company", consent.company).put("text", consent.text).put("at", consent.at)
            .put("shops", consent.shops).put("daily", consent.daily).put("careful", consent.careful).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() = file.clear()
}
