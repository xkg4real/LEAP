package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.*

/** 말투가 달라도 뜻이 분명하면 답하고, 기록에 없는 것은 합계로 얼버무리지 않는다. */
class ReadingTest {
    private val now = LocalDate.of(2026, 12, 26)
    private fun paid(id: String, date: LocalDate, amount: Long, shop: String) =
        Payment(id, "shop", amount, date.toEpochDay(), date.toEpochDay() * 86_400_000L, shop = shop)
    private val engine = Assistant(emptyList(), now.toEpochDay(), listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = LocalDate.of(2027, 1, 5).toEpochDay()),
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile", next = LocalDate.of(2027, 1, 25).toEpochDay())), demo = false,
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)),
        receipts = listOf(paid("a", LocalDate.of(2026, 10, 30), 1_000, "가게"), paid("b", LocalDate.of(2026, 11, 14), 41_000, "쿠팡"), paid("c", LocalDate.of(2026, 12, 22), 72_000, "쿠팡")),
        goals = listOf(GoalView("g", "여행 자금", "45만 원 남음")), advice = listOf(Advice("a", "예금 만기", "12월 29일에 만기예요", "보기")))
    private fun reply(text: String) = engine.respond(text, null).reply

    @Test fun looselyWordedQuestionsAreAnsweredAndShowHowTheyWereRead() {
        for (text in listOf("이번 달 얼마 나가?", "한달에 고정으로 빠지는 돈 다 합치면?", "매달 숨만 쉬어도 나가는 돈이 얼마지")) {
            val answer = reply(text)
            assertTrue(answer.understood && "68,500원" in answer.title, text)
        }
        assertTrue(reply("저번 달보다 많이 썼어?").title.contains("31,000원 늘었어요"))
        assertTrue(reply("뭐부터 챙겨야 돼?").run { title + detail }.contains("예금 만기"))
        assertTrue(reply("여행 자금 얼마나 남았어?").detail.contains("45만 원"))
        val loose = reply("매달 따박따박 나가는 돈 전부 더하면 얼마야?")
        assertNotNull(loose.readAs, "어떻게 읽었는지 보여 준다")
        assertNull(reply("이번 달 정기지출 얼마야?").readAs, "그대로 알아들은 질문에는 붙이지 않는다")
    }

    @Test fun anUnknownNameNeverGetsTheTotalOfSomethingElse() {
        for ((text, name) in listOf("수도세 얼마야?" to "수도세", "도시가스 요금 올랐어?" to "도시가스", "월세 언제 내?" to "월세", "배달음식에 얼마 썼어?" to "배달음식")) {
            val answer = reply(text)
            assertTrue(name in answer.title, "$text → ${answer.title}")
            assertFalse(Regex("68,500|55,000|13,500").containsMatchIn(answer.title + answer.detail), text)
        }
    }

    /** 하겠다는 말에는 방법 대신 해지할지 묻는 카드가 나온다. 방법을 묻는 말의 답은 그대로다. */
    @Test fun cancellingIsAskedForAnyServiceButNeverDone() {
        for (text in listOf("넷플릭스 끊고 싶은데", "넷플릭스 해지해줘")) assertEquals("netflix", reply(text).cancel?.serviceId, text)
        val other = reply("왓챠 어떻게 끊어?")
        assertEquals(AssistantLink.Guide("watcha"), other.link)
        assertNull(other.cancel)
    }

    @Test fun whatIsNotUnderstoodOffersQuestionsInsteadOfADeadEnd() {
        // 낸 돈을 물었으면 등록한 예정 금액으로 대신하지 않는다.
        assertEquals("12월 넷플릭스 결제 알림이 없어요", reply("넷플에 저번에 얼마나 줬는지 궁금하네").title)
        for (text in listOf("거기에 그때 얼마나 줬는지 궁금하네", "그거 좀 어떻게 해봐")) {
            val answer = reply(text)
            assertFalse(answer.understood, text)
            assertTrue(answer.choices.isNotEmpty(), text)
            assertTrue(answer.choices.all { reply(it).understood })
        }
    }
}
