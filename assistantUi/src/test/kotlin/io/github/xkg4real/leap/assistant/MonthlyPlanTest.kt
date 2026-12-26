package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import org.junit.Assert.*
import org.junit.Test

class MonthlyPlanTest {
    private val allocated = listOf(
        BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 5),
        BankPlan("saving", BankKind.SAVINGS, "여행 적금", 500_000, 7, eventId = "one"),
        BankPlan("cma", BankKind.CMA, "여유 자금", 300_000, 8),
        BankPlan("other", BankKind.TRANSFER, "정기이체", 900_000, 10),
    )
    private val charge = SampleCharge("mobile", "통신비", 600_000, 15, true, 590_000)
    private fun plan(plans: List<BankPlan>) = Assistant(emptyList(), 20_000, listOf(charge), demo = false, bankPlans = plans)

    @Test fun allocationsUseConfirmedSchedulesOnceAndExcludeOtherTransfersAndGoalProgress() {
        val answer = plan(allocated).answer(PLAN_QUESTION)
        assertEquals(AssistantLink.Monthly, answer.link)
        assertEquals(MonthlyPlan(3_000_000, 600_000, 500_000, 300_000), answer.plan)
        assertEquals(1_600_000L, answer.plan!!.unallocated)
        assertTrue(answer.detail.contains("생활비·변동지출"))
        assertTrue(answer.detail.contains("실제 잔액"))
        val savings = allocated[1]
        val duplicates = allocated + savings + savings.copy(id = "also-linked", kind = BankKind.CMA)
        val engine = Assistant(emptyList(), 20_000, listOf(charge, charge), false, bankPlans = duplicates)
        assertEquals(answer, engine.answer("이번 달 자금 계획 보여줘"))
        for (question in listOf("지난달 자금 계획", "이번 달 자금 계획 보여주고 이체해", "PIN 1234 $PLAN_QUESTION")) {
            assertNull(question, engine.answer(question).plan)
        }
    }

    @Test fun missingPaymentsAreNotInventedAndShortfallsStayNegative() {
        fun reply(items: List<BankPlan>, charges: List<SampleCharge> = listOf(charge)) =
            Assistant(emptyList(), 20_000, charges, false, bankPlans = items).answer(PLAN_QUESTION)
        assertNull(reply(listOf(allocated[2])).plan)
        assertNull(reply(allocated, emptyList()).plan)
        val plan = reply(listOf(allocated[0].copy(amount = 500_000))).plan!!
        assertNull(plan.savings)
        assertNull(plan.cma)
        assertEquals(-100_000L, plan.unallocated)
    }
}
