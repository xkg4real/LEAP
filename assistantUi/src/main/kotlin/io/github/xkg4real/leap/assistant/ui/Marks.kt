package io.github.xkg4real.leap.assistant.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 카드의 상태를 글자와 함께 알리는 그림. 색을 보지 않아도 모양으로 구별된다. */
internal enum class Mark { WAIT, DONE, UNDONE, NONE, FAILED }

/** [tint] 바탕의 원에 [glyph] 색으로 그린다. 저장 전만 속이 빈 원이다. 글자 크기를 따라 커진다. */
@Composable
internal fun StatusMark(mark: Mark, tint: Color, glyph: Color) {
    Canvas(Modifier.size(with(LocalDensity.current) { 22.sp.toDp() })) {
        val unit = size.width / 24f
        val pen = Stroke(2.2f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun lines(color: Color, vararg points: Pair<Float, Float>) = drawPath(Path().apply {
            points.forEachIndexed { index, (x, y) -> if (index == 0) moveTo(x * unit, y * unit) else lineTo(x * unit, y * unit) }
        }, color, style = pen)
        if (mark == Mark.WAIT) {
            drawCircle(tint, 9.5f * unit, style = pen)
            lines(tint, 12f to 7f, 12f to 12.4f, 15.4f to 14.4f)
            return@Canvas
        }
        drawCircle(tint, 11f * unit)
        when (mark) {
            Mark.DONE -> lines(glyph, 7.6f to 12.4f, 10.8f to 15.6f, 16.6f to 9f)
            Mark.UNDONE -> {
                lines(glyph, 9.6f to 6.6f, 6.6f to 9.6f, 9.6f to 12.6f)
                drawPath(Path().apply {
                    moveTo(6.8f * unit, 9.6f * unit)
                    lineTo(13.6f * unit, 9.6f * unit)
                    cubicTo(18.4f * unit, 9.6f * unit, 18.4f * unit, 16.8f * unit, 13.6f * unit, 16.8f * unit)
                    lineTo(9.6f * unit, 16.8f * unit)
                }, glyph, style = pen)
            }
            Mark.NONE -> lines(glyph, 7.6f to 12f, 16.4f to 12f)
            else -> {
                lines(glyph, 12f to 6.8f, 12f to 13f)
                lines(glyph, 12f to 17f, 12f to 17f)
            }
        }
    }
}

/** 글자가 여러 줄로 나뉘어도 첫 줄 바로 앞에 붙는 자물쇠. */
@Composable
internal fun LockedText(text: String, locked: Boolean, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    val space = with(LocalDensity.current) { 18.sp.toDp() }
    var line by remember { mutableStateOf(Offset.Zero) }
    Text(text, if (!locked) modifier else modifier.padding(start = space).drawBehind {
        val unit = 15.sp.toPx() / 24f
        val pen = Stroke(2f * unit, cap = StrokeCap.Round)
        translate(line.x - space.toPx(), line.y - 12 * unit) {
            drawRoundRect(color, Offset(5 * unit, 10 * unit), Size(14 * unit, 11 * unit), CornerRadius(2 * unit), style = pen)
            drawArc(color, 180f, 180f, false, Offset(8 * unit, 2 * unit), Size(8 * unit, 12 * unit), style = pen)
            for (x in listOf(8, 16)) drawLine(color, Offset(x * unit, 8 * unit), Offset(x * unit, 10 * unit), pen.width, pen.cap)
            drawLine(color, Offset(12 * unit, 15 * unit), Offset(12 * unit, 16 * unit), pen.width, pen.cap)
        }
    }, onTextLayout = { line = Offset(it.getLineLeft(0), (it.getLineTop(0) + it.getLineBottom(0)) / 2) },
        style = MaterialTheme.typography.labelMedium.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center, color = color)
}

@Composable
internal fun Arrow(color: Color = MaterialTheme.colorScheme.primary, size: Dp = 18.dp) {
    Canvas(Modifier.size(size)) {
        val d = this.size.width * .21f
        drawPath(Path().apply {
            moveTo(center.x - d / 2, center.y - d)
            lineTo(center.x + d / 2, center.y)
            lineTo(center.x - d / 2, center.y + d)
        }, color, style = Stroke(this.size.width / 9, cap = StrokeCap.Round))
    }
}

/** 접힌 것은 아래를, 펼친 것은 위를 가리킨다. */
@Composable
internal fun Fold(open: Boolean) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(18.dp)) {
        val d = size.width * .21f * if (open) -1 else 1
        drawPath(Path().apply {
            moveTo(center.x - size.width * .21f, center.y - d / 2)
            lineTo(center.x, center.y + d / 2)
            lineTo(center.x + size.width * .21f, center.y - d / 2)
        }, color, style = Stroke(size.width / 9, cap = StrokeCap.Round))
    }
}

/** 앱의 다른 화면에서 쓰는 뒤로 가기(ic_back)와 같은 화살표. */
@Composable
internal fun BackArrow() {
    val color = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(22.dp)) {
        val unit = size.width / 24f
        drawPath(Path().apply {
            moveTo(12 * unit, 19 * unit)
            lineTo(5 * unit, 12 * unit)
            lineTo(12 * unit, 5 * unit)
            moveTo(19 * unit, 12 * unit)
            lineTo(5 * unit, 12 * unit)
        }, color, style = Stroke(1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
