package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.*

class BankReservationTest {
    private val month = YearMonth.of(2028, 1)
    private val today = month.atDay(31).toEpochDay()
    private val feb = LocalDate.of(2028, 2, 29).toEpochDay()
    private val plan = BankPlan("bank", BankKind.SAVINGS, "저축", 700_000, 31, remind = true)
    private val goal = Goal("goal", "여행", GoalKind.SAVINGS, 5_000_000, month, month.plusMonths(11), setOf(plan.id))
    private val initial = Ledger(emptyList(), emptyList(), listOf(plan), listOf(goal))
    private val draft = BankReservation(plan.amount, feb, today)
    private val open = initial.updateReservation(plan, draft, today)
    private val pending = open.bankPlans.single()
    private val match = draft.copy(status = ReservationStatus.MATCHED, reviewedDay = today + 1)

    @Test fun monthEndAndAlreadyCheckedMonthsDoNotMoveTheAgreedDate() {
        assertEquals(listOf(today, feb), plan.reservationDates(today))
        val march = LocalDate.of(2028, 3, 31).toEpochDay()
        assertEquals(listOf(feb, march), plan.copy(checkedMonth = month.toString()).reservationDates(today))
        assertEquals(listOf(feb, march), plan.reservationDates(today + 1))
        assertEquals(listOf(feb, march), plan.copy(day = 31).reservationDates(feb))
        assertEquals(feb, open.updateReservation(pending, match, today + 1).bankPlans.single().reservation?.firstDay)
    }

    @Test fun launchingAndReviewingAReservationNeverMarksADebitOrProgress() {
        val changed = initial.withBankPlan(plan.copy(amount = 500_000), month)
        assertNull(changed.bankPlans.single().reservation)
        val issue = draft.copy(status = ReservationStatus.DIFFERENT, reviewedDay = today)
        val disputed = open.updateReservation(pending, issue, today)
        val verified = disputed.updateReservation(disputed.bankPlans.single(), match, today + 1)
        assertEquals(match, verified.bankPlans.single().reservation)
        for (book in listOf(open, disputed, verified)) {
            assertEquals(plan, book.bankPlans.single().copy(reservation = null))
            assertNull(book.bankPlans.single().checkedMonth)
            assertEquals(initial.goals, book.goals)
            assertEquals(initial.tasks, book.tasks)
            assertEquals(initial.reminderEvents(month.atDay(31)), book.reminderEvents(month.atDay(31)))
        }
        val checked = verified.withBankPlan(verified.bankPlans.single().copy(checkedMonth = month.toString()), month)
        assertEquals(match, checked.bankPlans.single().reservation)
        assertEquals(plan.amount, checked.goals.single().history[month])
    }

    @Test fun staleRepeatedAndIneligibleAttemptsCannotSetOrOverwriteResults() {
        assertFailsWith<IllegalArgumentException> { initial.updateReservation(plan, match, today + 1) }
        assertFailsWith<IllegalArgumentException> { open.updateReservation(plan, draft, today) }
        assertFailsWith<IllegalArgumentException> { open.updateReservation(pending, draft, today) }
        assertFailsWith<IllegalArgumentException> { initial.updateReservation(plan, draft.copy(firstDay = today + 3), today) }
        assertFailsWith<IllegalArgumentException> { initial.updateReservation(plan, draft.copy(amount = 500_000), today) }
        assertFailsWith<IllegalArgumentException> { open.updateReservation(pending, match, today) }
        assertFailsWith<IllegalArgumentException> { open.updateReservation(pending, match.copy(firstDay = today), today + 1) }
        val salary = plan.copy(kind = BankKind.SALARY)
        assertFailsWith<IllegalArgumentException> { Ledger(emptyList(), emptyList(), listOf(salary)).updateReservation(salary, draft, today) }
        val confirmed = open.updateReservation(pending, match, today + 1)
        assertFailsWith<IllegalArgumentException> { confirmed.updateReservation(pending, match, today + 1) }
        assertEquals(initial, confirmed.updateReservation(confirmed.bankPlans.single(), null, today + 1))
    }

    @Test fun editsDropStaleEvidenceButOrdinaryFormSavesCannotForgeOrEraseIt() {
        assertNull(initial.withBankPlan(plan.copy(reservation = match), month).bankPlans.single().reservation)
        assertEquals(draft, open.withBankPlan(plan.copy(remind = false), month).bankPlans.single().reservation)
        for (edit in listOf(plan.copy(label = "다른 이름"), plan.copy(amount = 800_000), plan.copy(day = 1),
            plan.copy(eventId = "another"))) {
            assertNull(open.withBankPlan(edit, month).bankPlans.single().reservation)
        }
        assertTrue(open.withoutBankPlan(plan.id, month).bankPlans.isEmpty())
    }

    @Test fun recoveryAndBackupKeepOnlyTheAgreedTermsAndManualStatus() {
        for (book in listOf(open, open.updateReservation(pending, match, today + 1))) {
            val encoded = LedgerFormat.encode(book)
            assertTrue("\"version\":9" in encoded)
            assertEquals(book, LedgerFormat.decode(encoded))
            assertEquals(book, BackupContent.decode(BackupContent(5, book).encode()).ledger)
            assertFalse("com.kbstar" in encoded || "account" in encoded)
            assertFailsWith<IllegalArgumentException> { LedgerFormat.decode(encoded.replace("\"version\":9", "\"version\":8")) }
            assertFailsWith<IllegalArgumentException> { LedgerFormat.decode(encoded.replace("\"first\":$feb", "\"first\":${feb - 1}")) }
        }
        assertFalse("reservation" in LedgerFormat.encode(initial))
    }
}
