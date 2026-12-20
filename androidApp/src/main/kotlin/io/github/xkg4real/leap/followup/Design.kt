package io.github.xkg4real.leap.followup

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val Blue = Color(0xFF2D56D6)
internal val Ink = Color(0xFF15223D)
internal val Slate = Color(0xFF586780)
internal val Pale = Color(0xFFF3F6FB)
internal val Tint = Color(0xFFEAF0FF)
internal val Line = Color(0xFFE4E9F2)
internal val Green = Color(0xFF05775A)
internal val Alert = Color(0xFFB13725)
internal val Shape = RoundedCornerShape(20.dp)
internal val Heading = TextStyle(Ink, 21.sp, FontWeight.Bold, letterSpacing = (-0.6).sp, lineHeight = 29.sp)
internal val Label = TextStyle(Ink, 16.sp, FontWeight.SemiBold, lineHeight = 23.sp)
internal val Body = TextStyle(Slate, 14.sp, lineHeight = 22.sp)
internal val Caption = TextStyle(Slate, 13.sp, lineHeight = 19.sp)
internal val Theme = lightColorScheme(
    primary = Blue, onPrimary = Color.White, surface = Color.White,
    background = Pale, onBackground = Ink, onSurface = Ink, onSurfaceVariant = Slate,
    primaryContainer = Tint, surfaceContainerHigh = Color.White,
)

internal fun dateText(day: Long) = LocalDate.ofEpochDay(day)
    .format(DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN))

internal fun shortDate(day: Long) = LocalDate.ofEpochDay(day)
    .format(DateTimeFormatter.ofPattern("M월 d일 (E)", Locale.KOREAN))

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Color.White, Shape).padding(19.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun Action(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(15.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
    ) { Text(label, style = Label, color = if (enabled) Color.White else Slate) }
}

@Composable
internal fun Monogram(service: SubscriptionService) {
    val (color, initial) = when (service.id) {
        "chatgpt" -> Color(0xFF087D65) to "G"
        "claude" -> Color(0xFFBC5431) to "C"
        "youtube" -> Color(0xFFE42A3F) to "Y"
        "netflix" -> Color(0xFF171A24) to "N"
        else -> Color(0xFF17753E) to "S"
    }
    Box(Modifier.size(40.dp).background(color, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
        Text(initial, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}

internal enum class Symbol { LOGO, BACK, NEXT, GRID, RECORDS, EXTERNAL, LOCK, CHECK, LAB }

@Composable
internal fun Glyph(symbol: Symbol, color: Color = Slate, sizeDp: Dp = 22.dp) {
    Canvas(Modifier.size(sizeDp)) {
        scale(size.width / 24f, pivot = Offset.Zero) {
            fun stroke(x: Int, y: Int, endX: Int, endY: Int, width: Float = 2f) {
                drawLine(color, Offset(x.toFloat(), y.toFloat()), Offset(endX.toFloat(), endY.toFloat()), width, StrokeCap.Round)
            }
            when (symbol) {
                Symbol.LOGO -> {
                    drawRoundRect(Blue, Offset.Zero, Size(24f,24f), CornerRadius(7f))
                    stroke(6, 17, 12, 7, 3.1f)
                    stroke(12, 17, 18, 7, 3.1f)
                }
                Symbol.BACK -> { stroke(15,5,8,12); stroke(8,12,15,19) }
                Symbol.NEXT -> { stroke(9,6,15,12); stroke(15,12,9,18) }
                Symbol.GRID -> for (x in listOf(3f,13.5f)) for (y in listOf(3f,13.5f)) {
                    drawRoundRect(color, Offset(x,y), Size(7.5f,7.5f), CornerRadius(2f))
                }
                Symbol.RECORDS -> {
                    drawRoundRect(color, Offset(4f,4f), Size(16f,17f), CornerRadius(3f), style = Stroke(2f))
                    stroke(8,2,8,6); stroke(16,2,16,6); stroke(8,11,16,11); stroke(8,15,13,15)
                }
                Symbol.EXTERNAL -> {
                    stroke(4,5,9,5); stroke(4,5,4,20); stroke(4,20,19,20); stroke(19,20,19,15)
                    stroke(13,4,20,4); stroke(20,4,20,11); stroke(20,4,10,14)
                }
                Symbol.LOCK -> {
                    drawRoundRect(color, Offset(5f,10f), Size(14f,11f), CornerRadius(2f), style = Stroke(2f))
                    drawArc(color, 180f, 180f, false, Offset(8f,3f), Size(8f,14f), style = Stroke(2f))
                    stroke(12,14,12,16)
                }
                Symbol.CHECK -> { stroke(4,12,10,18,2.6f); stroke(10,18,20,6,2.6f) }
                Symbol.LAB -> {
                    stroke(8,3,16,3); stroke(10,3,10,10); stroke(14,3,14,10)
                    stroke(10,10,4,20); stroke(14,10,20,20); stroke(4,20,20,20); stroke(8,14,16,14)
                }
            }
        }
    }
}

/** 달력과 확인 표시. 화면 너비와 글꼴 크기에 따라 본문과 독립적으로 배치한다. */
@Composable
internal fun CalendarArt(modifier: Modifier) {
    Canvas(modifier.aspectRatio(1f)) {
        scale(size.width / 120f, pivot = Offset.Zero) {
            val mint = Color(0xFF66F0CF)
            val indigo = Color(0xFF203D99)
            fun star(x: Float, y: Float, r: Float) {
                drawPath(Path().apply {
                    moveTo(x,y-r)
                    quadraticTo(x,y,x+r,y)
                    quadraticTo(x,y,x,y+r)
                    quadraticTo(x,y,x-r,y)
                    quadraticTo(x,y,x,y-r)
                }, mint)
            }
            star(99f,16f,9f)
            star(11f,82f,6f)
            rotate(-10f, Offset(56f,58f)) {
                drawRoundRect(Color(0xFF182D74), Offset(21f,27f), Size(78f,74f), CornerRadius(14f))
                drawRoundRect(Color(0xFFEEF4FF), Offset(18f,21f), Size(78f,74f), CornerRadius(14f))
                drawRoundRect(Color(0xFF93BCFF), Offset(18f,21f), Size(78f,25f), CornerRadius(14f))
                drawRect(Color(0xFF93BCFF), Offset(18f,35f), Size(78f,10f))
                for (x in listOf(38f,75f)) drawLine(indigo, Offset(x,16f), Offset(x,30f), 6f, StrokeCap.Round)
                for (x in listOf(35f,51f,67f)) for (y in listOf(55f,71f)) {
                    drawRoundRect(Color(0xFF90ADF8), Offset(x,y), Size(9f,9f), CornerRadius(2.5f))
                }
            }
            drawCircle(indigo, 24f, Offset(90f,85f))
            drawCircle(mint, 23f, Offset(90f,82f))
            drawLine(indigo, Offset(79f,82f), Offset(87f,90f), 5f, StrokeCap.Round)
            drawLine(indigo, Offset(87f,90f), Offset(101f,75f), 5f, StrokeCap.Round)
        }
    }
}
