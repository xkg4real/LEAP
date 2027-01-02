package io.github.xkg4real.leap.browser

import android.content.Context
import io.github.xkg4real.leap.outside.LockedFile
import io.github.xkg4real.leap.ownkey.ConsentTerms
import io.github.xkg4real.leap.ownkey.surcharge
import org.json.JSONObject

/** 해지 화면을 보내는 데 받는 동의의 글 전부. 동의하면 이대로 남기므로, 한 글자라도 고치면 다시 묻는다. */
internal class BrowserTerms(company: String) {
    val opening = "‘해지하기’를 고르면 비서가 LEAP 안의 브라우저에서 해지하는 화면까지 찾아가 눌러요. 그러려면 그 화면의 글을 ${company}에 보내야 해요."
    val sends = listOf(
        "보내는 것" to "해지할 구독의 이름, 해지하는 사이트의 화면에 보이는 글과 단추의 이름, 페이지의 주소를 보내요. 화면의 글에는 요금제와 금액, 끝나는 날이 들어 있을 수 있어요.",
        "가리는 것" to "이메일, 전화번호, 카드번호와 끝자리, ‘○○님’ 같은 이름, 주소는 휴대폰에서 먼저 가려요. 사이트가 다르게 적은 것은 못 가릴 수 있어요.",
        "보내지 않는 것" to "비밀번호, 칸에 적은 값, 화면 그림, LEAP에 적은 다른 기록은 보내지 않아요.",
    )
    val login = listOf(
        "로그인은 직접 해요" to "비밀번호는 그 사이트에 바로 넣어요. 로그인하는 동안 비서는 화면을 보지 않아요. 로그인한 흔적은 해지가 끝나거나 브라우저를 닫으면 지워요.",
        "누르기 전에 물어요" to "해지 단추를 누르기 전에 구독 이름과 요금제, 끝나는 날을 보여 드리고 한 번 더 물어요.",
    )
    val risks = listOf(
        "비서가 틀릴 수 있어요" to "생성형 AI라서 화면을 잘못 읽을 수 있어요. 웹페이지에 비서를 속이려는 글이 있을 수도 있어요. 움직이는 것을 지켜보다가 화면을 만지면 바로 멈춰요. 해지는 되돌리기 어려우니 묻는 창의 내용을 꼭 확인해 주세요.",
        "쓰지 않는 곳" to "약관이 자동 조작을 막는 사이트에서는 쓰지 않아요. 그런 곳은 해지 화면을 열어 드리기만 해요.",
    )
    /** 회사와 문의처, 보관 기간은 비서 동의와 같다. */
    val receiver = ConsentTerms(company).receiver.filter { it.first == "받는 곳" || it.first == "보관 기간" } + listOf(
        "보내는 때와 방법" to "비서가 해지하는 동안 화면이 바뀔 때마다 인터넷으로 바로 보내요. LEAP 서버를 거치지 않아요. ‘외부 AI에 보낸 내역’에 몇 번 보냈는지 남겨요.",
        "쓰는 목적" to "고른 구독 하나를 해지하는 데만 써요.",
    )
    val rest = listOf(
        "요금은 본인 키로 나가요" to "한 번 해지하는 데 AI를 여러 번 불러요." + if (company == "OpenAI") " 이 일에는 속이는 글에 덜 넘어가도록 늘 꼼꼼한 모델을 써서 요금이 더 들어요." else surcharge(company),
        "동의하지 않아도 괜찮아요" to "해지 화면을 열어 드리는 것과 다른 기능은 그대로예요. 동의한 뒤에도 내 정보의 ‘실제 AI 연결’에서 ‘해지 화면 동의 거두기’를 누르면 그만 보내요. 비서 동의를 거두거나 연결을 끊어도 함께 지워져요. 이미 보낸 것은 되돌릴 수 없어요.",
    )

    val facts get() = sends + login + risks + receiver + rest
    val text get() = opening + facts.joinToString("") { (title, body) -> "\n$title: $body" }
}

/** 해지 화면을 보내는 데 한 동의. [text]는 그때 보여 준 글이다. */
internal data class BrowserConsent(val company: String, val at: Long, val text: String = BrowserTerms(company).text)

/** 비서 동의와 다른 파일에 둔다. Android 백업에도 LEAP의 백업 파일에도 들어가지 않는다. */
internal class KeptBrowserConsent(context: Context) {
    private val file = LockedFile(context, "browser-consent.v1", "leap.browser.v1")

    /** 동의하지 않았거나 그 뒤로 글이 바뀌었으면 null이다. */
    @Synchronized
    fun read(): BrowserConsent? = file.read()?.let { JSONObject(it.decodeToString(throwOnInvalidSequence = true)) }
        ?.let { BrowserConsent(it.getString("company"), it.getLong("at"), it.getString("text")) }
        ?.takeIf { it.text == BrowserTerms(it.company).text }

    @Synchronized
    fun write(consent: BrowserConsent) {
        file.clear()
        file.write(JSONObject().put("company", consent.company).put("at", consent.at).put("text", consent.text).toString().encodeToByteArray())
    }

    @Synchronized
    fun clear() = file.clear()
}
