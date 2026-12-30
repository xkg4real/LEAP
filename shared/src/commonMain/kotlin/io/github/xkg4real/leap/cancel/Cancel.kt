package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.followup.BillingChannel

/**
 * "넷플릭스를 해지할까요?"라고 묻는 카드. 사용자가 단추로 고르기 전에는 아무 화면도 열지 않는다.
 * 비서도 이 카드를 띄울 수 있지만 고르는 것은 언제나 사용자다.
 */
data class CancelOffer(
    val name: String,
    /** 카탈로그의 서비스. 앱이 모르는 구독이면 null이다. */
    val serviceId: String?,
    /** 등록한 정기지출. 등록하지 않은 구독이면 null이다. */
    val chargeId: String?,
    /** 결제한 곳. null이면 해지할 화면이 달라지므로 먼저 고르게 한다. */
    val channel: BillingChannel?,
    /** 카드에 보일 앱의 값. 금액, 다음 결제일, 1년에 줄어드는 금액. */
    val rows: List<Pair<String, String>>,
    /** 다음 결제 예정일. 해지 기록의 확인일이 된다. */
    val due: Long?,
    /** 결제한 사이트의 이름. 앱이 해지 화면을 모르는 구독일 때 사용자가 카드에 적는다. */
    val site: String? = null,
)

/** 사용자가 ‘해지하기’를 고르면 할 일. 주소와 받는 곳은 앱에 든 고정 자료나 사용자가 카드에 적은 사이트뿐이다. */
sealed interface CancelWay {
    val steps: List<String>

    /** 공식 해지 화면이나 구독 관리 화면을 연다. */
    data class Open(val url: String, val label: String, override val steps: List<String>) : CancelWay
    /** 메일로만 받는 곳. 메일 앱에 써 두고 보내기는 사용자가 누른다. */
    data class Mail(val to: String, val subject: String, val body: String, override val steps: List<String>) : CancelWay
    /** 여는 화면을 모르는 곳. 순서와 복사할 요청 문구를 준다. */
    data class Guide(val request: String, override val steps: List<String>) : CancelWay
}
