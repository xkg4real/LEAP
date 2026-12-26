package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BankAnswersTest {
    private val today = LocalDate.of(2028, 2, 19).toEpochDay()
    private val salary = BankPlan("s", BankKind.SALARY, "기본급", 3_100_000L, 25, checkedMonth = "2028-02")
    private val plans = listOf(
        salary,
        BankPlan("a", BankKind.SAVINGS, "여행 적금", 300_000L, 31),
        BankPlan("b", BankKind.CMA, "비상금", 200_000L, 3, eventId = "internal-id"),
        BankPlan("c", BankKind.TRANSFER, "생활비", 570_000L, 21),
    )
    private val charges = listOf(SampleCharge("netflix", "넷플릭스", 13_500, 23, false, 13_500))
    private fun assistant(items: List<BankPlan>) = Assistant(emptyList(), today, charges, demo = false, bankPlans = items)
    private val live = assistant(plans)

    @Test fun eachKindUsesOnlyRegisteredSchedulesAndClampsShortMonths() {
        val questions = mapOf(
            "이번 달 월급 얼마야?" to "25일  기본급 · 3,100,000원",
            "급여일은 언제야?" to "25일  기본급 · 3,100,000원",
            "적금 납입일" to "29일  여행 적금 · 300,000원",
            "CMA 이체 얼마야?" to "3일  비상금 · 200,000원",
            "정기이체 일정" to "21일  생활비 · 570,000원",
        )
        for ((question, line) in questions) {
            val answer = live.answer(question)
            assertEquals(AssistantLink.BankPlans, answer.link, question)
            assertEquals(line, answer.detail.lines().first(), question)
            assertEquals(2, answer.detail.lines().size)
            assertTrue(answer.title.contains("예정"))
            assertTrue(answer.detail.contains("실제 입출금은 은행에서 확인"))
            assertFalse(answer.detail.contains("internal-id"))
            assertNull(answer.draft)
        }
    }

    @Test fun totalsAreLimitedToOneKindAndNeverChangeExpenseOrSavingsAdvice() {
        val bonus = salary.copy(id = "second", amount = 3_000_000_000L, day = 1)
        val withBonus = assistant(plans + bonus)
        assertEquals("2월 월급 예정 3,003,100,000원", withBonus.answer("급여 합계").title)
        val overview = withBonus.answer(BANK_QUESTION)
        assertEquals("2월 입출금 일정 5건", overview.title)
        assertEquals(overview, withBonus.answer("이번 달 은행 일정 알려줘"))
        assertTrue(overview.detail.startsWith("1일  월급"))
        assertFalse(overview.detail.contains("넷플릭스"))
        val ordinary = assistant(emptyList())
        for (question in listOf("이번 달 정기지출 얼마야?", "지출을 줄이려면?", "다음 결제는 언제야?")) {
            assertEquals(ordinary.answer(question), withBonus.answer(question), question)
        }
    }

    @Test fun genericDepositAndWithdrawalPlansStaySeparateFromSalarySavingsAndTransfers() {
        val deposit = BankPlan("d", BankKind.DEPOSIT, "기타 입금 일정", 40_000L, 10)
        val withdrawal = BankPlan("w", BankKind.WITHDRAWAL, "기타 출금 일정", 30_000L, 11)
        val items = listOf(salary, deposit, withdrawal)
        val mixed = assistant(items)
        val missing = mixed.answer("적금 납입일 알려줘")
        assertTrue(missing.title.contains("등록한 적금 납입 일정이 없어요"))
        assertFalse(missing.detail.contains("3,100,000원"))
        assertEquals("2월 월급 예정 3,100,000원", mixed.answer("월급 얼마야?").title)
        assertTrue(mixed.answer("정기이체 일정").title.contains("등록한 정기이체 일정이 없어요"))
        assertEquals("2월 기타 입금 예정 40,000원", mixed.answer("기타 입금 일정").title)
        assertEquals("2월 기타 출금 예정 30,000원", mixed.answer("기타 출금 일정").title)
        assertEquals("2월 입출금 일정 3건", mixed.answer(BANK_QUESTION).title)
        assertTrue(bankPrompts(emptyList()).isEmpty())
        assertEquals(4, bankPrompts(plans + salary).size)
        for (question in bankPrompts(plans + items)) assertEquals(AssistantLink.BankPlans, live.answer(question).link, question)
    }

    @Test fun unsupportedScopesAccountQueriesAndActionsRevealNoPlans() {
        for (question in listOf(
            "지난달 월급 얼마야?", "다음 달 적금 납입일", "오늘 CMA 이체 얼마야?", "농협 적금 납입일",
            "월급이랑 적금 얼마야?", "월급에서 정기지출 빼고 이체해 줘", "월급 입금됐어?",
            "적금 추천해줘", "적금 해지해줘", "CMA 이체",
            "월급 얼마야?".padEnd(IntentModel.MAX_LENGTH + 1),
        )) {
            val answer = live.answer(question)
            assertNull(answer.link, question)
            assertNull(answer.draft, question)
            assertFalse((answer.title + answer.detail).any { it.isDigit() }, question)
        }
        // 등록해 달라는 말에는 말하는 방법을 알려 준다. 적어 둔 금액은 꺼내지 않는다.
        for ((question, title) in listOf("정기이체 등록해줘" to "무엇을 어떻게 바꿀지 알려 주세요", "정기이체 일정 변경해줘" to "무엇을 어떻게 바꿀지 알려 주세요")) {
            val answer = live.answer(question)
            assertEquals(title, answer.title)
            for (plan in plans) assertFalse(won(plan.amount) in answer.detail, question)
        }
        // A balance is not a transfer plan. Without a recorded amount the answer has no number.
        val balance = live.answer("CMA 잔액 얼마야?")
        assertEquals("기록한 CMA 금액이 없어요" to AssistantLink.Assets, balance.title to balance.link)
        assertFalse(balance.detail.any { it.isDigit() })
    }
}
