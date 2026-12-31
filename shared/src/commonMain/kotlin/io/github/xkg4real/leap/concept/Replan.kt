package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 사용자가 허용한 경우에만 부족한 달의 배분 순서를 조정한다. 동률은 사용자가 정한 순서다. */
fun SavingsReview.deadlineFirst(rule: SavingsRule, goals: List<Goal>): SavingsReview {
    val extra = estimate?.extra ?: return this
    if (rule.priorityUntilFull || extra <= 0 || extra >= gap || shares.size < 2 ||
        shares.map { it.goalId } != rule.orderedIds) return this
    val byId = goals.associateBy { it.id }
    if (shares.any { it.goalId !in byId }) return this
    var left = extra
    val revised = shares.sortedBy { byId.getValue(it.goalId).deadline }.map {
        val amount = minOf(left, it.gap)
        left -= amount
        it.copy(amount = amount)
    }
    return copy(shares = revised)
}

/** 월별 필요한 추가액의 비교다. 다음 달의 실제 여유액을 보장하지 않는다. */
data class CatchUp(
    val goalId: String, val missing: Long, val monthly: Long?, val otherMonthly: Long,
    val otherDue: Boolean, val later: YearMonth?, val laterMonthly: Long?,
)

/**
 * 이번 달 미확인 정기 납입과 제안액을 모두 넣는 경우다. 이미 낸 금액은 progress에서 한 번만 센다.
 * 다른 목표의 기한은 고정한다. 다른 목표와 한도를 공유하며 12개월까지만 대안을 찾는다.
 */
fun LedgerView.catchUp(month: YearMonth, review: SavingsReview, rule: SavingsRule): List<CatchUp> {
    val extra = review.estimate?.extra ?: return emptyList()
    if (extra >= review.gap || review.shares.map { it.goalId }.toSet() != rule.orderedIds.toSet()) return emptyList()
    data class Future(val goal: Goal, val balance: Long, val regular: Long, val months: Long, val missing: Long) {
        fun need(n: Long): Long? = when {
            balance == 0L -> 0L
            n == 0L -> null
            else -> ((balance + n - 1) / n - regular).coerceAtLeast(0L)
        }
        val monthly = need(months)
    }
    val future = review.shares.map { share ->
        val goal = goals.singleOrNull { it.id == share.goalId && month in it.start..it.deadline } ?: return emptyList()
        val linked = bankPlans.filter { it.id in goal.planIds && goal.kind.accepts(it) }
        val pending = linked.filterNot { it.confirmed(month) }.sumOf { it.amount }
        val progress = goal.progress(month, bankPlans, expenses)
        val remaining = progress.remaining
        val gap = goal.monthlyGap(progress, bankPlans, month) ?: 0L
        val balance = (remaining - pending - share.amount).coerceAtLeast(0L)
        Future(goal, balance, linked.sumOf { it.amount }, month.monthsUntil(goal.deadline), gap - share.amount)
    }
    val total = future.sumOf { it.monthly ?: 0L }
    val due = future.count { it.monthly == null }
    return future.filter { it.missing > 0L && it.balance > 0L }.map { item ->
        val other = total - (item.monthly ?: 0L)
        val blocked = due > (if (item.monthly == null) 1 else 0)
        val room = rule.monthlyLimit - other
        val max = minOf(12L, 119L - item.goal.start.monthsUntil(item.goal.deadline))
        val added = if (blocked || room < 0) null else (1L..max).firstOrNull {
            val needed = item.need(item.months + it)!!
            needed <= room && (item.monthly == null || needed < item.monthly)
        }
        CatchUp(item.goal.id, item.missing, item.monthly, other, blocked,
            added?.let { item.goal.deadline.plusMonths(it) }, added?.let { item.need(item.months + it) })
    }
}
