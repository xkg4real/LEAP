package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.text
import java.util.UUID

internal enum class Priority { BILLING, DUE, LIMIT, REVIEW, PLAN }

internal data class Idea(
    val priority: Priority, val title: String, val reason: String, val action: String, val icon: String,
    val page: Page, val id: String,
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
    val key get() = UUID.nameUUIDFromBytes("$page:$priority:$id".toByteArray()).toString()
    val taskRoute get() = if (page == Page.GOAL_REVIEW) "goal:$id" else {
        val label = when (page) {
            Page.ASSISTANT -> "자금 계획 확인"
            Page.BANK_FORM -> "입출금 일정 확인"
            Page.ASSET_FORM -> "만기 확인"
            Page.SPACE_DETAIL -> "자산 금액 확인"
            Page.BANK -> "입출금 일정 확인"
            Page.MONEY, Page.SUBS -> "정기지출 확인"
            Page.COMPARE -> "지난달과 비교"
            else -> "결제 내역 확인"
        }
        "idea:$key:$label"
    }
}

internal fun ConceptUiState.scheduledFor(idea: Idea) = tasks.firstOrNull {
    !it.done && (it.ideaKey == idea.key || idea.page == Page.GOAL_REVIEW && it.goalId == idea.id)
}

/** 처음 보이는 [count]건. 같은 화면으로 가는 제안은 두 건까지만 넣되, 잘못 나갔을 수 있는 돈은 모두 먼저 보인다. */
internal fun List<Idea>.picks(count: Int): List<Idea> {
    val taken = mutableListOf<Idea>()
    for (idea in this) if (taken.size < count && (idea.rank == 0 || taken.count { it.page == idea.page } < 2)) taken += idea
    return taken + filterNot { it in taken }.take(count - taken.size)
}

/** 오늘 화면에서 먼저 보이는 것이 앞에 오는 순서. 대화도 이 순서로 답한다. */
internal fun List<Idea>.asShown(): List<Idea> = picks(3).let { first -> first + filterNot { it in first } }

/** 앱에 보이는 모든 제안. 읽지 못한 결제 내역으로는 지출이 늘었다고 말하지 않는다. */
internal fun ConceptModel.ideas(includePaused: Boolean = false) = state.ideas(signals, bankRows, includePaused,
    if (!state.demo && (detection.failed || detection.stopping || detection.loading)) emptyList() else payments)

/**
 * 직접 적은 기록과 결제 알림만으로 고른다. 사용 여부나 실제 잔액은 짐작하지 않는다.
 * A recharge linked to a review already has a dedicated action on Today.
 */
internal fun ConceptUiState.ideas(
    signals: List<Signal>, rows: List<BankRow>, includePaused: Boolean = false, payments: List<Payment> = emptyList(),
): List<Idea> = buildList {
    for (signal in signals) {
        if (signal.reviewId != null) continue
        val payment = signal.payment
        val amount = payment.price
        val name = signal.name
        val (reason, action) = when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $amount 승인 알림" to "내역 확인"
            SignalKind.DUPLICATE -> "24시간 안에 $amount 승인 알림 2건" to "중복 확인"
            SignalKind.SEPARATE -> "다른 요금에 포함된 구독인데 $amount 결제됐어요" to "확인하기"
            SignalKind.INCREASE -> (if (signal.earlierMillis == null) "등록한 금액보다" else "직전 승인보다") + " ${payment.currency.format(payment.amount - requireNotNull(signal.previousAmount))} 늘었어요" to "비교하기"
            SignalKind.RECURRING -> "약 한 달 간격으로 승인 알림 ${signal.count}건 · 최근 $amount" to "검토하기"
        }
        val priority = if (signal.kind == SignalKind.RECURRING) Priority.REVIEW else Priority.BILLING
        add(Idea(priority, "$name 결제", reason, action, signal.merchantId, Page.INSIGHTS, signal.id,
            stake = if (payment.currency == Currency.KRW) payment.amount else 0))
    }
    if (!demo) for ((item, day) in renewals) {
        val reason = if (item.inTrial(today)) "무료 체험이 끝나고 ${date(day, today)}에 ${item.price} 결제돼요" else "${date(day, today)}에 ${item.price} 갱신 예정이에요"
        add(Idea(Priority.DUE, item.title, reason, "일정 확인", item.service, Page.EXPENSE, item.id,
            day - today, item.amount.takeIf { item.currency == Currency.KRW } ?: 0))
    }
    for (item in holdings.filter { it.endsSoon(today) || it.ended(today) }.sortedBy { it.maturity }) {
        val day = (if (item.maturity == today) "오늘" else "${date(item.maturity!!, today)}에") + " ${bankWon(item.amount)}"
        val debt = holdings.filter { it.kind.debt && it.amount > 0 }.sumOf { it.amount }
        val reason = when {
            item.ended(today) -> "만기가 지났어요. ${if (item.kind.debt) "연장하거나 갚은" else "옮기거나 연장한"} 뒤 금액을 새로 적어 주세요"
            item.kind.debt -> "$day 만기예요. 연장이나 상환 조건을 확인하세요"
            debt > 0 -> "$day 만기예요. 대출 ${bankWon(debt)}을 갚을지 다시 맡길지 정해 보세요"
            else -> "$day 만기예요. 자동 연장 여부와 금리를 확인하세요"
        }
        add(Idea(Priority.DUE, "${item.name} 만기", reason, "확인하기", "savings", Page.ASSET_FORM, item.id,
            item.maturity!! - today, item.amount))
    }
    val stale = holdings.count { it.stale(today) && !it.ended(today) }
    if (stale > 0) add(Idea(Priority.PLAN, "자산 금액 확인", "한 달 넘게 확인하지 않은 금액이 ${stale}개 있어요", "확인하기", "bank",
        Page.SPACE_DETAIL, Space.ASSET.key))
    val month = currentMonth.toString()
    val waiting = bankPlans.filter { it.checkedMonth != month && it.on(currentMonth) <= dayOfMonth }.sortedBy { it.on(currentMonth) }
    // 하나씩 늘어놓으면 다른 제안이 밀려난다.
    if (waiting.size >= 2) add(Idea(Priority.DUE, "확인할 입출금 ${waiting.size}건",
        "${waiting.take(2).joinToString(", ") { "${it.label} ${it.on(currentMonth)}일" }}${if (waiting.size > 2) " 등" else ""} 일정대로 됐는지 확인해 주세요",
        "일정 확인", "bank", Page.BANK, "waiting", 0, waiting.maxOf { it.amount }))
    else for (plan in waiting) {
        val savings = plan.kind == BankKind.SAVINGS
        val (what, done) = when (plan.kind) {
            BankKind.SAVINGS -> "납입" to "넣었으면"
            BankKind.SALARY, BankKind.DEPOSIT -> "입금" to "들어왔으면"
            else -> "이체" to "보냈으면"
        }
        val day = plan.on(currentMonth)
        add(Idea(Priority.DUE, "${plan.label} $what 확인", "${day}일 ${bankWon(plan.amount)} 일정이에요. $done 확인해 주세요",
            if (savings) "납입 확인" else "일정 확인", if (savings) "savings" else "bank",
            Page.BANK_FORM, "plan:${plan.id}", (day - dayOfMonth).toLong(), plan.amount))
    }
    val cash = cashOutlook()
    if (cash != null) add(Idea(Priority.DUE, "현금이 모자랄 수 있어요",
        "${date(cash.from, today)}부터 ${bankWon(cash.short)} 모자라요. 적어 둔 현금 ${bankWon(cash.held)}, " +
            "${if (cash.payday) "월급 전까지" else "7일 안에"} 나갈 돈 ${bankWon(cash.leaving)}이에요",
        "일정 보기", "bank", if (cash.mostlyBills) Page.MONEY else Page.BANK, "cash", cash.from - today, cash.short))
    else busyWeek()?.let { week ->
        add(Idea(Priority.REVIEW, "7일 안에 결제 ${week.size}건", "${date(week.first().second, today)}부터 합계 ${bankWon(week.sumOf { it.first.amount })} 예정이에요. 통장 잔액을 확인해 두세요",
            "일정 보기", "receipt", Page.MONEY, "week", week.first().second - today, week.sumOf { it.first.amount }))
    }
    spendingJump(payments)?.let { jump ->
        add(Idea(Priority.REVIEW, "지난달보다 지출이 늘었어요", "같은 기간보다 ${bankWon(jump.more)}(${jump.percent}%) 많고, ${jump.kind.label}에서 가장 많이 늘었어요",
            "비교하기", "receipt", Page.COMPARE, "", stake = jump.more))
    }
    overlap()?.let { group ->
        val cost = group.items.monthlyAverage()
        add(Idea(Priority.REVIEW, "${group.label} 구독 ${group.items.size}개", "${group.items.joinToString(", ") { it.title }}에 월평균 ${cost.text()}이에요. 요즘 쓰지 않는 것이 있는지 살펴보세요",
            "구독 보기", "subs", Page.SUBS, "using", stake = cost[Currency.KRW] ?: 0))
    }
    if (!demo && bankPlans.none { it.kind == BankKind.SALARY } && rows.none { it.event.kind == BankKind.SALARY && it.linked == null } && activeExpenses.size + bankPlans.size >= 3)
        add(Idea(Priority.PLAN, "월급을 적어 보세요", "적어 둔 지출과 저축 ${activeExpenses.size + bankPlans.size}건을 빼고 매달 얼마가 남는지 계산해 드려요",
            "월급 적기", "income", Page.BANK_FORM, "new:SALARY"))
    val salary = rows.firstOrNull {
        it.event.kind == BankKind.SALARY && it.event.incoming && it.event.day in currentMonth.atDay(1).toEpochDay()..today &&
            it.linked == null && it.opposite == null
    }
    if (salary != null && bankPlans.none { it.kind == BankKind.SALARY && it.checkedMonth == month }) {
        val match = salary.similar
        // A due plan already has an action. A receipt alone never marks a salary as paid.
        if (match == null || match.on(currentMonth) > dayOfMonth) {
            add(Idea(Priority.REVIEW, "급여로 추정되는 입금", "${date(salary.event.day, today)} · ${bankWon(salary.event.amount)} 알림",
                "일정 대조", "income", Page.BANK_FORM, (if (match == null) "event:" else "match:") + salary.event.id))
        }
    }
    val budget = planSnapshot()
    budget?.let { plan ->
        val saved = spaces.asSequence().flatMap { it.snapshots }.filter { it.month == currentMonth }
        val confirmed = bankPlans.filter { it.kind == BankKind.SALARY }.all { it.checkedMonth == month }
        val short = plan.unallocated < 0
        val changed = saved.any()
        if ((confirmed || short || changed) && saved.none { it.matches(plan) }) {
            val reason = when {
                short -> "등록한 지출과 저축 일정이 월급보다 ${bankWon(-plan.unallocated)} 많아요"
                changed -> "보관한 계산과 이번 달 일정이 달라졌어요"
                plan.savings != null || plan.cma != null ->
                    "저축에 ${bankWon((plan.savings ?: 0) + (plan.cma ?: 0))} 배정"
                else -> "월급에서 정기지출 ${bankWon(plan.expenses)} 차감"
            }
            add(Idea(if (short) Priority.LIMIT else Priority.PLAN, "이번 달 자금 계획", reason,
                "계획 보기", "bank", Page.ASSISTANT, OPEN_PLAN, stake = if (short) -plan.unallocated else 0))
        }
    }
    for (goal in goals) {
        val progress = goalProgress(goal)
        if (goal.kind.cap && progress.value > goal.target) {
            add(Idea(Priority.LIMIT, goal.title, progress.status, "상한 확인", "goal", Page.GOAL_REVIEW, goal.id,
                stake = if (goal.kind == GoalKind.EXPENSE_CAP) progress.value - goal.target else 0))
        } else if (!goal.kind.cap && progress.remaining > 0) {
            // Compare the opening target with the entire plan, including already checked items.
            val scheduled = bankPlans.filter { it.id in goal.planIds && goal.kind.accepts(it) }.sumOf { it.amount }
            val needed = progress.monthly?.minus(scheduled)
            if (needed == null || needed > 0) {
                val left = budget?.unallocated
                val reason = if (needed == null) progress.status else "이번 달 예정액 외에 ${bankWon(needed)} 더 필요해요" + when {
                    left == null || left <= 0 -> ""
                    left >= needed -> ". 계획에서 남는 ${bankWon(left)}으로 채울 수 있어요"
                    else -> ". 계획에서 남는 돈은 ${bankWon(left)}이라 기한을 늘리는 것도 살펴보세요"
                }
                add(Idea(Priority.PLAN, goal.title, reason, "계획 검토", "goal", Page.GOAL_REVIEW, goal.id))
            }
        }
    }
    if (demo && signals.isEmpty()) {
        activeExpenses.filter { it.amount > it.previous }.maxByOrNull { it.amount - it.previous }?.let {
            add(Idea(Priority.REVIEW, "${it.title} 변동", "지난달보다 ${won(it.amount - it.previous)} 늘었어요",
                "비교하기", it.service, if (it.fixed) Page.BILL else Page.SUB, it.id))
        }
    }
}.filter { includePaused || (ideaPauses[it.key] ?: Long.MIN_VALUE) <= today }
    .sortedWith(compareBy<Idea> { it.rank }.thenBy { it.days ?: 0 }.thenByDescending { it.stake })

@Composable
internal fun IdeaPanel(c: Concept) {
    val ideas = c.vm.ideas()
    val paused = c.state.ideaPauses.any { it.value > c.state.today }
    if (ideas.isEmpty() && !paused) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    var manage by rememberSaveable { mutableStateOf(false) }
    Panel(bottom = 10) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Section("LEAP의 제안", Modifier.weight(1f))
            if (ideas.isNotEmpty()) TextAction(if (manage) "닫기" else "제안 관리") { manage = !manage }
        }
        Note("적어 둔 금액과 날짜, 결제 알림에서 지금 챙길 일을 골랐어요.")
        Gap(6)
        (if (expanded || manage) ideas else ideas.picks(3)).forEachIndexed { index, idea ->
            if (index > 0) Rule()
            LineItem(idea.title, idea.reason, idea.action, idea.icon, accent = true,
                valueColor = if (idea.priority == Priority.BILLING) danger else blue) {
                c.open(idea.page, idea.id)
            }
            if (manage) {
                val task = c.state.scheduledFor(idea)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextAction("오늘은 숨기기", accessibilityLabel = "${idea.title} 오늘은 숨기기") {
                        c.vm.pauseIdea(idea.key) { c.feedback("내일 다시 제안할게요.") }
                    }
                    if (task == null) TextAction("점검 예약", accessibilityLabel = "${idea.title} 점검 예약") {
                        c.open(Page.TASK_FORM, idea.taskRoute)
                    } else TextAction("예약 보기", accessibilityLabel = "${idea.title} 예약 보기") {
                        c.open(Page.TASKS, task.id)
                    }
                }
            }
        }
        if (!manage && ideas.size > 3) TextAction(if (expanded) "접기" else "전체 ${ideas.size}건") { expanded = !expanded }
        if (paused) TextAction("오늘 숨긴 제안 다시 보기") {
            c.vm.pauseIdea(null) { c.feedback("숨긴 제안을 다시 표시해요.") }
        }
    }
    Gap(12)
}
