package io.github.xkg4real.leap.concept

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.assistant.ui.PressIcon
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.assistant.ui.PressRipple
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

internal const val WEEKDAYS = "일월화수목금토"

/** 오늘 화면 맨 위의 카드. 합계, 달 이동, 달력, 고른 날의 일정 순서다. */
@Composable
internal fun CalendarPanel(c: Concept) {
    val state = c.state
    val today = LocalDate.ofEpochDay(state.today)
    // 고른 날을 그날의 오늘과 함께 저장한다. 자정이 지나거나 다음 날 다시 열면 새 오늘로 돌아온다.
    var saved by rememberSaveable { mutableStateOf(state.today to state.today) }
    val picked = LocalDate.ofEpochDay(if (saved.first == state.today) saved.second else state.today)
    fun pick(date: LocalDate) { saved = state.today to date.toEpochDay() }
    val month = YearMonth.from(picked)
    fun calendar(month: YearMonth) = MonthCalendar(state, month, today, state.demo)
    val shown = remember(state.expenses, state.bankPlans, state.holdings, state.today, state.demo, month) { calendar(month) }
    val registered = state.activeExpenses.isNotEmpty()
    Panel(top = if (registered) 12 else 8, bottom = 18) {
        if (registered) MonthTotal(c, shown)
        val ahead = state.currentMonth.monthsUntil(month)
        MonthBar(shown, away = picked != today, onToday = { pick(today) },
            onBack = { pick(calendar(month.minusMonths(1)).opening.date) }.takeIf { ahead > 0 },
            onNext = { pick(calendar(month.plusMonths(1)).opening.date) }.takeIf { ahead < CALENDAR_MONTHS })
        AnimatedContent(shown, Modifier.toPanelEdge(), contentKey = { it.month }, transitionSpec = {
            val side = if (targetState.month > initialState.month) 1 else -1
            (slideInHorizontally(tween(220)) { side * it / 8 } + fadeIn(tween(180)) togetherWith fadeOut(tween(90)))
        }, label = "Month") { calendar ->
            Weeks(calendar, picked, ::pick)
        }
        if (shown.marks.isNotEmpty()) MarkNames(shown.marks)
        Gap(12)
        Rule()
        Gap(14)
        DayPlans(c, shown.days[picked.dayOfMonth - 1], ::pick)
        if (registered && !state.demo) {
            Gap(10)
            Note("직접 등록한 일정이에요. 실제 결제 여부는 명세서에서 확인해 주세요.")
        }
    }
}

private val panelSide: Dp @Composable get() = if (compact) 16.dp else 20.dp

/** 카드 안쪽 여백까지 넓힌다. 360dp 화면에서도 한 칸의 폭이 48dp가 되고 첫 숫자는 위의 글자와 나란하다. */
@Composable
private fun Modifier.toPanelEdge(): Modifier {
    val side = panelSide
    return layout { measurable, constraints ->
        val extra = side.roundToPx()
        val width = constraints.maxWidth + extra * 2
        val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, content.height) { content.place(-extra, 0) }
    }
}

/** 이번 달 합계를 누르면 정기지출 화면이 열린다. 그 화면은 이번 달만 보여 주므로 다른 달의 합계는 누를 수 없다. */
@Composable
private fun MonthTotal(c: Concept, shown: MonthCalendar) {
    val current = shown.month == c.state.currentMonth
    val link = if (current) Modifier.clickable(null, PressPlate(), role = Role.Button) { c.open(Page.MONEY) } else Modifier
    Column(Modifier.fillMaxWidth().then(link).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (current) "이번 달 정기지출" else "${shown.month.monthValue}월 정기지출", color = ink,
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (current) Symbol("next", 17, muted)
        }
        Gap(2)
        HeroAmount(shown.total)
        ForeignTotal(shown.foreign)
        Gap(4)
        val (before, after) = if (c.state.demo) "결제" to "예정" else "지난 일정" to "오늘부터"
        // 큰 글자에서는 말이 중간에서 끊기지 않도록 줄을 나눈다.
        Note(when {
            shown.payments == 0 -> "예정된 결제가 없어요"
            current -> "$before ${won(shown.passed)}${if (compact) "\n" else " · "}$after ${won(shown.left)}"
            else -> "결제 ${shown.payments}건 예정"
        })
    }
}

@Composable
private fun MonthBar(shown: MonthCalendar, away: Boolean, onToday: () -> Unit, onBack: (() -> Unit)?, onNext: (() -> Unit)?) {
    val month = shown.month
    val name = "${month.monthValue}월"
    // 오른쪽 화살표를 토요일 줄에 맞춘다.
    Row(Modifier.toPanelEdge().padding(start = panelSide), verticalAlignment = Alignment.CenterVertically) {
        Text(if (month.year == shown.today.year) name else "${month.year}년 $name", color = ink, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading(); liveRegion = LiveRegionMode.Polite })
        if (away) TextAction("오늘", accessibilityLabel = "오늘로 돌아가기", onClick = onToday)
        Arrow("이전 달 보기", back = true, onBack)
        Arrow("다음 달 보기", back = false, onNext)
    }
}

@Composable
private fun Arrow(label: String, back: Boolean, onClick: (() -> Unit)?) {
    PressIcon(onClick = onClick ?: {}, enabled = onClick != null, modifier = Modifier.semantics { contentDescription = label }) {
        Box(Modifier.rotate(if (back) 180f else 0f)) { Symbol("next", 22, if (onClick != null) ink else muted.copy(alpha = .4f)) }
    }
}

@Composable
private fun Weeks(shown: MonthCalendar, picked: LocalDate, pick: (LocalDate) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Row(Modifier.fillMaxWidth()) {
            WEEKDAYS.forEach { day ->
                Text("$day", Modifier.weight(1f).semantics { contentDescription = "${day}요일" }, color = muted,
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
            }
        }
        Gap(4)
        shown.weeks.forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { day ->
                    if (day == null) Spacer(Modifier.weight(1f))
                    else DayCell(day, day.date == picked, Modifier.weight(1f)) { pick(day.date) }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: CalendarDay, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val density = LocalDensity.current
    // 글자를 키워도 원과 점의 자리가 함께 커진다.
    val circle = with(density) { maxOf(32.dp, 16.sp.toDp() * 1.45f) }
    val dots = with(density) { 14.sp.toDp() }
    val shape = RoundedCornerShape(14.dp)
    val fill = ink
    Column(modifier.clip(shape).selectable(selected, null, PressRipple(Pressed.ICON), role = Role.Button, onClick = onClick).semantics { contentDescription = day.spoken }
        .heightIn(min = 54.dp).padding(horizontal = if (compact) 1.dp else 2.dp, vertical = 1.dp).then(if (selected) Modifier.border(1.5.dp, blue, shape) else Modifier).padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(circle).drawBehind { if (day.isToday) drawCircle(fill) }, contentAlignment = Alignment.Center) {
            Text("${day.date.dayOfMonth}", Modifier.clearAndSetSemantics {}, maxLines = 1, softWrap = false,
                color = if (day.isToday) paper else if (day.past) muted else ink,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight(if (day.isToday) 700 else 500)))
        }
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 2.dp).heightIn(min = dots), horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.Center, itemVerticalAlignment = Alignment.CenterVertically) {
            day.marks.forEach { Dot(it, faded = day.past) }
            if (day.more > 0) Text("+${day.more}", Modifier.clearAndSetSemantics {}, color = muted, maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp))
        }
    }
}

/** 색을 구별하기 어려워도 알아보도록 모양도 다르게 그린다. 결제는 채운 원, 들어올 돈은 빈 원, 저축·이체·만기는 네모다. */
@Composable
private fun Dot(mark: DayMark, faded: Boolean = false) {
    val tone = when (mark) {
        DayMark.PAYMENT -> blue
        DayMark.INCOME -> mint
        DayMark.SAVING -> amber
    }.copy(alpha = if (faded) .7f else 1f)
    Box(Modifier.size(5.5.dp).then(when (mark) {
        DayMark.PAYMENT -> Modifier.background(tone, CircleShape)
        DayMark.INCOME -> Modifier.border(1.5.dp, tone, CircleShape)
        DayMark.SAVING -> Modifier.background(tone, RoundedCornerShape(1.dp))
    }))
}

@Composable
private fun MarkNames(marks: List<DayMark>) {
    FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        marks.forEach { mark ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(mark)
                Gap(5)
                Text(mark.label, color = muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun DayPlans(c: Concept, day: CalendarDay, pick: (LocalDate) -> Unit) {
    val state = c.state
    val today = LocalDate.ofEpochDay(state.today)
    val spoken = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    if (state.demo) Section(day.title, spoken)
    else Section(day.title, "추가", accessibilityLabel = "정기지출 추가", modifier = spoken) {
        c.open(Page.EXPENSE) {
            // 달력에서 다른 날을 골라 두었으면 그날을 결제일로 본다. 답한 줄에 보이므로 바로 고칠 수 있다.
            if (!day.isToday) expense = ExpenseDraft("", null, null, state.today).apply {
                this.day.value = "${day.date.dayOfMonth}"
                steps.answered("day")
            }
        }
    }
    if (day.payments.size > 1) Note("합계 ${day.payments.sums().text()}")
    if (day.count > 0) Gap(4)
    day.payments.forEach { item ->
        val kind = item.autoDebit?.takeIf { state.demo }?.let { "${it.label} 자동이체" } ?: if (item.fixed) "고정비" else "구독료"
        ExpenseRow(c, item, "$kind · " + if (day.date > today) "예정" else item.status(today, state.demo))
    }
    day.income.forEach { PlanRow(c, it, day, today) }
    day.transfers.forEach { PlanRow(c, it, day, today) }
    day.maturing.forEach { item ->
        LineItem(item.name, "${item.kind.label} 만기", bankWon(item.amount), item.kind.icon) { c.open(Page.ASSET_FORM, item.id) }
    }
    if (day.isToday && day.payments.isEmpty()) state.nextPayment(today)?.let { next ->
        Gap(4)
        NextLine(state, next, pick)
    }
}

@Composable
private fun PlanRow(c: Concept, plan: BankPlan, day: CalendarDay, today: LocalDate) {
    // 확인 여부는 이번 달 거래만 기록한다.
    val status = if (YearMonth.from(day.date) == c.state.currentMonth) plan.status(today) else "예정"
    LineItem(plan.label, listOf(plan.kind.title, status).filter { it != plan.label }.joinToString(" · "),
        (if (plan in day.income) "+" else "") + bankWon(plan.amount), plan.kind.icon) { c.open(Page.BANK_FORM, "plan:${plan.id}") }
}

/** 오늘 나갈 돈이 없을 때 적는 다음 결제. 누르면 달력이 그날로 간다. */
@Composable
private fun NextLine(state: ConceptUiState, next: NextPayment, pick: (LocalDate) -> Unit) {
    val single = next.items.singleOrNull()?.title ?: "${next.items.size}건"
    val reachable = state.currentMonth.monthsUntil(YearMonth.from(next.date)) <= CALENDAR_MONTHS
    val link = if (reachable) Modifier.clickable(null, PressPlate(), onClickLabel = "달력에서 보기", role = Role.Button) { pick(next.date) } else Modifier
    Row(Modifier.fillMaxWidth().then(link).heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(buildAnnotatedString {
            withStyle(SpanStyle(color = muted, fontWeight = FontWeight(500))) { append("다음 결제  ") }
            append("${date(next.date.toEpochDay(), state.today)} $single ${next.items.sums().text()}")
        }, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.titleSmall)
        if (reachable) Symbol("next", 17, muted)
    }
}
