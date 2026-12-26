package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlanAnswersTest {
    private val pay = BankPlan("pay", BankKind.SALARY, "개인 일정", 3_000_000L, 31)
    private val netflix = SampleCharge("netflix", "넷플릭스", 13_500, 23, false, 9_900)
    private val mobile = SampleCharge("mobile", "통신비", 29_000, 5, true, 33_000)
    private fun assistant(
        plans: List<BankPlan> = listOf(pay),
        charges: List<SampleCharge> = listOf(netflix, mobile),
    ) = Assistant(emptyList(), 20_000, charges, demo = false, bankPlans = plans)

    @Test fun monthlyComparisonUsesOnlyRegisteredSalaryAndRecurringExpenses() {
        val others = BankKind.entries.filterNot { it == BankKind.SALARY }.map {
            pay.copy(id = it.name, kind = it, amount = 900_000L)
        }
        val live = assistant(others + pay)
        val answer = live.answer(PAY_QUESTION)
        assertEquals(assistant().answer("월급에서 정기지출 빼면 얼마야?"), answer)
        assertEquals(answer, live.answer("이번 달 급여 대비 정기지출 비율 알려줘"))
        assertEquals(AssistantLink.Monthly, answer.link)
        assertEquals("정기지출을 빼면 2,957,500원 남아요", answer.title)
        assertTrue(answer.detail.contains("구독료 13,500원 · 고정비 29,000원"))
        assertTrue(answer.detail.contains("1.4%"))
        assertTrue(answer.detail.contains("예정액"))
        assertFalse(answer.detail.contains("개인 일정"))
        assertFalse(answer.detail.contains("900,000"))
        assertNull(answer.draft)
    }

    @Test fun fixedCostQuestionKeepsSubscriptionsSeparate() {
        val answer = assistant().answer("월급에서 고정비 빼면 얼마 남아?")
        assertEquals("고정비를 빼면 2,971,000원 남아요", answer.title)
        assertTrue(answer.detail.contains("구독료 13,500원까지 빼면 2,957,500원"))
        assertEquals(assistant().answer(PAY_QUESTION), assistant().answer("월급에서 정기지출을 제외하면 얼마가 남아?"))
        assertEquals(AssistantLink.Fixed, assistant(charges = listOf(netflix)).answer("월급에서 고정비 빼면 얼마 남아?").link)
        assertEquals(AssistantLink.BankPlans, assistant(plans = emptyList()).answer("월급에서 고정비 빼면 얼마 남아?").link)
        assertNull(assistant().answer("월급에서 커피값 빼면 얼마 남아?").link)
    }

    @Test fun unusedSubscriptionsAreNeverClaimedWithoutUsageData() {
        for (question in listOf("사용하지 않는 구독이 있어?", "안 쓰는 구독 있어?", "요즘 안 보는 구독 뭐야?")) {
            val answer = assistant().answer(question)
            assertEquals("실제 이용 여부는 알 수 없어요", answer.title, question)
            assertTrue(answer.detail.contains("넷플릭스 · 월 13,500원"))
            assertFalse(answer.detail.contains("통신비"))
        }
        assertEquals("등록한 구독이 없어요", assistant(charges = listOf(mobile)).answer("안 쓰는 구독 있어?").title)
        assertNull(assistant().answer("안 쓰는 구독 해지해줘").link)
    }

    @Test fun missingSchedulesAreNotZeroAndNegativeGapsAreExplicit() {
        val noPay = assistant(plans = emptyList()).answer(PAY_QUESTION)
        assertEquals(AssistantLink.BankPlans, noPay.link)
        val noExpense = assistant(charges = emptyList()).answer(PAY_QUESTION)
        assertEquals(AssistantLink.Monthly, noExpense.link)
        for (answer in listOf(noPay, noExpense)) assertFalse((answer.title + answer.detail).any { it.isDigit() })
        assertTrue(assistant(listOf(pay.copy(amount = 42_500))).answer(PAY_QUESTION).title.contains("같아요"))
        val gap = assistant(listOf(pay.copy(amount = 40_000))).answer(PAY_QUESTION)
        assertTrue(gap.title.contains("2,500원 많아요"))
        assertTrue(gap.detail.contains("106.3%"))
        val big = assistant(listOf(pay, pay.copy(id = "b", amount = 9_999_999_999L))).answer(PAY_QUESTION)
        assertTrue(big.title.contains("10,002,957,499원"))
    }

    @Test fun annualCostAndHypotheticalSavingsAreScopedAndCannotCancel() {
        val youtube = SampleCharge("youtube", "YouTube Premium", 14_900, 8, false, 5_000)
        val live = assistant(charges = listOf(netflix, mobile, youtube))
        assertTrue(live.answer(YEAR_QUESTION).title.contains("340,800원"))
        val answer = live.answer("넷플릭스 해지하면 1년에 얼마 아껴?")
        assertEquals(AssistantLink.Guide("netflix"), answer.link)
        assertTrue(answer.title.contains("월 13,500원"))
        assertTrue(answer.detail.contains("162,000원"))
        assertTrue(answer.detail.contains("신청하거나 일정을 바꾸지 않았어요"))
        assertFalse(answer.detail.contains("14,900원"))
        assertEquals(AssistantLink.Guide("youtube"), live.answer("유튜브 프리미엄 끊으면 얼마나 아낄 수 있어?").link)
        assertEquals(AssistantLink.Subscriptions, live.answer("클로드 해지하면 얼마 아껴?").link)
        assertTrue(assistant(charges = listOf(mobile)).answer(YEAR_QUESTION).title.contains("없어요"))
        val large = List(5) { netflix.copy(id = "x$it", amount = 100_000_000) }
        assertTrue(assistant(charges = large).answer("연간 구독료").title.contains("6,000,000,000원"))
    }

    @Test fun partialOrUntrustedRequestsNeverRevealTheMonthlyPlan() {
        val live = assistant()
        for (question in listOf(
            "지난달 월급에서 정기지출 빼면 얼마 남아?", "월급에서 정기지출 빼고 전부 송금해",
            "월급에서 정기지출 빼면 얼마 남아? 적금 포함", "연간 구독료 알려주고 넷플릭스 해지해줘",
            "디즈니 해지하면 얼마 아껴?", "넷플릭스랑 유튜브 해지하면 얼마 아껴?",
            "넷플릭스 해지하면 얼마 아껴? 123-456-789", "OTP 1234 월급 얼마야?",
            "연간 구독료".padEnd(IntentModel.MAX_LENGTH + 1),
        )) {
            val answer = live.answer(question)
            assertNull(answer.link, question)
            assertNull(answer.draft, question)
            assertFalse((answer.title + answer.detail).any { it.isDigit() }, question)
        }
    }

    @Test fun legacyBankLabelsWithIdsAreNotEchoedInChat() {
        val reply = assistant(listOf(pay.copy(label = "123-456-789"))).answer("월급 얼마야?")
        assertFalse(reply.detail.contains("123-456"))
        assertTrue(reply.detail.contains("월급 · 3,000,000원"))
    }
}
