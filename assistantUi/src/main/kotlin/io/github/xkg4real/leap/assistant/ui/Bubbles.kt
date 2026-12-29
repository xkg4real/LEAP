package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import io.github.xkg4real.leap.assistant.CHARGE_EXAMPLE
import io.github.xkg4real.leap.assistant.SHOWN_ASKS
import io.github.xkg4real.leap.assistant.Welcome

/** 말풍선과 그 아래에 붙는 카드의 가장 넓은 폭. */
internal val bubbleWidth: Dp @Composable get() =
    with(LocalDensity.current) { minOf(LocalWindowInfo.current.containerSize.width.toDp() * .84f, 520.dp) }

/** 큰 글자에서도 금액과 낱말이 두 줄로 갈라지지 않게 한다. */
private val words = LineBreak.Paragraph.copy(wordBreak = LineBreak.WordBreak.Phrase)
private val speech @Composable get() = MaterialTheme.typography.bodyLarge.copy(lineBreak = words)

private val sentShape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp)
private val answerShape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp)

/** 보낸 말. 길게 누르거나 화면 읽기 동작으로 고친다. */
@Composable
internal fun Sent(text: String, modifier: Modifier = Modifier, edit: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val latest by rememberUpdatedState(edit)
    val press = if (edit == null) Modifier else Modifier.pointerInput(Unit) {
        detectTapGestures(onLongPress = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            latest?.invoke()
        })
    }
    Text(text, modifier.widthIn(max = bubbleWidth).then(press).semantics {
        stateDescription = "보낸 말"
        if (edit != null) customActions = listOf(CustomAccessibilityAction("질문 수정하기") { edit(); true })
    }.background(colors.primary, sentShape).padding(horizontal = 16.dp, vertical = 11.dp),
        style = speech, color = colors.onPrimary)
}

/** 마지막에 보낸 말 아래의 단추. 낮게 두어 답과 멀어지지 않게 하고, 누를 자리는 위아래 빈칸까지 48dp로 잡힌다. */
@Composable
internal fun EditLast(enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = "질문 수정하기" }.sizeIn(minWidth = 48.dp, minHeight = 32.dp)
        .padding(horizontal = 10.dp, vertical = 5.dp), contentAlignment = Alignment.TopEnd) {
        Text("수정", style = MaterialTheme.typography.labelMedium, color = if (enabled) color else color.copy(alpha = .5f))
    }
}

/** 답. 첫 문장을 굵게, 나머지를 본문으로 적는다. */
@Composable
internal fun Bubble(title: String, modifier: Modifier = Modifier, detail: String = "") {
    val colors = MaterialTheme.colorScheme
    Column(modifier.widthIn(max = bubbleWidth).semantics(mergeDescendants = true) {}
        .background(colors.surface, answerShape).border(1.dp, colors.outlineVariant, answerShape)
        .padding(horizontal = 16.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = speech, fontWeight = FontWeight.Bold, color = colors.onSurface)
        if (detail.isNotEmpty()) Text(detail, style = speech, color = colors.onSurface)
    }
}

/**
 * 답이 놓이는 말풍선. 준비하는 동안에는 점 세 개가 차례로 짙어지고, 답이 나오면 그 자리에서 답의 크기로 늘어난다.
 * [title]이 없으면 준비하는 중이다. [note]는 오래 걸릴 수 있을 때 무엇을 기다리는지다.
 */
@Composable
internal fun Speech(place: Place, title: String?, detail: String, modifier: Modifier = Modifier, note: String?, live: Boolean) {
    val colors = MaterialTheme.colorScheme
    val waiting = title == null
    val ready = place.answer
    val dot = with(LocalDensity.current) { 24.sp.toDp() }
    val turn by turning(waiting)
    Box(modifier.widthIn(max = bubbleWidth).graphicsLayer {
        val shown = place.sent.dots(behind = place.asked)
        transformOrigin = TransformOrigin(0f, 1f)
        alpha = shown
        scaleX = lerp(.5f, 1f, shown)
        scaleY = scaleX
    }.onSizeChanged { place.size = it }.semantics(mergeDescendants = true) {
        if (waiting) contentDescription = "답을 준비하고 있어요"
        if (waiting || live) liveRegion = LiveRegionMode.Polite
    }.drawWithContent {
        val grown = ready.part(0, ANSWER)
        val start = if (place.before == IntSize.Zero) Size(70.dp.toPx(), dot.toPx() + 22.dp.toPx()) else place.before.toSize()
        val now = if (grown == 1f) size else lerp(start, size, grown)
        bubble(now, colors.surface, colors.outlineVariant)
        val dots = if (waiting) 1f else if (place.before == IntSize.Zero) 0f else 1 - ready.part(0, 60, LinearEasing)
        if (dots > 0f) translate(16.dp.toPx(), 11.dp.toPx()) { dots(Size(38.dp.toPx(), dot.toPx()), turn, colors.onSurfaceVariant, dots) }
        if (grown == 1f) drawContent() else clipRect(0f, 0f, now.width, now.height) { this@drawWithContent.drawContent() }
    }.padding(horizontal = 16.dp, vertical = 11.dp)) {
        // 말풍선 높이가 한 줄짜리 답과 같아야 답이 나올 때 흔들리지 않는다.
        if (waiting) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(38.dp, dot))
            if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        } else Column(Modifier.revealing(ready), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = speech, fontWeight = FontWeight.Bold, color = colors.onSurface)
            if (detail.isNotEmpty()) Text(detail, style = speech, color = colors.onSurface)
        }
    }
}

/** 점 셋 가운데 어디까지 짙어졌는지. 답이 나오면 그 자리에서 멈춘다. */
@Composable
private fun turning(waiting: Boolean): State<Float> {
    val turn = remember { mutableFloatStateOf(0f) }
    val still = LocalContext.current.still
    LaunchedEffect(waiting) {
        if (!waiting || still) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) withInfiniteAnimationFrameMillis { turn.floatValue = (it - start) % 1_050 / 350f }
    }
    return turn
}

private fun DrawScope.dots(area: Size, turn: Float, color: Color, alpha: Float) {
    val radius = 4.dp.toPx()
    repeat(3) { index ->
        val away = (turn - index + 3f) % 3f
        val near = (1f - minOf(away, 3f - away)).coerceAtLeast(0f)
        drawCircle(color.copy(alpha = (.35f + .6f * near) * alpha), radius,
            Offset(radius + index * (area.width - 2 * radius) / 2, area.height / 2 - 3.dp.toPx() * near))
    }
}

/** 늘어나는 동안에도 모서리와 테두리가 찌그러지지 않게 지금 크기로 그린다. */
private fun DrawScope.bubble(size: Size, fill: Color, line: Color) {
    val pen = 1.dp.toPx()
    drawOutline(answerShape.createOutline(size, layoutDirection, this), fill)
    inset(pen / 2) { drawOutline(answerShape.createOutline(Size(size.width - pen, size.height - pen), layoutDirection, this), line, style = Stroke(pen)) }
}

/** 말풍선 위아래에 붙는 작은 설명. */
@Composable
internal fun Caption(text: String, modifier: Modifier = Modifier, failed: Boolean = false) = Text(text, modifier.widthIn(max = bubbleWidth).padding(horizontal = 6.dp),
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.run { if (failed) error else onSurfaceVariant })

/** 답 쪽에서 고를 말. 글자 길이만큼만 차지한다. 높이는 40dp이고 위아래 4dp까지 눌린다. [open]은 누르면 화면을 여는 것이다. [places]를 주면 고른 자리를 적어 두어 보낸 말풍선이 여기서 출발한다. */
@Composable
internal fun Pill(text: String, modifier: Modifier = Modifier, open: Boolean = false, plain: Boolean = open,
    label: String? = null, enabled: Boolean = true, places: Places? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var spot by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Row(modifier.onPlaced { spot = it }.alpha(if (enabled) 1f else .5f).clip(shape)
        .background(if (plain) colors.surface else colors.primaryContainer)
        .border(1.dp, if (plain) colors.outlineVariant else colors.primary.copy(alpha = .24f), shape)
        .clickable(enabled, onClickLabel = label, role = Role.Button) {
            places?.picked = spot?.takeIf { it.isAttached }?.let { Rect(it.positionInRoot(), it.size.toSize()) }
            onClick()
        }
        .heightIn(min = 40.dp).padding(start = 14.dp, end = if (open) 8.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text, if (open) Modifier.weight(1f, fill = false) else Modifier, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
            color = if (plain) colors.primary else colors.onPrimaryContainer)
        if (open) Arrow()
    }
}

/** 답 아래에 말풍선과 같은 폭으로 늘어놓는다. */
@Composable
internal fun Pills(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(Modifier.widthIn(max = bubbleWidth), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** 처음 말을 고르게 돕는다. 예시 금액을 그대로 기록하지 않게 [examples][Welcome.examples]는 입력란에만 넣는다. */
@Composable
internal fun Starters(welcome: Welcome, recent: String?, places: Places, guided: Modifier?, send: (String) -> Unit, fill: (String) -> Unit) {
    if (welcome.examples.isNotEmpty()) {
        Bubble("이렇게 말하면 확인한 뒤 기록해요")
        Pills {
            welcome.examples.forEach { example ->
                Pill(example, guided?.takeIf { example == CHARGE_EXAMPLE } ?: Modifier, plain = true, label = "$example 입력란에 넣기") { fill(example) }
            }
        }
    }
    val asks = listOfNotNull(recent) + welcome.asks.map { it.question }
    if (asks.isEmpty()) return
    var all by remember { mutableStateOf(false) }
    val shown = SHOWN_ASKS + if (recent != null) 1 else 0
    Bubble("이런 것도 물어보세요")
    Pills {
        (if (all) asks else asks.take(shown)).forEach { ask -> Pill(ask, places = places) { send(ask) } }
        if (!all && asks.size > shown) Pill("질문 ${asks.size - shown}개 더 보기", plain = true) { all = true }
    }
}
