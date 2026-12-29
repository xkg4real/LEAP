package io.github.xkg4real.leap.concept

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.assistant.ui.PressIcon
import io.github.xkg4real.leap.assistant.ui.PressRipple
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.assistant.ui.pressScale
import io.github.xkg4real.leap.assistant.ui.still
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate

/** 날짜 하나를 고르는 달력. 위의 "2027년 3월"을 누르면 해와 달을 먼저 고른다. */
@Composable
internal fun MonthGrid(selected: Long?, today: Long, tag: String, asking: Asking, onPick: (Long) -> Unit) {
    val now = YearMonth.from(LocalDate.ofEpochDay(today))
    var month by remember { mutableStateOf(selected?.let { YearMonth.from(LocalDate.ofEpochDay(it)) } ?: now) }
    var years by remember { mutableStateOf(false) }
    // 더하기 단추로 날짜를 옮기면 달력도 그 달로 간다.
    LaunchedEffect(selected) { if (selected != null) month = YearMonth.from(LocalDate.ofEpochDay(selected)) }
    Column(Modifier.toScreenEdge().testTag(tag)) {
        val step = if (years) 12L else 1L
        Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f)) {
                Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(asking.enabled, if (years) "날짜 고르기" else "해와 달 고르기", Role.Button) { years = !years }
                    .heightIn(min = 48.dp).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (years) "${month.year}년" else "${month.year}년 ${month.monthValue}월", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = ink, style = MaterialTheme.typography.titleMedium)
                    Gap(4)
                    Box(Modifier.rotate(if (years) 180f else 0f)) { Symbol("down", 18, muted) }
                }
            }
            Turn(if (years) "이전 해" else "이전 달", back = true, month.year > 1970) { month = month.minusMonths(step) }
            Turn(if (years) "다음 해" else "다음 달", back = false, month.year < 2100) { month = month.plusMonths(step) }
        }
        val still = LocalContext.current.still
        if (years) Months(month, asking) { month = it; years = false }
        else AnimatedContent(month, contentKey = { it.toString() }, transitionSpec = {
            turning(targetState.compareTo(initialState), still)
        }, label = "Month") { shown -> Box(touch) { Days(shown, selected, today, asking, onPick) } }
    }
}

@Composable
private fun Days(month: YearMonth, selected: Long?, today: Long, asking: Asking, onPick: (Long) -> Unit) {
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Row(Modifier.fillMaxWidth()) {
            for (day in WEEKDAYS) Text("$day", Modifier.weight(1f).semantics { contentDescription = "${day}요일" }, color = muted,
                textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
        }
        val first = month.atDay(1).toEpochDay()
        // 1970년 1월 1일은 목요일이다. 일요일을 첫 칸으로 센다.
        val lead = Math.floorMod(first + 4, 7L).toInt()
        val weeks = (List(lead) { null } + (1..month.lengthOfMonth())).chunked(7)
        for (week in weeks) Row(Modifier.fillMaxWidth()) {
            for (day in week) if (day == null) Spacer(Modifier.weight(1f)) else {
                val date = first + day - 1
                DayCell("$day", fullDate(date), date == selected, date == today, Modifier.weight(1f), asking.enabled) { onPick(date) }
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
        // 고치는 창은 아래에 붙어 있어 높이가 달라지면 화살표가 올라가고, 이어 누른 손가락이 날짜에 닿는다. 늘 여섯 주만큼 둔다.
        if (asking.editing) Spacer(Modifier.height(maxOf(48.dp, dayCircle) * (6 - weeks.size)))
    }
}

/** 글자를 키우면 함께 커지는 원. */
private val dayCircle @Composable get() = with(LocalDensity.current) { maxOf(40.dp, 16.sp.toDp() * 1.7f) }

@Composable
private fun Months(month: YearMonth, asking: Asking, pick: (YearMonth) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in (1..12).chunked(3)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (number in row) {
                val chosen = number == month.monthValue
                val shape = RoundedCornerShape(16.dp)
                val source = remember { MutableInteractionSource() }
                Box(Modifier.weight(1f).pressScale(source).stepSurface(shape).then(if (chosen) Modifier.border(2.dp, blue, shape) else Modifier)
                    .selectable(chosen, source, ripple(), asking.enabled, Role.Button) { pick(YearMonth.of(month.year, number)) }
                    .heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                    Text("${number}월", color = ink, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

@Composable
private fun Turn(label: String, back: Boolean, enabled: Boolean, onClick: () -> Unit) {
    PressIcon(onClick, Modifier.semantics { contentDescription = label }, enabled) {
        Box(Modifier.rotate(if (back) 180f else 0f)) { Symbol("next", 22, if (enabled) ink else muted.copy(alpha = .4f)) }
    }
}

/** 고른 날은 파란 원, 오늘은 파란 글자로 구별한다. */
@Composable
internal fun DayCell(label: String, spoken: String, selected: Boolean, today: Boolean, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val circle = dayCircle
    Box(modifier.clip(CircleShape).selectable(selected, null, PressRipple(Pressed.ICON), enabled, Role.Button, onClick)
        .semantics { contentDescription = if (today) "$spoken, 오늘" else spoken }.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        val pick = rememberPick(selected)
        val fill = blue
        val (plain, lit) = (if (today) blue else ink) to MaterialTheme.colorScheme.onPrimary
        Box(Modifier.size(circle).drawBehind { with(pick) { mark { drawCircle(fill, alpha = it) } } }, contentAlignment = Alignment.Center) {
            // 원이 짙어진 만큼만 글자색을 바꾼다. 먼저 바뀌면 흰 바탕의 흰 글자가 된다.
            BasicText(label, Modifier.clearAndSetSemantics {}, maxLines = 1, softWrap = false, color = { lerp(plain, lit, pick.shown) },
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight(if (selected || today) 700 else 500)))
        }
    }
}

/** 화면 옆 여백의 절반까지 넓힌다. 360dp 화면에서도 한 칸의 폭이 48dp가 된다. */
internal fun Modifier.toScreenEdge(): Modifier = layout { measurable, constraints ->
    val extra = 12.dp.roundToPx()
    val width = constraints.maxWidth + extra * 2
    val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, content.height) { content.place(-extra, 0) }
}
