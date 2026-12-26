package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReminderEventsTest {
    private val today = LocalDate.of(2027, 1, 30)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val empty = Ledger(emptyList(), emptyList())
    private val record = FollowUp("r", "netflix", BillingChannel.WEB, now - 9, now - 1, true)
    private fun plan(book: Ledger, late: Boolean = true, limit: Int = 60) = ReminderPlan(book, today, late, limit)
    private fun days(book: Ledger, late: Boolean = true) = plan(book, late).upcoming.map { LocalDate.ofEpochDay(it.day).toString() }

    @Test
    fun monthlyPlansFollowTheEndOfEachMonth() {
        val pay = BankPlan("p", BankKind.SALARY, "월급", 1, 31, remind = true)
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31"), days(empty.copy(bankPlans = listOf(pay))).take(3))
        // 이번 달을 이미 확인했으면 다음 달부터 알린다.
        assertEquals("2027-02-28", days(empty.copy(bankPlans = listOf(pay.copy(checkedMonth = month.toString())))).first())
        assertEquals(emptyList(), days(empty.copy(bankPlans = listOf(pay.copy(remind = false)))))
        assertEquals(listOf("2027-02-28", "2027-03-31"), days(empty.copy(tasks = listOf(
            CheckTask("t", "점검", LocalDate.of(2027, 1, 31).toEpochDay(), monthly = true, remind = true)))).drop(1).take(2))
    }

    @Test
    fun longCyclesWarnBeforeTheCharge() {
        val yearly = Expense("y", "연간", 120_000, 10, every = 12, first = LocalDate.of(2026, 2, 10).toEpochDay(), remind = true)
        assertEquals(listOf("2027-02-03", "2027-02-10", "2028-02-03"), days(Ledger(emptyList(), listOf(yearly))).take(3))
        val asset = Holding("h", AssetKind.DEPOSIT, "예금", mapOf(month to 1L), now, now + 9, remind = true)
        assertEquals(listOf(now + 2, now + 9), plan(empty.copy(holdings = listOf(asset))).upcoming.map { it.day })
    }

    @Test
    fun oneNotificationADayAndOnlyTheNearestDays() {
        val busy = empty.copy(expenses = (1..28).map { Expense("e$it", "항목$it", 1_000, it, remind = true) } +
            Expense("same", "같은 날", 1_000, 1, remind = true))
        val upcoming = plan(busy, limit = 40).upcoming
        assertEquals(40, upcoming.size)
        assertEquals(upcoming.map { it.day }.distinct().sorted(), upcoming.map { it.day })
        assertEquals(2, upcoming.first().keys.size)
    }

    @Test
    fun beforeNineTodayIsStillAhead() {
        val book = Ledger(emptyList(), listOf(Expense("e", "항목", 1_000, 30, remind = true)))
        assertEquals(now, plan(book, late = false).upcoming.first().day)
        assertEquals(emptyList(), plan(book, late = false).dueKeys)
        val after = plan(book)
        assertEquals(1, after.dueKeys.size)
        assertTrue(after.upcoming.first().day > now)
        // 매월 일정은 지난 뒤에 알리지 않는다.
        assertFalse(after.lasting)
        assertEquals(emptyList(), ReminderPlan(book, today.plusDays(1), true, 60).dueKeys)
    }

    @Test
    fun openingGoesToWhatIsLeft() {
        val one = plan(Ledger(listOf(record), emptyList()))
        assertEquals("r" to false, one.record to one.opensList)
        assertTrue(one.lasting)
        val two = plan(Ledger(listOf(record, record.copy(id = "r2")), emptyList()))
        assertNull(two.record)
        assertFalse(two.opensList)
        val mixed = plan(Ledger(listOf(record), emptyList(), tasks = listOf(CheckTask("t", "점검", now, remind = true))))
        assertNull(mixed.record)
        assertTrue(mixed.opensList)
        assertTrue(plan(empty).opensList)
        assertEquals(emptyList(), plan(Ledger(listOf(record.recordResult(Outcome.CHARGED, now)), emptyList())).dueKeys)
    }

    @Test
    fun theTextNamesNoServiceOrAmount() {
        assertFalse((REMINDER_TITLE + REMINDER_TEXT).any { it.isDigit() })
        assertTrue(subscriptionServices.none { it.name in REMINDER_TITLE + REMINDER_TEXT })
    }
}
