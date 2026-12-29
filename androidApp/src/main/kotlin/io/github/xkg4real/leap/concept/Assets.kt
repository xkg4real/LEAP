package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.date.YearMonth

// 종류마다 그 픽토그램에 쓴 색을 쓴다. 예금 파랑, 적금 노랑, CMA 분홍, 투자 주황, 현금 초록, 기타 회색이고 금액 순서가 바뀌어도 그대로다.
// 적어 두지 않은 종류가 빠지면 어느 두 색이든 이웃할 수 있다. 그래서 색각 이상에서 모든 두 색이 구별되는지 계산으로 확인했다.
// 밝은 화면에서는 그림의 노랑과 분홍이 바탕에 묻힌다. 막대와 점이 3:1을 넘도록 같은 계열의 진한 색으로 바꾸고, 주황도 노랑과 벌어지게 더 진하게 했다.
// 회색 화면은 바탕이 더 어두워 갈색과 자주까지 진해진다.
private val lightKinds = listOf(0xFF267EE0, 0xFFC07C00, 0xFFE8509A, 0xFFB03606, 0xFF0A866A, 0xFF4A5568)
private val grayKinds = listOf(0xFF2A66C4, 0xFF694800, 0xFF74083C, 0xFFB5501D, 0xFF007D65, 0xFF4B5768)
private val darkKinds = listOf(0xFF4B95F0, 0xFFF6B41C, 0xFFF08FB5, 0xFFD65012, 0xFF009A7B, 0xFF5E6B80)

internal val AssetKind.color: Color @Composable get() {
    val surface = paper.luminance()
    val steps = if (surface < .25f) darkKinds else if (surface < .75f) grayKinds else lightKinds
    return steps.getOrNull(ordinal)?.let { Color(it) } ?: muted
}

@Composable
internal fun Assets(c: Concept) {
    val state = c.state
    val items = state.holdings
    if (items.isEmpty()) {
        Panel(bottom = 18) {
            Section("내 자산을 한곳에 적어 보세요")
            Gap(8)
            Note("예금, 적금, CMA, 투자, 대출 금액을 적으면 순자산과 달마다 달라진 금액을 보여드려요. 계좌를 연결하거나 잔액을 읽지 않아요.")
            Gap(14)
            Primary("첫 자산 적기") { c.open(Page.ASSET_FORM) }
        }
        return
    }
    val month = state.currentMonth
    val owned = items.filterNot { it.kind.debt }.sumOf { it.amount }
    val owed = items.filter { it.kind.debt }.sumOf { it.amount }
    Panel {
        Note(if (owed > 0) "순자산" else "자산 합계")
        Gap(4)
        HeroAmount(owned - owed, state.book)
        val change = items.change(month)
        if (change != null) {
            Gap(4)
            Note(items.overview(month).change.orEmpty(), color = ink)
            if (change.added > 0) Note("이번 달에 처음 적은 ${change.added}개는 비교에서 뺐어요.")
        }
        if (owed > 0) {
            Gap(6)
            for ((label, amount) in listOf("자산 합계" to owned, "대출" to -owed)) {
                FlowRow(Modifier.fillMaxWidth().padding(vertical = 5.dp).semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, Modifier.padding(end = 12.dp), color = ink, style = MaterialTheme.typography.titleSmall)
                    Text(bankWon(amount), color = ink, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        Gap(8)
        val stale = items.count { it.stale(state.today) }
        Note(if (stale > 0) "한 달 넘게 확인하지 않은 금액이 ${stale}개 있어요. 금융사 앱에서 확인하고 고쳐 주세요."
            else "직접 적은 금액이에요. 실제 잔액과 평가액은 금융사 앱에서 확인하세요.", color = if (stale > 0) amber else muted)
        Gap(6)
        LineItem("AI에게 묻기", "예금 500만원으로 바꿔줘", icon = "chat", accent = true) { c.open(Page.ASSISTANT) }
    }
    Gap(12)
    Composition(items)
    val months = items.months(month, 6)
    if (months.size > 1) {
        Panel(bottom = 20) {
            Section("월별 ${if (owed > 0) "순자산" else "자산"}")
            Gap(12)
            MonthBars(months)
        }
        Gap(12)
    }
    val (held, closed) = items.partition { it.amount > 0 }
    Panel(bottom = 8) {
        Section("적어 둔 자산", "추가", accessibilityLabel = "자산 추가") { c.open(Page.ASSET_FORM) }
        Gap(6)
        for (item in held) HoldingRow(c, item)
        if (closed.isNotEmpty()) {
            Gap(10)
            Note("정리한 항목")
            for (item in closed) HoldingRow(c, item)
        }
    }
}

@Composable
private fun HoldingRow(c: Concept, item: Holding) {
    // 만기까지 적은 설명은 한 줄에 들어가지 않는다. 날짜 가운데에서 꺾이지 않게 마지막으로 확인한 날부터 줄을 바꾼다.
    val parts = item.summary(c.state.today).split(" · ")
    val summary = if (parts.size > 2) parts.dropLast(1).joinToString(" · ") + "\n" + parts.last() else parts.joinToString(" · ")
    LineItem(item.name, summary, bankWon(if (item.kind.debt) -item.amount else item.amount), item.kind.icon) { c.open(Page.ASSET_FORM, item.id) }
}

/** Share of each kind. The rows under the bar name every segment, so colour is never the only key. */
@Composable
private fun Composition(items: List<Holding>) {
    val parts = items.shares()
    if (parts.size < 2) return
    val total = parts.sumOf { it.amount }
    Panel {
        Section("자산 구성")
        Gap(14)
        val growth = rememberGrowth()
        Row(growth.watched.fillMaxWidth().height(20.dp).growing(growth, dx = -1).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // A tiny share still needs a visible sliver. The number beside it stays exact.
            for ((kind, amount) in parts) Box(Modifier.weight((amount.toFloat() / total).coerceAtLeast(.012f)).fillMaxHeight().background(kind.color))
        }
        Gap(8)
        for ((kind, amount, share) in parts) {
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(kind.color, CircleShape))
                    Gap(8)
                    Text(kind.label, color = ink, style = MaterialTheme.typography.titleSmall)
                    Gap(6)
                    Note(share)
                }
                Text(bankWon(amount), color = ink, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    Gap(12)
}

/** One bar per recorded month, all from zero. Tapping a month shows its exact amount above the bars. */
@Composable
private fun MonthBars(months: List<Pair<YearMonth, Long>>) {
    var picked by remember(months) { mutableStateOf(months.last().first) }
    val index = months.indexOfFirst { it.first == picked }
    val (month, value) = months[index]
    val before = months.getOrNull(index - 1)?.takeIf { it.first == month.minusMonths(1) }
    val current = index == months.lastIndex
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        Text(bankWon(value), color = ink, style = MaterialTheme.typography.titleLarge)
        Note("${month.monthValue}월 ${if (current) "현재" else "말"}" + (before?.let { " · 전달보다 ${signedWon(value - it.second)}" } ?: ""))
    }
    Gap(12)
    val high = months.maxOf { it.second }.coerceAtLeast(0)
    val low = -months.minOf { it.second }.coerceAtMost(0)
    val span = (high + low).coerceAtLeast(1).toFloat()
    val growth = rememberGrowth()
    Row(growth.watched.fillMaxWidth().selectableGroup()) {
        months.forEachIndexed { order, (m, amount) ->
            val selected = m == picked
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).selectable(selected, role = Role.RadioButton) { picked = m }
                .semantics(mergeDescendants = true) { contentDescription = "${m.year}년 ${m.monthValue}월 ${bankWon(amount)}" }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val color = if (selected) blue else lastMonth
                val height = 104
                if (high > 0) Box(Modifier.height((height * high / span).dp), contentAlignment = Alignment.BottomCenter) {
                    if (amount > 0) Box(Modifier.width(22.dp).height((height * amount / span).coerceAtLeast(2f).dp)
                        .growing(growth, dy = 1, order = order, count = months.size).background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                if (low > 0) Box(Modifier.height((height * low / span).dp), contentAlignment = Alignment.TopCenter) {
                    if (amount < 0) Box(Modifier.width(22.dp).height((height * -amount / span).coerceAtLeast(2f).dp)
                        .growing(growth, dy = -1, order = order, count = months.size).background(color, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)))
                }
                Gap(6)
                // 글자를 두 배로 키우면 "10월"이 옆 달과 붙어 읽힌다. 제목이 월별이라고 알려 주므로 숫자만 남긴다.
                Text(if (compact) "${m.monthValue}" else "${m.monthValue}월", color = if (selected) ink else muted, softWrap = false, maxLines = 1,
                    overflow = TextOverflow.Visible, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    Gap(8)
    Note("그달에 마지막으로 적은 금액이에요. 확인하지 않은 달은 앞서 적은 금액으로 이어서 계산해요.")
}
