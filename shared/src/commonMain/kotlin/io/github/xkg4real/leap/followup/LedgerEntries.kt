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
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.entry.TaskInput

private const val CHANGED = "그 사이에 기록이 바뀌었어요. 다시 말해 주세요."

/**
 * 대화에서 확인받은 기록을 화면에서 저장할 때와 같은 규칙으로 반영한다. 새 기록의 식별자는 [unique]가 만들고,
 * [remind]는 새 해지 기록과 할 일에 확인 알림을 켤지다. 하나라도 저장할 수 없으면 [LedgerProblem]을 던지고 아무것도 바꾸지 않는다.
 */
@Throws(Exception::class)
fun Ledger.recording(entries: List<Entry>, today: Long, remind: Boolean, unique: () -> String): Ledger = try {
    if (entries.any { entry -> entry.basis?.let { it.touched(entry) != touched(entry) } == true }) throw LedgerProblem(CHANGED)
    /** 이번에 만든 일정의 [Entry.Plan.key]와 식별자. */
    val made = mutableMapOf<String, String>()
    entries.fold(this) { ledger, entry -> ledger.recording(entry, today, remind, unique, made) }
} catch (_: IllegalArgumentException) {
    throw LedgerProblem("적을 수 없는 값이 있어요. ‘화면에서 고치기’로 확인해 주세요.")
}

private fun LedgerView.reviewAndSource(id: String?): List<Any> {
    val reviews = tasks.filter { it.id == id }
    val key = reviews.singleOrNull()?.ideaKey ?: return reviews
    return reviews + bankPlans.filter { it.reviewKey == key }
}

/** [entry]가 고치거나 잇는 기록. */
private fun LedgerView.touched(entry: Entry): List<Any> = when (entry) {
    is Entry.Charge -> expenses.filter { it.id == entry.id }
    is Entry.Plan -> bankPlans.filter { it.id == entry.id }
    is Entry.Asset -> holdings.filter { it.name == entry.before }
    // 이을 일정을 그사이 다른 목표에 이었으면 두 목표가 같은 돈을 센다.
    is Entry.Goal -> (entry.linked ?: entry.planIds).let { ids ->
        goals.filter { goal -> goal.id == entry.id || goal.planIds.any { it in ids } } + bankPlans.filter { it.id in ids }
    }
    is Entry.Task -> if (entry.planId == null) reviewAndSource(entry.id) else {
        val plans = bankPlans.filter { it.id == entry.planId }
        plans + tasks.filter { task -> !task.done && plans.any { it.reviewKey == task.ideaKey } }
    }
    is Entry.Check -> bankPlans.filter { it.id == entry.planId }
    is Entry.Finish -> reviewAndSource(entry.id)
    is Entry.Stop -> emptyList()
    is Entry.Remove -> when (entry.shelf) {
        Shelf.CHARGE -> expenses.filter { it.id == entry.id }
        Shelf.PLAN -> bankPlans.filter { it.id == entry.id }
        Shelf.ASSET -> holdings.filter { it.name == entry.id }
        Shelf.GOAL -> goals.filter { it.id == entry.id }
        Shelf.TASK -> reviewAndSource(entry.id)
    }
}

private fun Ledger.recording(entry: Entry, today: Long, remind: Boolean, unique: () -> String, made: MutableMap<String, String>): Ledger {
    val month = YearMonth.from(LocalDate.ofEpochDay(today))
    val taskId = when (entry) {
        is Entry.Finish -> entry.id
        is Entry.Task -> entry.id
        is Entry.Remove -> entry.id.takeIf { entry.shelf == Shelf.TASK }
        else -> null
    }
    if (taskId != null && tasks.any { it.id == taskId && it.cancelCheck != null })
        throw LedgerProblem("점검 일정에서 먼저 해지 결과를 확인해 주세요.")
    return when (entry) {
        is Entry.Charge -> withExpense(if (entry.id == null) newExpense(entry, unique) else changedExpense(entry, today))
        is Entry.Plan -> {
            val old = entry.id?.let { id -> bankPlans.find { it.id == id } ?: throw LedgerProblem(CHANGED) }
            val plan = if (old == null) {
                BankPlan(unique().also { id -> entry.key?.let { made[it] = id } }, entry.kind, entry.label, requireNotNull(entry.amount), requireNotNull(entry.day))
            } else {
                // 이전 금액의 확인을 새 금액에 옮기지 않는다. 같은 제안의 명시적인 Check는 변경 후 적용한다.
                val amount = entry.amount ?: old.amount
                val day = entry.day ?: old.day
                val same = old.kind == entry.kind && old.amount == amount && old.day == day
                old.copy(kind = entry.kind, label = entry.rename ?: old.label, amount = amount, day = day,
                    checkedMonth = old.checkedMonth.takeIf { same })
            }
            withBankPlan(plan, month)
        }
        is Entry.Asset -> withHolding(if (entry.before == null) {
            Holding(unique(), entry.kind, entry.name, mapOf(month to requireNotNull(entry.amount)), today, entry.maturity)
        } else {
            val old = holdings.find { it.name == entry.before } ?: throw LedgerProblem(CHANGED)
            val end = entry.maturity ?: old.maturity.takeIf { entry.kind.matures }
            val dated = old.copy(kind = entry.kind, name = entry.name, maturity = end, remind = old.remind && end != null)
            entry.amount?.let { dated.record(it, today) } ?: dated
        }).let { updated ->
            // 이름만 고치면 추가 납입 후의 현금 잔액을 재확인한 것이 아니다.
            if (entry.amount == null && entry.kind == io.github.xkg4real.leap.assistant.AssetKind.CASH)
                updated.copy(savingsGuard = savingsGuard) else updated
        }
        is Entry.Goal -> {
            val old = entry.id?.let { id -> goals.find { it.id == id && it.kind.cap == entry.kind.cap } ?: throw LedgerProblem(CHANGED) }
            if (entry.title != old?.title && goals.any { it.title == entry.title })
                throw LedgerProblem("같은 이름의 목표가 있어요. 목표 화면에서 고치거나 다른 이름으로 말해 주세요.")
            fun saved(ids: Set<String>) = ids.mapTo(mutableSetOf()) { made[it] ?: it }
            withGoal(if (old != null) old.copy(title = entry.title, target = entry.target, deadline = entry.deadline ?: old.deadline, planIds = entry.linked?.let(::saved) ?: old.planIds)
                else Goal(unique(), entry.title, entry.kind, entry.target, month, if (entry.kind.cap) month else requireNotNull(entry.deadline), saved(entry.planIds)), month)
        }
        is Entry.Task -> {
            val old = entry.id?.let { id -> tasks.find { it.id == id } ?: throw LedgerProblem(CHANGED) }
            val input = TaskInput(entry.title ?: old?.title.orEmpty(), entry.due ?: requireNotNull(old).nextDue(today), entry.monthly ?: (old?.monthly == true), old, today)
            input.dateProblem?.let { throw LedgerProblem(it) }
            val source = entry.planId?.let { id -> bankPlans.singleOrNull { it.id == id }?.reviewKey ?: throw LedgerProblem(CHANGED) }
            val task = requireNotNull(input.task(old?.id ?: unique(), old?.remind ?: remind, entry.goalId ?: old?.goalId, source ?: old?.ideaKey))
            withTask(if (entry.day == null) task else task.copy(anchorDay = entry.day), savePlan = false, today, spaceId = "")
        }
        is Entry.Check -> {
            if (bankPlans.none { it.id == entry.planId }) throw LedgerProblem(CHANGED)
            withPlans(bankPlans.map { if (it.id == entry.planId) it.copy(checkedMonth = month.toString()) else it }, month)
        }
        is Entry.Finish -> {
            val old = tasks.find { it.id == entry.id } ?: throw LedgerProblem(CHANGED)
            if (old.done) throw LedgerProblem("이미 끝낸 할 일이에요.")
            if (old.monthly && today < old.dueDay) throw LedgerProblem("매달 하는 할 일은 날짜가 되기 전에 끝낼 수 없어요. 이번 차례를 건너뛰려면 날짜를 바꿔 주세요.")
            // 한 번짜리는 날짜보다 먼저 끝내도 오늘 끝낸 것으로 남긴다.
            val due = if (today < old.dueDay) old.copy(dueDay = today, anchorDay = today.day()) else old
            withTask(due.complete(today), savePlan = false, today, spaceId = "")
        }
        is Entry.Stop -> withRecord(FollowUp(unique(), entry.service, entry.channel, entry.requested, entry.due, remind))
        is Entry.Remove -> when (entry.shelf) {
            Shelf.CHARGE -> found(expenses.any { it.id == entry.id }).withoutExpense(entry.id)
            Shelf.PLAN -> found(bankPlans.any { it.id == entry.id }).withoutBankPlan(entry.id, month)
            Shelf.ASSET -> withoutHolding((holdings.find { it.name == entry.id } ?: throw LedgerProblem(CHANGED)).id)
            Shelf.GOAL -> found(goals.any { it.id == entry.id }).withoutGoalForMonth(entry.id, month)
            Shelf.TASK -> found(tasks.any { it.id == entry.id }).withoutTask(entry.id)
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
    val old = (expenses.find { it.id == entry.id } ?: throw LedgerProblem(CHANGED))
        .let { it.copy(name = entry.rename ?: it.name, label = entry.label.ifEmpty { it.label }, fixed = entry.refixed ?: it.fixed) }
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
