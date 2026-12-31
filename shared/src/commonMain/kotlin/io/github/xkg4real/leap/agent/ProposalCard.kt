package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.REMOVED
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.assistant.days
import io.github.xkg4real.leap.assistant.schedule
import io.github.xkg4real.leap.assistant.until
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.Ledger

/**
 * 저장하면 달라질 내용을 말로 적을 때의 카드와 같은 말로 쓴다. 모델이 쓴 글은 넣지 않는다.
 * [before]와 [after]는 [entry] 하나를 저장하기 앞뒤의 기록이다. 달라지는 것이 없으면 null이다.
 */
internal fun proposalCard(entry: Entry, before: Ledger, after: Ledger, today: LocalDate): Card? {
    val now = today.toEpochDay()
    /** 새로 적은 것이면 앞의 기록이 없다. */
    fun <T> written(list: (Ledger) -> List<T>, title: (T) -> String, rows: (T?, T) -> List<Pair<String, String>>): Pair<String, List<Pair<String, String>>>? {
        val old = (list(before) - list(after).toSet()).firstOrNull()
        val new = (list(after) - list(before).toSet()).firstOrNull() ?: return null
        return title(old ?: new) to rows(old, new)
    }
    val (title, rows) = when (entry) {
        is Entry.Charge -> written({ it.expenses }, { it.title }) { old, new -> charge(old, new, today) }
        is Entry.Plan -> written({ it.bankPlans }, { it.called(before.bankPlans) }) { old, new ->
            val recheck = old?.confirmed(YearMonth.from(today)) == true && new.checkedMonth == null
            plan(old, new) + listOfNotNull(("이번 달 확인" to "변경 후 다시 확인").takeIf { recheck }) + unlinked(new.id, before, after)
        }
        is Entry.Asset -> written({ it.holdings }, { it.name }) { old, new -> asset(old, new, entry.amount != null) }
        is Entry.Goal -> written({ it.goals }, { it.title }) { old, new -> goal(old, new, after.bankPlans) }
        is Entry.Task -> written({ it.tasks }, { it.title }) { old, new ->
            task(old, new, after.goals, now)
        }
        is Entry.Check -> written({ it.bankPlans }, { it.called(before.bankPlans) }) { _, plan ->
            listOf("${today.monthValue}월 ${minOf(plan.day, today.lengthOfMonth())}일" to "${won(plan.amount)} 확인 완료") }
        is Entry.Finish -> written({ it.tasks }, { it.title }) { _, task ->
            listOfNotNull("${today.monthValue}월 ${today.dayOfMonth}일" to "확인 완료", if (task.done) null else "다음 날짜" to fullDate(task.dueDay)) }
        is Entry.Stop -> written({ it.records }, { it.service.name }) { _, record ->
            listOf("결제처" to record.channel.label, "해지 신청일" to "오늘", "확인할 날" to fullDate(record.dueDay)) }
        is Entry.Remove -> removed(entry, before, today).let { (title, what) -> title + REMOVED to listOf("지우기" to what) + unlinked(entry.id, before, after) }
    } ?: return null
    if (rows.isEmpty()) return null
    // 같은 날 점검이 둘이면 수정·삭제·완료 전에도 어느 일정인지 구별할 수 있어야 한다.
    val review = when (entry) {
        is Entry.Task -> after.tasks.firstOrNull { it.id == entry.id }
            ?: after.tasks.singleOrNull { fresh -> before.tasks.none { it.id == fresh.id } }
        is Entry.Finish -> before.tasks.firstOrNull { it.id == entry.id }
        is Entry.Remove -> before.tasks.firstOrNull { entry.shelf == Shelf.TASK && it.id == entry.id }
        else -> null
    }
    val plan = review?.ideaKey?.let { key -> before.bankPlans.singleOrNull { it.reviewKey == key } }
    val source = plan?.let { "확인할 일정" to "${it.called(before.bankPlans)} · ${won(it.amount)}" }
    return Card(entry, title, rows + listOfNotNull(source))
}

/** 일정을 지우거나 모으지 않는 종류로 바꾸면 연결이 풀리는 목표. */
private fun unlinked(plan: String, before: Ledger, after: Ledger) =
    before.goals.filter { goal -> plan in goal.planIds && after.goals.any { it.id == goal.id && plan !in it.planIds } }.map { "이어진 목표" to "${it.title}에서 빠짐" }

/** 지우는 기록의 이름과 내용. */
private fun removed(entry: Entry.Remove, before: Ledger, today: LocalDate): Pair<String, String> = when (entry.shelf) {
    Shelf.CHARGE -> before.expenses.first { it.id == entry.id }.let { it.title to if (it.included) "다른 요금에 포함" else it.charge(today).rate }
    Shelf.PLAN -> before.bankPlans.first { it.id == entry.id }.let { it.called(before.bankPlans) to "${days(it.day)} ${won(it.amount)}" }
    Shelf.ASSET -> before.holdings.first { it.name == entry.id }.let { it.name to won(it.amount) }
    Shelf.GOAL -> before.goals.first { it.id == entry.id }.let { it.title to it.kind.format(it.target) + if (it.kind.cap) "" else " · ${until(it.deadline)}" }
    Shelf.TASK -> before.tasks.first { it.id == entry.id }.let { it.title to fullDate(it.nextDue(today.toEpochDay())) }
}

/** 이름을 짓지 않은 적금이 둘이면 날짜를 붙여 가려낸다. */
private fun BankPlan.called(plans: List<BankPlan>) = if (plans.count { it.label == label } > 1) "$label ${day}일" else label

private fun moved(label: String, old: String, new: String) = if (old == new) null else label to "$old → $new"
private fun Expense.schedule(today: LocalDate) = schedule(every, day, nextCharge(today)) + if (inTrial(today.toEpochDay())) " · 무료 체험 뒤" else ""

/** 결제일만 보고 처음 나가는 달을 알 수 없을 때 그날을 적는다. */
private fun Expense.start(today: LocalDate): String? =
    first?.takeIf { inTrial(today.toEpochDay()) || it > today.plusMonths(every.toLong()).toEpochDay() }?.let(::fullDate)

private fun charge(old: Expense?, new: Expense, today: LocalDate): List<Pair<String, String>> {
    fun sort(item: Expense) = if (item.fixed) "고정비" else "구독"
    if (old == null) return listOf("구분" to sort(new)) + if (new.included) listOf("금액" to "다른 요금에 포함")
        else listOfNotNull("금액" to new.price, "결제일" to new.schedule(today), new.start(today)?.let { "첫 결제" to it })
    val start = new.start(today)
    return listOfNotNull(
        if (old.amount == new.amount && old.currency == new.currency) null
            else "금액" to "${if (old.included) "포함" else old.price} → ${if (new.included) "다른 요금에 포함" else new.price}",
        // 31일을 28일로 바꿔도 2월에는 다음 결제일이 같다.
        if (new.included) null else if (old.included) "결제일" to new.schedule(today)
            else moved("결제일", old.schedule(today), new.schedule(today)) ?: moved("결제일", "${old.day}일", "${new.day}일"),
        if (start == null || start == old.start(today)) null else "첫 결제" to (old.start(today)?.let { "$it → " } ?: "") + start,
        moved("이름", old.name, new.name),
        moved("구분 이름", old.label.ifEmpty { "없음" }, new.label.ifEmpty { "없음" }),
        moved("구분", sort(old), sort(new)),
    )
}

private fun plan(old: BankPlan?, new: BankPlan): List<Pair<String, String>> {
    fun sort(item: BankPlan) = when (item.kind) { BankKind.SAVINGS -> "적금 납입"; BankKind.CMA -> "CMA 이체"; else -> item.kind.title }
    if (old == null) return listOf("구분" to sort(new), "금액" to won(new.amount), "날짜" to days(new.day))
    return listOfNotNull(moved("금액", won(old.amount), won(new.amount)), moved("날짜", days(old.day), days(new.day)),
        moved("이름", old.label, new.label), moved("구분", sort(old), sort(new)))
}

/** [said]는 금액도 적었는지다. 금액이 그대로여도 오늘 확인했다는 기록은 새로 남는다. */
private fun asset(old: Holding?, new: Holding, said: Boolean): List<Pair<String, String>> {
    val end = new.maturity?.let(::fullDate)
    if (old == null) return listOfNotNull("구분" to new.kind.label, "금액" to won(new.amount), end?.let { "만기" to it })
    return listOfNotNull(
        moved("금액", won(old.amount), won(new.amount)) ?: if (said && old.checkedDay != new.checkedDay) "금액" to "${won(new.amount)} 그대로 · 오늘 확인" else null,
        if (old.maturity == new.maturity) null else "만기" to (old.maturity?.let { "${fullDate(it)} → " } ?: "") + (end ?: "없음"),
        moved("이름", old.name, new.name), moved("구분", old.kind.label, new.kind.label),
    )
}

private fun goal(old: Goal?, new: Goal, plans: List<BankPlan>): List<Pair<String, String>> {
    val amount = if (new.kind.cap) "상한" else "목표 금액"
    fun links(goal: Goal) = plans.filter { it.id in goal.planIds }.joinToString(", ") { it.called(plans) }
    if (old == null) return if (new.kind.cap) listOf("구분" to new.kind.label, amount to new.kind.format(new.target))
        else listOf(amount to won(new.target), "기한" to until(new.deadline), "모으는 일정" to links(new).ifEmpty { "아직 없음" })
    return listOfNotNull(moved(amount, old.kind.format(old.target), new.kind.format(new.target)), moved("기한", until(old.deadline), until(new.deadline)),
        moved("모으는 일정", links(old).ifEmpty { "없음" }, links(new).ifEmpty { "없음" }), moved("이름", old.title, new.title))
}

private fun task(old: CheckTask?, new: CheckTask, goals: List<Goal>, now: Long): List<Pair<String, String>> {
    fun repeats(task: CheckTask) = if (task.monthly) days(task.anchorDay) else "한 번"
    if (old == null) return listOfNotNull("날짜" to fullDate(new.dueDay), "반복" to repeats(new), goals.find { it.id == new.goalId }?.let { "목표" to it.title })
    return listOfNotNull(moved("날짜", fullDate(old.nextDue(now)), fullDate(new.nextDue(now))), moved("반복", repeats(old), repeats(new)), moved("이름", old.title, new.title))
}

/** 카드에 적은 값은 답에도 쓸 수 있다. 바뀌기 앞의 값과 뒤의 값을 모두 적는다. */
internal fun Facts.learn(before: Ledger, after: Ledger, today: LocalDate) {
    fun <T> both(old: List<T>, new: List<T>) = (old - new.toSet()) + (new - old.toSet())
    fun day(epochDay: Long) = date(LocalDate.ofEpochDay(epochDay))
    for (item in both(before.expenses, after.expenses)) {
        amount(item.amount, item.currency)
        monthDay(item.day)
        item.first?.let(::day)
        item.nextCharge(today)?.let(::date)
    }
    for (plan in both(before.bankPlans, after.bankPlans)) { amount(plan.amount); monthDay(plan.day) }
    for (item in both(before.holdings, after.holdings)) { amount(item.amount); item.maturity?.let(::day) }
    for (goal in both(before.goals, after.goals)) {
        if (goal.kind == GoalKind.SUBSCRIPTION_CAP) count(goal.target) else amount(goal.target)
        if (!goal.kind.cap) month(goal.deadline)
    }
    for (task in both(before.tasks, after.tasks)) { day(task.nextDue(today.toEpochDay())); if (task.monthly) monthDay(task.anchorDay) }
    for (record in both(before.records, after.records)) day(record.dueDay)
}
