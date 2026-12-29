package io.github.xkg4real.leap.online

import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.SecretaryTerms
import io.github.xkg4real.leap.secretary.contacts

/** LEAP 서버를 거쳐 보낼 때의 글. [companies]는 서버가 쓰는 AI 회사 모두다. "OpenAI, Anthropic"처럼 적는다. */
internal class GateTerms(companies: String) : SecretaryTerms() {
    private val receivers = listOf("처리방침 13번(LEAP)") + companies.split(", ").mapNotNull { name -> contacts[name]?.let { "$it($name)" } }
    override val opening = "LEAP AI가 내 기록을 직접 찾아보고 계산해서 답해요. 그러려면 찾아본 기록을 LEAP 서버를 거쳐 ${companies}에 보내야 해요."
    override val along = "정상 앱인지와 하루 횟수를 확인하려고 이 앱에만 쓰는 무작위 번호와 Google Play의 확인 값도 LEAP 서버에 보내요. 인터넷 주소처럼 연결에 필요한 정보도 함께 가요."
    override val daily = DAILY to "누르지 않아도 하루 한 번, 앱을 처음 열 때 기록을 보내요. 물을 수 있는 횟수는 줄지 않아요. 살펴본 글은 그날만 이 휴대폰에 암호화해 둬요."
    override val receiver = listOf(
        "받는 곳" to "LEAP 서버(서울)가 받아 $companies(미국)에 넘겨요. 개인정보 문의처는 ${receivers.joinToString(", ")}이에요.",
        "보내는 때와 방법" to "비서에게 물을 때마다 인터넷으로 암호화해 보내요. 답 하나를 만드는 동안 여러 번 나눠 보낼 수 있어요.",
        "쓰는 목적" to "질문에 답하고 기록 정리를 제안하는 데 써요. LEAP도 AI 회사도 AI를 학습시키는 데 쓰지 않아요.",
        "보관 기간" to "LEAP 서버는 질문과 기록, 답을 저장하지 않아요. 횟수와 비용을 세는 숫자만 두었다가 다음 날 지워요. ${companies}에는 저장하지 않도록 승인받은 방식으로만 보내요.",
    )
    override val rest = listOf(
        "동의하지 않아도 괜찮아요" to "비서만 쓸 수 없어요. 문장을 하나씩 확인하고 보내는 방식과 다른 기능은 그대로예요. 동의한 뒤에도 내 정보의 ‘비서’에서 ‘비서 동의 거두기’를 누르면 그만 보내요. 이미 보낸 것은 되돌릴 수 없어요.",
        "하루에 물을 수 있는 횟수가 있어요" to "요금은 내지 않아요. 남은 횟수는 대화 화면에 보여요. 다 쓰면 앱이 대신 답하고, 한국 시각으로 자정이 지나면 다시 물을 수 있어요.",
        made,
    )
}
