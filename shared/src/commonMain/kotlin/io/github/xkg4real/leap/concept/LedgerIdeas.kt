package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.LedgerView

/** 제안의 종류. 이름이 저장한 제안의 [Idea.key]에 들어가므로 바꾸지 않는다. */
enum class Priority { BILLING, DUE, LIMIT, REVIEW, PLAN }

/** 제안이 여는 화면. 이름이 저장한 제안의 [Idea.key]에 들어가므로 바꾸지 않는다. */
enum class IdeaPage { INSIGHTS, EXPENSE, ASSET_FORM, SPACE_DETAIL, BANK_FORM, ASSISTANT, GOAL_REVIEW, BILL, SUB, BANK, MONEY, SUBS, COMPARE }

/** [IdeaPage.ASSISTANT]로 이번 달 자금 계획을 연다. */
const val OPEN_PLAN = "open-plan"

/** 직접 적은 기록에서 고른 제안. 기록을 바꾸지 않고 확인할 화면만 연다. */
data class Idea(
    val priority: Priority, val title: String, val reason: String, val action: String, val icon: String,
    val page: IdeaPage, val id: String,
    /** 며칠 남았는지. 지났으면 음수이고, 날짜가 없는 제안은 null이다. */
    val days: Long? = null,
    /** 이 일에 걸린 원화 금액. 순서를 정할 때만 쓴다. */
    val stake: Long = 0,
) {
    /** 돈이 잘못 나갔을 수 있는 일, 오늘까지 할 일, 곧 할 일, 계획을 벗어난 일, 살펴볼 일, 준비할 일 순서다. */
    val rank get() = when (priority) {
        Priority.BILLING -> 0
        Priority.DUE -> if ((days ?: 0) <= 0) 1 else 2
        Priority.LIMIT -> 3
        Priority.REVIEW -> 4
        Priority.PLAN -> 5
    }
    // Stable across refreshes. A reminder needs neither the original message nor the amount.
    val key get() = ideaKey(page, priority, id)
    /** 이 제안을 목표 점검으로 예약할 때의 목표. */
    val goalId get() = id.takeIf { page == IdeaPage.GOAL_REVIEW }
    /** 점검으로 예약할 때 처음 적어 주는 이름. 금액이나 결제처 이름은 넣지 않는다. */
    val taskTitle get() = when (page) {
        IdeaPage.ASSISTANT -> "자금 계획 확인"
        IdeaPage.BANK_FORM, IdeaPage.BANK -> "입출금 일정 확인"
        IdeaPage.ASSET_FORM -> "만기 확인"
        IdeaPage.SPACE_DETAIL -> "자산 금액 확인"
        IdeaPage.MONEY, IdeaPage.SUBS -> "정기지출 확인"
        IdeaPage.COMPARE -> "지난달과 비교"
        else -> "결제 내역 확인"
    }
}

private fun ideaKey(page: IdeaPage, priority: Priority, id: String) = nameUuid("$page:$priority:$id")

/** 오늘 제안이 합쳐지거나 사라진 뒤에도 같은 일정으로 돌아온다. */
val BankPlan.reviewKey get() = ideaKey(IdeaPage.BANK_FORM, Priority.DUE, "plan:$id")

/** [idea]를 이미 예약한 점검. */
fun LedgerView.scheduledFor(idea: Idea): CheckTask? = tasks.firstOrNull {
    !it.done && (it.ideaKey == idea.key || idea.goalId != null && it.goalId == idea.goalId)
}

/** 오늘 숨긴 제안이 있는지. */
fun LedgerView.hasPausedIdeas(today: Long) = ideaPauses.any { it.value > today }

/** 처음 보이는 [count]건. 같은 화면으로 가는 제안은 두 건까지만 넣되, 잘못 나갔을 수 있는 돈은 모두 먼저 보인다. */
fun List<Idea>.picks(count: Int): List<Idea> {
    val taken = mutableListOf<Idea>()
    for (idea in this) if (taken.size < count && (idea.rank == 0 || taken.count { it.page == idea.page } < 2)) taken += idea
    return taken + filterNot { it in taken }.take(count - taken.size)
}

/** 오늘 화면에서 먼저 보이는 것이 앞에 오는 순서. 대화도 이 순서로 답한다. */
fun List<Idea>.asShown(): List<Idea> = picks(3).let { first -> first + filterNot { it in first } }

/**
 * 직접 적은 기록과 결제 알림만으로 고른 제안. 사용 여부나 실제 잔액은 짐작하지 않는다.
 * [signals], [rows]와 [payments]는 결제 알림에서 찾은 내용이고, 알림을 읽지 않는 앱은 비워 둔다. [demo]는 체험용 기록이다.
 */
fun LedgerView.ideas(
    today: Long, signals: List<Signal> = emptyList(), rows: List<BankRow> = emptyList(),
    demo: Boolean = false, includePaused: Boolean = false, payments: List<Payment> = emptyList(),
): List<Idea> = buildList {
    val date = LocalDate.ofEpochDay(today)
    val thisMonth = YearMonth.from(date)
    val month = thisMonth.toString()
    val schedule = MonthSchedule(expenses, date)
    // A recharge linked to a review already has a dedicated action on Today.
    for (signal in signals) {
        if (signal.reviewId != null) continue
        val payment = signal.payment
        val amount = payment.price
        val (reason, action) = when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $amount 승인 알림" to "내역 확인"
            SignalKind.DUPLICATE -> "24시간 안에 $amount 승인 알림 2건" to "중복 확인"
            SignalKind.SEPARATE -> "다른 요금에 포함된 구독인데 $amount 결제됐어요" to "확인하기"
            SignalKind.INCREASE -> (if (signal.earlierMillis == null) "등록한 금액보다" else "직전 승인보다") + " ${payment.currency.format(payment.amount - requireNotNull(signal.previousAmount))} 늘었어요" to "비교하기"
            SignalKind.RECURRING -> "약 한 달 간격으로 승인 알림 ${signal.count}건 · 최근 $amount" to "검토하기"
        }
        val priority = if (signal.kind == SignalKind.RECURRING) Priority.REVIEW else Priority.BILLING
        add(Idea(priority, "${signal.name} 결제", reason, action, payment.mark, IdeaPage.INSIGHTS, signal.id,
            stake = if (payment.currency == Currency.KRW) payment.amount else 0))
    }
    if (!demo) for ((item, day) in schedule.renewals) {
        val reason = if (item.inTrial(today)) "무료 체험이 끝나고 ${shortDate(day, today)}에 ${item.price} 결제돼요"
            else "${shortDate(day, today)}에 ${item.price} 갱신 예정이에요"
        add(Idea(Priority.DUE, item.title, reason, "일정 확인", item.mark, IdeaPage.EXPENSE, item.id,
            day - today, item.amount.takeIf { item.currency == Currency.KRW } ?: 0))
    }
    for (item in holdings.filter { it.endsSoon(today) || it.ended(today) }.sortedBy { it.maturity }) {
        val day = (if (item.maturity == today) "오늘" else "${shortDate(item.maturity!!, today)}에") + " ${won(item.amount)}"
        val debt = holdings.filter { it.kind.debt && it.amount > 0 }.sumOf { it.amount }
        val reason = when {
            item.ended(today) -> "만기가 지났어요. ${if (item.kind.debt) "연장하거나 갚은" else "옮기거나 연장한"} 뒤 금액을 새로 적어 주세요"
            item.kind.debt -> "$day 만기예요. 연장이나 상환 조건을 확인하세요"
            debt > 0 -> "$day 만기예요. 대출 ${won(debt)}을 갚을지 다시 맡길지 정해 보세요"
            else -> "$day 만기예요. 자동 연장 여부와 금리를 확인하세요"
        }
        add(Idea(Priority.DUE, "${item.name} 만기", reason, "확인하기", "savings", IdeaPage.ASSET_FORM, item.id,
            item.maturity - today, item.amount))
    }
    val stale = holdings.count { it.stale(today) && !it.ended(today) }
    if (stale > 0) add(Idea(Priority.PLAN, "자산 금액 확인", "한 달 넘게 확인하지 않은 금액이 ${stale}개 있어요", "확인하기", "bank",
        IdeaPage.SPACE_DETAIL, Space.ASSET.key))
    val waiting = bankPlans.filter { !it.confirmed(thisMonth) && it.on(thisMonth) <= date.dayOfMonth }.sortedBy { it.on(thisMonth) }
    // 하나씩 늘어놓으면 다른 제안이 밀려난다.
    if (waiting.size >= 2) add(Idea(Priority.DUE, "확인할 입출금 ${waiting.size}건",
        "${waiting.take(2).joinToString(", ") { "${it.label} ${it.on(thisMonth)}일" }}${if (waiting.size > 2) " 등" else ""} 일정대로 됐는지 확인해 주세요",
        "일정 확인", "bank", IdeaPage.BANK, "waiting", 0, waiting.maxOf { it.amount }))
    else for (plan in waiting) {
        val savings = plan.kind == BankKind.SAVINGS
        val (what, done) = when (plan.kind) {
            BankKind.SAVINGS -> "납입" to "넣었으면"
            BankKind.SALARY, BankKind.DEPOSIT -> "입금" to "들어왔으면"
            else -> "이체" to "보냈으면"
        }
        val day = plan.on(thisMonth)
        add(Idea(Priority.DUE, "${plan.label} $what 확인", "${day}일 ${won(plan.amount)} 일정이에요. $done 확인해 주세요",
            if (savings) "납입 확인" else "일정 확인", if (savings) "savings" else "bank",
            IdeaPage.BANK_FORM, "plan:${plan.id}", (day - date.dayOfMonth).toLong(), plan.amount))
    }
    val cash = cashOutlook(today)
    if (cash != null) add(Idea(Priority.DUE, "현금이 모자랄 수 있어요",
        "${shortDate(cash.from, today)}부터 ${won(cash.short)} 모자라요. 적어 둔 현금 ${won(cash.held)}, " +
            "${if (cash.payday) "월급 전까지" else "7일 안에"} 나갈 돈 ${won(cash.leaving)}이에요",
        "일정 보기", "bank", if (cash.mostlyBills) IdeaPage.MONEY else IdeaPage.BANK, "cash", cash.from - today, cash.short))
    else busyWeek(today)?.let { week ->
        val sum = week.sumOf { it.first.amount }
        add(Idea(Priority.REVIEW, "7일 안에 결제 ${week.size}건", "${shortDate(week.first().second, today)}부터 합계 ${won(sum)} 예정이에요. 통장 잔액을 확인해 두세요",
            "일정 보기", "receipt", IdeaPage.MONEY, "week", week.first().second - today, sum))
    }
    spendingJump(today, payments)?.let { jump ->
        add(Idea(Priority.REVIEW, "지난달보다 지출이 늘었어요", "같은 기간보다 ${won(jump.more)}(${jump.percent}%) 많고, ${jump.kind.label}에서 가장 많이 늘었어요",
            "비교하기", "receipt", IdeaPage.COMPARE, "", stake = jump.more))
    }
    overlap(today)?.let { group ->
        val cost = group.items.monthlyAverage()
        add(Idea(Priority.REVIEW, "${group.label} 구독 ${group.items.size}개", "${group.items.joinToString(", ") { it.title }}에 월평균 ${cost.text()}이에요. 요즘 쓰지 않는 것이 있는지 살펴보세요",
            "구독 보기", "subs", IdeaPage.SUBS, "using", stake = cost[Currency.KRW] ?: 0))
    }
    val written = schedule.active.size + bankPlans.size
    if (!demo && bankPlans.none { it.kind == BankKind.SALARY } && rows.none { it.event.kind == BankKind.SALARY && it.linked == null } && written >= 3)
        add(Idea(Priority.PLAN, "월급을 적어 보세요", "적어 둔 지출과 저축 ${written}건을 빼고 매달 얼마가 남는지 계산해 드려요",
            "월급 적기", "income", IdeaPage.BANK_FORM, "new:SALARY"))
    val salary = rows.firstOrNull {
        it.event.kind == BankKind.SALARY && it.event.incoming && it.event.day in thisMonth.atDay(1).toEpochDay()..today &&
            it.linked == null && it.opposite == null
    }
    if (salary != null && bankPlans.none { it.kind == BankKind.SALARY && it.checkedMonth == month }) {
        val match = salary.similar
        // A due plan already has an action. A receipt alone never marks a salary as paid.
        if (match == null || match.on(thisMonth) > date.dayOfMonth) {
            add(Idea(Priority.REVIEW, "급여로 추정되는 입금", "${shortDate(salary.event.day, today)} · ${won(salary.event.amount)} 알림",
                "일정 대조", "income", IdeaPage.BANK_FORM, (if (match == null) "event:" else "match:") + salary.event.id))
        }
    }
    val budget = planSnapshot(today)
    budget?.let { plan ->
        val saved = spaces.flatMap { it.snapshots }.filter { it.month == thisMonth }
        val confirmed = bankPlans.filter { it.kind == BankKind.SALARY }.all { it.checkedMonth == month }
        val short = plan.unallocated < 0
        val changed = saved.isNotEmpty()
        if ((confirmed || short || changed) && saved.none { it.matches(plan) }) {
            val reason = when {
                short -> "등록한 지출과 저축 일정이 월급보다 ${won(-plan.unallocated)} 많아요"
                changed -> "보관한 계산과 이번 달 일정이 달라졌어요"
                plan.savings != null || plan.cma != null -> "저축에 ${won((plan.savings ?: 0) + (plan.cma ?: 0))} 배정"
                else -> "월급에서 정기지출 ${won(plan.expenses)} 차감"
            }
            add(Idea(if (short) Priority.LIMIT else Priority.PLAN, "이번 달 자금 계획", reason,
                "계획 보기", "bank", IdeaPage.ASSISTANT, OPEN_PLAN, stake = if (short) -plan.unallocated else 0))
        }
    }
    for (goal in goals) {
        val progress = goal.progress(thisMonth, bankPlans, expenses)
        if (goal.kind.cap && progress.value > goal.target) {
            add(Idea(Priority.LIMIT, goal.title, progress.status, "상한 확인", "goal", IdeaPage.GOAL_REVIEW, goal.id,
                stake = if (goal.kind == GoalKind.EXPENSE_CAP) progress.value - goal.target else 0))
        } else if (!goal.kind.cap && progress.remaining > 0) {
            // Compare the opening target with the entire plan, including already checked items.
            val scheduled = bankPlans.filter { it.id in goal.planIds && goal.kind.accepts(it) }.sumOf { it.amount }
            val needed = progress.monthly?.minus(scheduled)
            if (needed == null || needed > 0) {
                val left = budget?.unallocated
                val reason = if (needed == null) progress.status else "이번 달 예정액 외에 ${won(needed)} 더 필요해요" + when {
                    left == null || left <= 0 -> ""
                    left >= needed -> ". 계획에서 남는 ${won(left)}으로 채울 수 있어요"
                    else -> ". 계획에서 남는 돈은 ${won(left)}이라 기한을 늘리는 것도 살펴보세요"
                }
                add(Idea(Priority.PLAN, goal.title, reason, "계획 검토", "goal", IdeaPage.GOAL_REVIEW, goal.id))
            }
        }
    }
    if (demo && signals.isEmpty()) {
        schedule.active.filter { it.amount > it.previous }.maxByOrNull { it.amount - it.previous }?.let {
            add(Idea(Priority.REVIEW, "${it.title} 변동", "지난달보다 ${won(it.amount - it.previous)} 늘었어요",
                "비교하기", it.mark, if (it.fixed) IdeaPage.BILL else IdeaPage.SUB, it.id))
        }
    }
}.filter { includePaused || (ideaPauses[it.key] ?: Long.MIN_VALUE) <= today }
    .sortedWith(compareBy<Idea> { it.rank }.thenBy { it.days ?: 0L }.thenByDescending { it.stake })
