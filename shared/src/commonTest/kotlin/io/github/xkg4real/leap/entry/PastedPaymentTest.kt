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
            "넷플릭스 13,500원 승인 12/05 09:12 청구 12/20" to "2026-12-05",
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
            "인증번호 123456" to "끝난 결제", "내일 저녁에 만나요" to "끝난 결제",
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
        assertTrue("포함된 구독" in read(text, listOf(netflix.copy(amount = 0, day = 1))).matches.single().note)
        val excluded = read(text, listOf(netflix.copy(excludedFrom = YearMonth.of(2026, 11)))).matches.single()
        assertEquals("열기" to false, excluded.action to excluded.changes)
        assertTrue(read(text, listOf(Expense("tving", "티빙", 17_000, 20))).matches.isEmpty())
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
        fun review(on: String, record: FollowUp, expenses: List<Expense> = emptyList()) =
            read("넷플릭스 17,000원 승인 $on 09:12", expenses, listOf(record)).review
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
        val unknown = read("넷플릭스 17,000원 승인", records = listOf(record))
        assertTrue("날짜를 확인" in unknown.reviewNote.orEmpty())
        assertEquals("2026년 12월 10일에 해지를 신청한 뒤에 결제됐어요. 명세서와 대조해 보세요.",
            read("넷플릭스 17,000원 승인 12/20 09:12", records = listOf(record)).reviewNote)
    }
}
