package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_EXPENSES
import io.github.xkg4real.leap.concept.MAX_HOLDINGS
import io.github.xkg4real.leap.concept.MAX_PRICE

private val bankMonth = Regex("[0-9]{4}-(0[1-9]|1[0-2])")

/** 납입 전 현금 잔액이나 삭제한 납입액을 다시 쓸 수 있는 돈으로 간주하지 않는다. */
data class SavingsGuard(val month: YearMonth, val deleted: Boolean, val pendingCash: Set<String>) {
    init { require(deleted || pendingCash.isNotEmpty()) }

    fun refreshed(id: String): SavingsGuard? {
        val left = pendingCash - id
        return if (left.isEmpty() && !deleted) null else copy(pendingCash = left)
    }
}

/** 기록을 읽기만 하는 계산이 쓰는 목록. 저장하는 [Ledger]와 안드로이드의 화면 상태가 같은 계산을 쓴다. */
interface LedgerView {
    val records: List<FollowUp>
    val expenses: List<Expense>
    val bankPlans: List<BankPlan>
    val goals: List<Goal>
    val tasks: List<CheckTask>
    val spaces: List<CustomSpace>
    /** 숨긴 제안과 다시 보여 줄 날. */
    val ideaPauses: Map<String, Long>
    val holdings: List<Holding>
    val savingsGuard: SavingsGuard? get() = null
}

/** 직접 지었을 수 있는 모든 이름. 합계에서 뺀 항목과 확인할 일, 공간의 이름도 밖으로 나가면 안 된다. */
fun LedgerView.names(): List<String> = (expenses.flatMap { listOf(it.name, it.label, it.merchant) + it.aliases } + bankPlans.map { it.label } +
    goals.map { it.title } + tasks.map { it.title } + spaces.map { it.title } + holdings.map { it.name }).filter { it.isNotBlank() }.distinct()

/** 사용자가 직접 적은 모든 기록. 두 앱이 [LedgerFormat]으로 읽고 쓴다. */
data class Ledger(
    override val records: List<FollowUp>,
    override val expenses: List<Expense>,
    override val bankPlans: List<BankPlan> = emptyList(),
    override val goals: List<Goal> = emptyList(),
    override val tasks: List<CheckTask> = emptyList(),
    override val spaces: List<CustomSpace> = emptyList(),
    override val ideaPauses: Map<String, Long> = emptyMap(),
    override val holdings: List<Holding> = emptyList(),
    override val savingsGuard: SavingsGuard? = null,
) : LedgerView {
    init {
        require(records.distinctBy { it.id }.size == records.size)
        require(expenses.distinctBy { it.id }.size == expenses.size)
        require(expenses.size <= MAX_EXPENSES && expenses.all { it.amount in 0..MAX_PRICE && it.day in 1..31 })
        require(savingsGuard == null || savingsGuard.pendingCash.all { id -> holdings.any { it.id == id } })
        require(holdings.size <= MAX_HOLDINGS && holdings.distinctBy { it.id }.size == holdings.size)
        val goalIds = goals.map { it.id }.toSet()
        require(goalIds.size == goals.size)
        require(tasks.distinctBy { it.id }.size == tasks.size)
        require(tasks.all { it.goalId == null || it.goalId in goalIds })
        require(spaces.distinctBy { it.id }.size == spaces.size)
        val byId = bankPlans.associateBy { it.id }
        require(spaces.all { goalIds.containsAll(it.goalIds) && byId.keys.containsAll(it.planIds) })
        for (goal in goals) {
            require(goal.planIds.all { byId[it]?.let(goal.kind::accepts) == true })
        }
        val ids = mutableSetOf<String>()
        val events = mutableSetOf<String>()
        for (plan in bankPlans) {
            require(ids.add(plan.id))
            require(plan.reservation?.fits(plan) != false)
            plan.eventId?.let { require(it.isNotBlank() && events.add(it)) }
            plan.checkedMonth?.let { require(bankMonth.matches(it)) }
        }
    }
}
