package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_EXPENSES
import io.github.xkg4real.leap.concept.MAX_HOLDINGS
import io.github.xkg4real.leap.date.YearMonth

/** 기록을 고치지 못한 까닭. 화면에 그대로 보여 준다. 아래 함수의 `@Throws`는 Swift가 예외를 받아 앱이 꺼지지 않게 한다. */
class LedgerProblem(override val message: String) : Exception(message)

@Throws(Exception::class)
fun Ledger.withExpense(expense: Expense): Ledger {
    val others = expenses.filterNot { it.id == expense.id }
    // Two rows with the same name cannot be told apart in a total, a reminder or an answer.
    if (others.any { it.title == expense.title }) throw LedgerProblem("같은 이름의 정기지출이 있어요. 구분할 이름을 붙여 주세요.")
    if (others.size >= MAX_EXPENSES) throw LedgerProblem("정기지출은 ${MAX_EXPENSES}건까지 등록할 수 있어요.")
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
    return copy(holdings = (others + item).sortedWith(compareBy({ it.kind }, { -it.amount })))
}

fun Ledger.withoutHolding(id: String) = copy(holdings = holdings.filterNot { it.id == id })

/** [month]은 이번 달이다. 일정이 바뀌면 연결한 목표의 이번 달 납입액도 다시 계산한다. */
fun Ledger.withBankPlan(plan: BankPlan, month: YearMonth) =
    withPlans((bankPlans.filterNot { it.id == plan.id } + plan).sortedBy { it.day }, month)

fun Ledger.withoutBankPlan(id: String, month: YearMonth) = withPlans(bankPlans.filterNot { it.id == id }, month)

private fun Ledger.withPlans(plans: List<BankPlan>, month: YearMonth): Ledger {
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
    if (same >= accounts) throw LedgerProblem("같은 서비스와 결제처에 같은 날짜로 남긴 기록이 있어요.")
    return copy(records = if (records.none { it.id == record.id }) listOf(record) + records
        else records.map { if (it.id == record.id) record else it })
}

fun Ledger.withoutRecord(id: String) = copy(records = records.filterNot { it.id == id })
