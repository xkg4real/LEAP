package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate

/** [today]에 본 정기지출 일정. 날짜가 지났다고 결제됐다고 보지 않는다. */
class MonthSchedule(expenses: List<Expense>, val today: LocalDate) {
    val month = YearMonth.from(today)
    /** 원장에는 제외한 일정과 원래 알림 선택도 남긴다. 해지 기록만으로 일정을 바꾸지 않는다. */
    val active = expenses.filter { it.activeIn(month) }
    // Store a 31st unchanged even in February.
    /** 이번 달에 나가는 항목. */
    val billed = active.filter { it.billedIn(month) }.map { it.copy(day = it.day.coerceAtMost(today.lengthOfMonth())) }
    /** 몇 달에 한 번 내거나 무료 체험 중이거나 다른 요금에 포함돼 이번 달 합계에 없는 항목. */
    val absent = active.filterNot { it.billedIn(month) }
    val total = billed.wonTotal()
    val foreign = billed.foreign()
    val charges = active.map { it.charge(today) }
    /** 오늘 미리 알릴 결제. 무료 체험이 끝나거나 여섯 달 넘게 쓴 구독이 갱신되기 전이다. */
    val renewals: List<Pair<Expense, Long>> = active.mapNotNull { item ->
        val charge = item.nextCharge(today) ?: return@mapNotNull null
        val warns = item.warnsOn(charge) ?: return@mapNotNull null
        (item to charge.toEpochDay()).takeIf { today >= warns && today < charge }
    }.sortedBy { it.second }
}

/** 이번 달 합계에 없는 까닭과 다음 결제일. */
fun Expense.absence(today: Long): String {
    val next = nextCharge(LocalDate.ofEpochDay(today))?.toEpochDay()
    return when {
        included -> "다른 요금에 포함"
        next == null -> "예정된 결제 없음"
        inTrial(today) -> "무료 체험 중 · ${shortDate(next, today)}부터 결제"
        else -> "${cycleName(every)} · 다음 결제 ${shortDate(next, today)}"
    }
}
