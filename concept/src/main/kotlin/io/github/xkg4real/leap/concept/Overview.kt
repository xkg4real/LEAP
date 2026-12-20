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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.followup.*

private val ConceptUiState.upcoming get() = expenses.filter { it.day > dayOfMonth }.sortedBy { it.day }
private val ConceptUiState.tracked get() = expenses.filterNot { it.fixed }.sortedBy { it.day }
private fun Concept.openExpense(item: Expense) = open(if (item.fixed) Page.BILL else Page.SUB, item.id)

@Composable
internal fun Home(c: Concept) {
    val state = c.state
    val due = state.records.filter { it.stage(state.today) == Stage.DUE }.sortedByDescending { it.dueDay }
    val charged = state.records.filter { it.outcome == Outcome.CHARGED }
    val next = state.upcoming.firstOrNull()
    val upcomingReview = state.records.filter { it.stage(state.today) == Stage.UPCOMING }.minByOrNull { it.dueDay }
    Gap(6)
    Panel {
        when {
            due.isNotEmpty() -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(buildAnnotatedString {
                        append("오늘 확인할 구독이\n")
                        withStyle(SpanStyle(color = blue)) { append("${due.size}개") }
                        append(" 있어요")
                    }, color = ink, style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f).semantics { heading() })
                    if (roomy) CalendarMark(state.dayOfMonth)
                }
                Gap(12)
                due.forEach { ReviewRow(c, it) }
            }
            charged.isNotEmpty() -> {
                Title("해지 신청 후 확인한 결제가\n${charged.size}건 있어요")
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
                Gap(8)
            }
        }
    }
    if (state.expenses.isNotEmpty()) {
        Gap(12)
        SpendSummary(c, link = true)
    }
    if (state.candidate != null) CandidatePanel(c)
    if (due.isNotEmpty() && charged.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("추가 결제 확인")
            charged.forEach { ReviewRow(c, it) }
        }
    }
    val later = if (due.isEmpty() && charged.isEmpty()) state.upcoming.drop(1) else state.upcoming
    if (later.isNotEmpty()) {
        Gap(12)
        Schedule(c, "앞으로 나갈 돈", later)
    }
    if (upcomingReview != null && state.expenses.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("다음 명세서 확인")
            ReviewRow(c, upcomingReview)
        }
    }
    if (state.expenses.isNotEmpty() || state.records.isNotEmpty()) {
        Gap(16)
        Secondary("해지 방법 찾기") { c.open(Page.SERVICES) }
    }
    Gap(12)
    Panel(top = 4, bottom = 4) {
        LineItem("AI에게 묻기", "이번 달 정기지출 얼마야?", icon = "chat") { c.open(Page.ASSISTANT) }
    }
    Gap(18)
}

@Composable
private fun ReviewRow(c: Concept, record: FollowUp) {
    val state = c.state
    val whenDue = when (record.dueDay) {
        state.today -> "오늘"
        state.today - 1 -> "어제"
        else -> date(record.dueDay)
    }
    val stage = record.stage(state.today)
    val caption = when (stage) {
        Stage.DUE -> "확인"
        Stage.CHARGED -> "문의 초안"
        Stage.UPCOMING -> "확인 예정"
        Stage.NO_CHARGE -> "청구 없음"
        Stage.RESOLVED -> "문의 해결"
    }
    val channel = if (record.channel == BillingChannel.WEB) "직접 결제" else record.channel.label
    CompositionLocalProvider(LocalMarkKey provides "review-${record.id}") {
        LineItem(record.service.name, "$whenDue · $channel", caption, record.serviceId, accent = true, valueColor = stage.tone()) {
            c.open(Page.REVIEW, record.id)
        }
    }
}

@Composable
private fun ExpenseRow(c: Concept, item: Expense, dayMarker: (@Composable () -> Unit)? = null) {
    val showDay = dayMarker == null
    val paid = item.day <= c.state.dayOfMonth
    val caption = buildList {
        if (showDay) add("12월 ${item.day}일")
        add(item.autoDebit?.let { "${it.label} 자동이체" } ?: when {
            !showDay -> if (item.fixed) "고정비" else "구독료"
            paid -> "결제"
            else -> "예정"
        })
    }.joinToString(" · ")
    LineItem(item.name, caption, won(item.amount), item.autoDebit?.id ?: item.id, leading = dayMarker) { c.openExpense(item) }
}

@Composable
private fun Schedule(c: Concept, title: String, items: List<Expense>) {
    Panel {
        Section(title)
        Gap(8)
        val rail = line
        items.forEachIndexed { index, item ->
            if (!roomy) ExpenseRow(c, item)
            else ExpenseRow(c, item) {
                val upcoming = item.day > c.state.dayOfMonth
                Box(Modifier.width(38.dp).fillMaxHeight().drawBehind {
                    val x = size.width / 2
                    val start = if (index == 0) center.y else 0f
                    val end = if (index == items.lastIndex) center.y else size.height
                    drawLine(rail, Offset(x, start), Offset(x, end), 2.dp.toPx())
                }, contentAlignment = Alignment.Center) {
                    Text("${item.day}일", color = if (upcoming) blue else muted,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().background(if (upcoming) sky else wash,
                            RoundedCornerShape(12.dp)).padding(vertical = 7.dp))
                }
                Gap(8)
            }
        }
    }
}

@Composable
private fun SpendSummary(c: Concept, link: Boolean) {
    val state = c.state
    Panel(bottom = 20, onClick = if (link) ({ c.open(Page.MONEY) }) else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (link) "이번 달 정기지출" else "12월 정기지출", color = ink,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (link) Symbol("next", 19, muted)
        }
        Gap(4)
        HeroAmount(state.total)
        Gap(16)
        val paid = chartBlue
        val planned = chartMint
        SplitBar(listOf(state.paid to paid, state.planned to planned))
        Gap(12)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Legend(paid, "결제", state.paid)
            Legend(planned, "예정", state.planned)
        }
    }
}

@Composable
private fun SplitBar(parts: List<Pair<Int, Color>>) {
    Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(wash),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        parts.forEach { (amount, color) ->
            val share by animateFloatAsState(amount.toFloat(), tween(320), label = "Share")
            if (share > 0f) Spacer(Modifier.weight(share).fillMaxHeight().background(color, RoundedCornerShape(3.dp)))
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, amount: Int) {
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(9.dp).background(color, CircleShape))
        Gap(6)
        Note(label)
        Gap(6)
        Text(won(amount), color = ink, style = MaterialTheme.typography.titleSmall)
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
private fun CategoryShare(state: ConceptUiState) {
    val subs = chartBlue
    val fixed = chartOrange
    val ratio by animateFloatAsState(state.subscriptions.toFloat() / state.total.coerceAtLeast(1),
        tween(320), label = "Subscription share")
    if (!roomy) {
        SplitBar(listOf(state.subscriptions to subs, state.bills to fixed))
        Gap(12)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (roomy) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                    val ring = Stroke(width = 13.dp.toPx())
                    val gap = if (ratio > 0f && ratio < 1f) 4f else 0f
                    val end = 360f * ratio
                    if (state.bills > 0) drawArc(fixed, end - 90f, 360f - end - gap, false, style = ring)
                    if (state.subscriptions > 0) drawArc(subs, -90f, end - gap, false, style = ring)
                }
                Text("${state.expenses.size}건", style = MaterialTheme.typography.titleMedium, color = ink)
            }
            Gap(20)
        }
        Column(Modifier.weight(1f)) {
            CategoryValue("구독료", subs, state.subscriptions)
            CategoryValue("고정비", fixed, state.bills)
        }
    }
}

@Composable
private fun CategoryValue(label: String, color: Color, amount: Int) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(11.dp).background(color, RoundedCornerShape(4.dp)))
        Gap(8)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = ink, modifier = Modifier.weight(1f))
        Text(won(amount), style = MaterialTheme.typography.titleMedium, color = ink)
    }
}

@Composable
internal fun Monthly(c: Concept) {
    val state = c.state
    Gap(6)
    SpendSummary(c, link = false)
    Gap(12)
    Panel(bottom = 20) {
        Section("지출 구성")
        Gap(18)
        CategoryShare(state)
        Gap(10)
        Note("추적 중인 구독과 고정비만 합산했어요. 확인 전인 후보와 수기 해지 기록은 빠져 있어요.")
    }
    if (state.upcoming.isNotEmpty()) {
        Gap(12)
        Schedule(c, "결제 예정", state.upcoming)
    }
    val paid = state.expenses.filter { it.day <= state.dayOfMonth }.sortedByDescending { it.day }
    if (paid.isNotEmpty()) {
        Gap(12)
        Schedule(c, "결제한 내역", paid)
    }
    Gap(24)
}

@Composable
private fun CandidatePanel(c: Concept) {
    Gap(12)
    Panel {
        Section("새로 발견한 정기결제")
        Gap(6)
        CandidateRow(c)
    }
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
    Gap(12)
    Column(Modifier.fillMaxWidth().background(sky, RoundedCornerShape(20.dp)).padding(18.dp)) {
        Note("추적하면 이번 달 정기지출은", color = ink)
        Gap(6)
        FlowRow(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(won(before) + " → ", style = MaterialTheme.typography.titleLarge, color = ink)
            Text(won(before + item.amount), style = MaterialTheme.typography.titleLarge, color = blue)
        }
    }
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
    // Animate the addition once. Restoring a filter or returning from a detail is not another debit.
    var added by rememberSaveable { mutableIntStateOf(active.find { it.id == c.route.id }?.amount ?: 0) }
    LaunchedEffect(Unit) { added = 0 }
    var filter by rememberSaveable { mutableStateOf(
        when {
            c.route.id == "records" -> if (reviewing.isEmpty() && complete.isNotEmpty()) Filter.COMPLETE else Filter.REVIEWING
            active.isEmpty() && reviewing.isNotEmpty() -> Filter.REVIEWING
            else -> Filter.USING
        }
    ) }
    Gap(6)
    Title("내 구독", Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
    Gap(6)
    val shape = RoundedCornerShape(26.dp)
    val track = if (LocalGlass.current) Modifier.glassSurface(shape) else Modifier.background(line, shape)
    FlowRow(Modifier.fillMaxWidth().selectableGroup().then(track).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Filter.entries.forEach {
            val selected = filter == it
            val fill by animateColorAsState(if (selected) paper else Color.Transparent, tween(160), label = "Filter")
            val selection = if (LocalGlass.current && selected) Modifier.glassSelection(CircleShape)
                else Modifier.background(fill)
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape).then(selection)
                .selectable(selected, role = Role.Tab) { filter = it }
                .padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                Text(it.label, style = MaterialTheme.typography.titleSmall, color = if (selected) blue else muted)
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
                Panel(bottom = 16) {
                    if (active.isEmpty()) Note("아직 추적 중인 구독이 없어요.")
                    else {
                        Note("이번 달 구독료")
                        Gap(4)
                        HeroAmount(state.subscriptions, initial = state.subscriptions - added)
                        Gap(14)
                        Rule()
                        Gap(8)
                        active.forEach { item ->
                            CompositionLocalProvider(LocalMarkKey provides "tracking-${item.id}") {
                                ExpenseRow(c, item)
                            }
                        }
                    }
                }
                if (state.candidate != null) CandidatePanel(c)
            } else {
                Panel(top = 14, bottom = 14) {
                    if (rows.isEmpty()) Note(if (selected == Filter.COMPLETE) "아직 확인을 마친 기록이 없어요."
                        else "지금 확인할 해지 기록이 없어요.", Modifier.padding(vertical = 12.dp))
                    rows.forReview(state.today).forEach { ReviewRow(c, it) }
                }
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
    Note("매월 ${item.day}일 · ${if (item.day <= c.state.dayOfMonth) "이번 달 결제 완료" else "이번 달 결제 예정"}")
    Gap(26)
    Rule()
    Gap(22)
    Section("최근 결제 내역")
    Gap(14)
    val month = if (item.day <= c.state.dayOfMonth) 12 else 11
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
