package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.payeeMark

/** 사용하는 기기가 아니라 실제 결제처를 기준으로 고른다. */
enum class BillingChannel(val label: String) {
    WEB("서비스 직접 결제"),
    APPLE("Apple App Store"),
    GOOGLE_PLAY("Google Play"),
    PARTNER("통신사·제휴사"),
    UNKNOWN("잘 모르겠어요"),
}

data class CancelRoute(
    val channel: BillingChannel,
    val steps: List<String>,
    val url: String?,
    val linkLabel: String,
)

/** id와 결제처 이름은 저장한 기록을 다시 여는 데 쓰므로 표시 문구와 분리한다. */
data class SubscriptionService(
    val id: String,
    val name: String,
    val routes: List<CancelRoute>,
    val aliases: List<String>,
) {
    /** 이름 앞에 보여 줄 그림. */
    val mark get() = payeeMark(name)
}

private fun googlePlay(item: String) = CancelRoute(
    channel = BillingChannel.GOOGLE_PLAY,
    steps = listOf(
        "결제한 Google 계정의 정기 결제 목록에서 $item 항목을 선택하세요.",
        "‘정기 결제 취소’를 누르고 마지막 단계까지 확인하세요. 앱을 지워도 구독은 유지돼요.",
    ),
    url = "https://play.google.com/store/account/subscriptions",
    linkLabel = "Google Play 정기 결제 열기",
)

private fun apple(item: String) = CancelRoute(
    channel = BillingChannel.APPLE,
    steps = listOf(
        "영수증에 표시된 Apple 계정으로 구독 목록을 여세요.",
        "$item 항목에서 ‘구독 취소’를 누르고 확인하세요. 만료일이 보이면 이미 취소됐는지 확인하세요.",
        "웹에서 열리지 않으면 iPhone 설정에서 내 이름 → 구독으로 이동하세요.",
    ),
    url = "https://account.apple.com/account/manage/section/subscriptions",
    linkLabel = "Apple 구독 관리 열기",
)

/** 해지 화면이 아니라 공식 안내를 여는 단추의 말. 해지 카드가 둘을 가려 적는다. */
internal const val GUIDE_LABEL = "해지 안내 보기"

/** 통신 요금이나 다른 멤버십에 붙은 구독은 서비스가 아니라 파는 곳에서 해지한다. */
internal fun carrierSteps(item: String) = listOf(
    "가입한 통신사나 제휴사의 앱을 여세요. SK텔레콤은 T 우주의 나의 구독, KT는 마이케이티의 부가서비스, LG U+는 유독의 MY구독에 있어요.",
    "$item 항목의 해지를 신청하고 함께 끝나는 혜택이 있는지 확인하세요.",
)

/** 서비스를 몰라도 스토어 결제라면 같은 순서로 해지한다. */
fun storeRoute(channel: BillingChannel, item: String): CancelRoute = when (channel) {
    BillingChannel.GOOGLE_PLAY -> googlePlay(item)
    BillingChannel.APPLE -> apple(item)
    else -> throw IllegalArgumentException("스토어 결제만 안내해요")
}

private fun identifyBiller(hint: String, helpUrl: String) = CancelRoute(
    channel = BillingChannel.UNKNOWN,
    steps = listOf(
        "결제 영수증이나 가입 확인 메일에서 청구한 곳을 찾으세요.",
        hint,
        "확인한 결제처를 다시 선택해 주세요.",
    ),
    url = helpUrl,
    linkLabel = "공식 $GUIDE_LABEL",
)

private const val STORE_HINT = "Apple 또는 Google Play가 보이면 해당 스토어를, 서비스가 직접 청구하면 직접 결제를 고르세요."
private const val YOUTUBE_HELP = "https://support.google.com/youtube/answer/6308278?hl=ko"

/** 직접 결제한 구독을 해지하는 화면. [help]는 공식 도움말이다. */
private class Direct(val steps: List<String>, val help: String, val url: String = help, val label: String? = null)

// No unverified service links. Store instructions apply only if the receipt names that store.
/** [carried]면 통신사나 제휴사도 판다. 결제처를 확인한 곳만 켠다. */
private fun standardService(id: String, name: String, vararg aliases: String, direct: Direct? = null, carried: Boolean = false) = SubscriptionService(
    id, name,
    listOfNotNull(
        CancelRoute(BillingChannel.WEB, direct?.steps ?: listOf(
            "영수증에서 $name 직접 결제가 맞는지 확인하세요.",
            "결제한 계정의 구독·멤버십 관리에서 갱신 중단을 신청하고 종료일을 확인하세요. 메뉴가 없으면 결제처에 문의하세요.",
        ), direct?.url, if (direct == null) "직접 결제 안내" else direct.label ?: "$name $GUIDE_LABEL"),
        googlePlay(name), apple(name),
        CancelRoute(BillingChannel.PARTNER, carrierSteps(name), null, "제휴 결제 안내").takeIf { carried },
        CancelRoute(BillingChannel.UNKNOWN, listOf(
            "영수증이나 가입 메일에서 실제 청구한 곳을 확인하세요.",
            "스토어 결제는 해당 구독 목록에서, 제휴 상품은 통신사나 제휴사에서 확인하세요.",
        ), direct?.help, if (direct == null) "결제처 확인 안내" else "공식 $GUIDE_LABEL"),
    ),
    (listOf(name) + aliases).map { it.uppercase() }.distinct(),
)

/** 공식 출처와 지원 범위는 docs/cancellation-sources.md에 기록한다. 링크에는 사용자 정보를 붙이지 않는다. */
val subscriptionServices = listOf(
    SubscriptionService(
        id = "chatgpt",
        aliases = listOf("CHATGPT", "CHAT GPT", "챗GPT", "챗 GPT", "챗지피티"),
        name = "ChatGPT",
        routes = listOf(
            CancelRoute(
                channel = BillingChannel.WEB,
                steps = listOf(
                    "구독한 개인 계정으로 ChatGPT 웹에서 설정 → 결제를 여세요.",
                    "‘플랜 취소’에서 ‘취소’를 누르고 갱신이 중단됐는지 확인하세요.",
                ),
                url = "https://chatgpt.com/",
                linkLabel = "ChatGPT 웹 열기",
            ),
            googlePlay("ChatGPT"),
            apple("ChatGPT"),
            identifyBiller(STORE_HINT, "https://help.openai.com/ko-kr/articles/7232927"),
        ),
    ),
    SubscriptionService(
        id = "claude",
        aliases = listOf("CLAUDE", "클로드"),
        name = "Claude",
        routes = listOf(
            CancelRoute(
                channel = BillingChannel.WEB,
                steps = listOf(
                    "Claude 웹이나 데스크톱 앱에서 설정 → 청구를 여세요.",
                    "개인 요금제의 ‘취소’를 누르고 확인하세요. 다음 청구일 최소 24시간 전에 진행하세요.",
                ),
                url = "https://claude.ai/settings/billing",
                linkLabel = "Claude 청구 설정 열기",
            ),
            googlePlay("Claude"),
            apple("Claude"),
            identifyBiller(STORE_HINT, "https://support.claude.com/ko/articles/8325617"),
        ),
    ),
    SubscriptionService(
        id = "youtube",
        aliases = listOf("YOUTUBE", "유튜브", "유튜브프리미엄", "YOUTUBEPREMIUM"),
        name = "YouTube Premium",
        routes = listOf(
            CancelRoute(
                channel = BillingChannel.WEB,
                steps = listOf(
                    "YouTube의 유료 멤버십에서 Premium → 멤버십 관리 → 비활성화를 선택하세요.",
                    "‘취소하려면 계속’을 누르고 사유를 고른 뒤 ‘예, 취소합니다’까지 진행하세요.",
                ),
                url = "https://www.youtube.com/paid_memberships?noapp=1",
                linkLabel = "YouTube 유료 멤버십 열기",
            ),
            googlePlay("YouTube Premium"),
            apple("YouTube Premium"),
            CancelRoute(
                channel = BillingChannel.PARTNER,
                steps = listOf(
                    "멤버십을 제공한 통신사나 제휴사의 요금제와 부가 서비스를 확인하세요.",
                    "해당 업체에 해지를 요청하고 다른 결합 혜택도 함께 종료되는지 확인하세요.",
                ),
                url = YOUTUBE_HELP,
                linkLabel = "YouTube $GUIDE_LABEL",
            ),
            identifyBiller("통신 요금이나 다른 멤버십에 포함되어 있다면 통신사·제휴사를 고르세요.", YOUTUBE_HELP),
        ),
    ),
    SubscriptionService(
        id = "netflix",
        aliases = listOf("NETFLIX", "넷플릭스", "넷플릭스서비시스코리아"),
        name = "넷플릭스",
        routes = listOf(
            CancelRoute(
                channel = BillingChannel.WEB,
                steps = listOf(
                    "넷플릭스 멤버십 관리에서 ‘해지’를 선택하세요.",
                    "‘해지 완료’를 누르고 해지 안내 메일을 확인하세요. 일시정지하면 결제가 재개될 수 있어요.",
                ),
                url = "https://www.netflix.com/cancelplan",
                linkLabel = "넷플릭스 멤버십 관리 열기",
            ),
            apple("Netflix"),
            CancelRoute(
                channel = BillingChannel.PARTNER,
                steps = listOf(
                    "넷플릭스 계정의 멤버십 섹션에서 결제 파트너를 확인하세요.",
                    "표시된 링크를 따라가거나 해당 업체에 직접 해지를 요청하세요.",
                ),
                url = "https://www.netflix.com/account",
                linkLabel = "넷플릭스 계정 열기",
            ),
            identifyBiller(
                "넷플릭스 계정의 멤버십 섹션에서 결제처를 확인하세요. Apple에서 청구하는 기존 구독만 Apple에서 취소할 수 있어요.",
                "https://help.netflix.com/ko/node/407",
            ),
        ),
    ),
    SubscriptionService(
        id = "spotify",
        aliases = listOf("SPOTIFY", "스포티파이", "스포티파이프리미엄"),
        name = "Spotify Premium",
        routes = listOf(
            CancelRoute(
                channel = BillingChannel.WEB,
                steps = listOf(
                    "Spotify 계정에서 요금제 관리하기 → 요금제 변경을 선택하세요.",
                    "‘Spotify 구독 해지’까지 내려가 ‘Premium 해지’를 누르세요. 공유 요금제는 관리자만 해지할 수 있어요.",
                ),
                url = "https://www.spotify.com/account/",
                linkLabel = "Spotify 계정 열기",
            ),
            googlePlay("Spotify"),
            CancelRoute(
                channel = BillingChannel.PARTNER,
                steps = listOf(
                    "Spotify 계정에서 요금제 관리하기 → 결제를 확인하세요.",
                    "표시된 파트너의 문의 링크를 열어 해지를 요청하세요.",
                ),
                url = "https://www.spotify.com/account/subscription/manage/",
                linkLabel = "Spotify 요금제 관리 열기",
            ),
            identifyBiller(
                "요금제 관리하기 → 결제에서 청구 업체를 찾으세요. 무료 계정으로 보이면 다른 계정의 구독도 확인하세요.",
                "https://support.spotify.com/kr-ko/article/cancel-premium/",
            ),
        ),
    ),
    standardService("tving", "티빙", "TVING", carried = true, direct = Direct(listOf(
        "티빙 웹이나 앱의 이용권 관리에서 정기결제를 해지하세요. 다음 결제 24시간 전까지 끝내야 해요.",
        "결제한 기간을 남기고 바로 끝내려면 고객센터의 1:1 문의에서 ‘환불/해지 신청’을 고르세요.",
    ), "https://www.tving.com/help/early-termination")),
    standardService("wavve", "웨이브", "WAVVE", "콘텐츠웨이브", carried = true, direct = Direct(listOf(
        "웨이브 앱의 MY에서 프로필을 누르고 ‘나의 이용권’을 여세요. 컴퓨터는 MY의 이용권 내역에 있어요.",
        "‘자동결제 해지’를 누르고 끝까지 진행하세요. 결제 당일에는 해지할 수 없어요.",
    ), "https://wavve.com/customer/notice_view?filterType=all&noticeId=3422&pageNum=1&searchWord=")),
    standardService("watcha", "왓챠", "WATCHA", direct = Direct(listOf(
        "왓챠 앱의 맨 왼쪽 기본 프로필에서 ‘구독 정보’를 여세요. 다른 프로필에서는 해지할 수 없어요.",
        "‘해지하기’를 누르고 안내를 읽은 뒤 ‘해지할게요’를 누르세요.",
    ), "https://help.watcha.com/hc/ko/articles/31326576396825")),
    standardService("disney", "디즈니+", "디즈니플러스", "디즈니 플러스", "DISNEY+", "DISNEY PLUS", "DISNEYPLUS", carried = true, direct = Direct(listOf(
        "디즈니+ 계정으로 로그인하고 ‘멤버십 취소’를 누르세요.",
        "확인 화면까지 마치고 종료일을 확인하세요. 바로 끝내고 남은 기간을 환불받으려면 고객센터에 문의하세요.",
    ), "https://help.disneyplus.com/ko/article/disneyplus-ko-kr-cancel", "https://www.disneyplus.com/account/cancel-subscription", "디즈니+ 해지 화면 열기")),
    standardService("laftel", "라프텔", "LAFTEL", carried = true, direct = Direct(listOf(
        "라프텔 앱의 MY에서 ‘라프텔 멤버십’을 열고 ‘결제 예정’을 누르세요. 웹은 메뉴의 ‘내 멤버십 관리’에 있어요.",
        "‘멤버십 해지하기’를 끝까지 누르세요.",
    ), "https://help.laftel.net/hc/ko/articles/6011133529231")),
    standardService("wow", "쿠팡 와우", "쿠팡와우", "쿠팡 와우멤버십", "쿠팡와우멤버십", "쿠팡와우월회비", "쿠팡 와우 월회비", "와우 멤버십", "와우멤버십", "COUPANG WOW", direct = Direct(listOf(
        "쿠팡 앱의 마이쿠팡에서 ‘와우 멤버십’을 여세요.",
        "‘해지하기’를 누르고 끝까지 진행하세요. 쿠팡플레이 패스가 있으면 패스부터 해지해야 해요.",
    ), "https://news.coupang.com/archives/64216/")),
    standardService("naverplus", "네이버플러스 멤버십", "네이버플러스멤버십", "네이버 플러스 멤버십", "NAVER PLUS MEMBERSHIP"),
    standardService("melon", "멜론", "MELON", direct = Direct(listOf(
        "멜론 앱의 내정보에서 ‘이용권/쿠폰/캐시’를 열고 ‘변경/해지’로 가세요.",
        "결제 방법에서 ‘해지’를 누르세요. 바로 끝나고 환불 계좌를 묻는 ‘중도해지’와 달라요.",
    ), "https://faqs2.melon.com/web/faq/content.htm?faqId=QUES20140619000020")),
    standardService("millie", "밀리의 서재", "밀리의서재", carried = true, direct = Direct(listOf(
        "밀리의 서재 앱의 관리에서 ‘나의 정기구독’을 여세요.",
        "‘나의 정기구독 관리’에서 해지하세요. 첫 달 무료 기간에 해지하면 바로 볼 수 없어요.",
    ), "https://www.millie.co.kr/v3/customer/faq/871?type=category")),
    standardService("googleone", "Google One", "GOOGLEONE", "구글 원", "구글원", direct = Direct(listOf(
        "Google One의 메뉴에서 설정을 열고 ‘멤버십 취소’를 누르세요.",
        "확인 화면에서 ‘멤버십 취소’를 한 번 더 누르세요. 함께 끝나는 구독이 있는지 먼저 확인하세요.",
    ), "https://support.google.com/googleone/answer/9056360?hl=ko", "https://one.google.com/", "Google One 열기")),
    standardService("icloud", "iCloud+", "ICLOUD PLUS", "아이클라우드+", "아이클라우드 플러스", direct = Direct(listOf(
        "iPhone이나 iPad, Mac이 있으면 그 기기의 iCloud 설정에서 해지하세요.",
        "Apple 기기가 없으면 공식 안내에 있는 신고 페이지에서 가장 최근의 iCloud+ 청구를 골라 환불을 요청하세요. 처리에 하루나 이틀 걸릴 수 있어요.",
    ), "https://support.apple.com/en-us/121290")),
    standardService("applemusic", "Apple Music", "애플 뮤직", "애플뮤직", "APPLEMUSIC", direct = Direct(listOf(
        "Apple Music 웹에 로그인하고 계정 아이콘에서 설정을 여세요.",
        "구독의 ‘관리’를 누르고 ‘구독 취소’를 누르세요.",
    ), "https://support.apple.com/en-us/118399", "https://music.apple.com/", "Apple Music 웹 열기")),
    standardService("microsoft365", "Microsoft 365", "MICROSOFT365", "마이크로소프트 365", "MS 365", direct = Direct(listOf(
        "구매할 때 쓴 Microsoft 계정으로 로그인하고 ‘구독 취소’를 고르세요. ‘업그레이드 또는 취소’로 보일 수도 있어요.",
        "페이지 아래의 ‘구독을 원하지 않음’을 누르고 끝까지 진행하세요. ‘되풀이 청구 켜기’가 보이면 이미 해지된 거예요.",
    ), "https://support.microsoft.com/ko-kr/accounts-billing/subscriptions/cancel-a-microsoft-365-subscription",
        "https://account.microsoft.com/services/microsoft365", "Microsoft 365 구독 관리 열기")),
)

/** 첫 화면에서 먼저 권할 몇 곳. 나머지는 ‘해지 방법 찾기’에 있다. */
val quickServices = subscriptionServices.take(5)
