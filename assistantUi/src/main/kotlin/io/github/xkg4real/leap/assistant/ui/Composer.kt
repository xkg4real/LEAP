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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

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

/** 가로로 돌린 휴대폰처럼 낮은 창. */
internal val lowWindow: Boolean @Composable get() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

/** [stop]이 있으면 보내기 단추가 멈추기로 바뀐다. 기다리는 동안에도 다음 말을 적어 둘 수 있다. */
@Composable
internal fun Composer(value: String, change: (String) -> Unit, enabled: Boolean, focus: FocusRequester, guided: Boolean, writing: (Boolean) -> Unit,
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
            .semantics { contentDescription = "질문 입력란" }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text("묻거나 기록할 내용을 적어 주세요", color = colors.onSurfaceVariant, maxLines = 1,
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
