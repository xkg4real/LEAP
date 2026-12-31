package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.math.abs

/** 알림을 대조한 결과다. 어느 값도 실제 거래의 성공·실패나 중복 출금을 뜻하지 않는다. */
enum class PlanReviewStatus { PREVIOUS_AMOUNT, EXPECTED_AMOUNT, MULTIPLE, UNCLEAR, NO_MATCH }

data class PlanReview(val notices: List<BankEvent>, val status: PlanReviewStatus, val dueDay: Long) {
    val needsAttention get() = status != PlanReviewStatus.EXPECTED_AMOUNT
}

/** 금액이 달라졌거나 여러 건이어서 직접 대조할 알림이 있는 경우만 반환한다. */
fun planReviews(rows: List<BankRow>, plans: List<BankPlan>, today: LocalDate): Map<String, PlanReview> =
    transferReviews(rows, plans, today).filterValues { it.needsAttention && it.notices.isNotEmpty() }

val BankPlan.reviewableTransfer: Boolean
    get() = kind == BankKind.SAVINGS || kind == BankKind.TRANSFER || kind == BankKind.CMA

/**
 * 감지가 허용된 상태에서 [bankHistory]의 보이는 행 중 선택한 앱의 행만 넘긴다.
 * 직접 연결한 출금 알림에서 다음 달 한 회차만 대조한다. 이후에도 미완료 점검이 남았다면
 * 그 회차를 계속 보여 주되, 날짜 범위를 넓히거나 다른 달의 출금을 대신 붙이지 않는다.
 */
fun transferReviews(
    rows: List<BankRow>, plans: List<BankPlan>, today: LocalDate, tasks: List<CheckTask> = emptyList(),
): Map<String, PlanReview> {
    if (plans.isEmpty()) return emptyMap()
    val now = today.toEpochDay()
    val current = YearMonth.from(today)
    val pending = tasks.filter { !it.done && it.ideaKey != null }.groupBy { it.ideaKey }
    val byId = rows.groupBy { it.event.id }
    val visible = byId.mapValues { (_, copies) -> copies.distinct().singleOrNull() }
    val outgoing = rows.distinctBy { it.event }.filter { !it.event.incoming && it.event.day <= now }
    val result = mutableMapOf<String, PlanReview>()
    for (plan in plans) {
        if (!plan.reviewableTransfer) continue
        val scheduled = pending[plan.reviewKey]?.singleOrNull()?.nextDue(now)?.takeIf {
            val date = LocalDate.ofEpochDay(it)
            it <= now && date.dayOfMonth == plan.on(YearMonth.from(date))
        }
        val month = if (scheduled == null) current else YearMonth.from(LocalDate.ofEpochDay(scheduled))
        // 이번 달 거래를 확인해도 지난달 미완료 점검은 남아 있다. 대조할 회차의 확인만 적용한다.
        if (plan.confirmed(month)) continue
        val due = month.atDay(plan.on(month)).toEpochDay()
        // 오전에 알림이 없거나 휴일로 늦어진 경우를 경고하지 않는다. 수동 일정은 점검을 신청한 경우만.
        fun noMatch() {
            if (now > due + 2) result[plan.id] = PlanReview(emptyList(), PlanReviewStatus.NO_MATCH, due)
        }
        if (plan.eventId == null) {
            if (scheduled != null) noMatch()
            continue
        }
        val origin = visible[plan.eventId] ?: continue
        val basis = origin.event
        if (origin.linked != plan || basis.incoming || basis.kind != plan.kind) continue
        val previous = LocalDate.ofEpochDay(basis.day)
        val priorMonth = YearMonth.from(previous)
        if (abs(previous.dayOfMonth - plan.on(priorMonth)) > 2) continue
        if (priorMonth.monthsUntil(month) != 1L) {
            if (scheduled != null && priorMonth < month) noMatch()
            continue
        }

        val candidates = outgoing.filter { row ->
            val event = row.event
            event.source == basis.source && event.kind == plan.kind &&
                (event.amount == basis.amount || event.amount == plan.amount) &&
                event.day - basis.day in 24L..35L && abs(event.day - due) <= 2L &&
                YearMonth.from(LocalDate.ofEpochDay(event.day)) == month
        }
        if (candidates.isEmpty()) {
            if (basis.amount != plan.amount || scheduled != null) noMatch()
            continue
        }
        // 다른 일정과 겹치면 일부라도 그 일정의 자료일 수 있으므로 금액과 앱 이름을 노출하지 않는다.
        val contested = candidates.any { row ->
            val event = row.event
            val day = LocalDate.ofEpochDay(event.day).dayOfMonth
            visible[event.id] == null || row.linked != null || plans.any { other ->
                val otherOrigin = visible[other.eventId]?.event
                other.id != plan.id && other.kind == plan.kind && abs(day - other.on(month)) <= 2 &&
                    (otherOrigin == null || otherOrigin.source == event.source) &&
                    (other.amount == event.amount || otherOrigin?.amount == event.amount)
            }
        }
        val status = when {
            contested -> PlanReviewStatus.UNCLEAR
            candidates.size > 1 -> PlanReviewStatus.MULTIPLE
            candidates.single().event.amount == plan.amount -> PlanReviewStatus.EXPECTED_AMOUNT
            else -> PlanReviewStatus.PREVIOUS_AMOUNT
        }
        result[plan.id] = PlanReview(if (contested) emptyList() else candidates.map { it.event }, status, due)
    }
    return result
}
