package io.github.xkg4real.leap.assistant.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.*

internal val cardShape = RoundedCornerShape(20.dp)

/** 상태 띠의 색이 바뀌는 동안 취소선도 함께 그어진다. */
private const val STRIKE = 260

/** 말풍선 아래에 같은 폭으로 붙는 카드. */
@Composable
internal fun Attached(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(modifier.widthIn(max = bubbleWidth).fillMaxWidth().background(colors.surface, cardShape)
        .border(1.dp, colors.outlineVariant, cardShape).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

private class Status(val mark: Mark, val text: String, val band: Color, val tint: Color, val color: Color)

@Composable
private fun status(turn: Turn): Status {
    val colors = MaterialTheme.colorScheme
    fun quiet(mark: Mark, text: String) = Status(mark, text, colors.surfaceVariant, colors.onSurfaceVariant, colors.onSurface)
    return when (turn.state) {
        CardState.WAITING -> Status(Mark.WAIT, "저장 전이에요", colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer)
        CardState.SAVING -> Status(Mark.WAIT, "저장하고 있어요", colors.primaryContainer, colors.onPrimaryContainer, colors.onPrimaryContainer)
        CardState.SAVED -> Status(Mark.DONE, (if (turn.entered != null) "화면에서 " else "") + turn.cards.savedLabel, colors.secondaryContainer, colors.secondary, colors.secondary)
        CardState.UNDONE -> quiet(Mark.UNDONE, "되돌렸어요")
        CardState.DECLINED -> quiet(Mark.NONE, "기록하지 않았어요")
        CardState.REPLACED -> quiet(Mark.NONE, "아래에서 고친 내용을 확인해 주세요")
        CardState.FAILED -> Status(Mark.FAILED, "기록하지 못했어요", colors.error.copy(alpha = .12f).compositeOver(colors.surface), colors.error, colors.error)
    }
}

/** 저장하거나 되돌려 단추가 사라지면 테두리가 튀지 않고 새 높이로 줄어든다. 내용은 처음부터 새 자리에 있다. */
@Composable
private fun Modifier.resizing(moves: Moves, fill: Color, line: Color): Modifier {
    val push = remember { Push() }
    LaunchedEffect(push) { push.follow(moves) }
    return onSizeChanged { push.placed(it.height.toFloat(), moves.fresh) }.drawWithContent {
        val outline = cardShape.createOutline(Size(size.width, size.height + push.offset), layoutDirection, this)
        clipPath(Path().apply { addOutline(outline) }) {
            drawOutline(outline, fill)
            this@drawWithContent.drawContent()
            // 테두리의 바깥 절반은 잘린다.
            drawOutline(outline, line, style = Stroke(2.dp.toPx()))
        }
    }
}

/** 취소선은 왼쪽에서 오른쪽으로 긋는다. 화면 읽기와 다 그은 뒤에는 처음부터 취소선이 있는 글자다. */
@Composable
private fun Struck(text: String, style: TextStyle, color: Color, struck: Boolean, clock: Clock, modifier: Modifier = Modifier) = Box(modifier) {
    fun Modifier.beyond(right: Boolean) = drawWithContent {
        val line = size.width * clock.part(0, STRIKE)
        clipRect(left = if (right) line else 0f, right = if (right) size.width else line) { this@drawWithContent.drawContent() }
    }
    val drawing = struck && !clock.done
    Text(text, if (drawing) Modifier.beyond(right = false) else Modifier, style = style, color = color, textDecoration = if (struck) TextDecoration.LineThrough else null)
    if (drawing) Text(text, Modifier.matchParentSize().clearAndSetSemantics { }.beyond(right = true), style = style, color = color)
}

/** 저장할 내용을 모두 보여 주고 한 번 확인받는다. 저장한 뒤에는 같은 자리에서 되돌릴 수 있고, 되돌리면 내용에 취소선을 긋는다. */
@Composable
internal fun RecordCard(
    turn: Turn, moves: Moves, moved: Boolean, enabled: Boolean, record: () -> Unit, undo: () -> Unit, decline: () -> Unit, again: () -> Unit, edit: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val status = status(turn)
    val undone = turn.state == CardState.UNDONE
    val waiting = turn.state == CardState.WAITING
    val faded = undone || turn.state == CardState.DECLINED || turn.state == CardState.REPLACED
    val view = LocalView.current
    val still = LocalContext.current.still
    /** 화면을 열 때의 상태. 그 뒤에 달라진 것만 움직이고 떨린다. */
    val opened = remember(turn) { turn.state }
    val struck = remember(turn, undone) { Clock(!still && undone && opened != CardState.UNDONE) }
    LaunchedEffect(struck) { struck.run(STRIKE) }
    LaunchedEffect(turn, turn.state) {
        if (turn.state != opened && (turn.state == CardState.SAVED || undone)) view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }
    val band by animateColorAsState(status.band, tween(STRIKE), label = "band")
    val dim = colors.onSurfaceVariant.copy(alpha = if (faded) .88f else 1f)
    val strong = if (faded) dim else colors.onSurface
    val cards = turn.cards
    Column(Modifier.widthIn(max = bubbleWidth).fillMaxWidth().resizing(moves, colors.surface, colors.outlineVariant).testTag("record-card")) {
        Row(Modifier.fillMaxWidth().drawBehind { drawRect(band) }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusMark(status.mark, status.tint, status.band)
            // 되돌린 결과는 새 말풍선이 읽어 준다.
            Text(status.text, Modifier.semantics { if (!undone) liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = status.color)
        }
        // 글자만 있는 단추는 제 아래쪽 빈칸이 있어 덜 띄운다.
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = if (waiting && !moved || turn.state == CardState.SAVING) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            cards.forEachIndexed { index, card ->
                if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { if (undone) stateDescription = "되돌린 내용" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Struck(card.title, MaterialTheme.typography.titleMedium, strong, undone, struck)
                    for ((label, value) in card.rows) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Struck(label, MaterialTheme.typography.bodyMedium, dim, undone, struck, Modifier.padding(end = 12.dp))
                        Struck(value, MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), strong, undone, struck)
                    }
                }
            }
            when (turn.state) {
                CardState.WAITING, CardState.SAVING -> if (waiting && moved) {
                    Text("그 사이에 기록이 바뀌었어요.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    FilledTonalButton(onClick = again, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("다시 읽기") }
                } else Column {
                    // 저장하는 동안에도 단추를 그 자리에 두어 카드가 줄었다 늘지 않게 한다.
                    val ready = enabled && waiting
                    Button(onClick = record, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(cards.confirmLabel) }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = decline, enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) { Text("안 할래요") }
                        if (edit != null) TextButton(onClick = edit, enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) { Text("화면에서 고치기") }
                    }
                }
                CardState.SAVED -> {
                    turn.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                    if (turn.undo != null) OutlinedButton(onClick = undo, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.primary),
                        border = BorderStroke(1.dp, colors.primary.copy(alpha = if (enabled) .5f else .2f))) { Text("되돌리기") }
                }
                CardState.FAILED -> {
                    Text(turn.problem.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = colors.error)
                    FilledTonalButton(onClick = again, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("다시 읽기") }
                }
                else -> Unit
            }
        }
    }
}
