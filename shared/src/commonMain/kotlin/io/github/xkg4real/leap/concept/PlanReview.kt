package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.math.abs

/** 화면에서 대조할 출금 알림. 두 알림이 실제 두 건의 출금이라는 뜻은 아니다. */
data class PlanReview(val notices: List<BankEvent>)

/**
 * 숨긴 알림을 뺀 [bankHistory] 결과에서만 찾는다. 지난달에 직접 연결한 알림의 금액이
 * 다시 보이거나, 원래 금액과 예정액에 해당하는 알림이 여럿이면 사용자가 대조한다.
 * 은행 계좌와 상대방을 알 수 없으므로 금액이 다른 임의의 출금은 짝짓지 않는다.
 */
fun planReviews(rows: List<BankRow>, plans: List<BankPlan>, today: LocalDate): Map<String, PlanReview> {
    if (rows.isEmpty() || plans.isEmpty()) return emptyMap()
    val month = YearMonth.from(today)
    val current = month.atDay(1).toEpochDay()..today.toEpochDay()
    val visible = rows.associateBy { it.event.id }
    val outgoing = visible.values.filter { !it.event.incoming && it.event.day in current }
    val result = mutableMapOf<String, PlanReview>()
    for (plan in plans) {
        if (plan.confirmed(month)) continue
        if (plan.kind != BankKind.SAVINGS && plan.kind != BankKind.TRANSFER && plan.kind != BankKind.CMA) continue
        val basis = visible[plan.eventId]?.event ?: continue
        if (basis.incoming || basis.kind != plan.kind || basis.source.isBlank()) continue
        val previous = LocalDate.ofEpochDay(basis.day)
        val priorMonth = YearMonth.from(previous)
        if (priorMonth.monthsUntil(month) != 1L || abs(previous.dayOfMonth - plan.on(priorMonth)) > 2) continue

        val due = plan.on(month)
        val candidates = outgoing.filter { row ->
            val event = row.event
            event.source == basis.source && event.kind == plan.kind &&
                (event.amount == basis.amount || event.amount == plan.amount) &&
                event.day - basis.day in 24L..35L && abs(LocalDate.ofEpochDay(event.day).dayOfMonth - due) <= 2
        }
        if (candidates.isEmpty() || candidates.singleOrNull()?.event?.amount == plan.amount) continue
        // 다른 일정과도 맞으면 일부만 보여 주고 차액이나 중복을 암시하지 않는다.
        // 이미 확인한 일정도 다른 알림의 주인일 수 있다.
        val contested = candidates.any { row ->
            val event = row.event
            val day = LocalDate.ofEpochDay(event.day).dayOfMonth
            row.linked != null || plans.any { other ->
                val origin = visible[other.eventId]?.event
                other.id != plan.id && other.kind == plan.kind && abs(day - other.on(month)) <= 2 &&
                    (origin == null || origin.source == event.source) &&
                    (other.amount == event.amount || origin?.amount == event.amount)
            }
        }
        if (!contested) result[plan.id] = PlanReview(candidates.map { it.event })
    }
    return result
}
