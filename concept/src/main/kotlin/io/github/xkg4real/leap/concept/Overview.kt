package io.github.xkg4real.leap.concept

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.followup.*
import java.time.LocalDate

private val ConceptUiState.day get() = LocalDate.ofEpochDay(today).dayOfMonth
private val ConceptUiState.upcoming get() = expenses.filter { it.day > day }.sortedBy { it.day }
private val ConceptUiState.tracked get() = expenses.filterNot { it.fixed }.sortedBy { it.day }
private fun Concept.openExpense(item: Expense) = open(if (item.fixed) Page.BILL else Page.SUB, item.id)

@Composable
internal fun Home(c: Concept) {
    val state = c.state
    val due = state.records.filter { it.stage(state.today) == Stage.DUE }.sortedByDescending { it.dueDay }
    val charged = state.records.filter { it.outcome == Outcome.CHARGED }
    val next = state.upcoming.firstOrNull()
    val upcomingReview = state.records.filter { it.stage(state.today) == Stage.UPCOMING }.minByOrNull { it.dueDay }
    Gap(18)
    when {
        due.isNotEmpty() -> {
            Text(buildAnnotatedString {
                append("오늘 확인할 구독이\n")
                withStyle(SpanStyle(color = teal)) { append("${due.size}개") }
                append(" 있어요")
            }, color = ink, style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() })
            Gap(12)
            due.forEach { ReviewRow(c, it) }
        }
        charged.isNotEmpty() -> {
            Title("해지 후 결제된 내역이\n${charged.size}건 있어요")
            Gap(12)
            charged.forEach { ReviewRow(c, it) }
        }
        next != null -> {
            Title("다음 결제는 ${next.day}일이에요")
            Gap(8)
            ExpenseRow(c, next)
        }
        upcomingReview != null -> {
            Title("다음 결제 확인일은\n${date(upcomingReview.dueDay)}이에요")
            Gap(8)
            ReviewRow(c, upcomingReview)
        }
        else -> {
            Title("어떤 구독을\n해지하고 싶나요?")
            Gap(10)
            Note("결제처별 해지 방법을 보고, 다음 결제일에 다시 청구됐는지 확인해 보세요.")
            Gap(18)
            subscriptionServices.forEach { item ->
                LineItem(item.name, icon = item.id) { c.open(Page.SERVICES, item.id) }
            }
            Gap(12)
            Rule()
            Gap(20)
            Note("이 화면은 가상의 날짜와 금액을 사용해요. 금융 계정이나 결제 알림에 접근하지 않아요.")
        }
    }
    if (state.expenses.isNotEmpty()) {
        Gap(17)
        Rule()
        Gap(23)
        SpendSummary(c, link = true)
    }
    if (state.candidate != null) {
        Gap(24)
        Rule()
        Gap(22)
        Section("새로 발견한 정기결제")
        Gap(4)
        CandidateRow(c)
    }
    if (due.isNotEmpty() && charged.isNotEmpty()) {
        Gap(22)
        Section("문의 진행 중")
        charged.forEach { ReviewRow(c, it) }
    }
    val later = if (due.isEmpty() && charged.isEmpty()) state.upcoming.drop(1) else state.upcoming
    if (later.isNotEmpty()) {
        Gap(20)
        Rule()
        Gap(22)
        Section("앞으로 나갈 돈")
        Gap(4)
        later.forEach { ExpenseRow(c, it) }
    }
    if (upcomingReview != null && state.expenses.isNotEmpty()) {
        Gap(24)
        Section("다음 명세서 확인")
        ReviewRow(c, upcomingReview)
    }
    if (state.expenses.isNotEmpty() || state.records.isNotEmpty()) {
        Gap(20)
        Secondary("해지 방법 찾기") { c.open(Page.SERVICES) }
    }
    Gap(28)
}

@Composable
private fun ReviewRow(c: Concept, record: FollowUp) {
    val state = c.state
    val whenDue = when (record.dueDay) {
        state.today -> "오늘"
        state.today - 1 -> "어제"
        else -> date(record.dueDay)
    }
    val caption = when (record.stage(state.today)) {
        Stage.DUE -> "확인"
        Stage.CHARGED -> "문의 초안"
        Stage.UPCOMING -> "확인 예정"
        Stage.NO_CHARGE -> "청구 없음"
        Stage.RESOLVED -> "문의 해결"
    }
    val channel = if (record.channel == BillingChannel.WEB) "직접 결제" else record.channel.label
    CompositionLocalProvider(LocalMarkKey provides "review-${record.id}") {
        LineItem(record.service.name, "$whenDue · $channel", caption, record.serviceId, accent = true) {
            c.open(Page.REVIEW, record.id)
        }
    }
}

@Composable
private fun ExpenseRow(c: Concept, item: Expense) {
    val paid = item.day <= c.state.day
    val caption = "12월 ${item.day}일 · " + if (paid) "결제" else "예정"
    LineItem(item.name, caption, won(item.amount), item.id) { c.openExpense(item) }
}

@Composable
private fun SpendSummary(c: Concept, link: Boolean) {
    val state = c.state
    val ratio by animateFloatAsState(if (state.total == 0) 0f else state.paid.toFloat() / state.total,
        tween(320, easing = FastOutSlowInEasing), label = "Paid")
    val clickable = if (link) Modifier.clickable(role = Role.Button, onClickLabel = "월별 내역 보기") {
        c.open(Page.MONEY)
    } else Modifier
    Column(Modifier.fillMaxWidth().then(clickable)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (link) "이번 달 정기지출" else "12월 정기지출", color = muted,
                style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            if (link) Symbol("next", 18, muted)
        }
        Gap(3)
        HeroAmount(state.total)
        Gap(17)
        Row(Modifier.fillMaxWidth().height(10.dp)) {
            if (ratio > 0f) Box(Modifier.weight(ratio).fillMaxHeight().background(teal, CircleShape))
            if (ratio in 0.001f..0.999f) Gap(4)
            if (ratio < 1f) Box(Modifier.weight(1f - ratio).fillMaxHeight()
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape))
        }
        Gap(10)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Note("결제  ${won(state.paid)}", Modifier.padding(end = 12.dp), color = teal)
            Note("예정  ${won(state.planned)}")
        }
        Gap(20)
        Breakdown("구독료", state.subscriptions)
        Gap(10)
        Breakdown("고정비", state.bills)
    }
}

@Composable
private fun Breakdown(label: String, amount: Int) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = ink, modifier = Modifier.padding(end = 12.dp))
        Text(won(amount), style = MaterialTheme.typography.titleMedium, color = ink)
    }
}

@Composable
internal fun Monthly(c: Concept) {
    Gap(20)
    SpendSummary(c, link = false)
    Gap(20)
    Note("추적 중인 구독과 고정비만 합산했어요. 확인 전인 후보와 수기 해지 기록은 빠져 있어요.")
    Gap(24)
    Rule()
    Gap(24)
    Section("결제 예정")
    c.state.upcoming.forEach { ExpenseRow(c, it) }
    Gap(20)
    Section("결제한 내역")
    c.state.expenses.filter { it.day <= c.state.day }.sortedByDescending { it.day }
        .forEach { ExpenseRow(c, it) }
    Gap(24)
}

@Composable
private fun CandidateRow(c: Concept) {
    val item = c.state.candidate ?: return
    CompositionLocalProvider(LocalMarkKey provides "tracking-${item.id}") {
        LineItem(item.name, "매월 ${won(item.amount)} 추정", "살펴보기", item.id, accent = true) {
            c.open(Page.CANDIDATE, item.id)
        }
    }
}

@Composable
internal fun Candidate(c: Concept) {
    // Retain the departing identity during the animation into the tracked list.
    val item = remember { c.state.candidate } ?: return
    val before = remember { c.state.total }
    Gap(22)
    CompositionLocalProvider(LocalMarkKey provides "tracking-${item.id}") {
        Mark(item.id, 52)
        Gap(16)
        Title(item.name, Modifier.joinName())
    }
    Gap(6)
    Section("매월 ${won(item.amount)}으로 보여요")
    Gap(12)
    Note("같은 곳에서 같은 금액을 3개월 연속 결제한 예시예요. 내 구독에 추가할지 선택하세요.")
    Gap(28)
    Rule()
    Gap(24)
    Section("이렇게 판단했어요")
    Gap(14)
    for (month in 12 downTo 10) {
        Breakdown("${month}월 ${item.day}일", item.amount)
        Gap(12)
    }
    Gap(16)
    Note("추적하면 이번 달 정기지출이 ${won(before)}에서 ${won(before + item.amount)}으로 바뀌어요.")
    Gap(22)
    FixedAction {
        Primary("추적하기") {
            c.vm.track()
            c.showTracked(item.id)
            c.feedback("내 구독에 추가했어요", c.vm::undoCandidate)
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TextAction("아니에요") {
                c.vm.ignore()
                c.back()
                c.feedback("후보에서 제외했어요", c.vm::undoCandidate)
            }
        }
    }
}

private enum class Filter(val label: String) {
    USING("이용 중"), REVIEWING("해지 진행"), COMPLETE("확인 완료")
}

@Composable
internal fun Subscriptions(c: Concept) {
    val state = c.state
    val active = state.tracked.sortedByDescending { it.id == c.route.id }
    val reviewing = state.records.filter { it.outcome == Outcome.WAITING || it.outcome == Outcome.CHARGED }
    val complete = state.records - reviewing.toSet()
    var filter by rememberSaveable { mutableStateOf(
        if (active.isEmpty() && reviewing.isNotEmpty()) Filter.REVIEWING else Filter.USING
    ) }
    Gap(20)
    Title("내 구독")
    Gap(18)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Filter.entries.forEach {
            val selected = filter == it
            Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                .selectable(selected, role = Role.Tab) { filter = it }
                .padding(horizontal = 13.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(it.label, style = MaterialTheme.typography.titleSmall, color = if (selected) teal else muted)
            }
        }
    }
    Gap(12)
    AnimatedContent(filter, transitionSpec = {
        fadeIn(tween(160)) togetherWith fadeOut(tween(100))
    }, label = "Subscriptions") { selected ->
        Column(Modifier.fillMaxWidth()) {
            val rows = when (selected) {
                Filter.USING -> emptyList()
                Filter.REVIEWING -> reviewing
                Filter.COMPLETE -> complete
            }
            if (selected == Filter.USING) {
                if (active.isEmpty()) Note("아직 추적 중인 구독이 없어요.", Modifier.padding(vertical = 16.dp))
                active.forEach { item ->
                    CompositionLocalProvider(LocalMarkKey provides "tracking-${item.id}") {
                        ExpenseRow(c, item)
                    }
                }
                if (active.isNotEmpty()) {
                    Gap(14)
                    Rule()
                    Gap(16)
                    Note("이번 달 구독료")
                    Gap(4)
                    val added = active.find { it.id == c.route.id }?.amount ?: 0
                    HeroAmount(state.subscriptions, initial = state.subscriptions - added)
                }
                if (state.candidate != null) {
                    Gap(28)
                    Section("새로 발견한 정기결제")
                    CandidateRow(c)
                }
            } else {
                if (rows.isEmpty()) Note(if (selected == Filter.COMPLETE) "아직 확인을 마친 기록이 없어요."
                    else "지금 확인할 해지 기록이 없어요.", Modifier.padding(vertical = 12.dp))
                rows.forReview(state.today).forEach { ReviewRow(c, it) }
            }
        }
    }
    Gap(28)
    FixedAction { Primary("해지 방법 찾기") { c.open(Page.SERVICES) } }
}

@Composable
internal fun SubscriptionDetail(c: Concept) {
    val item = c.state.tracked.find { it.id == c.route.id }
    Gap(20)
    if (item == null) {
        Title("추적에서 제외된 구독이에요")
        TextAction("돌아가기", onClick = c::back)
        return
    }
    CompositionLocalProvider(LocalMarkKey provides "tracking-${item.id}") {
        Mark(item.id, 52)
        Gap(14)
        Title(item.name, Modifier.joinName())
    }
    Gap(8)
    HeroAmount(item.amount)
    Gap(8)
    Note("매월 ${item.day}일 · ${if (item.day <= c.state.day) "이번 달 결제 완료" else "이번 달 결제 예정"}")
    Gap(26)
    Rule()
    Gap(22)
    Section("최근 결제 내역")
    Gap(14)
    val month = if (item.day <= c.state.day) 12 else 11
    for (m in month downTo month - 2) {
        Breakdown("${m}월 ${item.day}일", item.amount)
        Gap(14)
    }
    Gap(16)
    Note("해지 기록을 남겨도 실제 구독과 예시 결제액은 바뀌지 않아요.")
    FixedAction { Primary("해지 방법 찾기") { c.open(Page.SERVICES, item.id) } }
}

@Composable
internal fun ActivityFeed(c: Concept) {
    val records = c.state.records.filter { it.remind && it.stage(c.state.today) == Stage.DUE }
    Gap(22)
    Title("결제 알림")
    Gap(14)
    if (!c.state.reminders) {
        Note("결제 알림이 꺼져 있어요. 기타에서 결제 알림을 켤 수 있어요.")
    } else if (records.isEmpty()) {
        Note("오늘 확인할 알림이 없어요.")
    } else {
        records.forEach { ReviewRow(c, it) }
    }
    Gap(22)
    Rule()
    Gap(20)
    Note("체험용 알림 목록이에요. 실제 알림을 보내거나 다른 앱의 알림을 읽지 않아요.")
}
