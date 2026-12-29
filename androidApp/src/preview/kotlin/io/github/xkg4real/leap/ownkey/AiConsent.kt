package io.github.xkg4real.leap.ownkey

import android.content.Context
import io.github.xkg4real.leap.outside.LockedFile
import org.json.JSONObject

/** 두 회사가 한국 이용자에게 알리는 방침에 적힌 문의처다. 2026-12-29에 확인했다. */
private fun contact(company: String) = if (company == "OpenAI") "privacy@openai.com" else "privacy@anthropic.com"
/** 두 회사가 API 안내에서 밝힌 기간이다. */
private fun keeping(company: String) = if (company == "OpenAI") "OpenAI는 잘못 쓰이는지 확인하려고 남긴 기록을 30일까지 보관해요."
    else "Anthropic은 보통 30일 안에 지워요. 규정을 어긴 것으로 표시되면 2년까지 보관할 수 있어요."

internal const val SHOPS = "결제한 곳까지 보내기"
internal const val DAILY = "매일 먼저 살펴보기"

/** 동의 화면에서 제목과 단추를 뺀 글 전부. 동의하면 이대로 남기므로, 한 글자라도 고치면 다시 묻는다. */
internal class ConsentTerms(company: String) {
    val opening = "LEAP AI가 내 기록을 직접 찾아보고 계산해서 답해요. 그러려면 찾아본 기록을 ${company}에 보내야 해요."
    val change = "전과 달라지는 점" to "알림 읽기를 켰다면 꼭 확인해 주세요. 전에는 알림에서 읽은 정보를 외부 AI에 보내지 않는다고 안내했어요. " +
        "동의하면 결제는 합계를, 입출금은 등록한 일정이 확인됐는지를 보내요."
    val sends = listOf(
        "보내는 것" to "질문, 비서와 나눈 앞의 말(여섯 번까지), 비서가 찾아본 기록의 이름과 금액, 날짜, 주기를 보내요. 앱이 계산한 합계와 제안도 보내요. " +
            "알림에서 읽은 결제는 종류, 업종, 달마다 더한 금액만 보내요. 본인 API 키와 인터넷 주소처럼 연결에 필요한 정보도 함께 가요.",
        "그대로 나가는 이름" to "‘엄마 용돈’처럼 직접 적은 이름은 바꾸지 않고 보내요. 정기지출로 등록한 이름은 알림에서 가져온 것이라도 보내요.",
        "보내지 않는 것" to "알림의 원문, 계좌번호, 카드번호, 비밀번호와 인증번호는 보내지 않아요. 결제한 곳의 이름, 결제나 입출금 한 건의 금액과 날짜는 아래에서 켤 때만 보내요.",
    )
    val more = "더 맡길 수 있어요" to "켜지 않아도 비서를 쓸 수 있어요."
    val shops = SHOPS to "알림에서 읽은 결제와 입출금을 한 건씩, 가게 이름과 금액, 날짜까지 보내요. 병원처럼 건강이나 생활을 짐작하게 하는 이름도 나가요."
    val daily = DAILY to "누르지 않아도 하루 한 번, 앱을 처음 열 때 기록을 보내고 요금이 나가요. 키가 있어야 하므로 이 휴대폰에 암호화해 보관하는 것도 함께 켜요. 보관을 끄면 이것도 꺼져요."
    val receiver = listOf(
        "받는 곳" to "$company, 미국 회사예요. 개인정보 문의처는 ${contact(company)}이에요.",
        "보내는 때와 방법" to "비서에게 물을 때마다 인터넷으로 바로 보내요. LEAP 서버를 거치지 않아요.",
        "쓰는 목적" to "질문에 답하고 기록 정리를 제안하는 데 써요.",
        "보관 기간" to keeping(company),
    )
    val rest = listOf(
        "동의하지 않아도 괜찮아요" to "비서만 쓸 수 없어요. 문장을 하나씩 확인하고 보내는 방식과 다른 기능은 그대로예요. 동의한 뒤에도 내 정보의 ‘실제 AI 연결’에서 ‘비서 동의 거두기’를 누르면 그만 보내요. 이미 보낸 것은 되돌릴 수 없어요.",
        "요금은 본인 키로 나가요" to "비서는 한 번 물을 때 AI를 여러 번 부를 수 있어요. 쓴 요금은 연결 화면에서 볼 수 있어요.",
        "AI가 답을 만들어요" to "생성형 AI라서 틀릴 수 있어요. 기록은 직접 확인을 눌러야 바뀌어요.",
    )

    val facts get() = listOf(change) + sends + more + shops + daily + receiver + rest
    val text get() = opening + facts.joinToString("") { (title, body) -> "\n$title: $body" }
}

/** 비서에 한 동의. [text]는 그때 보여 준 글이다. */
internal data class AiConsent(
    val company: String, val text: String = ConsentTerms(company).text, val at: Long = 0,
    val shops: Boolean = false, val daily: Boolean = false, /** 꼼꼼한 모델을 쓴다. */ val careful: Boolean = false,
)

/** 동의한 글과 고른 것을 둔 파일. Android 백업에도 LEAP의 백업 파일에도 들어가지 않는다. */
internal class KeptConsent(context: Context) {
    private val file = LockedFile(context, "ai-consent.v1", "leap.consent.v1")

    /** 동의하지 않았거나 그 뒤로 글이 바뀌었으면 null이다. */
    @Synchronized
    fun read(): AiConsent? = file.read()?.let { JSONObject(it.decodeToString(throwOnInvalidSequence = true)) }?.let {
        AiConsent(it.getString("company"), it.getString("text"), it.getLong("at"), it.getBoolean("shops"), it.getBoolean("daily"), it.getBoolean("careful"))
    }?.takeIf { it.text == ConsentTerms(it.company).text }

    @Synchronized
    fun write(consent: AiConsent) {
        file.clear()
        file.write(JSONObject().put("company", consent.company).put("text", consent.text).put("at", consent.at)
            .put("shops", consent.shops).put("daily", consent.daily).put("careful", consent.careful).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() = file.clear()
}
