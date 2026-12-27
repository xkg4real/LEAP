package io.github.xkg4real.leap.assistant.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** 점 세 개를 이만큼은 보여 준다. 기기 안의 답은 거의 바로 나온다. */
private const val TYPING_MILLIS = 500L

/** 휴대폰 설정에서 애니메이션을 껐는지. */
internal val Context.still get() = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** 화면을 그리는 시계로 잰다. 애니메이션 배율이 달라도 길어지지 않고, 시험에서는 시험의 시계를 따라간다. */
internal suspend fun typingPause() {
    val start = withFrameMillis { it }
    do { val now = withFrameMillis { it } } while (now - start < TYPING_MILLIS)
}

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
internal fun EditLast(enabled: Boolean, onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = onClick)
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

/** 답을 준비하는 동안 점 세 개가 차례로 짙어진다. [note]는 오래 걸릴 수 있을 때 무엇을 기다리는지다. */
@Composable
internal fun Typing(note: String? = null) {
    val colors = MaterialTheme.colorScheme
    val still = LocalContext.current.still
    val turn = rememberInfiniteTransition(label = "typing").animateFloat(0f, if (still) 0f else 3f,
        infiniteRepeatable(tween(1_050, easing = LinearEasing)), label = "typing")
    FlowRow(Modifier.widthIn(max = bubbleWidth).semantics(mergeDescendants = true) {
        contentDescription = "답을 준비하고 있어요"
        liveRegion = LiveRegionMode.Polite
    }.background(colors.surface, answerShape).border(1.dp, colors.outlineVariant, answerShape)
        .padding(horizontal = 16.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        // 말풍선 높이가 한 줄짜리 답과 같아야 답이 나올 때 흔들리지 않는다.
        Canvas(Modifier.size(38.dp, with(LocalDensity.current) { 24.sp.toDp() })) {
            val radius = 4.dp.toPx()
            repeat(3) { index ->
                val away = (turn.value - index + 3f) % 3f
                val near = (1f - minOf(away, 3f - away)).coerceAtLeast(0f)
                drawCircle(colors.onSurfaceVariant.copy(alpha = .35f + .6f * near), radius,
                    Offset(radius + index * (size.width - 2 * radius) / 2, center.y))
            }
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    }
}

/** 말풍선 위아래에 붙는 작은 설명. */
@Composable
internal fun Caption(text: String, failed: Boolean = false) = Text(text, Modifier.widthIn(max = bubbleWidth).padding(horizontal = 6.dp),
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.run { if (failed) error else onSurfaceVariant })

/** 답 쪽에서 고를 말. 글자 길이만큼만 차지한다. 높이는 40dp이고 위아래 4dp까지 눌린다. [open]은 누르면 화면을 여는 것이다. */
@Composable
internal fun Pill(text: String, modifier: Modifier = Modifier, open: Boolean = false, plain: Boolean = open,
    label: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    Row(modifier.alpha(if (enabled) 1f else .5f).clip(shape)
        .background(if (plain) colors.surface else colors.primaryContainer)
        .border(1.dp, if (plain) colors.outlineVariant else colors.primary.copy(alpha = .24f), shape)
        .clickable(enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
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

/** 새로 온 답만 살짝 떠오른다. 다른 화면에 다녀왔을 때는 그대로 보인다. */
@Composable
internal fun Modifier.arriving(fresh: Boolean): Modifier {
    val reveal = remember { Animatable(if (fresh) 0f else 1f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(180)) }
    return graphicsLayer {
        alpha = reveal.value
        translationY = 6.dp.toPx() * (1 - reveal.value)
    }
}

/** 처음 말을 고르게 돕는다. 예시 금액을 그대로 기록하지 않게 [examples][Welcome.examples]는 입력란에만 넣는다. */
@Composable
internal fun Starters(welcome: Welcome, recent: String?, send: (String) -> Unit, fill: (String) -> Unit) {
    if (welcome.examples.isNotEmpty()) {
        Bubble("이렇게 말하면 확인한 뒤 기록해요")
        Pills { welcome.examples.forEach { example -> Pill(example, plain = true, label = "$example 입력란에 넣기") { fill(example) } } }
    }
    val asks = listOfNotNull(recent) + welcome.asks.map { it.question }
    if (asks.isEmpty()) return
    var all by remember { mutableStateOf(false) }
    val shown = SHOWN_ASKS + if (recent != null) 1 else 0
    Bubble("이런 것도 물어보세요")
    Pills {
        (if (all) asks else asks.take(shown)).forEach { ask -> Pill(ask) { send(ask) } }
        if (!all && asks.size > shown) Pill("질문 ${asks.size - shown}개 더 보기", plain = true) { all = true }
    }
}
