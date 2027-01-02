package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_EXPENSES
import io.github.xkg4real.leap.concept.MAX_HOLDINGS
import io.github.xkg4real.leap.concept.MAX_PRICE
import io.github.xkg4real.leap.concept.linkedSpace
import io.github.xkg4real.leap.concept.planSnapshot
import io.github.xkg4real.leap.concept.targetSpaceTitle
import io.github.xkg4real.leap.date.YearMonth

/** 기록을 고치지 못한 까닭. 화면에 그대로 보여 준다. 아래 함수의 `@Throws`는 Swift가 예외를 받아 앱이 꺼지지 않게 한다. */
class LedgerProblem(override val message: String) : Exception(message)

@Throws(Exception::class)
fun Ledger.withExpense(expense: Expense): Ledger {
    val others = expenses.filterNot { it.id == expense.id }
    // Two rows with the same name cannot be told apart in a total, a reminder or an answer.
    if (others.any { it.title == expense.title }) throw LedgerProblem("같은 이름의 정기지출이 있어요. 구분할 이름을 붙여 주세요.")
    if (others.size >= MAX_EXPENSES) throw LedgerProblem("정기지출은 ${MAX_EXPENSES}건까지 등록할 수 있어요.")
    if (expense.amount !in 0..MAX_PRICE) throw LedgerProblem("금액은 ${won(MAX_PRICE)}까지 적을 수 있어요.")
    return copy(expenses = (others + expense).sortedBy { it.day })
}

fun Ledger.withoutExpense(id: String) = copy(expenses = expenses.filterNot { it.id == id })

/** [from]부터 합계에서 뺀다. null이면 다시 포함한다. */
fun Ledger.excludingExpense(id: String, from: YearMonth?) =
    copy(expenses = expenses.map { if (it.id == id) it.copy(excludedFrom = from) else it })

@Throws(Exception::class)
fun Ledger.withHolding(item: Holding): Ledger {
    val others = holdings.filterNot { it.id == item.id }
    if (others.any { it.name == item.name }) throw LedgerProblem("같은 이름의 자산이 있어요. 구분할 이름을 붙여 주세요.")
    if (others.size >= MAX_HOLDINGS) throw LedgerProblem("자산은 ${MAX_HOLDINGS}개까지 적을 수 있어요.")
    return copy(holdings = (others + item).sortedWith(compareBy({ it.kind }, { -it.amount })),
        savingsGuard = savingsGuard?.refreshed(item.id))
}

fun Ledger.withoutHolding(id: String) = copy(holdings = holdings.filterNot { it.id == id }, savingsGuard = savingsGuard?.refreshed(id))

/** [month]은 이번 달이다. 일정이 바뀌면 연결한 목표의 이번 달 납입액도 다시 계산한다. */
fun Ledger.withBankPlan(plan: BankPlan, month: YearMonth): Ledger {
    val updated = plan.withExistingReservation(bankPlans.find { it.id == plan.id })
    return withPlans((bankPlans.filterNot { it.id == plan.id } + updated).sortedBy { it.day }, month)
}

fun Ledger.withoutBankPlan(id: String, month: YearMonth) = withPlans(bankPlans.filterNot { it.id == id }, month)

internal fun Ledger.withPlans(plans: List<BankPlan>, month: YearMonth): Ledger {
    val kept = plans.mapTo(mutableSetOf()) { it.id }
    return copy(bankPlans = plans, goals = goals.map { it.reconcile(month, plans) },
        spaces = spaces.map { it.copy(planIds = it.planIds.intersect(kept)) })
}

@Throws(Exception::class)
fun Ledger.withRecord(record: FollowUp): Ledger {
    // Cancelling two accounts of one service on the same day needs two records.
    val accounts = expenses.count { it.service == record.serviceId }.coerceAtLeast(1)
    val same = records.count {
        it.id != record.id && it.serviceId == record.serviceId && it.channel == record.channel &&
            it.requestedDay == record.requestedDay && it.dueDay == record.dueDay
    }
    if (same >= accounts) throw LedgerProblem("같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요.")
    return copy(records = if (records.none { it.id == record.id }) listOf(record) + records
        else records.map { if (it.id == record.id) record else it })
}

fun Ledger.withoutRecord(id: String) = copy(records = records.filterNot { it.id == id })

/** 새 목표는 맨 앞에 둔다. 확인해 둔 월별 납입액은 [goal]에 적힌 값이 아니라 저장된 값을 이어 쓴다. */
@Throws(Exception::class)
fun Ledger.withGoal(goal: Goal, month: YearMonth): Ledger {
    val old = goals.find { it.id == goal.id }
    if (goal.start != (old?.start ?: month) || old != null && (old.kind != goal.kind || (old.history.keys + old.additional.keys).any { it > goal.deadline })) {
        throw LedgerProblem("기간과 기존 납입 기록을 확인해 주세요.")
    }
    val updated = goal.copy(history = old?.history.orEmpty(), additional = old?.additional.orEmpty()).reconcile(month, bankPlans)
    return copy(goals = if (old == null) listOf(updated) + goals else goals.map { if (it.id == goal.id) updated else it })
}

/** 덧셈이 아닌 월 누계 교체다. 이전 화면에서 재시도해도 같은 납입을 두 번 더하지 않는다. */
fun Ledger.withAdditionalSaving(expected: Goal, month: YearMonth, total: Long): Ledger {
    val goal = goals.singleOrNull { it.id == expected.id }
    if (goal == null || goal != expected || goal.kind.cap || month !in goal.start..goal.deadline ||
        total !in 0L..io.github.xkg4real.leap.concept.SavingsRule.MAX_AMOUNT) {
        throw LedgerProblem("목표와 납입액을 다시 확인해 주세요.")
    }
    val amounts = if (total == 0L) goal.additional - month else goal.additional + (month to total)
    val updated = goal.copy(additional = amounts).reconcile(month, bankPlans)
    val previous = savingsGuard?.takeIf { it.month == month }
    val pending = if (total > (goal.additional[month] ?: 0L)) {
        holdings.filter { it.kind == AssetKind.CASH }.mapTo(mutableSetOf()) { it.id }
    } else previous?.pendingCash.orEmpty()
    val next = goals.map { if (it.id == goal.id) updated else it }
    val guard = when {
        previous?.deleted == true -> previous
        pending.isEmpty() || next.none { month in it.additional } -> null
        else -> SavingsGuard(month, false, pending)
    }
    return copy(goals = next, savingsGuard = guard)
}

/** 목표만 지우고 연결은 푼다. 보관한 계산과 예약한 점검은 사용자의 것이므로 남긴다. */
fun Ledger.withoutGoal(id: String): Ledger = withoutGoalForMonth(id, goals.find { it.id == id }?.additional?.keys?.maxOrNull())

fun Ledger.withoutGoalForMonth(id: String, month: YearMonth?) = copy(
    savingsGuard = if (month != null && goals.any { it.id == id && month in it.additional }) {
        SavingsGuard(month, true, emptySet())
    } else savingsGuard,
    goals = goals.filterNot { it.id == id },
    tasks = tasks.map { if (it.goalId == id) it.copy(goalId = null) else it },
    spaces = spaces.map { it.copy(goalIds = it.goalIds - id) },
)

/** 목표를 바꾸기 [before]로 되돌린다. [after] 뒤에 목표나 점검, 공간을 또 고쳤다면 그 내용을 덮지 않고 null을 돌려준다. */
fun Ledger.undoingGoals(before: Ledger, after: Ledger): Ledger? {
    if (goals != after.goals || tasks != after.tasks || spaces != after.spaces || bankPlans != after.bankPlans) return null
    // 추가 납입이 있는 목표를 지우면 잔액 확인 상태도 바뀐다. 그사이 자산을 고쳤다면 이전 상태를 다시 쓸 수 없다.
    val guardChanged = before.savingsGuard != after.savingsGuard
    if (guardChanged && (savingsGuard != after.savingsGuard || holdings != after.holdings || holdings != before.holdings)) return null
    return copy(goals = before.goals, tasks = before.tasks, spaces = before.spaces,
        savingsGuard = if (guardChanged) before.savingsGuard else savingsGuard)
}

@Throws(Exception::class)
fun Ledger.withSpace(space: CustomSpace): Ledger {
    if (spaces.any { it.id != space.id && it.title == space.title }) throw LedgerProblem("같은 이름의 공간이 있어요. 다른 이름을 사용해 주세요.")
    return copy(spaces = if (spaces.any { it.id == space.id }) spaces.map { if (it.id == space.id) space else it } else listOf(space) + spaces)
}

fun Ledger.withoutSpace(id: String) = copy(spaces = spaces.filterNot { it.id == id })

/** [savePlan]이면 이번 달 자금 계획도 목표가 담긴 공간에 보관한다. 그런 공간이 없으면 [spaceId]로 새로 만든다. */
@Throws(Exception::class)
fun Ledger.withTask(task: CheckTask, savePlan: Boolean, today: Long, spaceId: String): Ledger {
    if (task.goalId != null && goals.none { it.id == task.goalId }) throw LedgerProblem("연결할 목표가 없어졌어요. 목록을 다시 확인해 주세요.")
    val previous = tasks.firstOrNull { it.id == task.id }
    if (previous?.cancelCheck != null || task.cancelCheck != null && (previous != null || tasks.any { it.cancelCheck?.chargeId == task.cancelCheck.chargeId }))
        throw LedgerProblem("점검 일정에서 먼저 해지 결과를 확인해 주세요.")
    val completing = previous != null && previous != task && previous.complete(today) == task
    if (!completing && !task.done && tasks.any { old ->
        old.id != task.id && !old.done && (
            task.ideaKey != null && old.ideaKey == task.ideaKey ||
            task.goalId != null && old.goalId == task.goalId && old.nextDue(today) == task.nextDue(today)
        )
    }) throw LedgerProblem("이미 같은 점검이 있어요. 점검 일정에서 수정해 주세요.")
    val next = copy(tasks = tasks.filterNot { it.id == task.id } + task)
    if (!savePlan) return next
    val snapshot = planSnapshot(today)
    val goal = goals.find { it.id == task.goalId }
    if (snapshot == null || goal == null) throw LedgerProblem("자금 계획을 다시 확인해 주세요.")
    val space = linkedSpace(goal.id) ?: CustomSpace(spaceId, targetSpaceTitle(goal.id), setOf(goal.id), goal.planIds)
    return next.withSpace(space.withSnapshot(snapshot))
}

fun Ledger.withoutTask(id: String) = copy(tasks = tasks.filterNot { it.id == id })

/** 제안을 내일까지 숨긴다. [key]가 null이면 숨긴 제안을 모두 다시 보여 준다. */
fun Ledger.pausingIdea(key: String?, today: Long) =
    copy(ideaPauses = if (key == null) emptyMap() else ideaPauses.filterValues { it > today } + (key to today + 1))
