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
        assertEquals("pay-sports", Expense("1", "아침 운동", 60_000, 5, service = "custom", merchant = "한빛헬스장").mark)
        assertEquals("pay-ai", Expense("chatgpt", "ChatGPT", 29_000, 5, label = "회사").mark)
    }

    /** docs/brand-services.md에 허락 문구를 적은 회사만 로고를 쓴다. */
    @Test fun onlyPermittedLogosAreShown() {
        assertEquals("brand-figma", payeeMark("Figma"))
        for (service in subscriptionServices) assertEquals("pay-", payeeMark(service.name).take(4))
    }
}
