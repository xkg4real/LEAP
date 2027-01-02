package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.SavingsGuard
import kotlin.test.*

class PaydayReviewTest {
    private val june = YearMonth.of(2026, 6)
    private val today = june.atDay(1).toEpochDay()
    private val salary = BankPlan("pay", BankKind.SALARY, "급여", 2_000_000, 25)
    private val rent = Expense("rent", "월세", 800_000, 25, fixed = true)
    private val cash = Holding("cash", AssetKind.CASH, "현금", mapOf(june to 500_000L), today)
    private val book = Ledger(emptyList(), listOf(rent), bankPlans = listOf(salary), holdings = listOf(cash))

    @Test fun expensesClearBeforePayAndDelayIsProrated() {
        val base = PaydayPlanner.review(book, today, living = 300_000)
        assertEquals(1_050_000L, base.required)
        assertEquals(550_000L, base.shortage)
        assertEquals(june.atDay(25), base.firstShortfall)
        assertEquals(580_000L, PaydayPlanner.review(book, today, 300_000, 3).shortage)
        assertFailsWith<IllegalArgumentException> { PaydayPlanner.review(book, today, delay = 8) }
    }

    @Test fun incompleteCashAndMissingSalaryCannotImplySafety() {
        assertNull(PaydayPlanner.review(book, today + 1).shortage)
        assertNull(PaydayPlanner.review(book.copy(bankPlans = emptyList()), today).shortage)
        val blocked = book.copy(savingsGuard = SavingsGuard(june, false, setOf("cash")))
        assertNull(PaydayPlanner.review(blocked, today).verifiedCash)
        val covered = book.copy(holdings = listOf(cash.copy(history = mapOf(june to 800_000L))))
        assertEquals(0L, PaydayPlanner.review(covered, today).shortage)
    }

    @Test fun foreignBillsAreCheckedOnlyInsideTheWindow() {
        fun foreign(day: Int) = PaydayPlanner.review(book.copy(expenses = listOf(rent.copy(day = day, currency = Currency.USD))), today)
        assertNull(foreign(25).shortage)
        assertEquals(0L, foreign(26).shortage)
        assertFalse(foreign(26).foreign)
    }

    @Test fun monthEndPayIsClampedAndIncludedOnlyOnce() {
        val jan = YearMonth.of(2028, 1)
        val last = jan.atEndOfMonth().toEpochDay()
        val end = PaydayPlanner.review(book.copy(bankPlans = listOf(salary.copy(day = 31))), last)
        assertEquals(YearMonth.of(2028, 2).atDay(29), end.payday)
        assertEquals(800_000L, end.bills)
    }

    @Test fun routingRejectsAmbiguousOrForbiddenRequests() {
        assertTrue(ruleRequest("잔액이 30만 원 미만이면 알려줘"))
        assertFalse(ruleRequest("내 잔액을 알려줘"))
        assertEquals(RelayTask.DEVICE, relayTask("월급일 3일 전 알려줘. 구독도 같이 분석해 줘"))
        assertEquals(RelayTask.DEVICE, relayTask("외부 AI 없이 잔액과 지출 비교해줘"))
        assertEquals(RelayTask.ANALYSIS, relayTask("월급과 지출을 비교해서 분석해 줘"))
        assertEquals(900_000L, deviceBudget("월 입금 300만 원, 생활비 90만 원으로 6개월 예측 초안 준비해 줘")?.living)
        assertNull(deviceBudget("생활비 90만 원으로 예측 초안 준비하고 송금해 줘"))
    }
}
