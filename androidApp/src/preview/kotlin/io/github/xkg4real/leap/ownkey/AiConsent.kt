package io.github.xkg4real.leap.ownkey

import android.content.Context
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.SecretaryTerms
import io.github.xkg4real.leap.secretary.contact

/** 두 회사가 API 안내에서 밝힌 기간이다. */
private fun keeping(company: String) = if (company == "OpenAI") "OpenAI는 잘못 쓰이는지 확인하려고 남긴 기록을 30일까지 보관해요."
    else "Anthropic은 보통 30일 안에 지워요. 규정을 어긴 것으로 표시되면 2년까지 보관할 수 있어요."

/** 본인 키로 회사에 바로 보낼 때의 글. */
internal class ConsentTerms(company: String) : SecretaryTerms() {
    override val opening = "LEAP AI가 내 기록을 직접 찾아보고 계산해서 답해요. 그러려면 찾아본 기록을 ${company}에 보내야 해요."
    override val along = "본인 API 키와 인터넷 주소처럼 연결에 필요한 정보도 함께 가요."
    override val daily = DAILY to "누르지 않아도 하루 한 번, 앱을 처음 열 때 기록을 보내고 요금이 나가요. 키가 있어야 하므로 이 휴대폰에 암호화해 보관하는 것도 함께 켜요. 보관을 끄면 이것도 꺼져요."
    override val receiver = listOf(
        "받는 곳" to "$company, 미국 회사예요. 개인정보 문의처는 ${contact(company)}이에요.",
        "보내는 때와 방법" to "비서에게 물을 때마다 인터넷으로 바로 보내요. LEAP 서버를 거치지 않아요.",
        "쓰는 목적" to "질문에 답하고 기록 정리를 제안하는 데 써요.",
        "보관 기간" to keeping(company),
    )
    override val rest = listOf(
        "동의하지 않아도 괜찮아요" to "비서만 쓸 수 없어요. 문장을 하나씩 확인하고 보내는 방식과 다른 기능은 그대로예요. 동의한 뒤에도 내 정보의 ‘실제 AI 연결’에서 ‘비서 동의 거두기’를 누르면 그만 보내요. 이미 보낸 것은 되돌릴 수 없어요.",
        "요금은 본인 키로 나가요" to "비서는 한 번 물을 때 AI를 여러 번 부를 수 있어요. 쓴 요금은 연결 화면에서 볼 수 있어요.",
        "AI가 답을 만들어요" to "생성형 AI라서 틀릴 수 있어요. 기록은 직접 확인을 눌러야 바뀌어요.",
    )
}

/** 그 회사에 지금 보여 주는 글로 하는 동의. */
internal fun AiConsent(company: String, daily: Boolean = false) = AiConsent(company, ConsentTerms(company).text, daily = daily)

internal fun KeptConsent(context: Context) = KeptConsent(context) { ConsentTerms(it).text }
