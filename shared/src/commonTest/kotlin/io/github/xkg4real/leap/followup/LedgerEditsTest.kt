package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_EXPENSES
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LedgerEditsTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val empty = Ledger(emptyList(), emptyList())
    private fun expense(id: String, name: String, day: Int = 5) = Expense(id, name, 10_000, day)

    @Test
    fun expensesStaySortedAndNamesStayUnique() {
        val ledger = empty.withExpense(expense("a", "가", 20)).withExpense(expense("b", "나", 3))
        assertEquals(listOf("b", "a"), ledger.expenses.map { it.id })
        assertEquals(1, ledger.withExpense(expense("b", "나", 28)).expenses.indexOfFirst { it.id == "b" })
        val problem = assertFailsWith<LedgerProblem> { ledger.withExpense(expense("c", "가")) }
        assertEquals("같은 이름의 정기지출이 있어요. 구분할 이름을 붙여 주세요.", problem.message)
        val many = empty.copy(expenses = List(MAX_EXPENSES) { expense("$it", "항목 $it") })
        assertFailsWith<LedgerProblem> { many.withExpense(expense("more", "하나 더")) }
        assertEquals(MAX_EXPENSES, many.withExpense(expense("0", "이름 변경")).expenses.size)
        assertEquals(listOf("a"), ledger.withoutExpense("b").expenses.map { it.id })
    }

    @Test
    fun excludingKeepsTheExpense() {
        val ledger = empty.withExpense(expense("a", "가")).excludingExpense("a", month.plusMonths(1))
        assertEquals(month.plusMonths(1), ledger.expenses.single().excludedFrom)
        assertNull(ledger.excludingExpense("a", null).expenses.single().excludedFrom)
    }

    @Test
    fun bankPlanEditsRecalculateLinkedGoalsAndSpaces() {
        val plan = BankPlan("save", BankKind.SAVINGS, "적금", 300_000, 5, checkedMonth = month.toString())
        val start = empty.copy(bankPlans = listOf(plan), goals = listOf(Goal("g", "여행", GoalKind.SAVINGS, 1_000_000, month.minusMonths(1), month,
            setOf("save"), mapOf(month.minusMonths(1) to 200_000, month to 300_000))), spaces = listOf(CustomSpace("s", "공간", setOf("g"), setOf("save"))))
        val edited = start.withBankPlan(plan.copy(amount = 400_000), month)
        assertEquals(mapOf(month.minusMonths(1) to 200_000L, month to 400_000L), edited.goals.single().history)
        val removed = edited.withoutBankPlan("save", month)
        assertEquals(mapOf(month.minusMonths(1) to 200_000L), removed.goals.single().history)
        assertEquals(emptySet(), removed.goals.single().planIds + removed.spaces.single().planIds)
    }

    @Test
    fun sameServiceAndDatesNeedAnotherAccount() {
        val record = FollowUp("r", "netflix", BillingChannel.WEB, now - 3, now + 3, false)
        val ledger = empty.withRecord(record)
        assertFailsWith<LedgerProblem> { ledger.withRecord(record.copy(id = "r2")) }
        val two = ledger.copy(expenses = listOf(expense("netflix", "넷플릭스"), expense("x", "넷플릭스").copy(service = "netflix", label = "가족")))
        assertEquals(listOf("r2", "r"), two.withRecord(record.copy(id = "r2")).records.map { it.id })
        assertEquals(listOf(now + 9), ledger.withRecord(record.copy(dueDay = now + 9)).records.map { it.dueDay })
        assertEquals(emptyList(), ledger.withoutRecord("r").records)
    }

    @Test
    fun reviewResultsNeedPlausibleDates() {
        val record = FollowUp("r", "netflix", BillingChannel.WEB, now - 3, now + 3, false)
        assertNull(record.reviewed(Outcome.NO_CHARGE, now, 0))
        assertNull(record.reviewed(Outcome.CHARGED, now - 4, 0))
        assertNull(record.reviewed(Outcome.RESOLVED, now, 0))
        val charged = record.reviewed(Outcome.CHARGED, now, 7)
        assertEquals(now to 7L, charged?.checkedDay to charged?.checkedAtMillis)
        assertEquals(Outcome.RESOLVED, charged?.reviewed(Outcome.RESOLVED, now + 1, 8)?.outcome)
        assertEquals(record, charged?.reviewed(Outcome.WAITING, now, 9))
        assertEquals(Outcome.NO_CHARGE, record.reviewed(Outcome.NO_CHARGE, now + 3, 0)?.outcome)
    }

    @Test
    fun checksListOnlyWhatNeedsTheUser() {
        val record = FollowUp("due", "netflix", BillingChannel.WEB, now - 9, now, false)
        fun held(id: String, checked: Long, maturity: Long? = null, amount: Long = 1_000) =
            Holding(id, AssetKind.DEPOSIT, id, mapOf(YearMonth.from(LocalDate.ofEpochDay(checked)) to amount), checked, maturity)
        val ledger = Ledger(
            listOf(record, record.copy(id = "later", dueDay = now + 1), record.copy(id = "charged").recordResult(Outcome.CHARGED, now),
                record.copy(id = "done").recordResult(Outcome.NO_CHARGE, now)),
            listOf(Expense("trial", "체험", 9_900, 28, first = now + 2, trial = true), Expense("year", "연간", 120_000, 2, every = 12, first = LocalDate.of(2026, 1, 2).toEpochDay()),
                expense("monthly", "매월", 27)),
            holdings = listOf(held("ended", now - 5, now - 1), held("soon", now, now + 7), held("stale", now - 60), held("fine", now), held("closed", now - 60, amount = 0)),
        )
        val checks = ledger.checks(today)
        assertEquals(listOf("due", "charged", "trial", "year", "ended", "soon", "stale"), checks.map { it.id })
        assertEquals("무료 체험이 끝나고 12월 28일부터 9,900원 결제돼요. 계속 쓸지 확인해 주세요.", checks[2].detail)
        assertEquals("2027년 1월 2일에 120,000원 갱신돼요. 계속 쓸지 확인해 주세요.", checks[3].detail)
        assertEquals(emptyList(), empty.checks(today))
    }
}
