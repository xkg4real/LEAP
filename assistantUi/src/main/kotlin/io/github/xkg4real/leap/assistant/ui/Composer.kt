package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.agent.Spent
import io.github.xkg4real.leap.assistant.INPUT_HINT
import io.github.xkg4real.leap.assistant.INPUT_LABEL

/** 이어서 물을 만한 말. 한 줄로 두고 옆으로 민다. 답이 나온 뒤에 왼쪽부터 나타난다. */
@Composable
internal fun FollowUps(questions: List<String>, places: Places, arrival: Clock, modifier: Modifier = Modifier, send: (String) -> Unit) = key(questions) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp).testTag("follow-ups"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        questions.forEachIndexed { order, question -> Pill(question, Modifier.popping(arrival, order), plain = true, places = places) { send(question) } }
    }
}

/**
 * 대화 아래에 고정된 것. 자리가 모자라면 입력란과 잘못 적었다는 말부터 지키고, 위의 줄은 납작하게 누르지 않고 비운다.
 * [wanted]는 모두 들어가는 데 드는 높이다. 실제로 받은 높이가 아니어서, 자리를 정하는 쪽과 서로 줄이기만 하지 않는다.
 */
@Composable
internal fun Footer(modifier: Modifier, wanted: (Int) -> Unit, above: @Composable ColumnScope.() -> Unit, composer: @Composable () -> Unit) {
    Layout({
        Column(content = above)
        Column { composer() }
    }, modifier) { (rows, field), limits ->
        val loose = limits.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val low = field.measure(loose)
        val top = rows.measure(loose)
        wanted(low.height + top.height)
        val kept = if (low.height + top.height <= limits.maxHeight) top.height else 0
        layout(limits.maxWidth, kept + low.height) {
            if (kept > 0) top.place(0, 0)
            low.place(0, kept)
        }
    }
}

/** 이만큼 남았을 때부터 눈에 띄게 알린다. */
private const val FEW = 5

/** 꼭 알려야 할 때만 있는 짧은 말. 넉넉히 남았으면 null이다. */
internal fun fewLeft(left: Int?, spent: Spent?): String? = when {
    spent == Spent.MONTH -> "이번 달에는 비서에게 더 물을 수 없어요"
    spent == Spent.DAY -> "오늘은 비서에게 더 물을 수 없어요"
    left != null && left <= FEW -> "오늘은 ${left}번만 더 물을 수 있어요"
    else -> null
}

/**
 * 오늘 비서에게 더 물을 수 있는 횟수. 넉넉할 때는 작은 글씨로 두고, 다 쓰면 언제 다시 되는지 적는다.
 * 답이 보일 자리가 모자란 화면([tight])에서는 대화를 시작한 뒤에 여기에 두지 않고 답 아래에 [fewLeft]만 적는다.
 */
@Composable
internal fun LeftToday(left: Int?, spent: Spent?) {
    val colors = MaterialTheme.colorScheme
    val spoken = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }
    val few = fewLeft(left, spent)
    if (few == null) {
        if (left != null) Text("오늘 ${left}번 더 물을 수 있어요", Modifier.fillMaxWidth().padding(horizontal = 20.dp), style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
    } else if (spent == null) // 바로 위에 누르는 추천 질문이 있어 알약 모양이나 파란 글자로 쓰지 않는다.
        Text(few, spoken, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = colors.onSurface)
    else Text(few + if (tight) "" else if (spent == Spent.MONTH) ". 앱이 대신 답하고, 다음 달에 다시 물을 수 있어요." else ". 앱이 대신 답하고, 한국 시각으로 자정이 지나면 다시 물을 수 있어요.",
        spoken.background(colors.primaryContainer, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelMedium.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center, color = colors.onPrimaryContainer)
}

/** 창이 낮거나 글자가 커서 답이 보일 자리가 모자란 화면. */
internal val tight: Boolean @Composable get() = LocalWindowInfo.current.containerSize.height / LocalDensity.current.run { density * fontScale } < 480
/** 창이 좁거나 글자가 커서 머리글의 한 줄이 세 줄을 넘게 접히는 화면. */
internal val narrow: Boolean @Composable get() = LocalWindowInfo.current.containerSize.width / LocalDensity.current.run { density * fontScale } < 260

/** 가로로 돌린 휴대폰처럼 낮은 창. */
internal val lowWindow: Boolean @Composable get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

/** [serves]이면 비서가 답한다. 맡길 일을 적는 칸이라고 알린다. [stop]이 있으면 보내기 단추가 멈추기로 바뀐다. 기다리는 동안에도 다음 말을 적어 둘 수 있다. */
@Composable
internal fun Composer(value: String, change: (String) -> Unit, enabled: Boolean, focus: FocusRequester, guided: Boolean, serves: Boolean, writing: (Boolean) -> Unit,
    stop: (() -> Unit)? = null, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ready = enabled && value.isNotBlank()
    var focused by remember { mutableStateOf(false) }
    val highlight by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "input focus")
    /** 보낼 말이 있으면 단추가 살아난다. */
    val live by animateFloatAsState(if (ready || stop != null) 1f else 0f, tween(160), label = "send")
    val shape = RoundedCornerShape(29.dp)
    // 가로 화면에서는 위아래의 여백을 줄여 대화에 자리를 준다.
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = if (lowWindow) 4.dp else 10.dp)
        .background(colors.surface, shape)
        .border(if (guided) 2.dp else 1.dp, lerp(colors.outlineVariant, colors.primary, if (guided) 1f else highlight), shape)
        .padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, change, modifier = Modifier.weight(1f).testTag("assistant-input")
            .focusRequester(focus).onFocusChanged {
                focused = it.isFocused
                writing(it.isFocused)
            }
            .onPreviewKeyEvent {
                if (ready && it.key == Key.Enter && it.type == KeyEventType.KeyDown) {
                    submit()
                    true
                } else false
            }
            .semantics { contentDescription = INPUT_LABEL }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(if (serves) "묻거나 맡길 일을 적어 주세요" else INPUT_HINT, color = colors.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    inner()
                }
            })
        PressIcon(stop ?: submit, Modifier.semantics { contentDescription = if (stop == null) "보내기" else "멈추기" }, ready || stop != null) {
            Box(Modifier.size(39.dp).graphicsLayer {
                scaleX = .9f + .1f * live
                scaleY = scaleX
            }.background(lerp(colors.primaryContainer, colors.primary, live), CircleShape), contentAlignment = Alignment.Center) {
                val tint = lerp(colors.primary, colors.onPrimary, live)
                Canvas(Modifier.size(21.dp)) {
                    if (stop != null) {
                        val side = size.width * .52f
                        drawRoundRect(tint, center - Offset(side / 2, side / 2), Size(side, side), CornerRadius(2.5.dp.toPx()))
                        return@Canvas
                    }
                    val mid = center
                    val d = size.width * .3f
                    drawLine(tint, mid + Offset(0f, d), mid - Offset(0f, d), 2.dp.toPx(), StrokeCap.Round)
                    for (sign in listOf(-1, 1)) drawLine(tint, mid - Offset(0f, d),
                        mid + Offset(sign * d, 0f), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}
