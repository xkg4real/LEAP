package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantScopeTest {
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 5)
    private val savings = BankPlan("saving", BankKind.SAVINGS, "여행 적금", 500_000, 7, eventId = "one")
    private val cma = BankPlan("cma", BankKind.CMA, "여유 자금", 300_000, 8)
    private val transfer = BankPlan("other", BankKind.TRANSFER, "정기이체", 900_000, 10)
    private val plans = listOf(salary, savings, cma, transfer)
    private val charge = SampleCharge("mobile", "통신비", 600_000, 15, true, 590_000)
    private val goal = "여행 경비" to "확인한 금액 520,000원"
    private fun context(key: String, selected: Pair<String, String>? = goal) = AssistantContext(
        AssistantScope.from(key), emptyList(), listOf(charge), emptyList(), DetectionAccess.PAUSED,
        emptyList(), plans, selected,
    )

    @Test fun eachSpaceProjectsOnlyItsOwnDataAndPrompts() {
        val expected = mapOf(
            "bank" to listOf(salary, transfer), "savings" to listOf(savings), "asset" to listOf(cma),
        )
        for ((key, permitted) in expected) {
            val data = context(key)
            assertEquals(permitted, data.plans)
            assertNull(data.samples)
            assertNull(data.goal)
            assertEquals(DetectionAccess.READY, data.access)
            val engine = data.engine(20_000, false)
            for (prompt in data.prompts) assertEquals(AssistantLink.BankPlans, engine.answer(prompt).link, prompt)
        }
        val expense = context("expense")
        assertEquals(emptyList<BankPlan>(), expense.plans)
        assertEquals(listOf(charge), expense.samples)
        assertNull(expense.goal)
        assertEquals(DetectionAccess.PAUSED, expense.access)
        assertTrue(expense.engine(20_000, false).answer(expense.prompts.first()).title.contains("600,000원"))
        val all = context("")
        assertEquals(plans, all.plans)
        assertEquals(listOf(charge), all.samples)
        assertNull(all.goal)
    }

    @Test fun otherScopesDoNotDiscloseAmountsOrCreateNavigationActions() {
        for ((key, question) in listOf(
            "savings" to "월급 얼마야?", "asset" to BANK_QUESTION, "bank" to "CMA 이체 얼마야?",
            "expense" to "은행 일정 알려줘", "expense" to PAY_QUESTION, "expense" to "적금 납입일", "savings" to "이번 달 정기지출 얼마야?",
            "goal:g1" to "구독료 1년이면 얼마야?", "goal:" to "목표 진행 상황 보여줘",
            "missing" to "이번 달 정기지출 얼마야?", "bank" to "적금 납입액 얼마야?",
        )) {
            val engine = context(key).engine(20_000, false)
            for (prompt in listOf(question, PLAN_QUESTION)) {
                val answer = engine.answer(prompt)
                assertNull(answer.link, prompt)
                assertNull(answer.plan, prompt)
                assertFalse((answer.title + answer.detail).any { it.isDigit() }, prompt)
            }
        }
    }

    @Test fun goalScopeUsesOnlyTheLocalSummaryAndFailsClosedWhenMissing() {
        val data = context("goal:abc")
        assertTrue(data.plans.isEmpty())
        assertNull(data.samples)
        assertEquals(goal, data.goal)
        val prompt = data.prompts.first()
        assertEquals(Reply(goal.first, goal.second), data.engine(20_000, false).answer(prompt))
        val missing = context("goal:abc", null).engine(20_000, false)
        assertTrue(missing.answer(prompt).title.contains("찾을 수 없어요"))
        assertNull(context("goal:abc", "PIN 5445" to "금액").goal)
    }

    @Test fun monthlyGoalTargetComesOnlyFromTheSelectedGoal() {
        val question = "목표 금액을 달성하려면 매월 얼마를 저축해야 해?"
        assertEquals(Reply(goal.first, goal.second), context("goal:abc").engine(20_000, false).answer(question))
        // 전체 범위에서는 목표를 대신 고르거나 금액을 지어내지 않는다.
        val all = context("").engine(20_000, false).answer(question)
        assertEquals(AssistantLink.Goals, all.link)
        assertFalse((all.title + all.detail).any { it.isDigit() })
        assertNull(context("savings").engine(20_000, false).answer(question).link)
        assertEquals(Topic.Goal, context("goal:abc").engine(20_000, false).respond(question, null).topic)
    }

    @Test fun allocationsUseConfirmedSchedulesOnceAndExcludeOtherTransfersAndGoalProgress() {
        val answer = context("").engine(20_000, false).answer(PLAN_QUESTION)
        assertEquals(AssistantLink.Monthly, answer.link)
        assertEquals(MonthlyPlan(3_000_000, 600_000, 500_000, 300_000), answer.plan)
        assertEquals(1_600_000L, answer.plan!!.unallocated)
        assertTrue(answer.detail.contains("생활비·변동지출"))
        assertTrue(answer.detail.contains("실제 잔액"))
        val duplicates = plans + savings + savings.copy(id = "also-linked", kind = BankKind.CMA)
        val engine = Assistant(emptyList(), 20_000, listOf(charge, charge), false, bankPlans = duplicates)
        assertEquals(answer, engine.answer("이번 달 자금 계획 보여줘"))
        for (question in listOf("지난달 자금 계획", "이번 달 자금 계획 보여주고 이체해", "PIN 1234 $PLAN_QUESTION")) {
            assertNull(engine.answer(question).plan, question)
        }
    }

    @Test fun missingPaymentsAreNotInventedAndShortfallsStayNegative() {
        fun reply(items: List<BankPlan>, charges: List<SampleCharge> = listOf(charge)) =
            Assistant(emptyList(), 20_000, charges, false, bankPlans = items).answer(PLAN_QUESTION)
        assertNull(reply(listOf(cma)).plan)
        assertNull(reply(plans, emptyList()).plan)
        val plan = reply(listOf(salary.copy(amount = 500_000))).plan!!
        assertNull(plan.savings)
        assertNull(plan.cma)
        assertEquals(-100_000L, plan.unallocated)
    }
}
