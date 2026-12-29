package io.github.xkg4real.leap.browse

/**
 * 약관과 도움말을 사람이 읽고 비서의 조작을 막지 않는 것을 확인한 곳. 근거는 docs/cancel-survey.md에 있고 2026-12-29에 확인했다.
 * 회사 키 서버도 이 순서를 ml/agent.json으로 받아 쓴다.
 */
val checkedSites: Map<String, CancelSite> = mapOf(
    "microsoft365" to CancelSite("account.microsoft.com", "https://account.microsoft.com/services/microsoft365",
        "구독의 ‘관리’를 누르고 ‘구독 취소’를 고른다. 구독에 따라 ‘업그레이드 또는 취소’로 보인다. 페이지 아래의 ‘구독을 원하지 않음’을 누른다. ‘되풀이 청구 켜기’가 보이면 이미 해지된 것이다."),
    "chatgpt" to CancelSite("chatgpt.com", "https://chatgpt.com/",
        "계정 메뉴에서 설정(Settings)을 열고 결제(Billing) 또는 구독(Subscription)의 관리를 누른다. ‘Cancel plan’ 아래의 ‘Cancel’을 고른다."),
    "copilot" to CancelSite("github.com", "https://github.com/settings/billing",
        "Billing & licensing의 Licensing을 연다. GitHub Copilot 구역의 ‘Manage subscription’ 목록에서 ‘Cancel subscription’을 고르고 ‘Cancel Copilot Pro’를 누른다. 요금제에 따라 Pro+나 Max로 보인다."),
    "laftel" to CancelSite("laftel.net", "https://laftel.net/",
        "오른쪽 위 메뉴에서 ‘라프텔 멤버십’을 열고 ‘내 멤버십 관리’, ‘멤버십 해지’, ‘멤버십 해지하기’를 차례로 누른다."),
)
