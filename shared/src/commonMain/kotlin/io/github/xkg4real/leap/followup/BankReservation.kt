package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.MAX_BANK_AMOUNT
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 모두 사용자가 대조하는 상태다. 은행의 응답이나 실제 출금 상태를 나타내지 않는다. */
enum class ReservationStatus { UNKNOWN, DIFFERENT, MATCHED }

/** 은행 앱·계좌·거래 번호를 보관하지 않는다. 첫 적용 예정일은 앱을 떠나기 전에 확정한 비교 기준이다. */
data class BankReservation(
    val amount: Long, val firstDay: Long, val startedDay: Long,
    val status: ReservationStatus = ReservationStatus.UNKNOWN, val reviewedDay: Long? = null,
) {
    init {
        require(amount in 1L..MAX_BANK_AMOUNT && firstDay >= startedDay)
        LocalDate.ofEpochDay(startedDay)
        LocalDate.ofEpochDay(firstDay)
        require((status == ReservationStatus.UNKNOWN) == (reviewedDay == null))
        if (reviewedDay != null) {
            require(reviewedDay >= startedDay)
            LocalDate.ofEpochDay(reviewedDay)
        }
    }

    internal fun fits(plan: BankPlan): Boolean {
        val month = YearMonth.from(LocalDate.ofEpochDay(firstDay))
        val start = YearMonth.from(LocalDate.ofEpochDay(startedDay))
        return plan.canReviewReservation && amount == plan.amount && start.monthsUntil(month) in 0L..2L &&
            month.atDay(plan.on(month)).toEpochDay() == firstDay
    }
}

val BankPlan.canReviewReservation
    get() = kind == BankKind.SAVINGS || kind == BankKind.TRANSFER || kind == BankKind.CMA

/** 이번 달 출금을 이미 확인했거나 날짜가 지났으면 다음 달부터 두 회차를 제시한다. */
fun BankPlan.reservationDates(today: Long): List<Long> {
    val month = YearMonth.from(LocalDate.ofEpochDay(today))
    return (0L..2L).mapNotNull { offset ->
        val next = runCatching { month.plusMonths(offset) }.getOrNull() ?: return@mapNotNull null
        next.atDay(on(next)).toEpochDay().takeIf { it >= today && !confirmed(next) }
    }.take(2)
}

/** 일정 편집은 은행 예약 확인을 생성할 수 없다. 금액·대상·일정이 달라진 경우 이전 대조 결과를 버린다. */
internal fun BankPlan.withExistingReservation(previous: BankPlan?): BankPlan {
    val same = previous != null && previous.id == id && previous.label == label && previous.kind == kind &&
        previous.amount == amount && previous.day == day && previous.eventId == eventId
    return copy(reservation = previous?.reservation?.takeIf { same })
}

/** 앱에서 확인한 결과만 바꾼다. 목표 납입액·점검 완료·출금 확인은 절대로 함께 갱신하지 않는다. */
fun Ledger.updateReservation(expected: BankPlan, next: BankReservation?, today: Long): Ledger {
    require(expected in bankPlans && expected.canReviewReservation)
    val old = expected.reservation
    require(old != next)
    if (old == null) {
        require(next != null && next.status == ReservationStatus.UNKNOWN && next.startedDay == today)
        require(next.firstDay in expected.reservationDates(today))
    } else if (next != null) {
        require(today >= (old.reviewedDay ?: old.startedDay))
        require(next.amount == old.amount && next.firstDay == old.firstDay && next.startedDay == old.startedDay)
        require(next.status != old.status && (next.reviewedDay == null || next.reviewedDay == today))
        require(old.status != ReservationStatus.MATCHED || next.status == ReservationStatus.UNKNOWN)
    }
    return copy(bankPlans = bankPlans.map { if (it == expected) it.copy(reservation = next) else it })
}
