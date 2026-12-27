package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.automation.PayeeCategory.*
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.entry.expenseOptions
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.test.Test
import kotlin.test.assertEquals

class PayeeCategoryTest {
    private fun check(category: PayeeCategory, vararg names: String) =
        assertEquals(names.associateWith { category }, names.associateWith(::payeeCategory))

    @Test fun everyRegisteredServiceHasAPicture() {
        val expected = mapOf(
            AI to "chatgpt claude", VIDEO to "youtube netflix tving wavve watcha disney laftel", MUSIC to "spotify melon applemusic",
            SHOPPING to "wow naverplus", BOOK to "millie", CLOUD to "googleone icloud microsoft365",
            TELECOM to "mobile", UTILITY to "power", INSURANCE to "insurance",
        ).flatMap { (category, ids) -> ids.split(' ').map { it to category } }.toMap()
        assertEquals(expected, expenseOptions.associate { it.service to payeeCategory(it.name) })
        val aliases = subscriptionServices.flatMap { service -> service.aliases.map { it to expected.getValue(service.id) } }.toMap()
        assertEquals(aliases, aliases.mapValues { payeeCategory(it.key) })
    }

    @Test fun aBrandWinsUnlessAnotherTradeIsAttached() {
        check(INSURANCE, "현대해상", "현대해상 강남지점")
        check(DINING, "현대해상횟집")
        check(GROCERY, "농협", "농협 하나로마트")
        check(FINANCE, "농협은행")
        check(CONVENIENCE, "CU", "CU 역삼점", "씨유(서초)")
        check(FASHION, "자라 명동점")
        check(OTHER, "CURTAIN", "자라나는새싹")
    }

    @Test fun branchAndCompanyWordsAreIgnored() {
        check(CAFE, "스타벅스 강남2호점", "(주)스타벅스커피코리아", "Star Bucks")
        check(SPORTS, "웨이브서프샵 양양")
        check(VIDEO, "웨이브", "넷플릭스서비시스코리아 유한회사")
    }

    @Test fun aBranchWrittenWithoutASpaceIsNotATrade() {
        check(GROCERY, "이마트제주점", "이마트 제주점", "홈플러스강서점")
        check(CONVENIENCE, "GS25전주점", "CU파주점", "이마트24청주점")
        check(CAFE, "스타벅스광주점", "스타벅스강남점")
        check(BEAUTY, "올리브영강서점")
        check(HEALTH, "코스트코안경점")
        check(CAFE, "공차전주점", "공차강서점", "설빙청주점", "던킨제주점", "공차강남점", "설빙신림역점")
        check(HEALTH, "다비치안경전주점", "달빛약국제주점")
        check(BOOK, "한강서점", "문화서점")
        check(DINING, "달빛맥주점", "민속주점")
    }

    @Test fun aSeparateShopOfABrandKeepsItsOwnPicture() {
        check(CAR, "코스트코 주유소", "코스트코 주유소 광명점", "이마트 주유소", "코스트코주유소", "스팀 세차장")
        check(HEALTH, "코스트코 안경점", "애플 약국", "애플 치과", "애플약국")
        check(FINANCE, "농협 은행", "농협 ATM", "농협 대출이자")
        check(EDUCATION, "애플 어학원", "홈플러스 문화센터")
        check(CAFE, "버터 베이커리", "크림 베이커리", "스타벅스 서울대학교", "이디야 신라호텔")
        check(ELECTRONICS, "애플", "애플 강남", "Apple 명동점")
        check(OTHER, "국립 암센터")
        check(TICKET, "국립중앙박물관", "국립극장", "영화표 예매")
    }

    @Test fun aBillIsReadByItsLastWord() {
        check(INSURANCE, "자동차 보험료", "자동차보험료", "자동차 보험", "삼성화재 자동차보험")
        check(TELECOM, "핸드폰 요금", "핸드폰 통신비", "휴대폰 통신비", "휴대폰 요금제", "SKT 휴대폰 요금", "핸드폰요금", "우리집 인터넷", "SK세븐모바일", "이동통신대리점")
        check(UTILITY, "빌라 관리비", "한빛빌라 관리비", "우리빌라 월세", "맨션 관리비", "행복빌라", "가스 요금", "서울도시가스")
        check(MUSIC, "Apple Music 가족", "애플 뮤직 가족")
        check(CLOUD, "애플 아이클라우드", "Adobe Photoshop")
        check(BOOK, "밀리의서재 전자책", "네이버 웹툰 쿠키")
    }

    @Test fun sameShopSpelledDifferentlyHasOnePicture() {
        check(SHOPPING, "당근", "당근마켓", "(주)당근마켓", "G마켓", "GMARKET", "G마켓 스마일클럽", "롯데 백화점", "롯데백화점", "현대 백화점 판교점")
        check(FASHION, "ABC마트", "에이비씨마트 강남점")
        check(HOBBY, "아톰 문구점", "무인문구점")
        check(DINING, "중앙 분식점")
        check(HOME, "중앙 가구점")
        check(GAME, "아이비스PC카페", "아이비스PC방")
        check(GROCERY, "우리플러스마트", "탑스마트")
        check(TRAVEL, "바다풀빌라")
        check(CONVENIENCE, "학교 매점", "구내매점")
        check(ELECTRONICS, "휴대폰판매점")
    }

    @Test fun aTradeWrittenAfterASpaceIsNotABranch() {
        check(GROCERY, "달빛 정육점", "한우 정육점", "달빛정육점")
        check(BOOK, "중앙 서점")
        check(DINING, "달빛 주점", "홍콩 반점")
        check(CONVENIENCE, "동네 편의점")
    }

    /** 틀린 그림보다 영수증 그림이 낫다. */
    @Test fun aWordInsideAnotherWordIsNotRead() {
        check(OTHER, "경찰청 과태료", "스마트로", "웅진스마트올", "대전시청", "스타일난다", "달빛스타일", "라인프렌즈", "모바일쿠폰", "꽃등심하우스",
            "한국방송공사", "군인공제회", "조기축구회", "학부모회", "인터넷등기소", "나이스정보통신", "은행나무집", "영화루", "라스베가스", "에듀러닝",
            "이삿짐", "SMART", "스마트 스토어", "PHONE REPAIR")
        check(TRANSIT, "모바일티머니")
        check(HEALTH, "연수산부인과", "한국건강관리협회")
        check(CAFE, "BASKIN ROBBINS", "우리은행나무카페")
        check(FINANCE, "한국장학재단", "국민은행 강남지점")
        check(DINING, "홍익돈가스 강남점", "돈가스", "자갈마당물회", "은행골 신림점")
        check(BEAUTY, "박준헤어스타일")
        check(HOME, "카펫", "모던타일", "달빛인테리어공사")
        check(PET, "펫프렌즈")
        check(TRANSIT, "한국철도공사", "부산교통공사", "서울교통공사")
        check(UTILITY, "한국가스공사")
        check(GIVING, "고교 동문회", "동창회", "산악회", "총동문회")
        check(BUSINESS, "FACEBOOK ADS")
        check(EDUCATION, "한빛이러닝")
        check(CLOUD, "카페24(주)")
        check(CAFE, "카페24시 강남점")
        check(VIDEO, "Apple TV+", "YouTube")
        check(MUSIC, "YouTube Music", "유튜브 뮤직")
    }

    /** 사용자가 상표 대신 쓰임을 적거나 뒤에 말을 덧붙인 이름. */
    @Test fun namesTypedByTheUserAreRead() {
        check(VIDEO, "영상 구독", "넷플릭스 4인 가족", "티빙 연간")
        check(MUSIC, "음악 구독", "멜론 스트리밍")
        check(CLOUD, "클라우드 저장", "도메인")
        check(UTILITY, "월세", "아파트 관리비", "전기세")
        check(SPORTS, "헬스장", "수영 강습")
        check(EDUCATION, "아이 학원비")
        check(TELECOM, "인터넷", "휴대폰 요금")
        check(FINANCE, "대출 이자", "적금", "카드 연회비")
        check(GIVING, "모임 회비")
    }

    @Test fun anUnknownNameShowsAReceipt() {
        check(OTHER, "", " ", "가맹점 미확인", "결제처", "달빛", "ZZZ 1234", "()", "본점")
        assertEquals("pay-other", payeeMark("달빛"))
    }

    @Test fun theShopNameHelpsWhenTheTypedNameDoesNot() {
        assertEquals("pay-dining", payeeMark("금요일", "달빛정육식당"))
        assertEquals("pay-video", payeeMark("영상 구독", "달빛정육식당"))
        assertEquals("pay-cloud", payeeMark("Canva", "Figma"))
        assertEquals("brand-figma", payeeMark("금요일", "Figma"))
        assertEquals("pay-sports", Expense("1", "아침 운동", 60_000, 5, service = "custom", merchant = "한빛헬스장").mark)
        assertEquals("pay-ai", Expense("chatgpt", "ChatGPT", 29_000, 5, label = "회사").mark)
    }

    /** docs/brand-services.md에 허락 문구를 적은 회사만 로고를 쓴다. */
    @Test fun onlyPermittedLogosAreShown() {
        assertEquals("brand-figma", payeeMark("Figma"))
        for (service in subscriptionServices) assertEquals("pay-", payeeMark(service.name).take(4))
    }
}
