package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.BudgetView
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.FORECAST_MAX
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LedgerBudgetTest {
    private val june = LocalDate.of(2026, 6, 1).toEpochDay()
    private val rent = Expense("r", "월세", 800_000, 5, fixed = true)
    private val salary = BankPlan("s", BankKind.SALARY, "월급", 3_000_000, 25)
    private val ledger = Ledger(emptyList(), listOf(rent), listOf(salary))

    private fun Ledger.preview(
        view: BudgetView, day: Long = june, months: Int = 3, income: Long = 2_000_000, living: Long = 0,
        price: Long = 600_000, extra: Long = 0, cash: Long = 1_000_000, reserve: Long = 0, limit: Long = 200_000,
    ) = previewBudget(view, day, months, income, living, price, extra, cash, reserve, limit)

    @Test fun forecastsNetFlowWithoutAddingSalaryTwiceOrUsingCash() {
        val savings = BankPlan("p", BankKind.SAVINGS, "여행 적금", 200_000, 14)
        val book = ledger.copy(bankPlans = listOf(salary, savings))
        // 매월 60만 원, 첫 달에만 100만 원을 더 쓴다. 누계가 양수여도 첫 달은 부족하다.
        val result = book.preview(BudgetView.FORECAST, living = 300_000, price = 1_000_000, extra = 100_000)
        assertTrue("3개월 예상 순유입 800,000원" in result && "2026년 7월" in result)
        assertTrue("2,000,000원" in result && "첫 달에 한 번" in result)
        val yearEnd = LocalDate.of(2026, 12, 31).toEpochDay()
        val loss = book.preview(BudgetView.FORECAST, day = yearEnd, months = 6, income = 0, price = 0)
        assertTrue("6개월 예상 순유입 -6,000,000원" in loss && "2027년 1월" in loss)
        assertTrue("12개월 예상 순유입 12,000,000원" in book.preview(BudgetView.FORECAST, months = 12, price = 0))
    }

    @Test fun purchaseChecksTheLowBeforeSalaryAndHonorsReserve() {
        val result = ledger.preview(BudgetView.PURCHASE, months = 0)
        assertTrue("첫 구매 후보일 2026년 6월 26일" in result)
        assertTrue("200,000원" in result && "입력한 잔액 1,000,000원" in result)
        val limited = ledger.preview(BudgetView.PURCHASE, reserve = 200_001)
        assertTrue("2026년 6월 5일" in limited && "남길 돈" in limited)
        assertFalse("첫 구매 후보일" in limited)
        val short = ledger.preview(BudgetView.PURCHASE, cash = 0)
        assertTrue("2026년 6월 5일" in short && "잔액이 부족" in short)
        assertFalse("첫 구매 후보일" in short)
    }

    @Test fun foreignChargesAreExcludedFromForecastAndBlockPurchaseDates() {
        val book = ledger.copy(expenses = listOf(rent, Expense("fx", "해외 결제", 500, 16, currency = Currency.USD)))
        val forecast = book.preview(BudgetView.FORECAST, price = 0)
        assertTrue("USD" in forecast && "제외" in forecast && "3,600,000원" in forecast)
        val purchase = book.preview(BudgetView.PURCHASE)
        assertTrue("USD" in purchase && "정할 수 없어요" in purchase)
        assertFalse("첫 구매 후보일" in purchase || "쓸 수 있는 예상 금액" in purchase)
    }

    @Test fun watchIsOnlyAnInputReview() {
        val text = ledger.preview(BudgetView.WATCH, months = 0, living = 950_000, reserve = 350_000)
        assertTrue("월 저축 상한 200,000원" in text && "생활비 950,000원" in text && "남길 돈 350,000원" in text)
        assertTrue("저장하거나 이체하지 않고 자동 점검도 시작하지 않아요" in text)
    }

    @Test fun badInputsAreReportedWithoutThrowingAcrossTheSwiftBoundary() {
        assertTrue("예측 기간" in ledger.preview(BudgetView.FORECAST, months = 5))
        assertTrue("구매 금액" in ledger.preview(BudgetView.PURCHASE, price = 0))
        assertTrue("저축 상한" in ledger.preview(BudgetView.WATCH, limit = 0))
        assertTrue("0원부터" in ledger.preview(BudgetView.FORECAST, income = FORECAST_MAX + 1))
        assertTrue("0원부터" in ledger.preview(BudgetView.PURCHASE, cash = -1))
        assertTrue("0원부터" in ledger.preview(BudgetView.WATCH, reserve = SavingsRule.MAX_AMOUNT + 1))
        assertTrue("기기 날짜" in ledger.preview(BudgetView.FORECAST, day = Long.MIN_VALUE))
        assertTrue("기기 날짜" in ledger.preview(BudgetView.PURCHASE, day = LocalDate.of(9999, 12, 31).toEpochDay()))
    }
}
