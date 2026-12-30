package io.github.xkg4real.leap.secretary

import android.content.Context
import io.github.xkg4real.leap.outside.LockedFile
import org.json.JSONObject

internal const val SHOPS = "결제한 곳까지 보내기"
internal const val DAILY = "매일 먼저 살펴보기"
/** 선택 항목을 모두 꺼도 알림에서 읽은 것 가운데 나가는 것. */
internal const val FROM_NOTICES = "결제는 종류와 업종, 달마다 더한 금액과 건수를, 입출금은 등록한 일정이 확인됐는지를 보내요. " +
    "‘해지 신청 뒤에 결제된 것 1건’처럼 알림에서 찾은 신호의 종류와 건수도 보내요."

/**
 * 비서를 켜기 전에 보여 주는 글 가운데 제목과 단추를 뺀 전부. 받는 곳이 다른 앱마다 하나씩 둔다.
 * 동의하면 [text]를 그대로 남긴다. 글이 곧 동의의 판이라 한 글자라도 고치면 다시 묻는다.
 */
internal abstract class SecretaryTerms {
    abstract val opening: String
    /** 맨 위에 두는 글. 알림에서 읽은 것을 어디까지 보내는지다. */
    open val change = "전과 달라지는 점" to "알림 읽기를 켰다면 꼭 확인해 주세요. 전에는 알림에서 읽은 정보를 외부 AI에 보내지 않는다고 안내했어요. " +
        "동의하면 $FROM_NOTICES"
    private val read = "알림에서 읽은 것은 위에 적은 대로 보내요."
    /** 보내는 것의 끝에 붙는 말. 연결에 필요한 정보는 앱마다 다르다. */
    protected abstract val along: String
    val sends get() = listOf(
        "보내는 것" to "질문, 비서와 나눈 앞의 말(여섯 번까지), 비서가 찾아본 기록의 이름과 금액, 날짜, 주기를 보내요. 앱이 계산한 합계와 제안도 보내요. " +
            "$read $along",
        "그대로 나가는 이름" to "‘엄마 용돈’처럼 직접 적은 이름은 바꾸지 않고 보내요. 정기지출로 등록한 이름은 알림에서 가져온 것이라도 보내요.",
        "보내지 않는 것" to "알림의 원문, 계좌번호, 카드번호, 비밀번호와 인증번호는 보내지 않아요. 결제한 곳의 이름, 결제나 입출금 한 건의 금액과 날짜는 아래에서 켤 때만 보내요.",
    )
    val more = "더 맡길 수 있어요" to "켜지 않아도 비서를 쓸 수 있어요."
    val shops = SHOPS to "알림에서 읽은 결제와 입출금을 한 건씩, 가게 이름과 금액, 날짜까지 보내요. 병원처럼 건강이나 생활을 짐작하게 하는 이름도 나가요."
    abstract val daily: Pair<String, String>
    abstract val receiver: List<Pair<String, String>>
    abstract val rest: List<Pair<String, String>>
    /** [rest]의 끝에 적는다. */
    protected val made = "AI가 답을 만들어요" to "생성형 AI라서 틀릴 수 있어요. 기록은 직접 확인을 눌러야 바뀌어요."

    val facts get() = listOf(change) + sends + more + shops + daily + receiver + rest
    val text get() = opening + facts.joinToString("") { (title, body) -> "\n$title: $body" }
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
    fun read(): AiConsent? = file.read()?.let { JSONObject(it.decodeToString(throwOnInvalidSequence = true)) }?.let {
        AiConsent(it.getString("company"), it.getString("text"), it.getLong("at"), it.getBoolean("shops"), it.getBoolean("daily"), it.getBoolean("careful"))
    }?.takeIf { it.text == now(it.company) }

    @Synchronized
    fun write(consent: AiConsent) {
        file.clear()
        file.write(JSONObject().put("company", consent.company).put("text", consent.text).put("at", consent.at)
            .put("shops", consent.shops).put("daily", consent.daily).put("careful", consent.careful).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() = file.clear()
}
