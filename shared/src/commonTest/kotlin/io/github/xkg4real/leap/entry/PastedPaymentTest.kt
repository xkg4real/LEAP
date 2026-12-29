package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 모두 지어낸 문구다. */
class PastedPaymentTest {
    private val today = day(2026, 12, 27)

    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun paste(text: String, expenses: List<Expense> = emptyList(), records: List<FollowUp> = emptyList(), on: Long = today) =
        PastedPayment.read(text, expenses, records, on)
    private fun read(text: String, expenses: List<Expense> = emptyList(), records: List<FollowUp> = emptyList(), on: Long = today) =
        assertNotNull(paste(text, expenses, records, on), text).also { assertNull(it.problem, text) }
    private fun dayOf(text: String, on: Long = today) = read(text, on = on).day?.let { LocalDate.ofEpochDay(it).toString() }
    private fun problem(text: String) = assertNotNull(assertNotNull(paste(text), text).problem, text)

    @Test
    fun oneCompletedPaymentFillsTheForm() {
        assertNull(paste(" \n "))
        val known = read("[Web발신]\n신한카드 승인 홍*동님 17,000원 일시불 12/05 09:12 넷플릭스 누적1,234,567원")
        assertEquals(listOf("넷플릭스", "17,000원", "2026년 12월 5일 결제", "이 내용으로 적기"), listOf(known.name, known.price, known.detail, known.action))
        assertTrue(known.notes.isEmpty())
        val shop = read("새봄헬스 60,000원 승인 12/20 10:11")
        assertEquals("새봄헬스" to 60_000L, shop.name to shop.payment?.amount)
        assertTrue(shop.notes.single().startsWith("매달 나가는 돈인지"))
        assertTrue(read("새봄헬스 연간 회원권 600,000원 승인 12/20 10:11").notes.isEmpty(), "주기가 적혀 있으면 한 번 낸 결제인지 묻지 않는다")
        // 다음 결제일이 함께 적힌 영수증에서도 상점과 이번 결제일을 읽는다.
        val receipt = read("새봄헬스 60,000원 결제완료 2026-12-20\n다음 결제일 2027.01.20")
        assertEquals(listOf("새봄헬스", "60,000원", "2026년 12월 20일 결제"), listOf(receipt.name, receipt.price, receipt.detail))
        assertEquals("새봄헬스" to null, read("다음 결제 예정일: 2027.01.20 새봄헬스 60,000원 결제완료").let { it.name to it.day })
        val foreign = read("CHATGPT USD 20.00 해외승인 12/10 03:12")
        assertEquals(Currency.USD to 2_000L, foreign.payment?.currency to foreign.payment?.amount)
    }

    @Test
    fun thePictureIsTheOneShownAfterSaving() {
        for (name in listOf("새봄관리비", "새봄월세", "새봄헬스", "넷플릭스")) {
            assertEquals(Expense("a", name, 60_000, 5).mark, read("$name 60,000원 승인 12/20 10:11").mark, name)
        }
    }

    @Test
    fun onlyTheProcessorIsNotAName() {
        val apple = read("APPLE.COM/BILL 14,900원 승인 12/05 09:12", listOf(Expense("a", "가맹점 미확인", 14_900, 5, service = CUSTOM_SERVICE)))
        assertEquals("" to "Apple 결제로 낸 결제", apple.name to apple.title)
        assertTrue(apple.matches.isEmpty())
        assertTrue("어떤 서비스인지" in apple.notes.first())
    }

    @Test
    fun theDayIsReadOnlyWhenTheTextSaysOne() {
        for ((text, expected) in listOf(
            "넷플릭스 13,500원 승인 12/05 09:12" to "2026-12-05",
            "넷플릭스 13,500원 결제완료 2026-12-05" to "2026-12-05",
            "넷플릭스 13,500원 결제완료 26.12.05" to "2026-12-05",
            "넷플릭스 13,500원 결제완료 2026년 12월 5일" to "2026-12-05",
            "넷플릭스 13,500원 결제완료 결제일 12/05" to "2026-12-05",
            "넷플릭스 13,500원 승인 12.05 09:12" to "2026-12-05",
            "신한카드 승인 넷플릭스 13,500원 12/05 결제일 12/25" to "2026-12-05",
            "넷플릭스 정기결제 완료 13,500원 12/05 다음 결제일 2027.01.05" to "2026-12-05",
            "넷플릭스 13,500원 결제완료 이용기간 2026.11.28 ~ 2026.12.27" to null,
            "넷플릭스 정기결제 완료 13,500원 카드 유효기간 12/28" to null,
            "넷플릭스 13,500원 결제완료" to null,
            "넷플릭스 13,500원 결제완료 2026-12-05 ~ 2027-01-04" to null,
            "넷플릭스 13,500원 승인 12/05 09:12 청구 12/20" to null,
            "티빙 9,500원 결제완료 2026.12.05\n점검 안내 12/20 02:00" to "2026-12-05",
            "티빙 결제완료 9,500원\n가입일: 2026-08-17\n결제일: 2026-12-17" to "2026-12-17",
            "티빙 멤버십 결제완료 4,900원\n가입일 2026.03.17" to null,
            "티빙 결제완료\n결제금액 9,500원\n이용 시작일 2026.11.20" to null,
            // 가입이나 변경을 승인한 날은 결제한 날이 아니다. 따로 적힌 결제일을 밀어내지도 않는다.
            "티빙 정기결제 완료 9,500원\n결제일 2026.12.05\n회원가입 승인일 2026.03.17" to "2026-12-05",
            "티빙 정기결제 완료 9,500원\n회원가입 승인일 2026.03.17" to null,
            "티빙 정기결제 완료 9,500원\n변경 전 결제일 2026.11.25" to null,
            "티빙 9,500원 결제완료\n결제일 2026.12.05\n자동결제 등록 승인 2026.03.17" to "2026-12-05",
            "티빙 결제완료 9,500원\n가입일 | 2026.03.17\n결제일 | 2026.12.05" to "2026-12-05",
            "티빙 결제완료 9,500원\n주문일 | 2026.12.03\n결제일 | 2026.12.05" to "2026-12-05",
            "티빙 결제완료 9,500원\n이용 시작일 | 2026.11.20" to null,
            "티빙 9,500원 가입 결제완료 2026.12.05" to "2026-12-05",
            // 금액이나 결제를 말하는 낱말 뒤의 날짜는 결제일이다.
            "[네이버페이] 주문 결제완료 2026.12.05 09:12\n새봄헬스 60,000원" to "2026-12-05",
            "새봄마트 주문금액 29,900원 2026.12.05 결제완료" to "2026-12-05",
            "CHATGPT USD 12.10 해외승인" to null,
            "CHATGPT 해외승인 USD 12.10 03:12" to null,
            "넷플릭스 13,500원 결제완료 2020-12-05" to null,
            "넷플릭스 13,500원 승인 5/12회차" to null,
            "넷플릭스 13,500원 승인 2/30 09:12" to null,
            "넷플릭스 13,500원 결제완료 2027-03-05" to null,
            "넷플릭스 13,500원 결제완료 12/05 12/06" to null,
        )) assertEquals(expected, dayOf(text), text)
        assertTrue(read("넷플릭스 13,500원 결제완료 12/05 12/06").notes.single().startsWith("날짜가 여러 개"))
    }

    @Test
    fun aDayWithoutAYearIsTheLatestOneThatPassed() {
        val text = "넷플릭스 13,500원 승인 12/28 09:12"
        assertEquals("2026-12-28", dayOf(text, day(2027, 1, 2)))
        // 한국에서는 이미 다음 날이다.
        assertEquals("2026-12-28", dayOf(text))
        assertNull(dayOf(text, day(2026, 12, 20)), "곧 다가올 날짜를 1년 전으로 읽지 않는다")
        assertEquals("2028-02-29", dayOf("넷플릭스 13,500원 승인 2/29 09:12", day(2028, 3, 1)))
    }

    @Test
    fun longPlansKeepTheirCycleAndInstalmentsAreNotMonthly() {
        for ((text, every) in listOf(
            "티빙 연간 프리미엄 119,000원 승인" to 12, "티빙 1년 이용권 119,000원 결제완료 2026-12-05" to 12,
            "티빙 12개월 이용권 119,000원 결제완료" to 12, "새봄헬스 3개월 회원권 180,000원 결제완료" to 3, "티빙 6개월 이용권 60,000원 결제완료" to 6,
            "티빙 9,500원 승인" to null, "삼성카드 승인 티빙 9,500원 12/05 09:12 연간 누적 1,200,000원" to null,
        )) assertEquals(every, read(text).every, text)
        // 이번 결제의 주기를 말하지 않는 "연간"은 읽지 않는다.
        for (text in listOf("티빙 월간 이용권 10,900원 결제완료 2026-12-05\n연간 이용권으로 바꾸면 더 저렴해요", "티빙 연간 구독 월 9,900원 결제완료 2026-12-05",
            "신한카드 승인 60,000원 12/05 09:12 새봄헬스\n연간 이용한도 5,000,000원", "넷플릭스 17,000원 승인 12/05 09:12\n연간 총 누적 200,000원",
            "티빙 6개월 이용권 45,000원 결제완료 2026-12-05\n연간 회원권 보유")) {
            assertNull(read(text).every, text)
        }
        assertEquals(1, read("티빙 1개월 이용권 9,500원 결제완료\n연간 이용권으로 바꾸면 더 저렴해요").every)
        assertEquals("매년 · 2026년 12월 5일 결제", read("티빙 1년 이용권 119,000원 결제완료 2026-12-05").detail)
        for (text in listOf("새봄헬스 600,000원 할부6개월 승인 12/05 09:12", "티빙 119,000원 3개월 할부 승인")) {
            assertTrue("할부" in problem(text), text)
        }
    }

    @Test
    fun anythingElseSaysWhyAndIsNeverFilledIn() {
        for ((text, reason) in listOf(
            "넷플릭스 17,000원 승인취소 12/05 09:12" to "취소된 결제",
            "넷플릭스 부분취소 3,500원 12/05 09:12" to "일부(3,500원)",
            "[Web발신]\n넷플릭스 13,500원 승인 12/05 09:12\n[Web발신]\n티빙 9,500원 승인 12/06 09:12" to "여러 건",
            "넷플릭스 13,500원 승인 12/05 09:12\n넷플릭스 13,500원 승인취소 12/05 09:15" to "여러 건",
            "넷플릭스 13,500원 승인 외 1건" to "합친 금액",
            "넷플릭스 결제완료 결제금액 13,500원 중 포인트 3,500원 사용" to "낸 금액",
            "넷플릭스 13,500원 12/28 결제예정" to "끝난 결제", "넷플릭스 13,500원 결제 예정일 12/28" to "끝난 결제",
            // 끝났다는 말 없이 예정일만 적힌 글은 아직 결제되지 않은 안내다.
            "[토스] 넷플릭스 17,000원 결제\n결제 예정일 2026.12.28" to "끝난 결제", "새봄헬스 60,000원 결제\n결제 예정일 2027.01.05" to "끝난 결제",
            // 앞에 적힌 상품 가격이 아니라 실제로 낸 돈이 따로 있다.
            "티빙 결제완료\n상품금액 13,900원\n총 결제금액 9,500원\n결제일시 2026.12.05 09:12" to "낸 금액",
            "Google Play 결제완료\nYouTube Premium\n₩13,545\n합계: ₩14,900" to "낸 금액",
            "[네이버페이] 결제완료\n새봄헬스\n주문금액 60,000원\n총 결제금액\n55,000원" to "낸 금액",
            "티빙 결제완료\n상품금액 13,900원\n티빙 이용권\n총 결제금액 9,500원" to "낸 금액",
            "[구글플레이] 결제완료\nYouTube Premium 14,900원\n이용권 총 결제금액 13,410원" to "낸 금액",
            "[신한카드] 넷플릭스 17,000원 12/28 자동결제 승인 예정입니다" to "끝난 결제",
            "[KB국민카드] 인증번호 482913 넷플릭스 17,000원 결제 승인을 위해 입력해 주세요" to "끝난 결제",
            "넷플릭스 17,000원 승인거절 12/05 09:12 한도초과" to "결제되지 않았다는",
            "넷플릭스 17,000원 결제완료 12/05 09:12 언제든지 해지할 수 있어요" to "다른 안내가 섞여",
            "티빙 결제완료\n상품금액 13,900원\n결제일시 2026년 12월 5일 09:12\n총 결제금액 9,500원" to "낸 금액",
            "티빙 결제완료\n상품금액 13,900원\n포인트 사용 4,400P\n총 결제금액 9,500원" to "낸 금액",
            "티빙 결제완료 상품금액 13,900원 포인트 사용 4,400P 총 결제금액 9,500원" to "낸 금액",
            "결제완료\n상품금액 13,900원\n이용상품 티빙 베이직\n총 결제금액 9,500원" to "낸 금액",
            "티빙 결제완료\n상품금액 13,900원\n포인트 사용 후 총 결제금액 9,500원" to "낸 금액",
            "티빙 결제완료\n상품금액 13,900원\n포인트 4,400P 사용 후 총 결제금액 9,500원" to "낸 금액",
            "티빙 결제완료\n이용권 13,900원\n이번 총 결제금액 9,500원" to "낸 금액",
            "티빙 이용권 13,900원, 총 결제금액은 9,500원 결제완료 2026.12.05" to "낸 금액",
            // 다음 줄의 광고를 상점 이름으로 읽지 않는다.
            "신한카드 14,900원 결제완료 12/05 09:12\n[마이페이지] 결제내역 바로가기" to "어디에서 결제했는지",
            "신한카드 승인 홍*동님 14,900원 일시불 12/05 09:12 누적 345,000원\n이용내역바로가기" to "어디에서 결제했는지",
            "신한카드 60,000원 결제완료 12/05 09:12\n대표번호 1588-1234 감사합니다" to "어디에서 결제했는지",
            "신한카드 4,500원 결제완료\n오늘도 즐거운 하루 되세요" to "어디에서 결제했는지", "신한카드 4,500원 결제완료\n리뷰 쓰러 가기" to "어디에서 결제했는지",
            "신한카드 4,500원 결제완료\n[새소식] 바로가기" to "어디에서 결제했는지",
            "새봄헬스 60,000원 승인 12/20 10:11\n연간 이용권으로 바꾸면 더 저렴해요" to "어디에서 결제했는지",
            "새봄마트 29,900원 승인 12/05 09:12\n리뷰 쓰러 가기\n가입일 2026.03.17" to "어디에서 결제했는지",
            "인증번호 123456" to "끝난 결제", "내일 저녁에 만나요" to "금액이 보이지 않아요", "새" to "금액이 보이지 않아요",
            "가".repeat(5_000) to "너무 길어요",
        )) {
            assertTrue(reason in problem(text), "$text → ${problem(text)}")
            assertNull(paste(text)?.payment)
        }
    }

    @Test
    fun registeredItemsAreOfferedButNeverChosen() {
        val netflix = Expense("netflix", "넷플릭스", 13_500, 5)
        val parents = Expense("n2", "넷플릭스", 17_000, 20, service = "netflix", label = "부모님")
        val text = "넷플릭스 17,000원 승인 12/20 09:12"
        val both = read(text, listOf(parents, netflix))
        assertEquals(listOf("netflix" to "금액 고치기", "n2" to "열기"), both.matches.map { it.item.id to it.action })
        assertEquals("매월 5일 · 13,500원으로 적어 뒀어요.", both.matches.first().note)
        assertEquals("따로 추가하기", both.action)
        assertTrue("다른 계정" in both.actionNote.orEmpty())
        assertNull(read(text).actionNote)
        assertTrue("포함된 구독" in read(text, listOf(netflix.copy(amount = 0, day = 1))).matches.single().note)
        val excluded = read(text, listOf(netflix.copy(excludedFrom = YearMonth.of(2026, 11)))).matches.single()
        assertEquals("열기" to false, excluded.action to excluded.changes)
        assertTrue(read(text, listOf(Expense("tving", "티빙", 17_000, 20))).matches.isEmpty())
    }

    @Test
    fun theNameIsTheShopAndNotAGreetingOrAnotherProduct() {
        for ((text, name) in listOf(
            "새봄마트 29,900원 승인 12/05 09:12\n오늘도 좋은 하루 되세요" to "새봄마트",
            "새봄마트 29,900원 승인 12/05 09:12\n리뷰 쓰러 가기" to "새봄마트",
            "[새봄헬스] 60,000원 결제완료되었습니다. 12/05 09:12\n오늘도 건강한 하루 보내세요" to "새봄헬스",
            "새봄카페 4,500원 승인 12/05 09:12 바로가기" to "새봄카페",
            "12/05 09:12 새봄헬스 60,000원 승인 좋은 하루 보내세요" to "새봄헬스",
            "스타벅스 4,500원 결제완료 좋은 하루 되세요" to "스타벅스",
            "새봄마트 29,900원 승인 12/05 09:12\n즐거운 하루 되세요" to "새봄마트", "새봄마트 29,900원 승인 12/05 09:12\n언제나 행복한 하루 보내세요!" to "새봄마트",
            "푸른하늘 4,500원 결제완료 늘 즐거운 하루 되세요" to "푸른하늘",
            "새봄헬스 60,000원 결제완료 12/20 10:11 감사합니다" to "새봄헬스", "새봄헬스 60,000원 결제완료. 이용해 주셔서 감사합니다." to "새봄헬스",
            "스타벅스 4,500원 결제완료 감사합니다 좋은 하루 되세요" to "스타벅스",
            // 인사 앞에 전화번호나 이용자 이름만 있으면 그 줄은 버리고 상점은 그대로 읽는다.
            "[새봄헬스] 60,000원이 정상 결제되었습니다. 고객센터 1588-1234 감사합니다." to "새봄헬스",
            "새봄헬스 60,000원 결제완료 12/05 09:12\n홍길동 고객님 감사합니다" to "새봄헬스",
            "새봄헬스 60,000원 결제완료 12/05 09:12\n다음 수업 12/12 감사합니다" to "새봄헬스",
            "[새봄헬스] 감사합니다.\n60,000원 결제완료 12/05 09:12" to "새봄헬스", "[토스] 결제가 완료되었어요.\n4,500원 새봄마트" to "새봄마트",
            "새봄마트 29,900원 승인 12/05 09:12\n리뷰 쓰러 가기 좋은 하루 보내세요!" to "새봄마트",
            "새봄카페 4,500원 승인 12/05 09:12 바로가기 좋은 하루 보내세요!" to "새봄카페",
            // 결제 대행만 적힌 글에서는 단추에 적힌 글을 이름으로 쓰지 않는다.
            "신한카드 승인 홍*동님 14,900원 일시불 12/05 09:12 APPLE.COM/BILL 누적 345,000원\n이용내역바로가기" to "",
            "[네이버페이] 14,900원 결제완료 12/05 09:12\n[마이페이지] 주문내역 바로가기" to "",
            // 다른 이름이 없을 때만 바로 가기 줄에서 찾는다.
            "29,900원 결제완료 12/05 09:12\n[새봄마트] 주문내역 바로가기" to "새봄마트",
            "신한카드 승인\n홍*동님\n24,000원 일시불\n12/05 14:20\n별보러가기\n누적345,000원" to "별보러가기",
            "카카오페이 4,500원 결제완료\n즐거운 하루 되세요" to "",
            "GOOGLE*YOUTUBE MUSIC 11,990원 승인 12/05 09:12" to "YOUTUBE MUSIC",
            "GOOGLE *YouTube Member 4,990원 승인 12/05 09:12" to "YOUTUBE MEMBER",
            "유튜브 뮤직 11,990원 승인 12/05 09:12" to "유튜브 뮤직",
            "GOOGLE*YOUTUBE PREMIUM 14,900원 승인 12/05 09:12" to "YouTube Premium",
        )) assertEquals(name, read(text).name, text)
    }

    @Test
    fun receiptsWhoseTotalsAgreeAreRead() {
        for (text in listOf("티빙 결제완료\n상품금액 9,500원\n총 결제금액 9,500원", "티빙 9,500원 승인 12/05 09:12 누적합계 1,234,567원",
            "티빙 9,500원 승인 12/05 09:12\n이번 달 사용 합계 34,500원", "티빙 9,500원 승인 12/05 09:12\n지난달 총 결제금액 5,000원",
            "티빙 9,500원 결제완료\n갱신 예정일 2027.01.05",
            "[토스] 티빙 9,500원 결제\n다음 결제 예정일 2027.01.05", "티빙 9,500원 결제됨\n갱신 예정일 2027.01.05")) {
            assertEquals("9,500원", read(text).price, text)
        }
    }

    @Test
    fun aRenamedOrLinkedShopIsStillTheSameItem() {
        val gym = Expense("gym", "헬스장", 60_000, 20, service = CUSTOM_SERVICE, merchant = "새봄헬스")
        val linked = Expense("netflix", "넷플릭스", 17_000, 20, aliases = setOf("한빛영상"))
        assertEquals("gym", read("새봄헬스 강남점 65,000원 승인 12/20 09:12", listOf(gym)).matches.single().item.id)
        val alias = read("한빛영상 18,000원 승인 12/20 09:12", listOf(linked))
        assertEquals("넷플릭스" to "netflix", alias.name to alias.matches.single().item.id)
        assertTrue(alias.notes.isEmpty())
    }

    @Test
    fun aCancelledServiceShowsItsRecordOnlyForLaterPayments() {
        val record = FollowUp("r", "netflix", BillingChannel.WEB, day(2026, 12, 10), day(2026, 12, 20), true)
        fun review(on: String, record: FollowUp, expenses: List<Expense> = emptyList(), text: String = "넷플릭스 17,000원 승인") =
            read("$text $on 09:12", expenses, listOf(record)).review
        assertEquals("r", review("12/20", record)?.id)
        assertEquals("r", review("12/15", record)?.id)
        assertNull(review("11/20", record), "해지를 신청하기 전의 결제다")
        assertNull(review("12/10", record))
        val checked = record.copy(outcome = Outcome.NO_CHARGE, checkedDay = day(2026, 12, 21))
        assertNull(review("12/21", checked))
        assertEquals("r", review("12/25", checked)?.id)
        for (outcome in listOf(Outcome.CHARGED, Outcome.RESOLVED)) assertNull(review("12/25", checked.copy(outcome = outcome)))
        // 남은 계정의 결제로 설명되면 재청구로 보지 않는다.
        val accounts = listOf(Expense("netflix", "넷플릭스", 17_000, 20), Expense("n2", "넷플릭스", 17_000, 18, service = "netflix", label = "부모님"))
        assertNull(review("12/18", record, accounts))
        // 해지한 계정을 합계에서 제외한 뒤에도 남은 계정의 결제를 달마다 재청구로 보지 않는다.
        val left = listOf(accounts[0].copy(excludedFrom = YearMonth.of(2027, 1)), accounts[1])
        fun later(expenses: List<Expense>) = read("넷플릭스 17,000원 승인 01/18 09:12", expenses, listOf(checked), day(2027, 1, 19)).review
        assertNull(later(left))
        assertEquals("r", later(left.take(1))?.id, "해지한 계정만 있으면 재청구일 수 있다")
        assertEquals("r", later(accounts.map { it.copy(excludedFrom = YearMonth.of(2027, 1)) })?.id, "둘 다 제외했으면 어느 결제도 남은 계정의 것이 아니다")
        // 예전에 제외한 계정이 있어도, 이번에 해지한 계정의 재청구를 놓치지 않는다.
        val old = accounts[0].copy(id = "a", day = 20, excludedFrom = YearMonth.of(2026, 7))
        for (id in listOf("0", "z")) assertEquals("r", review("12/20", record, listOf(old, accounts[0].copy(id = id)))?.id)
        assertEquals("r", review("12/12", record.copy(serviceId = "youtube"), text = "GOOGLE*YOUTUBE MUSIC 11,990원 승인")?.id, "YouTube Music의 해지도 YouTube 기록에 적는다")
        val unknown = read("넷플릭스 17,000원 승인", records = listOf(record))
        assertTrue("날짜를 확인" in unknown.reviewNote.orEmpty())
        assertEquals("2026년 12월 10일에 해지를 신청한 뒤에 결제됐어요. 명세서와 대조해 보세요.",
            read("넷플릭스 17,000원 승인 12/20 09:12", records = listOf(record)).reviewNote)
    }
}
