package io.github.xkg4real.leap.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.*

internal val cardShape = RoundedCornerShape(20.dp)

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
        CardState.SAVED -> Status(Mark.DONE, turn.reply.cards.savedLabel, colors.secondaryContainer, colors.secondary, colors.secondary)
        CardState.UNDONE -> quiet(Mark.UNDONE, "되돌렸어요")
        CardState.DECLINED -> quiet(Mark.NONE, "기록하지 않았어요")
        CardState.REPLACED -> quiet(Mark.NONE, "아래에서 고친 내용을 확인해 주세요")
        CardState.FAILED -> Status(Mark.FAILED, "기록하지 못했어요", colors.error.copy(alpha = .12f).compositeOver(colors.surface), colors.error, colors.error)
    }
}

/** 저장할 내용을 모두 보여 주고 한 번 확인받는다. 저장한 뒤에는 같은 자리에서 되돌릴 수 있고, 되돌리면 내용에 취소선을 긋는다. */
@Composable
internal fun RecordCard(
    turn: Turn, moved: Boolean, enabled: Boolean, record: () -> Unit, undo: () -> Unit, decline: () -> Unit, again: () -> Unit, edit: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val status = status(turn)
    val undone = turn.state == CardState.UNDONE
    val waiting = turn.state == CardState.WAITING
    val faded = undone || turn.state == CardState.DECLINED || turn.state == CardState.REPLACED
    val strike = if (undone) TextDecoration.LineThrough else null
    val dim = colors.onSurfaceVariant.copy(alpha = if (faded) .88f else 1f)
    val strong = if (faded) dim else colors.onSurface
    val cards = turn.reply.cards
    Column(Modifier.widthIn(max = bubbleWidth).fillMaxWidth().clip(cardShape).background(colors.surface)
        .border(1.dp, colors.outlineVariant, cardShape).testTag("record-card")) {
        Row(Modifier.fillMaxWidth().background(status.band).padding(horizontal = 16.dp, vertical = 10.dp),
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
                    Text(card.title, style = MaterialTheme.typography.titleMedium, color = strong, textDecoration = strike)
                    for ((label, value) in card.rows) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = dim, textDecoration = strike)
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = strong, textDecoration = strike)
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
