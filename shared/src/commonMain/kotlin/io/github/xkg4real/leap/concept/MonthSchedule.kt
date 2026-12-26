package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.won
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

/** 이번 달 예정일이 지났는지. 예시([demo])에서는 오늘 날짜의 결제도 끝난 것으로 본다. */
fun Expense.past(today: LocalDate, demo: Boolean = false) = day < today.dayOfMonth || demo && day == today.dayOfMonth

/** 이번 달 일정의 상태. 내 기록은 예정일이 지났다는 것만 알고 실제로 결제됐는지는 모른다. */
fun Expense.status(today: LocalDate, demo: Boolean = false) = if (!past(today, demo)) "예정" else if (demo) "결제" else "일정 지남"

/** 고정비 목록에서 이름 아래에 적는 날짜와 상태. 지난달 금액은 예시에만 있다. */
fun Expense.billNote(today: LocalDate, demo: Boolean = false): String {
    if (!demo) return "${day}일 · " + if (day == today.dayOfMonth) "오늘" else status(today)
    val change = when {
        amount == previous -> "변동 없음"
        amount > previous -> "${won(amount - previous)} 증가"
        else -> "${won(previous - amount)} 감소"
    }
    return "${day}일 ${if (past(today, demo)) "납부 완료" else "납부 예정"} · $change"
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
