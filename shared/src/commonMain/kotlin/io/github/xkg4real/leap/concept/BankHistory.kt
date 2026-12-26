package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.math.abs

/** 입출금 알림 하나와 견줄 만한 기록. */
data class BankRow(
    val event: BankEvent,
    val previous: BankEvent?,
    val opposite: BankEvent?,
    val linked: BankPlan?,
    val similar: BankPlan?,
)

/** [month]에 이 일정이 돌아오는 날. 없는 날짜는 말일로 맞춘다. */
fun BankPlan.on(month: YearMonth): Int = day.coerceAtMost(month.lengthOfMonth())

/** [month]의 거래를 사용자가 직접 확인했는지. */
fun BankPlan.confirmed(month: YearMonth) = checkedMonth == month.toString()

/** 이번 달 일정의 상태. 확인하기 전에는 거래가 됐다고 하지 않는다. */
fun BankPlan.status(today: LocalDate): String {
    val month = YearMonth.from(today)
    val day = on(month)
    return when {
        confirmed(month) -> "확인 완료"
        day < today.dayOfMonth -> "미확인"
        day == today.dayOfMonth -> "오늘"
        else -> "예정"
    }
}

// These comparisons are hints. No transfer is inferred to be income, a completed
// plan, or a confirmed intra-account transfer merely from its amount or timing.
fun bankHistory(events: List<BankEvent>, plans: List<BankPlan>, hidden: Set<String> = emptySet()): List<BankRow> {
    val ordered = events.sortedByDescending { it.atMillis }
    val byId = ordered.associateBy { it.id }
    val byAmount = ordered.groupBy { it.amount }
    val bound = plans.filter { it.eventId != null }.associateBy { it.eventId }
    val possiblePairs = ordered.associate { event ->
        event.id to byAmount.getValue(event.amount).singleOrNull {
            it.incoming != event.incoming && abs(it.atMillis - event.atMillis) <= 120_000L
        }
    }
    // Hidden events still prevent duplicate links, but never appear in a visible hint.
    val visible = ordered.filterNot { "bank:${it.id}" in hidden }
    return visible.map { event ->
        val opposite = possiblePairs[event.id]?.takeIf { possiblePairs[it.id]?.id == event.id }
        val linked = bound[event.id] ?: opposite?.let { bound[it.id] }
        val date = LocalDate.ofEpochDay(event.day)
        val month = YearMonth.from(date)
        val priorMonth = month.minusMonths(1)
        val previous = visible.singleOrNull { other ->
            other.source == event.source && other.kind == event.kind && other.incoming == event.incoming &&
                (event.kind == BankKind.SALARY || event.amount == other.amount) &&
                event.day - other.day in 24L..35L && LocalDate.ofEpochDay(other.day).let {
                    YearMonth.from(it) == priorMonth && abs(it.dayOfMonth - date.dayOfMonth) <= 4
                }
        }
        val similar = if (linked != null) null else plans.singleOrNull { plan ->
            val basis = byId[plan.eventId]
            val sameType = if (basis != null) {
                basis.source == event.source && basis.kind == event.kind && basis.incoming == event.incoming
            } else plan.kind == event.kind
            val salary = event.kind == BankKind.SALARY && plan.kind == BankKind.SALARY
            sameType && (salary || plan.amount == event.amount) &&
                abs(plan.on(month) - date.dayOfMonth) <= if (salary) 4 else 2
        }
        BankRow(event, previous, opposite?.takeUnless { "bank:${it.id}" in hidden }, linked, similar)
    }
}
