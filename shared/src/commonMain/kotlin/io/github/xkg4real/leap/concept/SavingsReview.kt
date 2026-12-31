package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 월초 기준 목표액과 이번 달 전체 일정의 차이. 이미 확인한 일정도 한 번만 뺀다. */
internal fun Goal.monthlyGap(progress: GoalProgress, plans: List<BankPlan>): Long? {
    val target = progress.monthly ?: return null
    val scheduled = plans.filter { it.id in planIds && kind.accepts(it) }.sumOf { it.amount }
    return (target - scheduled).coerceIn(0L, progress.remaining)
}

/** 목표의 부족액은 계산할 수 있어도 추가 저축 추정액은 없을 수 있다. 계좌 잔액이나 거래 지시로 쓰지 않는다. */
data class SavingsReview(val gap: Long, val note: String, val estimate: SavingsEstimate? = null)
data class SavingsEstimate(val extra: Long, val salary: Long, val recurring: Long, val outgoing: Long, val living: Long)

/**
 * 기기에서 이번 달만 다시 계산한다. [sources]는 일반 결제 감지에 동의한 앱의 표시 이름이다.
 * [payments]는 직접 연결한 결제처를 반영한 목록이다. 알림 원문이나 은행 입출금을 더하지 않는다.
 */
fun LedgerView.savingsReview(
    goalId: String, today: Long, payments: List<Payment> = emptyList(), sources: Set<String> = emptySet(),
    missed: Boolean = false,
): SavingsReview? {
    val date = LocalDate.ofEpochDay(today)
    val month = YearMonth.from(date)
    val active = planGoals(month)
    val goal = active.singleOrNull { it.id == goalId } ?: return null
    val gap = goal.monthlyGap(goal.progress(month, bankPlans, expenses), bankPlans) ?: return null
    fun hold(reason: String) = SavingsReview(gap, reason)
    if (gap == 0L) return hold("이번 달 등록한 일정으로 월 목표액을 채울 수 있어요.")
    if (active.any { it.id != goal.id && it.progress(month, bankPlans, expenses).remaining > 0 }) {
        return hold("진행 중인 저축 목표가 여럿이라 남는 돈을 한 목표에 배정하지 않았어요.")
    }
    val salaries = bankPlans.filter { it.kind == BankKind.SALARY }
    if (salaries.isEmpty() || salaries.any { !it.confirmed(month) }) return hold("이번 달 월급 입금을 먼저 확인해 주세요.")
    val charges = expenses.filter { it.activeIn(month) && !it.included }
    if (charges.isEmpty()) return hold("등록한 정기지출이 없어 추가 저축액을 계산하지 않았어요.")
    if (cashOutlook(today) != null) return hold("곧 나갈 돈이 기록한 현금보다 많아요. 출금 일정을 먼저 확인해 주세요.")
    if (sources.isEmpty()) return hold("일반 결제 알림을 확인할 수 없어 추가 저축액을 계산하지 않았어요.")
    if (missed) return hold("지난달이나 이번 달에 읽지 못한 결제가 있어 추가 저축액을 계산하지 않았어요.")

    val previous = month.minusMonths(1)
    val start = previous.atDay(1).toEpochDay()
    val current = month.atDay(1).toEpochDay()
    val selected = payments.filter { it.source in sources && it.day <= today }
    val partial = "지난달과 이번 달의 일반 결제 기록이 부족해 추가 저축액을 계산하지 않았어요."
    if (sources.any { source -> selected.none { it.source == source && !it.cancelled && it.day <= start } }) return hold(partial)
    if (charges.any { it.currency != Currency.KRW } || selected.any { it.day >= start && it.currency != Currency.KRW }) {
        return hold("외화 결제가 있어 원화만으로 추가 저축액을 계산하지 않았어요.")
    }

    // 지난달 승인과 이번 달 취소도 함께 반영한다. 첫날 이전의 기록은 취소 처리 뒤에 제외한다.
    val settled = PaymentDetector.settled(selected).filter { it.day >= start }
    val before = settled.filter { it.day < current }
    val now = settled.filter { it.day >= current }
    if (sources.any { source -> before.none { it.source == source } || now.none { it.source == source } }) return hold(partial)
    val last = before.outsideSchedule(charges, previous)
    val recent = now.outsideSchedule(charges, month)
    if (last.none { it.merchantId == SHOP } || recent.none { it.merchantId == SHOP }) return hold(partial)

    // 지난달 한 달치보다 적게 잡지 않고, 이번 달에 벌써 더 썼으면 그 차이만큼 늘린다.
    val same = previous.atDay(minOf(date.dayOfMonth, previous.lengthOfMonth())).toEpochDay()
    val living = maxOf(last.sumOf { it.amount }, recent.sumOf { it.amount } + last.filter { it.day > same }.sumOf { it.amount })
    val salary = salaries.sumOf { it.amount }
    val recurring = charges.sumOf { if (it.billedIn(month)) it.amount else (it.amount + it.every - 1) / it.every }
    val outgoing = bankPlans.filter { it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT }.sumOf { it.amount }
    val extra = (salary - recurring - outgoing - living).coerceIn(0L, gap)
    val note = if (extra == 0L) "예상 지출을 빼면 추가로 저축할 여유가 없어요."
        else "알림에 없는 지출은 빠질 수 있어요. 이체 전 실제 잔액을 확인해 주세요."
    return SavingsReview(gap, note, SavingsEstimate(extra, salary, recurring, outgoing, living))
}

/** 결제처와 금액이 일치하는 정기지출은 그 달에 한 건만 제외한다. 더 나온 건이나 미등록 구독은 남긴다. */
private fun List<Payment>.outsideSchedule(charges: List<Expense>, month: YearMonth): List<Payment> {
    val scheduled = charges.filter { it.billedIn(month) }.map { it.contract(month) }.toMutableList()
    return filter { payment ->
        val match = scheduled.indexOfFirst {
            it.merchantId == payment.merchantId && it.amount == payment.amount &&
                (it.merchantId != SHOP || sameShop(it.shop.orEmpty(), payment.shop))
        }
        if (match >= 0) scheduled.removeAt(match)
        match < 0
    }
}
