package io.github.xkg4real.leap.cancel

internal const val GOOGLE_PLAY = "googleplay"

private val signInWithOthers = setOf("accounts.google.com", "appleid.apple.com", "login.live.com", "login.microsoftonline.com")

/**
 * 해지 버튼까지 누를 수 있는 구독과 그 순서. 고른 까닭은 docs/cancel-survey.md, 근거로 쓴 공식 도움말은 순서마다 적었다.
 * 도움말에 이름이 없는 단추는 짐작해 넣지 않는다. 그 자리는 [CancelStep.yours]로 사용자에게 맡기거나 거기서 끝낸다.
 * 실제 화면을 아직 보지 못해 모두 시험 중이다.
 */
val cancelScripts: List<CancelScript> = listOf(
    // https://support.google.com/googleplay/answer/7018481?hl=ko&co=GENIE.Platform%3DAndroid
    // 휴대폰 도움말은 ‘정기 결제 취소’ 다음을 "안내를 따릅니다"라고만 적었다. ‘계속’은 컴퓨터 도움말의 이름이고,
    // 마지막 단추는 첫 단추와 이름이 같을 때만 누른다. 취소한 정기 결제에는 ‘정기 결제 재신청’이 나온다고 적혀 있어 이것을 완료로 본다.
    CancelScript(
        GOOGLE_PLAY, "Google Play 정기 결제", app = "com.android.vending", url = "https://play.google.com/store/account/subscriptions",
        steps = listOf(
            CancelStep(),
            CancelStep(listOf("정기 결제 취소", "구독 취소", "Cancel subscription")),
            CancelStep(listOf("계속", "Continue"), yours = "그만두는 이유는 직접 골라 주세요."),
            CancelStep(listOf("정기 결제 취소", "구독 취소", "Cancel subscription")),
        ),
        done = listOf("정기 결제 재신청", "Resubscribe"),
    ),
    // https://support.google.com/googleone/answer/9056360?hl=ko&co=GENIE.Platform%3DAndroid
    // 확인 메시지가 나온다고만 적혀 있고 글은 없다.
    googleOne("googleone", "Google One", listOf("Google One", "구글 원", "구글원")),
    googleOne("googleaipro", "Google AI Pro", listOf("Google AI Pro", "구글 AI 프로")),
    // https://docs.github.com/en/copilot/how-tos/manage-your-account/view-and-change-your-copilot-plan
    // 메뉴의 이름은 지금 것과 이전 것이 함께 적혀 있다. 해지한 뒤에 나오는 글은 없다.
    CancelScript(
        "githubcopilot", "GitHub Copilot", host = "github.com", url = "https://github.com/settings/billing",
        steps = listOf(
            CancelStep(listOf("Licensing", "Plans and usage")),
            CancelStep(listOf("Manage subscription")),
            CancelStep(listOf("Cancel subscription")),
            CancelStep(listOf("Cancel Copilot Pro", "Cancel Copilot Pro+", "Cancel Copilot Max")),
        ),
        names = listOf("GitHub Copilot", "깃허브 코파일럿"),
    ),
    // https://support.microsoft.com/ko-kr/accounts-billing/subscriptions/cancel-a-microsoft-365-subscription
    // ‘업그레이드 또는 취소’로 보이는 구독은 누르지 않고 멈춘다. ‘되풀이 청구 켜기’가 보이면 이미 해지된 것이라고 적혀 있다.
    CancelScript(
        "microsoft365", "Microsoft 365", host = "account.microsoft.com", url = "https://account.microsoft.com/services/microsoft365",
        steps = listOf(
            CancelStep(listOf("관리", "Manage")),
            CancelStep(listOf("구독 취소", "취소", "Cancel subscription", "Cancel")),
            CancelStep(listOf("구독을 원하지 않음", "I don't want my subscription")),
        ),
        done = listOf("되풀이 청구 켜기", "반복 청구 켜기", "Turn on recurring billing"),
        signIn = setOf("login.live.com", "login.microsoftonline.com"),
        names = listOf("Microsoft 365"),
    ),
    // https://help.openai.com/en/articles/7232927-canceling-your-chatgpt-subscription
    // 계정 메뉴를 여는 단추에는 이름이 없다. ‘Cancel’ 다음의 확인 창과 해지한 뒤의 글도 적혀 있지 않다.
    CancelScript(
        "chatgpt", "ChatGPT", host = "chatgpt.com", url = "https://chatgpt.com/",
        steps = listOf(
            CancelStep(listOf("설정", "Settings"), yours = "로그인한 다음 계정 메뉴를 열어 주세요."),
            CancelStep(listOf("취소", "Cancel"), yours = "‘결제’를 직접 눌러 주세요. 영어 화면에서는 ‘Billing’이에요."),
        ),
        signIn = signInWithOthers + "auth.openai.com",
        names = listOf("ChatGPT", "챗GPT"),
        note = "ChatGPT 웹에서 직접 결제한 구독만 해지할 수 있어요.",
    ),
    // https://help.laftel.net/hc/ko/articles/6011133529231
    // 해지한 뒤에 나오는 글은 적혀 있지 않다.
    CancelScript(
        "laftel", "라프텔", app = "laftel.net.laftel",
        steps = listOf(
            CancelStep(listOf("MY")),
            CancelStep(listOf("라프텔 멤버십")),
            CancelStep(listOf("멤버십 해지하기", "멤버십 해지하기 >"), yours = "‘결제 예정’을 직접 눌러 주세요."),
            CancelStep(listOf("멤버십 해지하기")),
        ),
        names = listOf("라프텔", "Laftel"),
    ),
)

private fun googleOne(id: String, title: String, names: List<String>) = CancelScript(
    id, title, app = "com.google.android.apps.subscriptions.red",
    steps = listOf(
        CancelStep(listOf("메뉴", "Menu")),
        CancelStep(listOf("설정", "Settings")),
        CancelStep(listOf("멤버십 취소", "Cancel membership")),
        CancelStep(listOf("멤버십 취소", "Cancel membership")),
    ),
    names = names,
    note = "Google One으로 묶인 다른 구독도 함께 끝날 수 있어요.",
)
