package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 월 입금 합계는 등록한 월급과 기타 입금을 대체한다. 입력한 일회성 구매는 다음 달에만 넣는다. */
data class ForecastInputs(
    val months: Int, val income: Long, val living: Long, val purchase: Long = 0L, val additional: Long = 0L,
) {
    init {
        require(months == 3 || months == 6 || months == 12)
        require(listOf(income, living, purchase, additional).all { it in 0L..FORECAST_MAX })
    }
}

data class ForecastMonth(
    val month: YearMonth, val bills: Long, val baseline: Long, val scenario: Long,
    val baselineTotal: Long, val scenarioTotal: Long,
) {
    val impact get() = scenarioTotal - baselineTotal
}

data class CashForecast(
    val living: LivingEstimate, val outgoing: Long, val rows: List<ForecastMonth>,
    val excludedCurrencies: Set<Currency>,
) {
    val firstDeficit get() = rows.firstOrNull { it.scenario < 0L }?.month
}

fun LedgerView.plannedIncome(): Long? = bankPlans
    .filter { it.kind == BankKind.SALARY || it.kind == BankKind.DEPOSIT }
    .sumOf { it.amount }.takeIf { it > 0L }

/** 다음 달부터 월 단위 순유입을 비교한다. 실제 잔액이나 월중 특정일의 지급 가능액은 계산하지 않는다. */
fun LedgerView.cashForecast(current: YearMonth, input: ForecastInputs, history: ForecastHistory = ForecastHistory()): CashForecast {
    val living = history.estimate(current, input.living)
    val outgoing = bankPlans.filterNot { it.kind == BankKind.SALARY || it.kind == BankKind.DEPOSIT }.sumOf { it.amount }
    val excluded = mutableSetOf<Currency>()
    var baseTotal = 0L
    var scenarioTotal = 0L
    val rows = (1..input.months).map { number ->
        val month = current.plusMonths(number.toLong())
        val billed = expenses.filter { it.billedIn(month) }
        excluded += billed.map { it.currency }.filterNot { it == Currency.KRW }
        val bills = billed.wonTotal()
        val base = input.income - bills - outgoing - living.amount
        val changed = base - input.additional - if (number == 1) input.purchase else 0L
        baseTotal += base
        scenarioTotal += changed
        ForecastMonth(month, bills, base, changed, baseTotal, scenarioTotal)
    }
    return CashForecast(living, outgoing, rows, excluded)
}
