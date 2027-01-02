package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 급여일 당일의 출금까지 감당해야 한다. 미입력·오래된 잔액과 0원을 구분한다. */
data class PaydayReview(
    val payday: LocalDate?, val bills: Long, val transfers: Long, val daily: Long,
    val verifiedCash: Long?, val foreign: Boolean, val firstShortfall: LocalDate?,
) {
    val required get() = bills + transfers + daily
    val shortage: Long? get() = verifiedCash?.takeIf { payday != null && !foreign }?.let { maxOf(0L, required - it) }

    val summary: String get() = buildString {
        val end = payday
        if (end == null) {
            append("입출금에 월급일을 등록하면 다음 급여일까지 필요한 돈을 계산해요.")
            return@buildString
        }
        append("${end.monthValue}월 ${end.dayOfMonth}일 급여가 들어오기 전까지 원화 ${Currency.KRW.format(required)} 필요")
        append("\n정기지출 ${Currency.KRW.format(bills)} · 출금 ${Currency.KRW.format(transfers)}")
        append(if (daily == 0L) " · 생활비 제외" else " · 생활비 ${Currency.KRW.format(daily)}")
        append("\n")
        when {
            foreign -> append("외화 결제가 있어 전체 부족액은 계산하지 않았어요.")
            verifiedCash == null -> append("임시 계산이에요. 자산에서 모든 현금 잔액을 오늘 날짜로 확인해 주세요.")
            shortage == 0L -> append("오늘 확인한 잔액으로 등록된 지출을 감당할 수 있어요.")
            else -> append("예상 부족액 ${Currency.KRW.format(requireNotNull(shortage))} · ${firstShortfall?.monthValue}월 ${firstShortfall?.dayOfMonth}일부터 부족")
        }
    }
}

object PaydayPlanner {
    /** 구매 시점 계산과 동일한 분배·월말·출금 우선순위 사용. 확인되지 않은 당일 급여는 가용액으로 더하지 않는다. */
    fun review(ledger: LedgerView, today: Long, living: Long = 0, delay: Int = 0): PaydayReview {
        val cash = ledger.purchaseCash(today)
        val plan = ledger.purchasePlan(today, PurchaseInputs(cash ?: 0, living, 0, salaryDelay = delay))
        val last = plan.days.indexOfFirst { it.salary > 0 }
        if (last == -1) return PaydayReview(null, 0, 0, 0, cash, false, null)
        val days = plan.days.take(last + 1)
        val end = days.last().date
        val foreign = plan.foreign.isNotEmpty() && days.any { day ->
            val date = day.date
            ledger.expenses.any {
                it.currency != Currency.KRW && it.billedIn(YearMonth.from(date)) &&
                    minOf(it.day, date.lengthOfMonth()) == date.dayOfMonth
            }
        }
        return PaydayReview(end, days.sumOf { it.bills }, days.sumOf { it.transfers },
            days.sumOf { it.living }, cash, foreign, if (cash == null || foreign) null else days.firstOrNull { it.low < 0 }?.date)
    }
}
