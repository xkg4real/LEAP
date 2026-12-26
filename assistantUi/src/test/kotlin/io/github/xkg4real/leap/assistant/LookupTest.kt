package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

/** 대상과 물은 것을 나눠 읽어 등록한 기록으로 계산한 답. 금액은 손으로 계산해 적었다. */
class LookupTest {
    private val now = LocalDate.of(2026, 12, 26)
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun paid(id: String, month: Int, date: Int, amount: Long, shop: String) =
        day(2026, month, date).let { Payment(id, "shop", amount, it, it * 86_400_000L, shop = shop) }
    private val engine = Assistant(emptyList(), now.toEpochDay(), listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = day(2027, 1, 5)),
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile", next = day(2027, 1, 25)),
        SampleCharge("h", "헬스장", 50_000, 7, false, 50_000, service = CUSTOM_SERVICE, next = day(2027, 1, 7))), demo = false,
        bankPlans = listOf(BankPlan("s", BankKind.SALARY, "월급", 3_000_000, 25), BankPlan("t", BankKind.SAVINGS, "여행 적금", 500_000, 10)),
        receipts = listOf(paid("1", 11, 14, 41_000, "쿠팡"), paid("2", 11, 20, 6_100, "스타벅스"), paid("3", 12, 20, 5_600, "스타벅스"), paid("4", 12, 22, 72_000, "쿠팡")),
        assets = listOf(AssetBalance("정기예금", AssetKind.DEPOSIT, 1_200_000, now.toEpochDay(), maturity = day(2026, 12, 29)), AssetBalance("전세 대출", AssetKind.LOAN, 6_000_000, now.toEpochDay())))

    private fun ask(text: String, after: Topic? = null) = engine.respond(text, after)
    private fun check(vararg expected: Pair<String, String>) = expected.forEach { (question, answer) ->
        ask(question).reply.let { assertTrue("$question → ${it.title}\n${it.detail}", answer in "${it.title}\n${it.detail}") } }

    @Test fun severalMonthsAreMultipliedAndTwelveIsNotTwo() = check(
        "헬스장 반년이면 얼마야" to "300,000원", "적금 석 달이면 얼마야" to "1,500,000원", "헬스장 열두 달이면 얼마야" to "600,000원", "헬스장 두 달 치 얼마야" to "100,000원")

    @Test fun whatWasSaidToLeaveOutIsLeftOut() = check(
        "헬스장 빼면 정기결제 얼마야" to "월 68,500원", "헬스장 말고 구독 얼마야" to "월 13,500원", "가진 돈에서 대출 빼면 얼마야" to "-4,800,000원",
        "예금으로 대출 갚으면 얼마 남아" to "4,800,000원 남아요")

    @Test fun datesAndRangesFollowTheRegisteredSchedule() = check(
        "1월 1일부터 10일까지 나갈 돈 얼마야" to "63,500원", "다음 주에 뭐 나가" to "넷플릭스", "내년 1월에 나갈 정기결제 얼마야" to "118,500원", "12월 22일에 뭐로 돈 나갔지" to "쿠팡 · 72,000원")

    @Test fun shopsAreAddedOnlyFromSavedNotices() = check(
        "쿠팡 11월 12월 더하면 얼마야" to "113,000원", "스타벅스 두 달 합치면 얼마 썼어" to "11,700원", "지난달에 돈 제일 많이 쓴 곳" to "쿠팡")

    @Test fun aMisspeltOwnNameIsReadButAnotherNameIsNot() {
        check("헬쓰장 얼마야" to "50,000원")
        assertFalse("50,000원" in ask("헬스복 얼마야").reply.title)
        assertEquals("헬스장비 견적", mend("헬스장비 견적", listOf("헬스장")))
        assertEquals("수영장", mend("수영장", listOf("헬스장")))
    }

    @Test fun aFollowUpMeansTheItemJustAnswered() {
        val top = ask("제일 비싼 구독 뭐야")
        assertTrue(top.reply.title, "헬스장" in top.reply.title)
        assertTrue("7일" in ask("그건 언제 나가", top.topic).reply.let { it.title + it.detail })
        val next = ask("다음 결제 뭐야")
        assertTrue(next.reply.title, "넷플릭스" in next.reply.title)
        assertTrue("헬스장" in ask("그다음은?", next.topic).reply.title)
    }

    @Test fun reviewsAndCancellationsAreNotReadAsAmounts() {
        assertEquals("오늘 확인할 구독이 없어요", ask("오늘 확인할 구독은?").reply.title)
        for (text in listOf("해지 기록 보여줘", "넷플릭스 해지 방법 알려줘", "지난달 내과 얼마 썼어?")) assertFalse(text, Regex("[0-9]원").containsMatchIn(ask(text).reply.title))
    }
}
