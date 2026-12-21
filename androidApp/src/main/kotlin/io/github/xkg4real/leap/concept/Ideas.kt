package io.github.xkg4real.leap.concept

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
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.merchantName

internal enum class Priority { BILLING, DUE, LIMIT, REVIEW, PLAN }

internal data class Idea(
    val priority: Priority, val title: String, val reason: String, val action: String, val icon: String,
    val page: Page, val id: String,
)

// No usage or balance inference. A recharge linked to a review already has a dedicated action on Today.
internal fun ConceptUiState.ideas(signals: List<Signal>, rows: List<BankRow>): List<Idea> = buildList {
    for (signal in signals) {
        if (signal.reviewId != null) continue
        val payment = signal.payment
        val amount = won(payment.amount)
        val name = merchantName(signal.merchantId)
        val (reason, action) = when (signal.kind) {
            SignalKind.RECHARGE -> "해지 신청 뒤 $amount 승인 알림" to "내역 확인"
            SignalKind.DUPLICATE -> "24시간 안에 $amount 승인 알림 2건" to "중복 확인"
            SignalKind.INCREASE -> "직전 승인보다 ${won(payment.amount - requireNotNull(signal.previousAmount))} 늘었어요" to "비교하기"
            SignalKind.RECURRING -> "약 한 달 간격으로 승인 알림 ${signal.count}건 · 최근 $amount" to "검토하기"
        }
        val priority = if (signal.kind == SignalKind.RECURRING) Priority.REVIEW else Priority.BILLING
        add(Idea(priority, "$name 결제", reason, action, signal.merchantId, Page.INSIGHTS, signal.id))
    }
    val month = currentMonth.toString()
    bankPlans.sortedBy { it.on(currentMonth) }.forEach { plan ->
        val day = plan.on(currentMonth)
        if (plan.checkedMonth != month && day <= dayOfMonth) {
            val savings = plan.kind == BankKind.SAVINGS
            add(Idea(Priority.DUE, "${plan.label} · ${day}일", "${bankWon(plan.amount)} 일정 미확인",
                if (savings) "납입 확인" else "일정 확인", if (savings) "savings" else "bank",
                Page.BANK_FORM, "plan:${plan.id}"))
        }
    }
    val salary = rows.firstOrNull {
        it.event.kind == BankKind.SALARY && it.event.incoming && it.event.day in currentMonth.atDay(1).toEpochDay()..today &&
            it.linked == null && it.opposite == null
    }
    if (salary != null && bankPlans.none { it.kind == BankKind.SALARY && it.checkedMonth == month }) {
        val match = salary.similar
        // A due plan already has an action. A receipt alone never marks a salary as paid.
        if (match == null || match.on(currentMonth) > dayOfMonth) {
            add(Idea(Priority.REVIEW, "급여로 추정되는 입금", "${date(salary.event.day)} · ${bankWon(salary.event.amount)} 알림",
                "일정 대조", "income", Page.BANK_FORM, (if (match == null) "event:" else "match:") + salary.event.id))
        }
    }
    for (goal in goals) {
        val progress = goalProgress(goal)
        if (goal.kind.cap && progress.value > goal.target) {
            add(Idea(Priority.LIMIT, goal.title, progress.status, "상한 확인", "goal", Page.GOALS, goal.id))
        } else if (!goal.kind.cap && progress.remaining > 0) {
            // Compare the opening target with the entire plan, including already checked items.
            val scheduled = bankPlans.filter { it.id in goal.planIds && goal.kind.accepts(it) }.sumOf { it.amount }
            val needed = progress.monthly?.minus(scheduled)
            if (needed == null || needed > 0) {
                val reason = if (needed == null) progress.status else "이번 달 예정액 외에 ${bankWon(needed)} 더 필요해요"
                add(Idea(Priority.PLAN, goal.title, reason, "계획 조정", "goal", Page.GOAL_FORM, goal.id))
            }
        }
    }
    if (demo && signals.isEmpty()) {
        activeExpenses.filter { it.amount > it.previous }.maxByOrNull { it.amount - it.previous }?.let {
            add(Idea(Priority.REVIEW, "${it.name} 변동", "지난달보다 ${won(it.amount - it.previous)} 늘었어요",
                "비교하기", it.id, if (it.fixed) Page.BILL else Page.SUB, it.id))
        }
    }
}.sortedBy { it.priority }

@Composable
internal fun IdeaPanel(c: Concept) {
    val ideas = c.state.ideas(c.vm.signals, c.vm.bankRows)
    if (ideas.isEmpty()) return
    var expanded by rememberSaveable { mutableStateOf(false) }
    Panel(bottom = 10) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Section("LEAP의 제안", Modifier.weight(1f))
            if (ideas.size > 3) TextAction(if (expanded) "접기" else "전체 ${ideas.size}건") { expanded = !expanded }
        }
        Gap(6)
        (if (expanded) ideas else ideas.take(3)).forEachIndexed { index, idea ->
            if (index > 0) Rule()
            LineItem(idea.title, idea.reason, idea.action, idea.icon, accent = true,
                valueColor = if (idea.priority == Priority.BILLING) danger else blue) {
                c.open(idea.page, idea.id)
            }
        }
    }
    Gap(12)
}
