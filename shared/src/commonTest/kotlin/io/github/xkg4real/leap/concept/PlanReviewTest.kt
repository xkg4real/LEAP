package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanReviewTest {
    private val today = LocalDate.of(2027, 1, 16)
    private fun notice(id: String, date: LocalDate, amount: Long = 500_000) =
        BankEvent(id, "bank", BankKind.TRANSFER, amount, date.toEpochDay(), date.toEpochDay() * 86_400_000, false)

    private val source = notice("original", LocalDate.of(2026, 12, 14))
    private val current = notice("current", today.minusDays(2))
    private val plan = BankPlan("trip", BankKind.TRANSFER, "여행 적금", 700_000, 14, eventId = source.id)

    private fun review(
        events: List<BankEvent> = listOf(source, current),
        plans: List<BankPlan> = listOf(plan),
        hidden: Set<String> = emptySet(),
        now: LocalDate = today,
    ) = planReviews(bankHistory(events, plans, hidden), plans, now)

    @Test fun originalAmountAfterIncreaseNeedsReviewButNeverMarksPlanPaid() {
        assertEquals(listOf(current), review()[plan.id]?.notices)
        assertEquals("미확인", plan.status(today))
        assertTrue(review(listOf(source, current.copy(amount = plan.amount))).isEmpty())
        assertTrue(review(listOf(source, current.copy(amount = 460_000))).isEmpty())
        assertTrue(review(plans = listOf(plan.copy(checkedMonth = "2027-01"))).isEmpty())
        assertEquals(1, review(plans = listOf(plan.copy(checkedMonth = "2026-12"))).size)
    }

    @Test fun aMissingOrHiddenSideLeavesNoEvidence() {
        assertTrue(review(listOf(source)).isEmpty())
        assertTrue(review(listOf(current)).isEmpty())
        assertTrue(review(hidden = setOf("bank:original")).isEmpty())
        assertTrue(review(hidden = setOf("bank:current")).isEmpty())
        assertTrue(review(plans = listOf(plan.copy(eventId = null))).isEmpty())
    }

    @Test fun differentBankDirectionKindAndUnrelatedWithdrawalsDoNotMatch() {
        for (other in listOf(current.copy(source = "other"), current.copy(incoming = true),
            current.copy(kind = BankKind.SAVINGS))) {
            assertTrue(review(listOf(source, other)).isEmpty())
        }
        assertTrue(review(listOf(source.copy(incoming = true), current)).isEmpty())
        for (kind in BankKind.entries) {
            val result = review(listOf(source.copy(kind = kind), current.copy(kind = kind)), listOf(plan.copy(kind = kind)))
            assertEquals(kind in listOf(BankKind.SAVINGS, BankKind.TRANSFER, BankKind.CMA), result.isNotEmpty())
        }
    }

    @Test fun bothOldAndNewAmountsRemainSeparateAndHidingOneRemovesItFromReview() {
        val raised = notice("raised", today, plan.amount)
        val records = listOf(source, current, raised)
        assertEquals(listOf(raised, current), review(records)[plan.id]?.notices)
        assertTrue(review(records, hidden = setOf("bank:current")).isEmpty())
        assertEquals(listOf(current), review(records, hidden = setOf("bank:raised"))[plan.id]?.notices)
        val another = raised.copy(id = "another", atMillis = raised.atMillis + 30_000)
        assertEquals(listOf(another, raised), review(listOf(source, raised, another))[plan.id]?.notices)
        assertTrue(review(listOf(source, raised, raised)).isEmpty())
    }

    @Test fun aCompetingSchedulePreventsAttributionEvenIfAlreadyConfirmed() {
        val other = plan.copy(id = "rent", amount = current.amount, day = 16, eventId = null)
        assertTrue(review(plans = listOf(plan, other)).isEmpty())
        assertTrue(review(plans = listOf(plan, other.copy(checkedMonth = "2027-01"))).isEmpty())
        assertTrue(review(plans = listOf(plan, other.copy(eventId = current.id))).isEmpty())
        val raised = notice("raised", today, plan.amount)
        assertTrue(review(listOf(source, current, raised), listOf(plan, other.copy(amount = raised.amount))).isEmpty())
        val different = source.copy(id = "second", source = "otherBank")
        assertEquals(setOf(plan.id), review(listOf(source, current, different),
            listOf(plan, other.copy(eventId = different.id))).keys)
    }

    @Test fun identicalPlansAndOppositeSideAlreadyAssignedToAnotherPlanAreExcluded() {
        val second = source.copy(id = "second")
        assertTrue(review(listOf(source, second, current), listOf(plan, plan.copy(id = "other", eventId = second.id))).isEmpty())
        val opposite = current.copy(id = "in", source = "broker", kind = BankKind.CMA, incoming = true)
        val other = plan.copy(id = "cma", eventId = opposite.id, amount = opposite.amount, kind = opposite.kind)
        assertTrue(review(listOf(source, current, opposite), listOf(plan, other)).isEmpty())
    }

    @Test fun compareAdjacentMonthsOnlyRespectingDueDateAndToday() {
        assertEquals(1, review(listOf(source, notice("early", today.minusDays(4)))).size)
        assertTrue(review(listOf(source, notice("earlier", today.minusDays(5)))).isEmpty())
        assertTrue(review(now = today.minusDays(3)).isEmpty())
        assertTrue(review(listOf(source, notice("old", today.minusMonths(1)))).isEmpty())
        assertTrue(review(listOf(notice("original", today.minusMonths(2)), current)).isEmpty())
        assertTrue(review(listOf(notice("original", LocalDate.of(2026, 12, 17)), current)).isEmpty())
    }

    @Test fun aPlanForTheThirtyFirstUsesTheLastDayOfFebruary() {
        for (year in listOf(2027, 2028)) {
            val jan = LocalDate.of(year, 1, 31)
            val feb = jan.plusMonths(1)
            val monthEnd = plan.copy(day = 31)
            val seen = notice("february", feb)
            assertEquals(listOf(seen), review(listOf(notice("original", jan), seen), listOf(monthEnd), now = feb)[plan.id]?.notices)
            assertEquals(31, monthEnd.day)
        }
    }
}
