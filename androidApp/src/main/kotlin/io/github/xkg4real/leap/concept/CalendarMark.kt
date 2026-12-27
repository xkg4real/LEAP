package io.github.xkg4real.leap.concept

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp

/** The day repeats the sample date in the toolbar. Decorative, hidden at large font scales. */
@Composable
internal fun CalendarMark(day: Int) {
    val page = RoundedCornerShape(13.dp)
    Box(Modifier.size(78.dp, 70.dp).clearAndSetSemantics {}) {
        Box(Modifier.padding(start = 8.dp, top = 6.dp).rotate(9f)) {
            Box(Modifier.offset(y = 4.dp).size(56.dp, 54.dp).background(Color(0xFFCFE2FF), page))
            Column(Modifier.size(56.dp, 54.dp).background(Color(0xFFE9F1FF), page),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.fillMaxWidth().height(17.dp)
                    .background(Color(0xFF267EE0), RoundedCornerShape(topStart = 13.dp, topEnd = 13.dp)))
                Text(day.toString(), style = MaterialTheme.typography.headlineMedium, color = Color(0xFF17335C),
                    maxLines = 1)
            }
            Row(Modifier.offset(y = (-4).dp).width(56.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                repeat(2) {
                    Box(Modifier.size(6.dp, 13.dp).background(Color(0xFF0F55C0), CircleShape))
                }
            }
        }
        Canvas(Modifier.align(Alignment.BottomEnd).size(29.dp)) {
            drawCircle(Color(0xFF00755B))
            val width = 2.6.dp.toPx()
            drawLine(Color.White, center, center - Offset(0f, 7.dp.toPx()), width, StrokeCap.Round)
            drawLine(Color.White, center, center + Offset(5.dp.toPx(), 3.dp.toPx()), width, StrokeCap.Round)
        }
    }
}
