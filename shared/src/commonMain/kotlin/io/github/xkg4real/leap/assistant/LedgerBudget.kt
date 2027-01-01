package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.BudgetView
import io.github.xkg4real.leap.concept.FORECAST_MAX
import io.github.xkg4real.leap.concept.ForecastInputs
import io.github.xkg4real.leap.concept.PurchaseInputs
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.concept.cashForecast
import io.github.xkg4real.leap.concept.purchasePlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.Ledger

/** 아이폰에서 수정 중인 조건만 미리 계산한다. 초안이나 점검 규칙을 원장에 쓰지 않는다. */
fun Ledger.previewBudget(
    view: BudgetView, today: Long, months: Int, income: Long, living: Long, price: Long,
    extra: Long, cash: Long, reserve: Long, limit: Long,
): String {
    val maximum = if (view == BudgetView.WATCH) SavingsRule.MAX_AMOUNT else FORECAST_MAX
    val amounts = when (view) {
        BudgetView.FORECAST -> listOf(income, living, price, extra)
        BudgetView.PURCHASE -> listOf(cash, living, price, reserve, extra)
        BudgetView.WATCH -> listOf(limit, living, reserve)
    }
    if (amounts.any { it !in 0L..maximum }) return "금액은 0원부터 ${won(maximum)}까지 입력해 주세요."
    return try {
        when (view) {
            BudgetView.FORECAST -> {
                if (months !in listOf(3, 6, 12)) return "예측 기간을 3개월, 6개월, 12개월 중에서 골라 주세요."
                val current = YearMonth.from(LocalDate.ofEpochDay(today))
                forecastSummary(current, ForecastInputs(months, income, living, price, extra))
            }
            BudgetView.PURCHASE -> {
                if (price == 0L) return "구매 금액을 1원 이상 입력해 주세요."
                purchaseSummary(today, PurchaseInputs(cash, living, price, reserve, extra))
            }
            BudgetView.WATCH -> {
                if (limit == 0L) return "월 저축 상한을 1원 이상 입력해 주세요."
                "월 저축 상한 ${won(limit)}\n월 생활비 ${won(living)} · 남길 돈 ${won(reserve)}\n" +
                    "입력한 조건만 확인해요. 저장하거나 이체하지 않고 자동 점검도 시작하지 않아요."
            }
        }
    } catch (_: IllegalArgumentException) {
        // 기기 날짜가 지원 범위를 벗어나도 Kotlin 예외를 Swift로 넘기지 않는다.
        "이 기간은 계산할 수 없어요. 기기 날짜와 입력한 조건을 확인해 주세요."
    }
}

private fun Ledger.forecastSummary(current: YearMonth, input: ForecastInputs): String {
    val forecast = cashForecast(current, input)
    val total = forecast.rows.last().scenarioTotal
    val deficit = forecast.firstDeficit
    return buildString {
        appendLine("${input.months}개월 예상 순유입 ${won(total)}")
        if (forecast.excludedCurrencies.isNotEmpty()) {
            appendLine("외화 결제(${forecast.excludedCurrencies.joinToString { it.name }})는 원화 계산에서 제외했어요.")
        }
        appendLine(if (deficit == null) "매달 입금이 지출을 충당해요."
            else "처음으로 지출이 입금을 넘는 달은 ${deficit.year}년 ${deficit.monthValue}월이에요.")
        append("다음 달부터 월 입금은 입력한 ${won(input.income)}만 반영해요. 원장에 등록한 원화 정기지출과 출금 일정, 매달 생활비와 추가 지출을 빼요.")
        if (input.purchase > 0L) append(" 구매 금액은 첫 달에 한 번만 빼요.")
    }
}

private fun Ledger.purchaseSummary(today: Long, input: PurchaseInputs): String {
    val plan = purchasePlan(today, input)
    return buildString {
        appendLine(when {
            plan.foreign.isNotEmpty() -> "외화 결제(${plan.foreign.joinToString { it.name }})가 있어 구매 시점을 정할 수 없어요."
            plan.firstDeficit != null -> "구매 전에도 ${fullDate(plan.firstDeficit.date.toEpochDay())}에 잔액이 부족해요."
            plan.firstBelowReserve != null -> "구매 전에도 ${fullDate(plan.firstBelowReserve.date.toEpochDay())}에 남길 돈을 지키기 어려워요."
            plan.earliest != null -> "첫 구매 후보일 ${fullDate(plan.earliest.toEpochDay())}"
            else -> "다음 달 말까지는 구매 후 남길 돈을 지킬 수 있는 날이 없어요."
        })
        plan.availableToday?.let { appendLine("오늘 구매에 쓸 수 있는 예상 금액은 ${won(it)}이에요.") }
        append("입력한 잔액 ${won(input.cash)}을 기준으로 다다음 달 말까지 등록한 원화 정기지출과 미확인 출금, 생활비를 반영해요.")
        if (input.monthlyExtra > 0L) append(" 추가 지출은 다음 달부터 매월 1일에 빼요.")
        append(" 등록한 월급은 입금일 다음 날부터 쓸 수 있다고 보고, 기타 입금은 제외해요.")
    }
}
