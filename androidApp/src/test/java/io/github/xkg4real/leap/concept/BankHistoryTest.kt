package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind.*
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class BankHistoryTest {
    private fun day(date: String) = LocalDate.parse(date).toEpochDay()
    private fun savings(date: String) = BankEvent(
        id = date, source = "bank", kind = SAVINGS, amount = 500_000L, day = day(date),
        atMillis = day(date) * 86_400_000L, incoming = false,
    )
    private val plan = BankPlan("plan", SAVINGS, "여행 적금", 500_000L, day = 31)

    @Test fun walkthroughParsesAllSevenNotificationsAndShowsNewestFirst() {
        val journal = bankExample(day("2026-12-20"))
        val events = journal.bankEvents
        assertEquals(7, events.map { it.id }.distinct().size)
        assertEquals(listOf(SALARY, SAVINGS, CMA, SALARY, SAVINGS, TRANSFER, CMA), events.map { it.kind })
        assertEquals(listOf(3_150_000L, 500_000L, 300_000L, 3_210_000L, 500_000L, 300_000L, 300_000L),
            events.map { it.amount })
        assertEquals(listOf(true, false, true, true, false, false, true), events.map { it.incoming })
        assertTrue(journal.payments.isEmpty())
        val rows = bankHistory(events, emptyList())
        assertEquals(events.reversed(), rows.map { it.event })
        assertEquals(listOf(events[2], events[1], events[0]), rows.mapNotNull { it.previous })
        assertEquals(events[5], rows.first().opposite)
        assertTrue(rows.all { it.linked == null && it.similar == null })
    }

    @Test fun onlySalaryAllowsVariableAmountsAndOnlyOneMatchingPriorEventCounts() {
        val old = savings("2026-12-15")
        val current = savings("2027-01-15")
        fun prior(vararg candidates: BankEvent) =
            bankHistory(candidates.toList() + current, emptyList()).first().previous
        assertEquals(old, prior(old))
        assertNull(prior(old.copy(amount = old.amount + 1)))
        assertNull(prior(old.copy(source = "other")))
        assertNull(prior(old.copy(incoming = true)))
        assertNull(prior(old.copy(kind = TRANSFER)))
        assertNull(prior(old, savings("2026-12-16")))
        val salary = old.copy(kind = SALARY, incoming = true, amount = 3_000_000L)
        val raise = current.copy(kind = SALARY, incoming = true, amount = 3_200_000L)
        assertEquals(salary, bankHistory(listOf(raise, salary), emptyList()).first().previous)
    }

    @Test fun recurrenceRequiresAdjacentMonthsAndAtMostFourDaysOfDrift() {
        fun repeats(first: String, second: String) =
            bankHistory(listOf(savings(first), savings(second)), emptyList()).first().previous != null
        assertTrue(repeats("2027-02-05", "2027-03-01")) // 24 days
        assertTrue(repeats("2027-01-15", "2027-02-19")) // 35 days
        assertTrue(repeats("2027-01-31", "2027-02-28"))
        assertFalse(repeats("2027-02-06", "2027-03-01"))
        assertFalse(repeats("2027-01-15", "2027-02-20"))
        assertFalse(repeats("2027-02-15", "2027-03-20")) // 33 days, but five days of drift
        assertFalse(repeats("2027-01-01", "2027-01-31"))
        assertFalse(repeats("2027-01-31", "2027-03-01"))
    }

    @Test fun aUniqueOppositeAcrossAppsWithinTwoMinutesSharesOneLinkedPlan() {
        val out = savings("2027-02-28").copy(kind = TRANSFER)
        val into = out.copy(id = "in", source = "brokerage", kind = CMA, incoming = true,
            atMillis = out.atMillis + 120_000L)
        val events = listOf(out, into)
        for (event in events) {
            val linked = plan.copy(kind = event.kind, eventId = event.id)
            val rows = bankHistory(events, listOf(linked))
            assertEquals(listOf(out, into), rows.map { it.opposite })
            assertTrue(rows.all { it.linked == linked && it.similar == null })
        }
        fun unpaired(vararg others: BankEvent) =
            bankHistory(others.toList() + out, emptyList()).all { it.opposite == null }
        assertTrue(unpaired(into.copy(atMillis = into.atMillis + 1)))
        assertTrue(unpaired(into.copy(amount = out.amount - 1)))
        assertTrue(unpaired(into.copy(incoming = false)))
        assertTrue(unpaired(into, into.copy(id = "another", atMillis = into.atMillis - 1)))
    }

    @Test fun hidingOneSideCannotTurnItsCounterpartIntoASecondPlan() {
        val model = ConceptModel().apply { reset(Scenario.BANK) }
        val out = model.bankRows.single { it.event.kind == TRANSFER }
        val into = requireNotNull(out.opposite)
        val saved = BankPlan("transfer", TRANSFER, "CMA 이체", into.amount, day = 17, eventId = out.event.id)
        model.saveBankPlan(saved) {}
        model.hideBank(out.event)
        assertFalse(model.bankRows.any { it.event == out.event })
        val visible = model.bankRows.single { it.event == into }
        assertNull(visible.opposite)
        assertEquals(saved, visible.linked)

        val duplicate = saved.copy(id = "deposit", kind = CMA, eventId = into.id)
        model.saveBankPlan(duplicate) { error("A linked transfer must not be registered twice") }
        assertEquals(listOf(saved), model.state.bankPlans)
        val edited = saved.copy(label = "증권 계좌 이체")
        model.saveBankPlan(edited) {}
        assertEquals(listOf(edited), model.state.bankPlans)
    }

    @Test fun similarityGivesHintsWithoutLinkingOrCheckingThePlan() {
        fun hint(event: BankEvent, vararg plans: BankPlan): BankPlan? {
            val row = bankHistory(listOf(event), plans.toList()).single()
            assertNull(row.linked)
            assertNull(row.similar?.checkedMonth)
            return row.similar
        }
        val close = savings("2027-02-26")
        assertEquals(plan, hint(close, plan))
        assertNull(hint(savings("2027-02-25"), plan))
        assertNull(hint(close.copy(amount = 499_999L), plan))
        assertNull(hint(close, plan, plan.copy(id = "another")))
        val salary = plan.copy(kind = SALARY, label = "월급", amount = 3_200_000L)
        fun pay(date: String) = savings(date).copy(kind = SALARY, incoming = true, amount = 3_000_000L)
        assertEquals(salary, hint(pay("2027-02-24"), salary))
        assertNull(hint(pay("2027-02-23"), salary))
    }

    @Test fun changedSavingsScheduleCanBeReviewedWithoutConfirmingOrExposingHiddenNotices() {
        val model = ConceptModel().apply { reset(Scenario.BANK) }
        val (november, december) = model.bankEvents.filter { it.kind == SAVINGS }.sortedBy { it.day }
        val saved = plan.copy(day = 16, eventId = november.id)
        fun reviews() = planReviews(model.bankRows, model.state.bankPlans, io.github.xkg4real.leap.date.LocalDate.ofEpochDay(model.state.today))
        model.saveBankPlan(saved) {}
        assertTrue(reviews().isEmpty())
        val raised = saved.copy(amount = 700_000L)
        model.saveBankPlan(raised) {}
        assertEquals(listOf(december), reviews()[raised.id]?.notices)
        model.hideBank(december)
        assertTrue(reviews().isEmpty())
        model.restoreBanks()
        assertEquals(listOf(december), reviews()[raised.id]?.notices)
        assertEquals(listOf(raised), model.state.bankPlans)
        model.saveBankPlan(raised.copy(checkedMonth = model.state.currentMonth.toString())) {}
        assertTrue(reviews().isEmpty())
    }

    @Test fun monthEndChecksResetWithoutChangingTheContractDayOrExpenseTotals() {
        val checked = plan.copy(checkedMonth = "2028-02", remind = true)
        val feb = ConceptUiState(today = day("2028-02-29"), demo = false, bankPlans = listOf(checked),
            expenses = listOf(Expense("netflix", "넷플릭스", 15_000, 5)), records = emptyList(), candidate = null)
        assertEquals(28, checked.on(YearMonth.of(2027, 2)))
        assertEquals(29, checked.on(feb.currentMonth))
        assertTrue(feb.bankToday.isEmpty())
        assertFalse(feb.hasReminder)
        val march = feb.copy(today = day("2028-03-31"))
        assertEquals(listOf(checked), march.bankToday)
        assertTrue(march.hasReminder)
        assertEquals(31, checked.on(march.currentMonth))
        assertEquals(15_000, march.total)
        assertEquals(15_000, march.paid)
        assertEquals(0, march.planned)
        assertEquals(0, march.bills)
    }

    @Test fun aHandedOffAmountAndEveryLaterEditRequireTheUsersOwnCheck() {
        val old = BankPlan("p", SAVINGS, "여행", 500_000, 14, checkedMonth = "2026-12")
        val draft = BankDraft(old, null, old.kind, handed = true)
        assertTrue(draft.confirmed("2026-12"))
        draft.label.value = "여행 적금"
        assertTrue(draft.confirmed("2026-12"))
        draft.amount.value = "700000"
        assertFalse(draft.confirmed("2026-12"))
        draft.confirm("2026-12", true)
        assertTrue(draft.confirmed("2026-12"))
        assertFalse(draft.confirmed("2027-01"))
        draft.day.value = "15"
        assertFalse(draft.confirmed("2026-12"))
        draft.confirm("2026-12", true)
        draft.kind.value = TRANSFER
        assertFalse(draft.confirmed("2026-12"))
        draft.confirm("2026-12", false)
        draft.kind.value = SAVINGS
        assertFalse(draft.confirmed("2026-12"))
    }
}
