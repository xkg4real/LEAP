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
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.*

private fun ConceptUiState.past(item: Expense) = if (demo) item.day <= dayOfMonth else item.day < dayOfMonth
private val ConceptUiState.upcoming get() = thisMonth.filterNot { past(it) }.sortedBy { it.day }
private val ConceptUiState.tracked get() = thisMonth.filterNot { it.fixed }.sortedBy { it.day }
private fun Concept.openExpense(item: Expense) = open(
    when {
        !state.demo -> Page.EXPENSE
        item.fixed -> Page.BILL
        else -> Page.SUB
    },
    item.id,
)

@Composable
private fun AddExpense(c: Concept) {
    Primary("정기지출 추가") { c.open(Page.EXPENSE) }
}

@Composable
private fun QuickServices(c: Concept) {
    subscriptionServices.filter { service -> service.routes.any { it.channel == BillingChannel.WEB && it.url != null } }.forEach { item ->
        LineItem(item.name, icon = item.id) { c.open(Page.SERVICES, item.id) }
    }
}

@Composable
private fun FirstHome(c: Concept) {
    Panel(bottom = 20) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Title("구독과 고정비를\n한곳에서 관리해요", Modifier.weight(1f))
            if (roomy) CalendarMark(c.state.dayOfMonth)
        }
        Gap(12)
        Note("목록에 없는 구독이나 같은 서비스의 다른 계정, 달러로 내는 구독도 등록할 수 있어요.")
        Gap(20)
        AddExpense(c)
    }
    DetectionHome(c)
    Gap(12)
    Panel {
        Section("구독 해지 안내")
        Gap(6)
        Note("서비스를 고르면 결제처에 맞는 해지 방법을 알려드려요.")
        Gap(12)
        QuickServices(c)
    }
    Gap(12)
    Secondary("해지 방법 찾기") { c.open(Page.SERVICES) }
    Gap(18)
}

@Composable
internal fun Home(c: Concept) {
    val state = c.state
    Gap(6)
    if (state.activeExpenses.isNotEmpty()) {
        SpendSummary(c, link = true)
        Gap(12)
    }
    TaskPreview(c)
    if (!state.demo && state.expenses.isEmpty() && state.records.isEmpty()) {
        IdeaPanel(c)
        GoalsPreview(c)
        BankHome(c)
        FirstHome(c)
        return
    }
    val linked = c.vm.signals.filter { it.reviewId != null }.associateBy { it.reviewId }
    val due = state.records.filter { it.stage(state.today) == Stage.DUE || it.id in linked }
        .sortedByDescending { it.dueDay }
    val charged = state.records.filter { it.outcome == Outcome.CHARGED }
    val next = state.upcoming.firstOrNull()
    val upcomingReview = state.records.filter { it.stage(state.today) == Stage.UPCOMING && it.id !in linked }.minByOrNull { it.dueDay }
    val urgent = due.isNotEmpty() || charged.isNotEmpty()
    if (!urgent) IdeaPanel(c)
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
                due.forEach { record ->
                    val signal = linked[record.id]
                    if (signal == null) ReviewRow(c, record)
                    else {
                        val after = if (record.outcome == Outcome.NO_CHARGE) "확인 뒤" else "해지 신청 뒤"
                        LineItem(record.service.name, "$after ${signal.payment.price} 승인 알림",
                            "대조하기", record.serviceId, accent = true) { c.open(Page.INSIGHTS, signal.id) }
                    }
                }
            }
            charged.isNotEmpty() -> {
                Title("해지 신청 후 확인한 결제가\n${charged.size}건 있어요")
                Gap(12)
                charged.forEach { ReviewRow(c, it) }
            }
            next != null -> {
                Title(when {
                    state.demo -> "다음 결제는 ${next.day}일이에요"
                    next.day == state.dayOfMonth -> "오늘 결제 예정이에요"
                    else -> "다음 결제 예정일은\n${next.day}일이에요"
                })
                Gap(8)
                ExpenseRow(c, next)
            }
            upcomingReview != null -> {
                Title("다음 결제 확인일은\n${date(upcomingReview.dueDay, c.state.today)}이에요")
                Gap(8)
                ReviewRow(c, upcomingReview)
            }
            !state.demo -> {
                if (state.thisMonth.isEmpty() && state.activeExpenses.isNotEmpty()) {
                    Title("이번 달에 나갈\n정기지출이 없어요")
                    Gap(8)
                    state.notThisMonth.take(3).forEach { OtherRow(c, it) }
                } else if (state.activeExpenses.isNotEmpty()) {
                    Title("이번 달 결제 예정일이\n모두 지났어요")
                    Gap(10)
                    Note("실제로 결제됐는지는 명세서에서 확인해 주세요.")
                } else {
                    Title("해지 기록 확인을 마쳤어요")
                    Gap(12)
                    LineItem("확인한 기록 보기", icon = "history") { c.showSubscriptions(records = true) }
                }
            }
            else -> {
                Title("어떤 구독을\n해지하고 싶나요?")
                Gap(10)
                Note("결제처별 해지 방법을 보고, 다음 결제일에 다시 청구됐는지 확인해 보세요.")
                Gap(18)
                QuickServices(c)
                Gap(12)
                Rule()
                Gap(20)
                Note("이 화면은 가상의 날짜와 금액을 사용해요. 금융 계정이나 결제 알림에 접근하지 않아요.")
                Gap(8)
            }
        }
    }
    if (urgent || state.goals.isNotEmpty() || state.bankPlans.isNotEmpty() || c.vm.bankEvents.isNotEmpty()) {
        Gap(12)
        if (urgent) IdeaPanel(c)
        GoalsPreview(c)
        BankHome(c)
    }
    DetectionHome(c, linked.values.map { it.id }.toSet())
    if (state.demo && state.candidate != null) CandidatePanel(c)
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
        Schedule(c, if (state.demo) "앞으로 나갈 돈" else "남은 결제 일정", later)
    }
    if (upcomingReview != null && (next != null || due.isNotEmpty() || charged.isNotEmpty())) {
        Gap(12)
        Panel {
            Section("다음 명세서 확인")
            ReviewRow(c, upcomingReview)
        }
    }
    if (!state.demo) {
        Gap(16)
        AddExpense(c)
    }
    if (state.expenses.isNotEmpty() || state.records.isNotEmpty()) {
        Gap(16)
        Secondary("해지 방법 찾기") { c.open(Page.SERVICES) }
    }
    if (state.demo) {
        Gap(12)
        Panel(top = 4, bottom = 4) {
            LineItem("AI에게 묻기", "이번 달 정기지출 얼마야?", icon = "chat") { c.open(Page.ASSISTANT) }
        }
    }
    Gap(18)
}

@Composable
private fun ReviewRow(c: Concept, record: FollowUp) {
    val state = c.state
    val whenDue = when (record.dueDay) {
        state.today -> "오늘"
        state.today - 1 -> "어제"
        else -> date(record.dueDay, c.state.today)
    }
    val stage = record.stage(state.today)
    val recheck = stage == Stage.NO_CHARGE && c.vm.signals.any { it.reviewId == record.id }
    val caption = when (stage) {
        Stage.DUE -> "확인"
        Stage.CHARGED -> "문의 초안"
        Stage.UPCOMING -> "확인 예정"
        Stage.NO_CHARGE -> if (recheck) "재확인" else "확인 당시 청구 없음"
        Stage.RESOLVED -> "문의 해결"
    }
    val channel = if (record.channel == BillingChannel.WEB) "직접 결제" else record.channel.label
    CompositionLocalProvider(LocalMarkKey provides "review-${record.id}") {
        LineItem(record.service.name, "$whenDue · $channel", caption, record.serviceId, accent = true,
            valueColor = if (recheck) blue else stage.tone()) {
            c.open(Page.REVIEW, record.id)
        }
    }
}

@Composable
private fun ExpenseRow(c: Concept, item: Expense, dayMarker: (@Composable () -> Unit)? = null) {
    val showDay = dayMarker == null
    val past = c.state.past(item)
    val caption = buildList {
        if (showDay) add("${c.state.month}월 ${item.day}일")
        add(item.autoDebit?.takeIf { c.state.demo }?.let { "${it.label} 자동이체" } ?: when {
            !showDay -> if (item.fixed) "고정비" else "구독료"
            past -> if (c.state.demo) "결제" else "일정 지남"
            else -> "예정"
        })
    }.joinToString(" · ")
    LineItem(item.title, caption, item.price, item.autoDebit?.id ?: item.service, leading = dayMarker) { c.openExpense(item) }
}

/** An item that is not charged this month. The caption says why and when it is. */
@Composable
internal fun OtherRow(c: Concept, item: Expense) {
    val today = c.state.today
    val next = item.nextCharge(LocalDate.ofEpochDay(today))?.toEpochDay()
    LineItem(item.title, when {
        item.included -> "다른 요금에 포함"
        next == null -> "예정된 결제 없음"
        item.inTrial(today) -> "무료 체험 중 · ${date(next, today)}부터 결제"
        else -> "${cycleName(item.every)} · 다음 결제 ${date(next, today)}"
    }, if (item.included) null else item.price, item.service) { c.openExpense(item) }
}

/** "월평균 12,300원". Shown only when a monthly total alone would mislead. */
@Composable
internal fun AverageNote(items: List<Expense>) {
    if (items.none { it.every > 1 }) return
    Gap(8)
    Note("연간·분기 결제까지 나누면 월평균 ${items.monthlyAverage().text()}이에요.")
}

@Composable
private fun OtherPanel(c: Concept, items: List<Expense>) {
    if (items.isEmpty()) return
    Gap(12)
    Panel {
        Section("이번 달에 나가지 않는 항목")
        Gap(8)
        items.sortedBy { it.nextCharge(LocalDate.ofEpochDay(c.state.today))?.toEpochDay() ?: Long.MAX_VALUE }.forEach { OtherRow(c, it) }
    }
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
                val upcoming = !c.state.past(item)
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
            Text(if (link) "이번 달 정기지출" else "${state.month}월 정기지출", color = ink,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (link) Symbol("next", 19, muted)
        }
        Gap(4)
        HeroAmount(state.total)
        ForeignTotal(state.foreign)
        Gap(16)
        val paid = chartBlue
        val planned = chartMint
        SplitBar(listOf(state.paid to paid, state.planned to planned))
        Gap(12)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Legend(paid, if (state.demo) "결제" else "지난 일정", state.paid)
            Legend(planned, if (state.demo) "예정" else "오늘부터", state.planned)
        }
        if (!state.demo) {
            Gap(12)
            Note("직접 등록한 일정이에요. 실제 결제 여부는 명세서에서 확인해 주세요.")
        }
    }
}

@Composable
private fun SplitBar(parts: List<Pair<Long, Color>>) {
    Row(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape).background(wash),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        parts.forEach { (amount, color) ->
            val share by animateFloatAsState(amount.toFloat(), tween(320), label = "Share")
            if (share > 0f) Spacer(Modifier.weight(share).fillMaxHeight().background(color, RoundedCornerShape(3.dp)))
        }
    }
}

@Composable
private fun Legend(color: Color, label: String, amount: Long) {
    FlowRow(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterVertically)) {
            Spacer(Modifier.size(9.dp).background(color, CircleShape))
            Gap(6)
            Note(label)
        }
        Text(won(amount), color = ink, style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.align(Alignment.CenterVertically))
    }
}

@Composable
private fun Breakdown(label: String, amount: Long) {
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
        if (compact && !state.demo) {
            Legend(subs, "구독료", state.subscriptions)
            Gap(8)
            Legend(fixed, "고정비", state.bills)
            return
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (roomy) {
            Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(7.dp)) {
                    val ring = Stroke(width = 13.dp.toPx())
                    val end = 360f * ratio
                    val gap = minOf(4f, end / 2, (360f - end) / 2)
                    if (state.bills > 0) drawArc(fixed, end - 90f, 360f - end - gap, false, style = ring)
                    if (state.subscriptions > 0) drawArc(subs, -90f, end - gap, false, style = ring)
                }
                Text("${state.thisMonth.size}건", style = MaterialTheme.typography.titleMedium, color = ink)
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
private fun CategoryValue(label: String, color: Color, amount: Long) {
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
    if (!state.demo && state.activeExpenses.isEmpty()) {
        Panel(bottom = 20) {
            Section(if (state.expenses.isEmpty()) "등록한 정기지출이 없어요" else "이번 달에 예정된 정기지출이 없어요")
            Gap(16)
            AddExpense(c)
        }
        return
    }
    SpendSummary(c, link = false)
    if (state.thisMonth.isNotEmpty()) {
    Gap(12)
    Panel(bottom = 20) {
        Section("지출 구성")
        Gap(18)
        CategoryShare(state)
        Gap(10)
        Note(if (state.demo) "추적 중인 구독과 고정비만 합산했어요. 확인 전인 후보와 수기 해지 기록은 빠져 있어요."
            else "구독료와 고정비를 합산했어요. 항목을 누르면 금액이나 결제일을 수정할 수 있어요." +
                if (state.foreign.isEmpty()) "" else " 외화는 이 비율에서 빠져 있어요.")
        AverageNote(state.activeExpenses)
    }
    }
    if (state.upcoming.isNotEmpty()) {
        Gap(12)
        Schedule(c, "결제 예정", state.upcoming)
    }
    val paid = state.thisMonth.filter { state.past(it) }.sortedByDescending { it.day }
    if (paid.isNotEmpty()) {
        Gap(12)
        Schedule(c, if (state.demo) "결제한 내역" else "지난 결제 일정", paid)
    }
    OtherPanel(c, state.notThisMonth)
    if (c.vm.journal.payments.isNotEmpty()) {
        Gap(12)
        Panel(top = 4, bottom = 4) {
            LineItem("지난달과 비교", "결제 알림으로 확인한 금액", icon = "calendar") { c.open(Page.COMPARE) }
        }
    }
    if (!state.demo) {
        Gap(16)
        AddExpense(c)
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
    val others = state.notThisMonth.filterNot { it.fixed }
    val reviewing = state.records.filter { record ->
        record.outcome == Outcome.WAITING || record.outcome == Outcome.CHARGED ||
            c.vm.signals.any { it.reviewId == record.id }
    }
    val complete = state.records - reviewing.toSet()
    // Animate the addition once. Restoring a filter or returning from a detail is not another debit.
    var added by rememberSaveable { mutableLongStateOf(active.find { it.id == c.route.id && it.currency == Currency.KRW }?.amount ?: 0L) }
    LaunchedEffect(Unit) { added = 0L }
    var filter by rememberSaveable { mutableStateOf(
        when {
            c.route.id == "records" -> if (reviewing.isEmpty() && complete.isNotEmpty()) Filter.COMPLETE else Filter.REVIEWING
            c.route.id == "using" -> Filter.USING
            active.isEmpty() && others.isEmpty() && reviewing.isNotEmpty() -> Filter.REVIEWING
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
                    if (active.isEmpty()) Note(if (state.demo) "아직 추적 중인 구독이 없어요."
                        else if (others.isEmpty()) "등록한 구독료가 없어요." else "이번 달에 결제되는 구독이 없어요.")
                    else {
                        Note("이번 달 구독료")
                        Gap(4)
                        HeroAmount(state.subscriptions, initial = state.subscriptions - added)
                        ForeignTotal(active.foreign())
                        AverageNote(active + others)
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
                OtherPanel(c, others)
                DetectionHome(c)
                if (state.demo && state.candidate != null) CandidatePanel(c)
            } else {
                Panel(top = 14, bottom = 14) {
                    if (rows.isEmpty()) Note(if (selected == Filter.COMPLETE) "아직 확인을 마친 기록이 없어요."
                        else "지금 확인할 해지 기록이 없어요.", Modifier.padding(vertical = 12.dp))
                    rows.forReview(state.today).forEach { ReviewRow(c, it) }
                }
            }
        }
    }
    if (!state.demo) {
        Gap(16)
        AddExpense(c)
    }
    Gap(28)
    FixedAction {
        // 등록한 기록이 없으면 등록이 먼저다. 큰 파란 버튼은 한 화면에 하나만 둔다.
        if (!state.demo && state.expenses.isEmpty() && state.records.isEmpty()) Secondary("해지 방법 찾기") { c.open(Page.SERVICES) }
        else Primary("해지 방법 찾기") { c.open(Page.SERVICES) }
    }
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
    val records = c.state.records.filter { record ->
        (record.remind && record.stage(c.state.today) == Stage.DUE) || c.vm.signals.any { it.reviewId == record.id }
    }
    Gap(22)
    Title("결제 알림")
    Gap(14)
    TaskActivity(c)
    if (!c.state.demo) {
        if (c.vm.signals.isNotEmpty()) {
            LineItem("결제 자동 감지", detectionSummary(c), icon = "shield") { c.open(Page.INSIGHTS) }
            Gap(12)
        }
        if (c.state.bankToday.isNotEmpty()) {
            Panel {
                Section("오늘의 입출금 일정")
                Gap(8)
                c.state.bankToday.forEach { plan ->
                    LineItem(plan.label, plan.kind.title, bankWon(plan.amount), icon = "bank") {
                        c.open(Page.BANK_FORM, "plan:${plan.id}")
                    }
                }
            }
            Gap(12)
        }
        val today = c.state.thisMonth.filter { it.day == c.state.dayOfMonth }
        if (today.isNotEmpty()) {
            Panel {
                Section("오늘의 정기지출")
                Gap(6)
                Note("직접 등록한 일정이에요. 실제 결제 여부는 명세서에서 확인해 주세요.")
                Gap(8)
                today.forEach { ExpenseRow(c, it) }
            }
            Gap(22)
        }
        if (c.state.renewals.isNotEmpty()) {
            Panel {
                Section("곧 결제되는 항목")
                Gap(6)
                Note("계속 쓰지 않을 구독은 결제일 전에 결제처에서 해지하세요.")
                Gap(8)
                c.state.renewals.forEach { (item, _) -> OtherRow(c, item) }
            }
            Gap(22)
        }
        if (c.state.maturing.isNotEmpty()) {
            Panel {
                Section("곧 만기되는 자산")
                Gap(6)
                Note("직접 적은 만기일이에요. 받을 금액과 자동 연장 여부는 금융사에서 확인하세요.")
                Gap(8)
                c.state.maturing.forEach { item ->
                    LineItem(item.name, "${date(item.maturity!!, c.state.today)} 만기", bankWon(item.amount), "savings") { c.open(Page.ASSET_FORM, item.id) }
                }
            }
            Gap(22)
        }
        Section("해지 후 결제 확인")
        Gap(8)
        if (records.isEmpty()) Note("지금 확인할 해지 기록이 없어요.")
        else records.forReview(c.state.today).forEach { ReviewRow(c, it) }
        Gap(22)
        Rule()
        Gap(20)
        Note(when {
            !c.state.reminders -> "결제 알림이 꺼져 있어요."
            !c.vm.notificationAllowed -> "기기에서 알림을 허용해 주세요."
            else -> "점검 일정, 입출금, 정기지출, 해지 기록에서 알림을 켜면 예정일 오전 9시 무렵에 알려드려요."
        })
        LineItem("알림 설정", icon = "bell") { c.open(Page.PREFS) }
        Gap(18)
        return
    }
    if (!c.state.reminders) {
        Note("결제 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켤 수 있어요.")
    } else if (records.isEmpty()) {
        if (c.state.tasks.none { !it.done && it.nextDue(c.state.today) <= c.state.today }) {
            Note("오늘 확인할 알림이 없어요.")
        }
    } else {
        records.forEach { ReviewRow(c, it) }
    }
    Gap(22)
    Rule()
    Gap(20)
    Note("체험용 알림 목록이에요. 실제 알림을 보내거나 다른 앱의 알림을 읽지 않아요.")
}
