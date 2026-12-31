package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 모든 현금을 오늘 확인했을 때만 입력을 돕는다. 사용자가 직접 적은 잔액은 저장하지 않는다. */
fun LedgerView.purchaseCash(today: Long): Long? {
    val guard = savingsGuard
    if (guard != null && guard.month == YearMonth.from(LocalDate.ofEpochDay(today)) &&
        (guard.pendingCash.isNotEmpty() || guard.deleted)) return null
    val cash = holdings.filter { it.kind == AssetKind.CASH }
    if (cash.isEmpty() || cash.any { it.checkedDay != today }) return null
    return cash.sumOf { it.amount }.takeIf { it <= FORECAST_MAX }
}

data class PurchaseInputs(
    val cash: Long,
    val living: Long,
    val price: Long,
    val reserve: Long = 0L,
    val monthlyExtra: Long = 0L,
    val salaryDelay: Int = 0,
) {
    init {
        require(listOf(cash, living, price, reserve, monthlyExtra).all { it in 0..FORECAST_MAX })
        require(salaryDelay in 0..7)
    }
}

/** 예정 입금은 하루의 지출을 모두 처리한 다음에 반영한다. */
data class CashDay(
    val date: LocalDate, val salary: Long, val bills: Long, val transfers: Long,
    val living: Long, val extra: Long, val low: Long,
) {
    val close get() = low + salary
}

data class PurchasePlan(
    val inputs: PurchaseInputs, val days: List<CashDay>, val lastCandidate: LocalDate,
    val foreign: Set<Currency>,
) {
    val lowest = days.minBy { it.low }
    val firstDeficit = days.firstOrNull { it.low < 0L }
    val firstBelowReserve = days.firstOrNull { it.low < inputs.reserve }
    val firstDeficitIfBoughtToday = days.firstOrNull { it.low < inputs.price }

    // 기간 내 한 번이라도 원래 자금이 모자라면 뒤늦은 급여로 그 부족분을 메우지 않는다.
    val availableToday = if (foreign.isNotEmpty() || firstBelowReserve != null) null else lowest.low - inputs.reserve

    /** 구매하면 당일부터 매일 잔액이 같은 금액만큼 낮아진다. 마지막으로 부족한 날의 다음 날이 첫 후보. */
    val earliest: LocalDate? = if (availableToday == null || inputs.price == 0L) null else {
        val index = days.indexOfLast { it.low < inputs.price + inputs.reserve } + 1
        days.getOrNull(index)?.date?.takeIf { it <= lastCandidate }
    }

    fun lowAfterPurchase(day: CashDay) = if (earliest != null && day.date >= earliest) day.low - inputs.price else day.low
}

/**
 * 오늘부터 다음 달 말까지의 구매 후보를 다다음 달 말까지 검토한다.
 * 이번 달 지나간 월급은 현금에 포함됐다고 보고, 지난 미확인 출금 일정은 오늘 확보한다.
 * 기타 입금은 내 계좌 간 이동일 수 있어 제외한다. 공휴일은 추정하지 않는다.
 */
fun LedgerView.purchasePlan(today: Long, inputs: PurchaseInputs): PurchasePlan {
    val now = LocalDate.ofEpochDay(today)
    val current = YearMonth.from(now)
    val last = current.plusMonths(2).atEndOfMonth()
    val salaries = mutableMapOf<LocalDate, Long>()
    val transfers = mutableMapOf<LocalDate, Long>()
    val bills = mutableMapOf<LocalDate, Long>()
    val foreign = mutableSetOf<Currency>()
    fun MutableMap<LocalDate, Long>.add(day: LocalDate, amount: Long) {
        this[day] = getOrElse(day) { 0L } + amount
    }
    for (index in 0L..2L) {
        val month = current.plusMonths(index)
        for (plan in bankPlans) {
            if (plan.confirmed(month)) continue
            val due = month.atDay(plan.on(month))
            when (plan.kind) {
                BankKind.SALARY -> if (due > now) salaries.add(due.plusDays(inputs.salaryDelay.toLong()), plan.amount)
                BankKind.DEPOSIT -> continue
                else -> transfers.add(maxOf(due, now), plan.amount)
            }
        }
        for (expense in expenses) {
            if (!expense.billedIn(month)) continue
            val due = month.atDay(minOf(expense.day, month.lengthOfMonth()))
            if (due < now) continue
            if (expense.currency == Currency.KRW) bills.add(due, expense.amount) else foreign += expense.currency
        }
    }
    var balance = inputs.cash
    val days = (today..last.toEpochDay()).map { day ->
        val date = LocalDate.ofEpochDay(day)
        val length = date.lengthOfMonth()
        // 매달 남은 일수에 비례해 생활비를 원 단위로 나누며 한 달 전체 합은 입력액과 같다.
        val living = inputs.living * date.dayOfMonth / length - inputs.living * (date.dayOfMonth - 1) / length
        val extra = if (date.dayOfMonth == 1 && date > now) inputs.monthlyExtra else 0L
        val bill = bills[date] ?: 0L
        val transfer = transfers[date] ?: 0L
        val low = balance - bill - transfer - living - extra
        CashDay(date, salaries[date] ?: 0L, bill, transfer, living, extra, low).also { balance = it.close }
    }
    return PurchasePlan(inputs, days, current.plusMonths(1).atEndOfMonth(), foreign)
}
