package io.github.xkg4real.leap.concept

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate

/** Each step is a scheduled debit. There is no interpolated spending between payment days. */
@Composable
internal fun BillTrend(today: LocalDate, charges: List<Expense>) {
    // 외화 고정비는 원화 추이에 섞지 않는다.
    val bills = charges.filter { it.currency == Currency.KRW }
    val previous = bills.sumOf { it.previous }
    val paid = bills.filter { it.day <= today.dayOfMonth }.sumOf { it.amount }
    val total = bills.sumOf { it.amount }
    val scale = maxOf(previous, total, 1)
    val currentColor = blue
    val priorColor = muted
    val guide = line
    val day = today.dayOfMonth
    val month = today.monthValue
    val priorMonth = today.minusMonths(1).monthValue
    val description = "누적 고정비. ${priorMonth}월 ${won(previous)}, ${month}월 ${day}일까지 ${won(paid)} 납부, " +
        "남은 예정액 ${won(total - paid)}"
    val growth = rememberGrowth()
    Column(Modifier.fillMaxWidth()) {
        Canvas(growth.watched.fillMaxWidth().height(112.dp).semantics { contentDescription = description }
            .padding(horizontal = 3.dp, vertical = 10.dp)) {
            val days = today.lengthOfMonth()
            val grown = growth.of()
            fun x(d: Int) = size.width * (d - 1) / (days - 1)
            fun y(value: Long) = size.height * (1f - grown * value.toFloat() / scale)
            fun steps(first: Int, last: Int, initial: Long, prior: Boolean = false) = Path().apply {
                var amount = initial
                moveTo(x(if (first == 1) 1 else first - 1), y(amount))
                for (bill in bills) {
                    if (bill.day !in first..last) continue
                    lineTo(x(bill.day), y(amount))
                    amount += if (prior) bill.previous else bill.amount
                    lineTo(x(bill.day), y(amount))
                }
                lineTo(x(last), y(amount))
            }
            val point = Offset(x(day), y(paid))
            val actual = steps(1, day, 0L)
            drawLine(guide, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            drawLine(guide, Offset(point.x, 0f), Offset(point.x, size.height), 1.dp.toPx())
            drawPath(steps(1, days, 0L, prior = true), priorColor.copy(alpha = .65f),
                style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))
            drawPath(Path().apply {
                addPath(actual)
                lineTo(point.x, size.height)
                lineTo(0f, size.height)
                close()
            }, currentColor.copy(alpha = .09f))
            drawPath(actual, currentColor, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (day < days) {
                val future = steps(day + 1, days, paid)
                drawPath(future, currentColor, style = Stroke(2.5.dp.toPx(), join = StrokeJoin.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))))
            }
            drawCircle(currentColor.copy(alpha = .19f), 10.dp.toPx(), point)
            drawCircle(currentColor, 5.dp.toPx(), point)
        }
        Gap(6)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TrendLabel("${priorMonth}월 전체", previous, priorColor)
            TrendLabel("${month}월 ${day}일까지", paid, currentColor)
        }
        Gap(6)
        Note("점선은 남은 납부 예정액 ${won(total - paid)}을 포함해요.")
    }
}

@Composable
private fun TrendLabel(title: String, value: Long, color: Color) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Note(title, color = color)
        Text(won(value), color = color, style = MaterialTheme.typography.labelMedium)
    }
}
