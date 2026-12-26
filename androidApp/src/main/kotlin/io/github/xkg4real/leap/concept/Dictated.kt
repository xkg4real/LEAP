package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.GoalView
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.date.LocalDate
import java.util.UUID

/** 저장할 수 없는 까닭. 대화 카드에 그대로 보여 준다. */
internal class Refused(val reason: String) : Exception(reason)

private const val CHANGED = "그 사이에 기록이 바뀌었어요. 다시 말해 주세요."

/**
 * 대화에서 확인받은 기록을 화면에서 저장할 때와 같은 규칙으로 반영한다.
 * 하나라도 저장할 수 없으면 [Refused]를 던지고 아무것도 바꾸지 않는다.
 */
internal fun ConceptUiState.with(entries: List<Entry>): ConceptUiState = try {
    entries.fold(this) { state, entry -> state.with(entry) }
} catch (_: IllegalArgumentException) {
    throw Refused("적을 수 없는 값이 있어요. ‘화면에서 고치기’로 확인해 주세요.")
}

private fun ConceptUiState.with(entry: Entry): ConceptUiState = when (entry) {
    is Entry.Charge -> withExpense(if (entry.id == null) newExpense(entry) else changedExpense(entry))
    is Entry.Plan -> {
        val old = entry.id?.let { id -> bankPlans.find { it.id == id } ?: throw Refused(CHANGED) }
        val plan = old?.copy(amount = entry.amount ?: old.amount, day = entry.day ?: old.day)
            ?: BankPlan(UUID.randomUUID().toString(), entry.kind, entry.label, requireNotNull(entry.amount), requireNotNull(entry.day))
        withPlans((bankPlans.filterNot { it.id == plan.id } + plan).sortedBy { it.day })
    }
    is Entry.Asset -> withHolding(if (entry.before == null) Holding(
        UUID.randomUUID().toString(), entry.kind, entry.name, mapOf(currentMonth to requireNotNull(entry.amount)), today, entry.maturity,
    ) else {
        val old = holdings.find { it.name == entry.before } ?: throw Refused(CHANGED)
        val dated = if (entry.maturity == null) old else old.copy(maturity = entry.maturity)
        entry.amount?.let { dated.record(it, today) } ?: dated
    })
    is Entry.Goal -> if (entry.id != null) {
        val old = goals.find { it.id == entry.id && !it.kind.cap } ?: throw Refused(CHANGED)
        withGoals(goals.map { if (it.id == old.id) it.copy(target = entry.target, deadline = entry.deadline).reconcile(currentMonth, bankPlans) else it })
    } else {
        if (goals.any { it.title == entry.title }) throw Refused("같은 이름의 목표가 있어요. 목표 화면에서 고치거나 다른 이름으로 말해 주세요.")
        val goal = Goal(UUID.randomUUID().toString(), entry.title, GoalKind.COMBINED, entry.target, currentMonth, entry.deadline, entry.planIds)
        withGoals(listOf(goal.reconcile(currentMonth, bankPlans)) + goals)
    }
    is Entry.Check -> {
        if (bankPlans.none { it.id == entry.planId }) throw Refused(CHANGED)
        withPlans(bankPlans.map { if (it.id == entry.planId) it.copy(checkedMonth = currentMonth.toString()) else it })
    }
    is Entry.Stop -> {
        val record = FollowUp(UUID.randomUUID().toString(), entry.service, entry.channel, entry.requested, entry.due, remind = reminders)
        if (repeats(record)) throw Refused("같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요.")
        copy(records = listOf(record) + records)
    }
    is Entry.Remove -> when (entry.shelf) {
        Shelf.CHARGE -> copy(expenses = expenses - (expenses.find { it.id == entry.id } ?: throw Refused(CHANGED)))
        Shelf.PLAN -> withPlans(bankPlans - (bankPlans.find { it.id == entry.id } ?: throw Refused(CHANGED)))
        Shelf.ASSET -> copy(holdings = holdings - (holdings.find { it.name == entry.id } ?: throw Refused(CHANGED)))
        Shelf.GOAL -> withGoals(goals - (goals.find { it.id == entry.id } ?: throw Refused(CHANGED)))
    }
}

/** 한 서비스를 두 계정으로 쓰면 같은 날 두 번 해지할 수 있다. 그보다 많으면 같은 기록이다. */
internal fun ConceptUiState.repeats(record: FollowUp) = records.count {
    it.id != record.id && it.serviceId == record.serviceId && it.channel == record.channel &&
        it.requestedDay == record.requestedDay && it.dueDay == record.dueDay
} >= expenses.count { it.service == record.serviceId }.coerceAtLeast(1)

/** Two rows with the same name cannot be told apart in a total, a reminder or an answer. */
internal fun ConceptUiState.withExpense(expense: Expense): ConceptUiState {
    val others = expenses.filterNot { it.id == expense.id }
    if (others.any { it.title == expense.title }) throw Refused("같은 이름의 정기지출이 있어요. 구분할 이름을 붙여 주세요.")
    if (others.size >= MAX_EXPENSES) throw Refused("정기지출은 ${MAX_EXPENSES}건까지 등록할 수 있어요.")
    if (expense.amount !in 0..MAX_PRICE) throw Refused("금액은 ${won(MAX_PRICE)}까지 적을 수 있어요.")
    return copy(expenses = (others + expense).sortedBy { it.day })
}

internal fun ConceptUiState.withHolding(item: Holding): ConceptUiState {
    val others = holdings.filterNot { it.id == item.id }
    if (others.any { it.name == item.name }) throw Refused("같은 이름의 자산이 있어요. 구분할 이름을 붙여 주세요.")
    if (others.size >= MAX_HOLDINGS) throw Refused("자산은 ${MAX_HOLDINGS}개까지 적을 수 있어요.")
    return copy(holdings = (others + item).sortedWith(compareBy({ it.kind }, { -it.amount })))
}

internal fun ConceptUiState.withPlans(plans: List<BankPlan>): ConceptUiState {
    val kept = plans.mapTo(mutableSetOf()) { it.id }
    return copy(
        bankPlans = plans, goals = goals.map { it.reconcile(currentMonth, plans) },
        spaces = spaces.map { it.copy(planIds = it.planIds.intersect(kept)) },
    )
}

/** The first charge of a service keeps the catalog ID. Older records already use it. */
internal fun ConceptUiState.newExpenseId(service: String) =
    service.takeIf { it != CUSTOM_SERVICE && expenses.none { item -> item.id == it } } ?: "$service-${UUID.randomUUID()}"

private fun ConceptUiState.newExpense(entry: Entry.Charge): Expense {
    val every = entry.every ?: 1
    val amount = requireNotNull(entry.amount)
    val first = entry.first.takeIf { amount > 0 && (every > 1 || entry.trial) }
    return Expense(newExpenseId(entry.service), entry.name, amount, day = if (amount == 0L) 1 else first?.day() ?: requireNotNull(entry.day),
        fixed = entry.fixed, service = entry.service, label = entry.label, currency = entry.currency ?: Currency.KRW,
        every = if (amount == 0L) 1 else every, first = first, trial = first != null && entry.trial)
}

/** 말하지 않은 값은 그대로 둔다. 알림 설정과 연결한 결제처도 남는다. */
private fun ConceptUiState.changedExpense(entry: Entry.Charge): Expense {
    val old = expenses.find { it.id == entry.id } ?: throw Refused(CHANGED)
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
    if (trial && first <= today) throw Refused("체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요.")
    return paid.copy(day = first.day(), every = every, first = first, trial = trial)
}

private fun Long.day() = LocalDate.ofEpochDay(this).dayOfMonth

/** 읽은 내용을 채운 입력 화면. 저장은 사용자가 그 화면에서 한다. */
internal fun Concept.edit(entry: Entry) {
    val s = state
    when (entry) {
        is Entry.Charge -> open(Page.EXPENSE, entry.id.orEmpty()) {
            expense = ExpenseDraft("", s.expenses.find { it.id == entry.id }, null, s.today).apply {
                service.value = entry.service
                if (entry.id == null) {
                    name.value = entry.name
                    label.value = entry.label
                    fixed.value = entry.fixed
                }
                entry.amount?.let {
                    included.value = it == 0L
                    currency.value = entry.currency ?: Currency.KRW
                    amount.value = if (it == 0L) "" else currency.value.plain(it)
                }
                entry.day?.let { day.value = it.toString() }
                entry.every?.let { every.value = it }
                entry.first?.let { next.value = it }
                if (entry.trial) trial.value = true
            }
        }
        is Entry.Plan -> open(Page.BANK_FORM, entry.id?.let { "plan:$it" }.orEmpty()) {
            bank = BankDraft(s.bankPlans.find { it.id == entry.id }, null, entry.kind).apply {
                if (entry.id == null) label.value = entry.label
                entry.amount?.let { amount.value = it.toString() }
                entry.day?.let { day.value = it.toString() }
            }
        }
        is Entry.Asset -> {
            val old = s.holdings.find { it.name == entry.before }
            open(Page.ASSET_FORM, old?.id.orEmpty()) {
                asset = AssetDraft(old).apply {
                    kind.value = entry.kind
                    name.value = entry.name
                    entry.amount?.let { amount.value = it.toString() }
                    entry.maturity?.let {
                        dated.value = true
                        maturity.value = it
                    }
                }
            }
        }
        is Entry.Goal -> entry.id?.let { open(Page.GOAL_REVIEW, it) } ?: open(Page.GOAL_FORM) { goal = entry }
        is Entry.Check -> open(Page.BANK_FORM, "plan:${entry.planId}")
        is Entry.Stop -> open(Page.FORM, entry.service, entry.channel) { due = entry.due }
        is Entry.Remove -> when (entry.shelf) {
            Shelf.CHARGE -> open(Page.EXPENSE, entry.id)
            Shelf.PLAN -> open(Page.BANK_FORM, "plan:${entry.id}")
            Shelf.ASSET -> s.holdings.find { it.name == entry.id }?.let { open(Page.ASSET_FORM, it.id) }
            Shelf.GOAL -> open(Page.GOAL_REVIEW, entry.id)
        }
    }
}

internal fun ConceptUiState.goalViews(): List<GoalView> = goals.mapNotNull { goal ->
    goalContext(goal.id)?.let { (title, detail) ->
        GoalView(goal.id, title, detail, goal.planIds, goal.target.takeIf { !goal.kind.cap }, goal.deadline.takeIf { !goal.kind.cap })
    }
}
