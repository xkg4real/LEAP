package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.GoalView
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.context
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

private const val CHANGED = "그 사이에 기록이 바뀌었어요. 다시 말해 주세요."

/**
 * 대화에서 확인받은 기록을 화면에서 저장할 때와 같은 규칙으로 반영한다. 새 기록의 식별자는 [unique]가 만들고,
 * [remind]는 새 해지 기록에 확인 알림을 켤지다. 하나라도 저장할 수 없으면 [LedgerProblem]을 던지고 아무것도 바꾸지 않는다.
 */
@Throws(Exception::class)
fun Ledger.recording(entries: List<Entry>, today: Long, remind: Boolean, unique: () -> String): Ledger = try {
    entries.fold(this) { ledger, entry -> ledger.recording(entry, today, remind, unique) }
} catch (_: IllegalArgumentException) {
    throw LedgerProblem("적을 수 없는 값이 있어요. ‘화면에서 고치기’로 확인해 주세요.")
}

private fun Ledger.recording(entry: Entry, today: Long, remind: Boolean, unique: () -> String): Ledger {
    val month = YearMonth.from(LocalDate.ofEpochDay(today))
    return when (entry) {
        is Entry.Charge -> withExpense(if (entry.id == null) newExpense(entry, unique) else changedExpense(entry, today))
        is Entry.Plan -> {
            val old = entry.id?.let { id -> bankPlans.find { it.id == id } ?: throw LedgerProblem(CHANGED) }
            withBankPlan(old?.copy(amount = entry.amount ?: old.amount, day = entry.day ?: old.day)
                ?: BankPlan(unique(), entry.kind, entry.label, requireNotNull(entry.amount), requireNotNull(entry.day)), month)
        }
        is Entry.Asset -> withHolding(if (entry.before == null) {
            Holding(unique(), entry.kind, entry.name, mapOf(month to requireNotNull(entry.amount)), today, entry.maturity)
        } else {
            val old = holdings.find { it.name == entry.before } ?: throw LedgerProblem(CHANGED)
            val dated = if (entry.maturity == null) old else old.copy(maturity = entry.maturity)
            entry.amount?.let { dated.record(it, today) } ?: dated
        })
        is Entry.Goal -> if (entry.id != null) {
            val old = goals.find { it.id == entry.id && !it.kind.cap } ?: throw LedgerProblem(CHANGED)
            withGoal(old.copy(target = entry.target, deadline = entry.deadline), month)
        } else {
            if (goals.any { it.title == entry.title }) throw LedgerProblem("같은 이름의 목표가 있어요. 목표 화면에서 고치거나 다른 이름으로 말해 주세요.")
            withGoal(Goal(unique(), entry.title, GoalKind.COMBINED, entry.target, month, entry.deadline, entry.planIds), month)
        }
        is Entry.Check -> {
            if (bankPlans.none { it.id == entry.planId }) throw LedgerProblem(CHANGED)
            withPlans(bankPlans.map { if (it.id == entry.planId) it.copy(checkedMonth = month.toString()) else it }, month)
        }
        is Entry.Stop -> withRecord(FollowUp(unique(), entry.service, entry.channel, entry.requested, entry.due, remind))
        is Entry.Remove -> when (entry.shelf) {
            Shelf.CHARGE -> found(expenses.any { it.id == entry.id }).withoutExpense(entry.id)
            Shelf.PLAN -> found(bankPlans.any { it.id == entry.id }).withoutBankPlan(entry.id, month)
            Shelf.ASSET -> withoutHolding((holdings.find { it.name == entry.id } ?: throw LedgerProblem(CHANGED)).id)
            Shelf.GOAL -> found(goals.any { it.id == entry.id }).withoutGoal(entry.id)
        }
    }
}

private fun Ledger.found(exists: Boolean) = if (exists) this else throw LedgerProblem(CHANGED)

/** The first charge of a service keeps the catalog ID. Older records already use it. */
internal fun List<Expense>.newId(service: String, unique: String) =
    service.takeIf { it != CUSTOM_SERVICE && none { item -> item.id == it } } ?: "$service-$unique"

private fun Ledger.newExpense(entry: Entry.Charge, unique: () -> String): Expense {
    val every = entry.every ?: 1
    val amount = requireNotNull(entry.amount)
    val first = entry.first.takeIf { amount > 0 && (every > 1 || entry.trial) }
    return Expense(expenses.newId(entry.service, unique()), entry.name, amount, day = if (amount == 0L) 1 else first?.day() ?: requireNotNull(entry.day),
        fixed = entry.fixed, service = entry.service, label = entry.label, currency = entry.currency ?: Currency.KRW,
        every = if (amount == 0L) 1 else every, first = first, trial = first != null && entry.trial)
}

/** 말하지 않은 값은 그대로 둔다. 알림 설정과 연결한 결제처도 남는다. */
private fun Ledger.changedExpense(entry: Entry.Charge, today: Long): Expense {
    val old = expenses.find { it.id == entry.id } ?: throw LedgerProblem(CHANGED)
    val amount = entry.amount ?: old.amount
    val currency = entry.currency.takeIf { entry.amount != null } ?: old.currency
    if (amount == 0L) return old.copy(amount = 0, previous = 0, currency = Currency.KRW, day = 1, remind = false, every = 1, first = null, trial = false)
    val paid = old.copy(amount = amount, previous = amount, currency = currency)
    if (entry.day == null && entry.every == null && entry.first == null) return paid
    val every = entry.every ?: old.every
    val trial = entry.trial || old.inTrial(today) && every == old.every
    if (every == 1 && !trial) return paid.copy(day = entry.day ?: old.day, every = 1, first = null, trial = false)
    val first = entry.first ?: LocalDate.ofEpochDay(requireNotNull(old.first)).let { date ->
        entry.day?.let { date.withDayOfMonth(minOf(it, date.lengthOfMonth())) } ?: date
    }.toEpochDay()
    if (trial && first <= today) throw LedgerProblem("체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요.")
    return paid.copy(day = first.day(), every = every, first = first, trial = trial)
}

private fun Long.day() = LocalDate.ofEpochDay(this).dayOfMonth

/** 대화가 읽는 목표. 목표 화면이 계산한 문장을 그대로 넘긴다. */
fun LedgerView.goalViews(today: Long): List<GoalView> = goals.map { goal ->
    val (title, detail) = goal.context(YearMonth.from(LocalDate.ofEpochDay(today)), bankPlans, expenses)
    GoalView(goal.id, title, detail, goal.planIds, goal.target.takeIf { !goal.kind.cap }, goal.deadline.takeIf { !goal.kind.cap })
}
