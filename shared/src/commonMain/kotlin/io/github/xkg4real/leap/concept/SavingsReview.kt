package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.won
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

/** 오래된 계좌 하나를 빼고 계산하면 월급만으로 산출한 더 큰 제안으로 되돌아갈 수 있다. */
fun LedgerView.needsCashRefresh(today: Long) =
    holdings.any { it.kind == AssetKind.CASH && it.checkedDay != today }

/** 월초 기준 목표액과 이번 달 전체 일정의 차이. 이미 확인한 일정도 한 번만 뺀다. */
internal fun Goal.monthlyGap(progress: GoalProgress, plans: List<BankPlan>, month: YearMonth): Long? {
    val target = progress.monthly ?: return null
    val scheduled = plans.filter { it.id in planIds && kind.accepts(it) }.sumOf { it.amount }
    return (target - scheduled - (additional[month] ?: 0L)).coerceIn(0L, progress.remaining)
}

/** 목표의 부족액은 계산할 수 있어도 추가 저축 추정액은 없을 수 있다. 계좌 잔액이나 거래 지시로 쓰지 않는다. */
data class GoalShare(val goalId: String, val gap: Long, val amount: Long = 0L)
data class SavingsReview(
    val gap: Long, val note: String, val estimate: SavingsEstimate? = null,
    val shares: List<GoalShare> = emptyList(), val paid: Long = 0L,
)
data class SavingsEstimate(val extra: Long, val salary: Long, val recurring: Long, val outgoing: Long, val living: Long)

/**
 * 기기에서 이번 달만 다시 계산한다. [sources]는 일반 결제 감지에 동의한 앱의 표시 이름이다.
 * [payments]는 직접 연결한 결제처를 반영한 목록이다. 알림 원문이나 은행 입출금을 더하지 않는다.
 * [rule]의 월 한도와 추정 여유액 양쪽에서 일정 외 월 누계만 차감한다.
 */
fun LedgerView.savingsReview(
    goalId: String, today: Long, payments: List<Payment> = emptyList(), sources: Set<String> = emptySet(),
    missed: Boolean = false, rule: SavingsRule? = null,
): SavingsReview? {
    if (rule != null && rule.goalId != goalId) return null
    val date = LocalDate.ofEpochDay(today)
    val month = YearMonth.from(date)
    val active = planGoals(month)
    val ids = rule?.orderedIds ?: listOf(goalId)
    val targets = ids.map { id -> active.singleOrNull { it.id == id } ?: return null }
    val remaining = targets.map { it.progress(month, bankPlans, expenses) }
    if (remaining.all { it.remaining == 0L }) return null
    val needed = targets.mapIndexed { index, goal ->
        val progress = remaining[index]
        val gap = if (index == 0 && rule?.priorityUntilFull == true) {
            val pending = bankPlans.filter { it.id in goal.planIds && !it.confirmed(month) }.sumOf { it.amount }
            (progress.remaining - pending).coerceAtLeast(0L)
        } else goal.monthlyGap(progress, bankPlans, month) ?: 0L
        GoalShare(goal.id, gap)
    }
    val gap = needed.sumOf { it.gap }
    val paid = goals.sumOf { it.additional[month] ?: 0L }
    fun hold(reason: String) = SavingsReview(gap, reason, shares = needed, paid = paid)
    val guard = savingsGuard?.takeIf { it.month == month }
    if (guard?.deleted == true) return hold("이번 달 추가 납입 기록이 있는 목표를 삭제해 이번 달 제안을 쉬어요.")
    if (guard != null && guard.pendingCash.isNotEmpty()) return hold("추가 납입 후 남은 현금을 자산에서 한 번 확인해 주세요.")
    if (rule != null && targets.any { month in it.history && it.history[month] != it.reconcile(month, bankPlans).history[month] }) {
        return hold("이번 달 목표에 기록된 납입액과 일정의 확인액이 달라요. 추가 저축 전에 내역을 확인해 주세요.")
    }
    val linked = targets.flatMap { it.planIds }
    if (linked.distinct().size != linked.size) return hold("같은 납입 일정이 여러 목표에 연결돼 있어요. 한 목표에만 연결해 주세요.")
    if (active.any { it.id !in ids && it.progress(month, bankPlans, expenses).remaining > 0 }) {
        return hold("진행 중인 저축 목표가 여럿이에요. 자동 점검에서 모든 목표의 순서를 정해 주세요.")
    }
    if (gap == 0L) return hold(if (paid == 0L) "이번 달 등록한 일정으로 월 목표액을 채울 수 있어요."
        else "이번 달 등록한 일정과 확인한 납입으로 목표액을 채울 수 있어요.")
    val salaries = bankPlans.filter { it.kind == BankKind.SALARY }
    if (salaries.isEmpty() || salaries.any { !it.confirmed(month) }) return hold("이번 달 월급 입금을 먼저 확인해 주세요.")
    val charges = expenses.filter { it.activeIn(month) && !it.included }
    if (charges.isEmpty()) return hold("등록한 정기지출이 없어 추가 저축액을 계산하지 않았어요.")
    if (needsCashRefresh(today)) return hold("오늘 확인하지 않은 현금 잔액이 있어요. 최근 입출금을 반영한 잔액을 확인해 주세요.")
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
    if (rule?.pauseAbove != null && (rule.pauseMonth == null || rule.pauseMonth == month)) {
        val scope = if (rule.medicalOnly) "병원·의원·약국 이름이 있는 결제" else "감지한 결제"
        val spent = now.filter { !rule.medicalOnly || medicalName.containsMatchIn(it.shop.orEmpty()) }.sumOf { it.amount }
        if (spent > rule.pauseAbove) {
            return hold("이번 달 $scope 합계가 ${won(spent)}으로 ${won(rule.pauseAbove)}을 넘어 저축 제안을 쉬어요.")
        }
    }
    // 이번 달부터 제외한 일정도 지난달에는 정기지출일 수 있다. 결제한 달마다 청구 여부를 판단한다.
    val last = before.outsideSchedule(expenses, previous)
    val recent = now.outsideSchedule(expenses, month)
    if (last.none { it.merchantId == SHOP } || recent.none { it.merchantId == SHOP }) return hold(partial)

    // 지난달 한 달치보다 적게 잡지 않고, 이번 달에 벌써 더 썼으면 그 차이만큼 늘린다.
    val same = previous.atDay(minOf(date.dayOfMonth, previous.lengthOfMonth())).toEpochDay()
    val living = maxOf(rule?.livingFloor ?: 0L, last.sumOf { it.amount }, recent.sumOf { it.amount } + last.filter { it.day > same }.sumOf { it.amount })
    val salary = salaries.sumOf { it.amount }
    val recurring = charges.sumOf { if (it.billedIn(month)) it.amount else (it.amount + it.every - 1) / it.every }
    val outgoing = bankPlans.filter { it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT }.sumOf { it.amount }
    val margin = salary - recurring - outgoing - living - paid
    // 월급 기준과 최근 현금 기준은 별개의 상한이다. 두 계산의 출금을 합쳐서 또 빼지 않는다.
    val cash = cashAfterCommitments(date, living - recent.sumOf { it.amount }, living)
    val available = minOf(margin, cash ?: margin).coerceAtLeast(0L)
    val limit = rule?.let { (it.monthlyLimit - paid).coerceAtLeast(0L) } ?: gap
    val extra = (available - (rule?.reserve ?: 0L)).coerceIn(0L, minOf(gap, limit))
    val note = when {
        limit == 0L -> "이번 달 추가 저축 한도를 다 사용했어요."
        cash != null && cash < margin && extra == 0L ->
            "최근 기록한 현금에서 남은 지출과 남겨 둘 돈을 빼면 추가 저축 여유가 없어요."
        extra == 0L && margin > 0L -> "지정한 금액을 남겨 두면 이번 달 추가 저축 여유가 없어요."
        extra == 0L -> "예상 지출을 빼면 추가로 저축할 여유가 없어요."
        cash != null && cash < margin -> "최근 기록한 현금과 남은 지출도 고려했어요. 이체 전 실제 잔액을 확인해 주세요."
        cash == null -> "현금 잔액 없이 월급과 지출로만 추정했어요. 이체 전 실제 잔액을 확인해 주세요."
        else -> "알림에 없는 지출은 빠질 수 있어요. 이체 전 실제 잔액을 확인해 주세요."
    }
    var left = extra
    val shares = needed.map { share ->
        val amount = minOf(left, share.gap)
        left -= amount
        share.copy(amount = amount)
    }
    return SavingsReview(gap, note, SavingsEstimate(extra, salary, recurring, outgoing, living), shares, paid)
}

private val medicalName = Regex("병원|의원|약국|치과|한의원|의료원")

/** 최근 직접 확인한 현금이 있을 때만 더 낮은 상한으로 쓴다. 미확인 출금은 예정일이 지났어도 보류한다. */
private fun LedgerView.cashAfterCommitments(date: LocalDate, livingLeft: Long, monthlyLiving: Long): Long? {
    val today = date.toEpochDay()
    val cash = holdings.filter { it.kind == AssetKind.CASH && it.checkedDay == today }
    if (cash.isEmpty()) return null
    val month = YearMonth.from(date)
    val bills = expenses.filter { it.billedIn(month) && it.day >= date.dayOfMonth }.sumOf { it.amount }
    val pending = bankPlans.filter {
        it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT && !it.confirmed(month)
    }.sumOf { it.amount }
    // 다음 달 월급보다 먼저 빠지는 비용은 이번 달 마감 뒤에도 현금으로 남긴다.
    val next = month.plusMonths(1)
    val payday = bankPlans.filter { it.kind == BankKind.SALARY }.minOf { it.on(next) }
    val earlyBills = expenses.filter { it.billedIn(next) && it.day < payday }.sumOf { it.amount }
    val earlyPlans = bankPlans.filter {
        it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT && it.on(next) < payday
    }.sumOf { it.amount }
    // 월초부터 다음 급여 전날까지의 생활비도 올림해 확보한다.
    val days = next.lengthOfMonth().toLong()
    val earlyLiving = monthlyLiving / days * (payday - 1) +
        (monthlyLiving % days * (payday - 1) + days - 1) / days
    return cash.sumOf { it.amount } - bills - pending - livingLeft - earlyBills - earlyPlans - earlyLiving
}

/** 결제처와 통화, 금액이 일치하는 정기지출은 그 달에 한 건만 제외한다. 더 나온 건이나 미등록 구독은 남긴다. */
private fun List<Payment>.outsideSchedule(expenses: List<Expense>, month: YearMonth): List<Payment> {
    val scheduled = expenses.filter { it.billedIn(month) }.map { it.contract(month) }.toMutableList()
    return filter { payment ->
        val match = scheduled.indexOfFirst {
            it.merchantId == payment.merchantId && it.currency == payment.currency && it.amount == payment.amount &&
                (it.merchantId != SHOP || sameShop(it.shop.orEmpty(), payment.shop))
        }
        if (match >= 0) scheduled.removeAt(match)
        match < 0
    }
}
