package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_ASSET
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class InputsTest {
    private val today = LocalDate.of(2026, 12, 26).toEpochDay()

    private fun input(
        service: String = "netflix", name: String = "", label: String = "", fixed: Boolean = false, currency: Currency = Currency.KRW,
        amount: String = "17000", day: String = "5", every: Int = 1, included: Boolean = false, trial: Boolean = false,
        next: Long? = null, existing: Expense? = null, expenses: List<Expense> = emptyList(), trialDate: Long? = null,
    ) = ExpenseInput(service, name, label, fixed, currency, amount, day, every, included, trial, next,
        existing?.let { ExpenseInput.shownDate(it, today) }, existing, expenses, today, trialDate)

    private fun ExpenseInput.saved(remind: Boolean = false) = expense("new", remind, null, "가게", emptySet())

    @Test
    fun catalogServiceKeepsItsIdOnlyForTheFirstAccount() {
        val first = assertNotNull(input().saved(remind = true))
        assertEquals(Expense("netflix", "넷플릭스", 17_000, 5, remind = true), first)
        assertEquals("매월 5일 · 17,000원", input().summary)
        val second = input(expenses = listOf(first))
        assertTrue(second.sameService)
        assertEquals("이미 등록한 서비스예요. 구분할 이름을 붙여 주세요.", second.labelProblem)
        assertNull(second.saved())
        val labelled = input(label = " 부모님 ", expenses = listOf(first)).saved()
        assertEquals("netflix-new" to "넷플릭스 · 부모님", labelled?.id to labelled?.title)
    }

    @Test
    fun wrongNumbersAreExplainedNotCorrected() {
        assertEquals("1원부터 1억 원까지 숫자로 입력해 주세요.", input(amount = "0").amountProblem)
        assertEquals("20.00처럼 소수점 둘째 자리까지 입력해 주세요.", input(amount = "20.001", currency = Currency.USD).amountProblem)
        // 자릿수는 맞고 크기만 벗어났으면 적을 수 있는 범위를 말한다.
        for (amount in listOf("0", "0.00", "2000000", "1000000.01")) assertEquals("0.01부터 1,000,000.00까지 입력해 주세요.", input(amount = amount, currency = Currency.USD).amountProblem)
        assertEquals("1부터 100,000,000까지 입력해 주세요.", input(amount = "0", currency = Currency.JPY).amountProblem)
        assertEquals("1일부터 31일 사이의 날짜를 입력해 주세요.", input(day = "32").dayProblem)
        assertEquals(2_050L, input(amount = "20.5", currency = Currency.USD).saved()?.amount)
        // 아직 적지 않은 칸은 문제라고 하지 않지만 저장할 수도 없다.
        val blank = input(amount = "", day = "")
        assertEquals(listOf(null, null, null), listOf(blank.amountProblem, blank.dayProblem, blank.summary))
        assertFalse(blank.ready || input(service = "").ready)
    }

    @Test
    fun namesNeverHoldAccountNumbers() {
        assertNotNull(input(CUSTOM_SERVICE, "계좌 1234-56-789012").nameProblem)
        assertFalse(input(CUSTOM_SERVICE, "   ").ready)
        val rent = assertNotNull(input(CUSTOM_SERVICE, " 월세 ", fixed = true, amount = "500,000", day = "31").saved())
        assertEquals(listOf("custom-new", "월세", "가게", "31", "true"), listOf(rent.id, rent.name, rent.merchant, "${rent.day}", "${rent.fixed}"))
        assertEquals("같은 이름의 정기지출이 있어요.", input(CUSTOM_SERVICE, "월세", expenses = listOf(rent)).nameProblem)
        assertNull(input(CUSTOM_SERVICE, "월세", existing = rent, expenses = listOf(rent)).nameProblem)
    }

    /** 날짜를 그대로 두고 체험만 켜도 화면에 보인 날이 첫 결제일이다. */
    @Test
    fun startingATrialUsesTheDateOnScreen() {
        for (every in listOf(1, 12)) {
            val item = Expense("netflix", "넷플릭스", 17_000, 10, every = every, first = LocalDate.of(2026, 3, 10).toEpochDay())
            val shown = assertNotNull(ExpenseInput.shownDate(item, today))
            val saved = assertNotNull(input(every = every, trial = true, next = shown, existing = item, expenses = listOf(item)).saved())
            assertEquals(shown, saved.first)
            assertTrue(saved.inTrial(today))
        }
    }

    @Test
    fun longCyclesAndTrialsNeedADate() {
        assertFalse(input(every = 12).ready)
        val yearly = input(every = 12, amount = "120000", next = LocalDate.of(2027, 3, 5).toEpochDay())
        assertEquals("매년 3월 5일 · 120,000원 · 월평균 10,000원", yearly.summary)
        assertEquals(12, yearly.saved()?.every)
        val late = input(trial = true, next = today)
        assertEquals("체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요.", late.dateProblem)
        assertFalse(late.ready)
        assertEquals("1월 2일 첫 결제 · 매월 2일 · 17,000원", input(trial = true, next = today + 7).summary)
        assertTrue(input(trial = true, next = today + 7).saved()!!.inTrial(today))
        // 고정비는 무료 체험이 없다.
        assertFalse(input("mobile", trial = true, next = today + 7).saved()!!.trial)
        // 체험에서 고른 첫 결제일은 체험을 켠 동안에만 쓴다. 끄면 평소 결제일이 그대로다.
        val chosen = input(every = 12, trial = true, next = today, trialDate = today + 7)
        assertEquals(today + 7, chosen.date)
        assertEquals(today + 7, chosen.saved()!!.first)
        assertNull(chosen.dateProblem)
        val ended = input(every = 12, next = today, trialDate = today + 7)
        assertEquals(today, ended.date)
        assertEquals(today, ended.saved()!!.first)
        assertEquals(today, input("mobile", every = 12, trial = true, next = today, trialDate = today + 7).saved()!!.first)
    }

    /** 31일에 내는 연간 결제를 날짜를 바꾸지 않고 저장해도 30일로 밀리지 않아야 한다. */
    @Test
    fun savingWithoutChangingTheDateKeepsTheFirstCharge() {
        val item = Expense("netflix", "넷플릭스", 17_000, 31, every = 3, first = LocalDate.of(2026, 8, 31).toEpochDay())
        val shown = assertNotNull(ExpenseInput.shownDate(item, today))
        assertEquals(LocalDate.of(2027, 2, 28).toEpochDay(), shown)
        assertEquals(item, input(every = 3, next = shown, existing = item, expenses = listOf(item)).expense("x", false, null, "", emptySet()))
        val moved = input(every = 3, next = shown + 1, existing = item, expenses = listOf(item)).saved()
        assertEquals(1 to shown + 1, moved?.day to moved?.first)
    }

    @Test
    fun includedSubscriptionCostsNothing() {
        val item = assertNotNull(input(amount = "", day = "", included = true).saved(remind = true))
        assertTrue(item.included && !item.remind)
        assertFalse(input("mobile", amount = "", included = true).ready)
    }

    @Test
    fun searchFindsAliases() {
        assertEquals(listOf("netflix"), searchExpenseOptions("넷플").map { it.service })
        assertEquals(listOf("chatgpt"), searchExpenseOptions("챗지피티").map { it.service })
        assertEquals(expenseOptions, searchExpenseOptions(" "))
        assertEquals(emptyList(), searchExpenseOptions("없는 서비스"))
    }

    @Test
    fun bankPlanUsesTheKindWhenUnnamed() {
        val plan = BankPlanInput(BankKind.SALARY, " ", "3000000", "25").plan("p", false, null, "2026-12")
        assertEquals("월급" to "2026-12", plan?.label to plan?.checkedMonth)
        assertEquals("매월 25일 · 3,000,000원", BankPlanInput(BankKind.SALARY, "", "3000000", "25").summary)
        assertNotNull(BankPlanInput(BankKind.TRANSFER, "110-123-456789", "1", "1").labelProblem)
        assertNotNull(BankPlanInput(BankKind.TRANSFER, "가".repeat(25), "1", "1").labelProblem)
        assertNotNull(BankPlanInput(BankKind.TRANSFER, "", "10000000000", "1").amountProblem)
        assertNull(BankPlanInput(BankKind.TRANSFER, "", "1", "0").plan("p", false, null, null))
    }

    @Test
    fun holdingKeepsEarlierMonths() {
        val old = Holding("h", AssetKind.DEPOSIT, "예금", mapOf(YearMonth.of(2026, 11) to 1_000), today - 40, today + 20, true)
        val next = HoldingInput(AssetKind.DEPOSIT, "", "0", true, today + 20, old, listOf(old)).holding("x", true, today)
        assertEquals(mapOf(YearMonth.of(2026, 11) to 1_000L, YearMonth.of(2026, 12) to 0L), next?.history)
        assertEquals("h", next?.id)
        // 만기가 없는 종류로 바꾸면 만기일과 알림도 지운다.
        val cash = HoldingInput(AssetKind.CASH, "지갑", "5000", true, today + 20, old, listOf(old)).holding("x", true, today)
        assertEquals(null to false, cash?.maturity to cash?.remind)
        assertFalse(HoldingInput(AssetKind.CASH, "", "0", false, null, null, emptyList()).ready)
        assertFalse(HoldingInput(AssetKind.DEPOSIT, "", "1", true, null, null, emptyList()).ready)
        assertFalse(HoldingInput(AssetKind.CASH, "", "${MAX_ASSET + 1}", false, null, null, emptyList()).ready)
        assertNotNull(HoldingInput(AssetKind.CASH, "예금", "1", false, null, null, listOf(old)).nameProblem)
        assertEquals("1억 2,000만 원", koreanAmount(120_000_000))
    }

    @Test
    fun followUpNeedsDatesInOrder() {
        fun input(requested: Long, due: Long?) = FollowUpInput("netflix", BillingChannel.WEB, requested, due, today)
        assertEquals("신청일은 오늘까지 선택할 수 있어요.", input(today + 1, today + 2).problem)
        assertEquals("결제 예정일은 신청일과 같거나 늦어야 해요.", input(today, today - 1).problem)
        // 두 날의 문제는 겹치지 않는다. 신청일이 틀렸으면 예정일을 골랐는지만 본다.
        fun FollowUpInput.each() = listOf(requestedProblem != null, dueProblem != null, requestedReady, dueReady)
        assertEquals(listOf(true, false, false, true), input(today + 2, today + 1).each())
        assertEquals(listOf(false, true, true, false), input(today, today - 1).each())
        assertEquals(listOf(false, false, true, false), input(today, null).each())
        assertEquals(listOf(false, false, true, true), input(today, today).each())
        assertFalse(input(today, null).ready || FollowUpInput("netflix", BillingChannel.UNKNOWN, today, today, today).ready)
        assertEquals(today + 3, input(today, today + 3).record("r", false)?.dueDay)
    }
}
