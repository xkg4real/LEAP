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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 이어서 물을 만한 말. 한 줄로 두고 옆으로 민다. 답이 나온 뒤에 왼쪽부터 나타난다. */
@Composable
internal fun FollowUps(questions: List<String>, places: Places, arrival: Clock, modifier: Modifier = Modifier, send: (String) -> Unit) = key(questions) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp).testTag("follow-ups"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        questions.forEachIndexed { order, question -> Pill(question, Modifier.popping(arrival, order), plain = true, places = places) { send(question) } }
    }
}

@Composable
internal fun Composer(value: String, change: (String) -> Unit, enabled: Boolean, focus: FocusRequester, writing: (Boolean) -> Unit, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ready = enabled && value.isNotBlank()
    var focused by remember { mutableStateOf(false) }
    val highlight by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "input focus")
    /** 보낼 말이 있으면 단추가 살아난다. */
    val live by animateFloatAsState(if (ready) 1f else 0f, tween(160), label = "send")
    val shape = RoundedCornerShape(29.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
        .background(colors.surface, shape)
        .border(1.dp, lerp(colors.outlineVariant, colors.primary, highlight), shape)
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
            .semantics { contentDescription = "질문 입력" }, singleLine = true,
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
        IconButton(onClick = submit, enabled = ready,
            modifier = Modifier.semantics { contentDescription = "보내기" }) {
            Box(Modifier.size(39.dp).graphicsLayer {
                scaleX = .9f + .1f * live
                scaleY = scaleX
            }.background(lerp(colors.primaryContainer, colors.primary, live), CircleShape), contentAlignment = Alignment.Center) {
                val tint = lerp(colors.primary, colors.onPrimary, live)
                Canvas(Modifier.size(21.dp)) {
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
