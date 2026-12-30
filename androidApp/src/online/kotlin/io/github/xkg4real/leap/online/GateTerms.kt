package io.github.xkg4real.leap.online

import io.github.xkg4real.leap.concept.SAVED_IS_MINE
import io.github.xkg4real.leap.secretary.SecretaryTerms
import io.github.xkg4real.leap.secretary.contacts

/** LEAP 서버를 거쳐 보낼 때의 글. [companies]는 서버가 쓰는 AI 회사 모두다. "OpenAI, Anthropic"처럼 적는다. */
internal class GateTerms(companies: String) : SecretaryTerms() {
    // 연락처가 정해지면 LEAP의 이메일 주소를 여기에 바로 적는다 (docs/agent-server.md).
    private val receivers = listOf("아래 ‘개인정보 처리방침 보기’의 13번(LEAP)") + companies.split(", ").mapNotNull { name -> contacts[name]?.let { "$it($name)" } }
    override val opening = "묻는 말에 계산해서 답하고, 계획을 세우고, 기록 정리와 구독 해지를 도와요. 그러려면 비서가 찾아본 내 기록을 LEAP 서버를 거쳐 ${companies}에 보내야 해요."
    /** 회사 서버를 지나가면 마이데이터 허가가 필요할 수 있어, 금융위의 답을 받을 때까지 보내지 않는다 (docs/company-key.md 6번). */
    override val notices get() = false
    override val change = "알림에서 읽은 것은 보내지 않아요" to "알림에서 읽은 결제와 입출금은 LEAP 서버에도 AI 회사에도 보내지 않아요. 가게마다 쓴 돈을 물으면 앱이 계산해 답 아래에 보여 줘요. 다만 $SAVED_IS_MINE"
    override val along = "정상 앱인지와 하루 횟수를 확인하려고 이 앱에만 쓰는 무작위 번호와 Google Play의 확인 값도 LEAP 서버에 보내요. " +
        "LEAP 서버를 처음 쓴 날은 이 휴대폰에 두었다가 연결할 때 돌려보내요. 처음 온 사람이 몰려도 전부터 쓰던 사람이 쓸 수 있게 나누는 데 써요. 인터넷 주소처럼 연결에 필요한 정보도 함께 가요."
    override val dailyCaution = "물을 수 있는 횟수는 줄지 않아요. 살펴본 글은 그날만 이 휴대폰에 암호화해 둬요."
    override val receiver = listOf(
        "받는 곳" to "LEAP 서버(서울)가 받아 $companies(미국)에 넘겨요. 개인정보 문의처는 ${receivers.joinToString(", ")}이에요.",
        "함께 가는 이용자 번호" to "규정을 어긴 사람을 AI 회사가 가려낼 수 있게, 이 앱의 무작위 번호를 되돌릴 수 없게 바꾼 이용자 번호를 ${companies}에 함께 보내요. 이름과 연락처는 들어 있지 않아요.",
        "보내는 때와 방법" to "비서에게 물을 때마다 인터넷으로 암호화해 보내요. 답 하나를 만드는 동안 여러 번 나눠 보낼 수 있어요.",
        "쓰는 목적" to "질문에 답하고, 계획과 기록 정리를 제안하고, 구독 해지를 돕는 데 써요. LEAP도 AI 회사도 AI를 학습시키는 데 쓰지 않아요.",
        "보관 기간" to "LEAP 서버는 질문과 기록, 답을 저장하지 않아요. 하루 횟수와 비용, 규정에 어긋나 거절된 횟수, 처음 온 지 7일이 안 됐는지, 되돌릴 수 없게 바꾼 설치 번호, 대화의 무작위 번호와 주고받은 횟수, 끝나는 시각은 두었다가 늦어도 다음 날 첫 요청을 처리할 때 지워요. " +
            "처리한 시각과 AI 모델, 걸린 시간, 오류의 종류는 30일 동안 둬요. 규정을 심하게 어겨 막은 이용자 번호와 끝나는 날은 막아 둔 동안만 둬요. ${companies}에는 질문과 기록, 답을 저장하지 않도록 승인받은 방식으로만 보내요.",
    )
    override val rest = listOf(
        "동의하지 않아도 괜찮아요" to "비서만 쓸 수 없어요. 문장을 하나씩 확인하고 보내는 방식과 다른 기능은 그대로예요. 동의한 뒤에도 내 정보의 ‘비서’에서 ‘비서 동의 거두기’를 누르면 그만 보내요. 이미 보낸 것은 되돌릴 수 없어요.",
        "하루에 물을 수 있는 횟수가 있어요" to "요금은 내지 않아요. 남은 횟수는 대화 화면에 보여요. 다 쓰면 앱이 대신 답하고, 한국 시각으로 자정이 지나면 다시 물을 수 있어요.",
        "규정에 어긋나는 질문이 되풀이되면 멈춰요" to "AI 회사의 규정에 어긋나는 질문이 되풀이되면 그날은 비서를 쓸 수 없어요. 심하면 30일까지 막을 수 있어요. 앱의 다른 기능은 그대로 쓸 수 있어요.",
        made,
    )
}
