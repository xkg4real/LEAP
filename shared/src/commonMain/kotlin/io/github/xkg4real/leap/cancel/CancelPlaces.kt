package io.github.xkg4real.leap.cancel

import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.topicMark
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.GUIDE_LABEL

/** 서비스 카탈로그에 없지만 해지하는 곳을 아는 구독. 주소와 순서의 근거는 docs/cancellation-sources.md에 있다. */
internal class CancelPlace(
    val name: String,
    /** 이름 말고 부르는 말. 띄어쓰기와 대소문자는 가리지 않는다. */
    val aliases: List<String>,
    /** 직접 결제했을 때의 순서. */
    val steps: List<String>,
    /** 해지하는 화면이나 공식 안내. 확인한 주소가 없으면 null이다. */
    val url: String? = null,
    val label: String = "$name $GUIDE_LABEL",
    /** 해지 의사를 받는다고 약관에 적은 메일. */
    val mail: String? = null,
    /** 통신사나 앱 장터처럼 파는 곳이 하나라 결제처를 묻지 않는다. */
    val alone: Boolean = false,
    /** 끝난 날. 있으면 해지할 것이 없다. */
    val ended: LocalDate? = null,
) {
    /** 끝난 상품이면 그 날을 적은 말. */
    fun endedOn(today: LocalDate): String? = ended?.let {
        "$name${topicMark(name)} ${fullDate(it.toEpochDay())}에 ${if (today > it) "끝났어요" else "끝나요"}"
    }
}

/** 공식 해지 화면을 찾지 못한 곳과 앱이 모르는 구독의 순서. */
internal val askingSteps = listOf(
    "가입한 앱이나 웹의 구독, 멤버십 화면에서 해지를 신청하세요. 메뉴가 없으면 고객센터나 매장에 아래 문구를 보내세요.",
    "남은 기간과 위약금을 확인하고, 접수됐다는 문자나 메일을 남겨 두세요.",
)

internal val cancelPlaces = listOf(
    CancelPlace("갤럭시 스토어 정기 결제", listOf("갤럭시 스토어", "삼성 갤럭시 스토어"), listOf(
        "갤럭시 스토어 앱에 로그인하고 메뉴에서 ‘정기 결제’를 여세요.",
        "해지할 앱을 고르고 ‘정기 결제 해지’를 누르세요. 앱 버전에 따라 메뉴 이름이 다를 수 있어요.",
    ), "https://www.samsungsvc.co.kr/solution/885132", alone = true),
    CancelPlace("원스토어 정기 결제", listOf("원스토어"), listOf(
        "원스토어 앱의 내 계정 메뉴에서 정기 결제를 여세요. 앱 버전에 따라 메뉴 이름이 다를 수 있어요.",
        "해지할 앱을 고르고 해지를 신청하세요.",
    ), alone = true),
    CancelPlace("Prime Video", listOf("프라임 비디오", "아마존 프라임 비디오", "아마존 프라임"), listOf(
        "primevideo.com의 ‘Account & Settings’에서 ‘Your Account’를 여세요.",
        "‘End Subscription’을 누르세요. Amazon Prime에 포함된 구독이면 ‘Edit on Amazon’에서 해지하세요.",
    ), "https://www.primevideo.com/help?nodeId=GWGDSNXVPJ93UW5V"),
    CancelPlace("Apple TV", listOf("애플 TV", "애플 티비", "Apple TV+", "애플 티비 플러스"), listOf(
        "tv.apple.com에 로그인하고 계정 아이콘에서 설정을 여세요.",
        "구독의 ‘관리’를 누르고 ‘구독 취소’를 누르세요.",
    ), "https://tv.apple.com/", "Apple TV 웹 열기"),
    CancelPlace("크런치롤", listOf("Crunchyroll"), listOf(
        "크런치롤 웹의 계정 설정에서 ‘Membership’을 열어 어디서 결제했는지 확인하세요.",
        "다음 갱신 전에 같은 화면에서 해지하세요. 해지 메뉴가 없으면 고객센터에 문의하세요.",
    ), "https://help.crunchyroll.com/hc/en-us/articles/46070271612820"),
    CancelPlace("Audible", listOf("오더블"), listOf(
        "앱이 아니라 Audible 웹에 로그인하고 메뉴에서 계정을 여세요.",
        "‘Cancel membership’을 누르고 끝까지 진행하세요. 남은 크레딧은 사라져요.",
    ), "https://help.audible.com/s/article/cancel-membership?language=en_US"),
    CancelPlace("X Premium", listOf("X 프리미엄", "엑스 프리미엄", "트위터 블루", "트위터 프리미엄", "트위터"), listOf(
        "가입할 때 쓴 앱이나 웹에서 X에 로그인하고 Premium 설정을 여세요.",
        "구독 관리에서 해지하세요. 다음 결제 24시간 전까지 끝내야 해요. 앱을 지우거나 계정을 비활성화해도 해지되지 않아요.",
    ), "https://help.x.com/en/using-x/x-premium"),
    CancelPlace("Discord Nitro", listOf("디스코드 니트로", "디스코드", "니트로", "Discord"), listOf(
        "처음 산 기기 종류에서 Discord를 열고 설정의 구독 화면으로 가세요.",
        "Nitro의 취소를 누르고 끝까지 진행하세요. 휴대폰에서 샀으면 휴대폰에서만 해지돼요.",
    ), "https://support.discord.com/hc/en-us/articles/19580873036695"),
    CancelPlace("Google AI Pro", listOf("구글 AI 프로", "제미나이", "제미나이 프로", "Gemini"), listOf(
        "Google One의 메뉴에서 설정을 열고 ‘멤버십 취소’를 누르세요.",
        "확인 화면에서 ‘멤버십 취소’를 한 번 더 누르세요. 함께 끝나는 구독이 있는지 먼저 확인하세요.",
    ), "https://one.google.com/", "Google One 열기"),
    CancelPlace("Perplexity", listOf("퍼플렉시티"), listOf(
        "계정 설정의 ‘Your subscription’에서 ‘Manage’를 누르고 ‘Cancel subscription’을 고르세요.",
        "할인 제안이 나와도 받지 말고 계속하세요. 받으면 구독이 이어져요.",
    ), "https://www.perplexity.ai/help-center/en/articles/10354283-canceling-a-subscription"),
    CancelPlace("GitHub Copilot", listOf("깃허브 코파일럿", "깃헙 코파일럿"), listOf(
        "GitHub 설정의 ‘Billing & licensing’에서 ‘Licensing’을 여세요.",
        "Copilot의 ‘Manage subscription’에서 ‘Cancel subscription’을 고르고 한 번 더 확인하세요.",
    ), "https://github.com/settings/billing", "GitHub 결제 설정 열기"),
    CancelPlace("Cursor", listOf("커서 AI"), listOf(
        "결제 설정에서 ‘Manage Subscription’을 누르면 결제 화면이 열려요.",
        "그 화면에서 해지를 고르고 확인하세요. 내지 않은 청구서가 있으면 버튼이 보이지 않을 수 있어요.",
    ), "https://cursor.com/dashboard/billing", "Cursor 결제 설정 열기"),
    CancelPlace("Notion", listOf("노션"), listOf(
        "컴퓨터나 웹의 설정에서 ‘Billing’을 열고 ‘Change plan’을 누르세요.",
        "Free를 고르고 의견을 적은 뒤 ‘Downgrade’를 누르세요. 워크스페이스 소유자만 할 수 있어요.",
    ), "https://www.notion.com/help/upgrade-or-downgrade-your-plan"),
    CancelPlace("Adobe Creative Cloud", listOf("어도비", "어도비 크리에이티브 클라우드", "Adobe", "포토샵"), listOf(
        "Adobe 계정의 플랜에서 ‘플랜 관리’를 열고 플랜 취소를 고르세요.",
        "연간 약정이면 취소 수수료가 나올 수 있어요. 금액을 확인한 뒤 끝까지 진행하세요.",
    ), "https://account.adobe.com/plans", "Adobe 플랜 관리 열기"),
    CancelPlace("Canva", listOf("캔바"), listOf(
        "프로필 메뉴의 설정에서 결제를 열고 해당 플랜의 취소를 고르세요.",
        "이유를 고르고 ‘Cancel subscription’까지 누르세요. 해지되면 확인 메일이 와요.",
    ), "https://www.canva.com/help/cancel-canva-plan/"),
    CancelPlace("Figma", listOf("피그마"), listOf(
        "컴퓨터에서 해당 팀의 ‘Admin’을 열고 ‘Settings’로 가세요.",
        "‘Cancel plan’을 누르고 이유를 고른 뒤 확인하세요. 팀 관리자만 할 수 있어요.",
    ), "https://help.figma.com/hc/en-us/articles/360046216313"),
    CancelPlace("Dropbox", listOf("드롭박스"), listOf(
        "dropbox.com의 계정 관리에서 ‘Cancel plan’을 누르세요.",
        "이유를 고르고 해지를 계속하세요. 결제 화면에 ‘Plan downgrade scheduled’가 보이면 끝난 거예요.",
    ), "https://help.dropbox.com/plans/downgrade-dropbox-individual-plans"),
    CancelPlace("Grammarly", listOf("그래머리", "그래멀리"), listOf(
        "영어로 써 둔 요청에 가입한 이메일을 적고 그 이메일로 보내세요.",
        "처리됐다는 답이 오는지 확인하세요. account.grammarly.com/subscription에서 직접 해지할 수도 있어요.",
    ), mail = "care@superhuman.com"),
    CancelPlace("Duolingo", listOf("듀오링고", "슈퍼 듀오링고"), listOf(
        "duolingo.com에 로그인하고 설정에서 ‘Super Duolingo’를 여세요.",
        "‘Cancel subscription’을 고르고 끝까지 진행하세요.",
    ), "https://www.duolingo.com/help/12/cancel-my-super-duolingo-subscription"),
    CancelPlace("LinkedIn Premium", listOf("링크드인 프리미엄", "링크드인", "LinkedIn"), listOf(
        "LinkedIn의 내 프로필에서 ‘Premium features’를 열고 ‘Manage subscription’을 고르세요.",
        "‘Cancel subscription’을 누르고 끝까지 진행하세요. 결제일 하루 전까지 끝내야 해요.",
    ), "https://www.linkedin.com/help/linkedin/answer/a545578"),
    CancelPlace("쿠팡플레이", emptyList(), listOf(
        "쿠팡 앱의 마이쿠팡에서 와우 멤버십을 여세요. 쿠팡플레이는 와우 멤버십에 들어 있어요.",
        "‘해지하기’를 누르고 끝까지 진행하세요. 따로 산 패스가 있으면 패스부터 해지해야 해요.",
    ), "https://news.coupang.com/archives/64216/"),
    CancelPlace("지니뮤직", listOf("지니"), listOf(
        "지니 앱의 내정보에서 ‘정기 결제 설정’을 열고 해지를 신청하세요.",
        "의무 사용 기간이나 할인을 받은 이용권이면 돌려줄 금액이 있는지 먼저 확인하세요.",
    ), "https://www.genie.co.kr/support/service/helpView?ct=6"),
    CancelPlace("FLO", listOf("플로"), listOf(
        "FLO 앱의 설정에서 ‘나의 계정/이용권 관리’를 여세요.",
        "보유한 이용권의 상세보기에서 정기결제를 해지하세요. SKT 부가서비스로 쓰면 SKT에 해지를 신청하세요.",
    ), "https://www.music-flo.com/purchase/voucher"),
    CancelPlace("벅스", listOf("벅스뮤직", "Bugs"), listOf(
        "벅스 앱의 이용권관리에서 비밀번호를 입력하고 맨 아래의 ‘해지예약’을 누르세요.",
        "이유를 고르고 ‘자동결제 해지’를 누르세요.",
    ), "https://help-desk.bugs.co.kr/bugs/faq/list?alias=bugs&categoryNo=4612"),
    CancelPlace("윌라", listOf("윌라 오디오북"), listOf(
        "윌라 앱의 프로필에서 멤버십 현황을 여세요. 웹은 계정/구매관리에 있어요.",
        "‘해지 신청’을 누르고 끝까지 진행하세요. 구독이 끝나기 24시간 전까지 해야 해요.",
    ), "https://static.welaaa.co.kr/app-docs/privacy_Subscription.html"),
    CancelPlace("리디셀렉트", listOf("리디"), listOf(
        "리디의 셀렉트 설정에서 구독관리를 여세요.",
        "‘구독 해지 예약’을 켜세요.",
    ), "https://ridihelp.ridibooks.com/support/solutions/articles/154000207870"),
    CancelPlace("교보문고 sam", listOf("교보 sam", "교보문고 샘", "sam"), listOf(
        "sam 웹의 오른쪽 위 My이용권에서 이용권내역을 여세요.",
        "해당 이용권의 ‘이용권해지’를 누르세요. 모아 둔 회차 수는 처음으로 돌아가요.",
    ), "https://sam.kyobobook.co.kr/pricing"),
    CancelPlace("예스24 크레마클럽", listOf("크레마클럽"), listOf(
        "예스24 마이페이지에서 ‘크레마클럽 요금제 관리’를 여세요.",
        "다음 결제 예정일 전까지 해지를 예약하세요.",
    ), "https://cremaclub.yes24.com/Bookclub/FAQ"),
    CancelPlace("배민클럽", listOf("배달의민족 클럽"), askingSteps),
    CancelPlace("요기패스X", listOf("요기패스"), askingSteps),
    CancelPlace("컬리멤버스", listOf("마켓컬리 멤버스"), askingSteps),
    CancelPlace("카카오 T 멤버스", listOf("카카오티 멤버스"), askingSteps),
    CancelPlace("T 우주", listOf("티우주", "우주패스", "T우주패스"), listOf(
        "T 우주 앱이나 웹의 ‘나의 구독’에서 이용 상품을 여세요.",
        "해지를 신청하세요. 바로 끝낼지 예약할지 고르는 상품도 있어요.",
    ), "https://m.tworld.co.kr/customer/faq/view?faq_Id=1606010683", alone = true),
    CancelPlace("KT 구독", listOf("케이티 구독", "KT 부가서비스"), listOf(
        "마이케이티 앱의 마이에서 요금/서비스를 열고 ‘부가서비스 조회/변경’으로 가세요.",
        "해지할 부가서비스의 ‘해지’를 누르고 유의사항을 확인한 뒤 진행하세요.",
    ), "https://help.kt.com/servicetip/ServiceTipInfo.do?idx=991", alone = true),
    CancelPlace("LG U+ 유독", listOf("유플러스 유독", "LG 유독"), listOf(
        "유독 홈페이지의 메뉴에서 MY구독을 여세요.",
        "‘구독 해지’를 누르세요. 넷플릭스와 YouTube Premium은 예약 해지만 돼요.",
    ), "https://www.lguplus.com/pogg", "유독 열기", alone = true),
    CancelPlace("카카오 이모티콘 플러스", listOf("이모티콘 플러스", "카톡 이모티콘 플러스"), listOf(
        "카카오계정으로 로그인하고 구독 정보에서 해지할 상품을 고르세요.",
        "‘해지하기’를 누르고 이유를 고른 뒤 ‘해지 예약’이나 ‘바로 해지’를 고르세요. 끝나면 메일과 카카오톡으로 알려 줘요.",
    ), "https://my.kakao.com/", "카카오 구독 관리 열기"),
    CancelPlace("톡클라우드", listOf("톡서랍 플러스", "톡서랍", "카카오 톡클라우드"), listOf(
        "먼저 백업한 대화를 내려받으세요. 해지하고 30일이 지나면 내려받을 수 없어요.",
        "카카오계정으로 로그인하고 구독 정보에서 상품을 고른 뒤 ‘해지하기’를 끝까지 진행하세요.",
    ), "https://my.kakao.com/", "카카오 구독 관리 열기"),
    CancelPlace("클래스101+", listOf("클래스101", "Class101"), listOf(
        "클래스101 마이페이지에서 ‘CLASS101+ 구독관리’를 열고 ‘구독 해지하기’를 누르세요.",
        "이유를 고르고 끝까지 진행하세요. ‘남은 기간 환불받기’까지 누르면 바로 끝나고 되돌릴 수 없어요.",
    ), "https://docs.channel.io/classmate/ko/articles/%ED%81%B4%EB%9E%98%EC%8A%A4101-%EA%B5%AC%EB%8F%85-%ED%99%98%EB%B6%88-%EC%8B%A0%EC%B2%AD-%EB%B0%A9%EB%B2%95--feea2a4e"),
    CancelPlace("스픽", listOf("Speak"), listOf(
        "스픽 앱의 프로필에서 설정을 열고 멤버십 관리로 가세요.",
        "멤버십 취소를 누르고 구독 취소까지 한 번 더 누르세요. 웹에서 결제했을 때만 이 순서로 해지돼요.",
    ), "https://help.speak.com/en/articles/5355569-how-can-i-cancel-the-subscription"),
    CancelPlace("네이버 바이브", listOf("바이브", "VIBE"), listOf("정기결제는 이미 멈췄어요. 남은 이용권의 환불은 네이버의 종료 안내를 확인하세요."),
        ended = LocalDate.of(2026, 12, 31)),
    CancelPlace("신세계 유니버스 클럽", listOf("신세계 유니버스", "유니버스 클럽"), listOf("새로 갱신되지 않아 해지할 정기결제가 없어요. 환불은 가입한 쇼핑몰에 문의하세요."),
        ended = LocalDate.of(2026, 12, 31)),
    CancelPlace("쏘카패스", emptyList(), listOf("갱신되지 않아 해지할 정기결제가 없어요."), ended = LocalDate.of(2025, 4, 15)),
    CancelPlace("트위치 한국 구독", listOf("트위치", "Twitch"), listOf("한국에서는 구독을 더 팔지 않아 새로 결제되지 않아요. 계속 나가는 돈이 있으면 카드 명세서에서 결제처를 확인하세요."),
        ended = LocalDate.of(2024, 2, 27)),
)

private val placeNames = cancelPlaces.flatMap { place -> (listOf(place.name) + place.aliases).map { IntentModel.compactQuery(it) to place } }
    .distinctBy { it.first }.sortedByDescending { it.first.length }

/** 카탈로그의 서비스를 줄여 부르는 말. 카탈로그에 넣으면 결제 알림의 가맹점까지 그 구독으로 읽는다. */
private val nicknames = mapOf("쿠팡" to "wow", "쿠팡멤버십" to "wow", "와우" to "wow", "네이버멤버십" to "naverplus", "네이버플러스" to "naverplus",
    "디즈니" to "disney", "디플" to "disney", "밀리" to "millie").toList().sortedByDescending { it.first.length }

/** 이름 바로 뒤에 올 수 있는 말. "쏘카패스포트"는 쏘카패스가 아니다. */
private val afterName = Regex("(구독료?|멤버십|이용권|정기결제|월정액|유료|플랜|플러스)*(을|를|은|는|이|가|도|만|좀|부터|의|에서|이?랑|하고|과|와)?((해지|해약|탈퇴|취소|끊|그만|중지|정지).*)?")

/** [said]의 낱말을 긴 것부터 이어 붙여 [names]에 있는 이름을 찾는다. 이름을 뺀 나머지 말도 돌려준다. */
private fun <T> named(said: String, names: List<Pair<String, T>>): Pair<T, String>? {
    val words = said.split(" ").filter { it.isNotBlank() }
    for (size in minOf(4, words.size) downTo 1) for (from in 0..words.size - size) {
        val key = IntentModel.compactQuery(words.subList(from, from + size).joinToString(""))
        val found = names.firstOrNull { (name, _) -> key.startsWith(name) && afterName.matches(key.removePrefix(name)) } ?: continue
        return found.second to (words.take(from) + words.drop(from + size)).joinToString(" ")
    }
    return null
}

/** 말에 나온 곳과 그 이름을 뺀 나머지 말. "애플 TV"의 애플은 결제처가 아니다. */
internal fun cancelPlaceIn(said: String): Pair<CancelPlace, String>? = named(said, placeNames)
/** 말에 나온 곳 모두. "T 우주에서 넷플릭스 해지"처럼 통신사와 앱 장터는 파는 곳으로도 말해서 뺀다. */
internal fun cancelPlacesIn(said: String): List<CancelPlace> =
    generateSequence(cancelPlaceIn(said)) { (_, rest) -> cancelPlaceIn(rest) }.map { it.first }.filterNot { it.alone }.distinct().toList()
internal fun cancelPlace(name: String): CancelPlace? = IntentModel.compactQuery(name).let { key -> placeNames.firstOrNull { it.first == key }?.second }
internal fun nicknamedService(said: String): String? = named(said, nicknames)?.first
