package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistedActionsTest {
    private val today = LocalDate.of(2027, 2, 22).toEpochDay()
    private val february = LocalDate.of(2027, 2, 28).toEpochDay()
    private val march = LocalDate.of(2027, 3, 31).toEpochDay()
    private val expense = Expense("netflix-family", "넷플릭스", 17_000, 31, service = "netflix", label = "가족")
    private val offer = CancelOffer(expense.name, expense.service, expense.id, BillingChannel.WEB,
        listOf("화면에만 보이는 값" to "개인 메모"), february, site = "example.com")
    private val other = CheckTask("other", "여행 일정 확인", today)
    private val book = Ledger(emptyList(), listOf(expense), tasks = listOf(other))
    private val checkpoint = assertNotNull(book.cancelCheckpoint(offer, today, "pending"))
    private val pending = book.withTask(checkpoint, false, today, "")

    @Test fun restartRestoresOnlyTheCheckAndDoesNotRecordACancellation() {
        val raw = LedgerFormat.encode(pending)
        assertFalse("example.com" in raw || "개인 메모" in raw || "화면에만 보이는 값" in raw)
        val restored = LedgerFormat.decode(raw)
        assertEquals(pending, restored)
        assertTrue(restored.records.isEmpty())
        assertEquals(CancelCheck(expense.id, expense.service, BillingChannel.WEB, february), restored.tasks.single { it.id == "pending" }.cancelCheck)
        assertEquals(book, restored.withoutTask(checkpoint.id))
        val old = LedgerFormat.encode(book)
        assertFalse("cancelCheck" in old)
        assertEquals(book, LedgerFormat.decode(old))
    }

    @Test fun unknownOrOutdatedTargetsCannotBeRestoredAsConfirmedRequests() {
        for (unknown in listOf(offer.copy(chargeId = null), offer.copy(serviceId = null), offer.copy(channel = null),
            offer.copy(channel = BillingChannel.UNKNOWN))) {
            assertNull(book.cancelCheckpoint(unknown, today, "unknown"))
        }
        for (stale in listOf(offer.copy(chargeId = "changed"), offer.copy(serviceId = "spotify"), offer.copy(due = february - 1))) {
            assertFailsWith<LedgerProblem> { book.cancelCheckpoint(stale, today, "stale") }
        }
        assertFailsWith<LedgerProblem> { book.cancelCheckpoint(offer, february + 1, "late") }
    }

    @Test fun onlyOneCheckCanLeadToOneFollowUpEvenWhenConfirmedAfterTheBillingDate() {
        assertFailsWith<LedgerProblem> { pending.cancelCheckpoint(offer, today, "again") }
        assertFailsWith<LedgerProblem> { pending.cancelCheckpoint(offer.copy(chargeId = null), today, "ambiguous") }
        assertFailsWith<LedgerProblem> { pending.withTask(checkpoint.copy(id = "again"), false, today, "") }
        val restored = LedgerFormat.decode(LedgerFormat.encode(pending))
        val result = restored.resolveCancellation(checkpoint, february + 1, true, "record")
        val followUp = FollowUp("record", expense.service, BillingChannel.WEB, today, february, true)
        assertEquals(book.copy(records = listOf(followUp)), result)
        assertEquals(Stage.DUE, result.records.single().stage(february + 1))
        assertFailsWith<LedgerProblem> { result.resolveCancellation(checkpoint, february + 1, true, "repeat") }
        assertFailsWith<LedgerProblem> { result.cancelCheckpoint(offer, today, "repeat") }
        assertFailsWith<LedgerProblem> { pending.withRecord(followUp).resolveCancellation(checkpoint, today, false, "repeat") }
    }

    @Test fun generatedIdsCannotOverwriteUnrelatedRecordsOrTasks() {
        assertFailsWith<LedgerProblem> { book.withTask(checkpoint.copy(id = other.id), false, today, "") }
        val existing = FollowUp("existing", expense.service, BillingChannel.WEB, today - 31, today - 28, false)
        val withHistory = pending.withRecord(existing)
        assertFailsWith<LedgerProblem> { withHistory.resolveCancellation(checkpoint, today, true, existing.id) }
        val saved = withHistory.resolveCancellation(checkpoint, today, true, "new")
        assertEquals(existing, saved.records.single { it.id == existing.id })
    }

    @Test fun staleConfirmationNeverChangesTheLedger() {
        assertFailsWith<LedgerProblem> { pending.resolveCancellation(other, today, false, "wrong") }
        assertFailsWith<LedgerProblem> { pending.resolveCancellation(checkpoint.copy(title = "다른 항목"), today, false, "wrong") }
        assertFailsWith<LedgerProblem> { pending.resolveCancellation(checkpoint, today - 1, false, "early") }
        for (stale in listOf(book, pending.withoutExpense(expense.id), pending.withExpense(expense.copy(day = 23)),
            pending.withExpense(expense.copy(service = "spotify")))) {
            assertFailsWith<LedgerProblem> { stale.resolveCancellation(checkpoint, today, false, "stale") }
            assertTrue(stale.records.isEmpty())
        }
    }

    @Test fun regularTaskOperationsCannotCompleteEditOrDeleteTheCheck() {
        assertEquals(checkpoint, checkpoint.complete(today))
        assertFailsWith<LedgerProblem> { pending.withTask(checkpoint.copy(cancelCheck = null), false, today, "") }
        for (change in listOf(Entry.Finish(checkpoint.id), Entry.Task(checkpoint.id, "수정", null, null), Entry.Remove(Shelf.TASK, checkpoint.id))) {
            assertFailsWith<LedgerProblem> { pending.recording(listOf(change), today, false) { "unused" } }
        }
        val normal = pending.recording(listOf(Entry.Finish(other.id)), today, false) { "unused" }
        assertTrue(normal.tasks.single { it.id == other.id }.done)
        assertTrue(checkpoint in normal.tasks)
    }

    @Test fun malformedChecksAreRejectedBeforeTheyCanBeActedOn() {
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(remind = true) }
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(monthly = true) }
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(completedDays = listOf(today)) }
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(ideaKey = "other") }
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(goalId = "goal") }
        assertFailsWith<IllegalArgumentException> { checkpoint.copy(dueDay = february + 1) }
        val raw = LedgerFormat.encode(pending)
        assertFailsWith<IllegalArgumentException> { LedgerFormat.decode(raw.replace("\"WEB\"", "\"UNKNOWN\"")) }
    }

    private val plan = BankPlan("travel", BankKind.SAVINGS, "여행 적금", 700_000, 31)
    private val review = CheckTask("review", "입출금 일정 확인", february, monthly = true, anchorDay = 31, ideaKey = plan.reviewKey)
    private val payments = book.copy(bankPlans = listOf(plan), tasks = listOf(review, other))

    private fun rejects(ledger: Ledger, target: BankPlan = plan, task: CheckTask = review, date: Long = february) {
        assertFalse(ledger.canReviewPayment(target, task, date))
        assertFailsWith<LedgerProblem> { ledger.reviewPayment(target, task, date) }
    }

    @Test fun oneConfirmationChecksFebruaryAndMovesOnlyTheRecurringTaskBackToMarch31() {
        assertTrue(payments.canReviewPayment(plan, review, february))
        val result = payments.reviewPayment(plan, review, february)
        val changed = result.bankPlans.single()
        val next = result.tasks.single { it.id == review.id }
        assertEquals(plan.copy(checkedMonth = "2027-02"), changed)
        assertEquals(review.copy(dueDay = march, completedDays = listOf(february)), next)
        assertTrue(other in result.tasks)
        assertEquals(result, LedgerFormat.decode(LedgerFormat.encode(result)))
        rejects(result)
        rejects(result, changed, next)
        rejects(result, changed, next, march - 1)
        assertTrue(result.canReviewPayment(changed, next, march))
    }

    @Test fun onlyOutgoingPlansCanFinishAnOverdueCheckInTheSameMonth() {
        for (kind in BankKind.entries) {
            val target = plan.copy(day = 14, kind = kind)
            val task = CheckTask("once", "점검", today - 8, ideaKey = target.reviewKey)
            val ledger = payments.copy(bankPlans = listOf(target), tasks = listOf(task))
            if (kind in setOf(BankKind.SAVINGS, BankKind.TRANSFER, BankKind.CMA)) {
                val result = ledger.reviewPayment(target, task, today)
                assertEquals("2027-02", result.bankPlans.single().checkedMonth)
                assertTrue(result.tasks.single().done)
                assertEquals(listOf(today), result.tasks.single().completedDays)
            } else rejects(ledger, target, task, today)
        }
    }

    @Test fun mismatchedPlansDatesAndUnrelatedTasksNeverCompleteTogether() {
        val second = plan.copy(id = "second")
        val shifted = review.copy(dueDay = february - 1, monthly = false)
        val once = review.copy(monthly = false)
        val done = once.complete(february)
        val checked = plan.copy(checkedMonth = "2027-02")
        rejects(payments, date = february - 1)
        rejects(payments.copy(bankPlans = listOf(plan, second)), second)
        rejects(payments, task = other)
        rejects(payments.copy(bankPlans = listOf(plan.copy(amount = 500_000))))
        rejects(payments.copy(bankPlans = listOf(checked)), checked)
        rejects(payments.copy(tasks = listOf(shifted)), task = shifted)
        rejects(payments.copy(tasks = listOf(once)), task = once, date = march)
        rejects(payments.copy(tasks = listOf(done)), task = done)
        rejects(payments.copy(tasks = listOf(review, review.copy(id = "duplicate"))))
        rejects(payments.copy(tasks = listOf(review.copy(title = "변경"))))
    }
}
