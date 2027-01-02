package io.github.xkg4real.leap.online

import io.github.xkg4real.leap.concept.SAVED_IS_MINE
import io.github.xkg4real.leap.secretary.SecretaryTerms
import io.github.xkg4real.leap.secretary.contacts

/** 문장 하나를 보낼 때와 비서를 쓸 때 모두 정상 앱을 확인한다. */
internal const val CHECK_RETENTION = "정상 앱 확인용으로 바꾼 설치 번호와 횟수는 서버 메모리에서 최근 24시간만 세고, 기한이 지난 값은 다음 세션 요청 때 지워요."

/** LEAP 서버를 거쳐 보낼 때의 글. [companies]는 서버가 쓰는 AI 회사 모두다. "OpenAI, Anthropic"처럼 적는다. */
internal class GateTerms(companies: String) : SecretaryTerms() {
    // 연락처가 정해지면 LEAP의 이메일 주소를 여기에 바로 적는다 (docs/agent-server.md).
    private val receivers = listOf("아래 ‘개인정보 처리방침 보기’의 13번(LEAP)") + companies.split(", ").mapNotNull { name -> contacts[name]?.let { "$it($name)" } }
    override val opening = "간단한 질문은 기기에서 답해요.\n복합 분석과 예산 초안은 LEAP 서버를 거쳐\n${companies}에 자동으로 보내요."
    /** 회사 서버를 지나가면 마이데이터 허가가 필요할 수 있어, 금융위의 답을 받을 때까지 보내지 않는다 (docs/company-key.md 6번). */
    override val notices get() = false
    override val change = "알림에서 읽은 것은 보내지 않아요" to "알림에서 읽은 결제와 입출금은 합계도 보내지 않아요. 가게별 합계는 앱이 계산해 보여 줘요. 다만 $SAVED_IS_MINE"
    override val along = "정상 앱 확인과 횟수 제한을 위해 이 앱의 무작위 설치 번호, Google Play 확인 값과 인터넷 주소를 LEAP 서버에 보내요. " +
        "신규 이용자를 구분하려고 서버를 처음 쓴 날을 휴대폰에 두고 연결할 때 돌려보내요."
    override val dailyCaution = "질문 횟수는 줄지 않아요. 살펴본 글은 휴대폰에 암호화해 두고 다음 날 앱을 열면 지워요."
    override val receiver = listOf(
        "받는 곳" to "LEAP 서버(서울)가 받아 $companies(미국)에 넘겨요. 개인정보 문의처는 ${receivers.joinToString(", ")}이에요.",
        "함께 가는 이용자 번호" to "규정 위반을 가려내도록 설치 번호를 되돌릴 수 없게 바꾼 이용자 번호를 ${companies}에 보내요. 이름과 연락처는 없어요.",
        "보내는 때와 방법" to "복합 업무나 이어서 묻는 말, 직접 맡긴 질문은 매번 다시 묻지 않고 암호화해 보내요. 한 번의 답에 여러 요청이 필요할 수 있어요. 기록 변경은 검토 후에만 적용해요.",
        "쓰는 목적" to "질문에 답하고 계획, 기록 정리와 구독 해지를 도와요. LEAP도 AI 회사도 학습에 쓰지 않아요.",
        "보관 기간" to "LEAP 서버는 질문과 기록, 답을 저장하지 않아요. ${companies}에는 질문과 기록, 답을 저장하지 않도록 승인받은 방식으로만 보내요. " +
            "되돌릴 수 없게 바꾼 설치 번호, 하루 횟수와 비용, 규정에 어긋나 거절된 횟수, 처음 온 지 7일이 안 됐는지는 다음 날 첫 요청 때 지워요. $CHECK_RETENTION " +
            "대화의 무작위 번호, 주고받은 횟수와 만료 시각은 만료 뒤 첫 요청 때 지워요. " +
            "처리 시각, AI 모델, 걸린 시간, 오류의 종류는 30일 동안 둬요. 막은 이용자 번호와 끝나는 날은 차단 기간에만 둬요.",
    )
    override val rest = listOf(
        "동의하지 않아도 괜찮아요" to "비서 외의 기능은 그대로 쓸 수 있어요. 내 정보의 ‘비서’에서 ‘비서 동의 거두기’를 누르면 전송이 멈춰요. 이미 보낸 것은 되돌릴 수 없어요.",
        "하루 질문 횟수" to "무료로 쓸 수 있는 횟수는 대화 화면에 보여요. 다 쓰면 앱이 대신 답하고 한국 시각 자정에 다시 채워져요.",
        "이용 제한" to "AI 회사의 규정에 어긋나는 질문을 되풀이하면 그날은 비서를 쓸 수 없고, 심하면 30일까지 막힐 수 있어요.",
        made,
    )
}
