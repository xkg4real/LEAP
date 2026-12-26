package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.STALE_DAYS
import io.github.xkg4real.leap.date.YearMonth
import java.util.UUID
import kotlin.math.abs

// 색은 종류마다 고정한다. 금액 순서가 바뀌어도 같은 종류는 같은 색이다. 네 화면 모드의 표면 색에서 구별되는지 계산으로 확인했다.
private val lightKinds = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC)
private val grayKinds = listOf(0xFF1B64BE, 0xFFB0440A, 0xFF007D65, 0xFF8A5A00, 0xFFB32C6A)
private val darkKinds = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B)

private val AssetKind.color: Color @Composable get() {
    val surface = paper.luminance()
    val steps = if (surface < .25f) darkKinds else if (surface < .75f) grayKinds else lightKinds
    return steps.getOrNull(ordinal)?.let { Color(it) } ?: muted
}

private fun AssetKind.icon() = when (this) {
    AssetKind.DEPOSIT, AssetKind.SAVINGS -> "savings"
    AssetKind.INVEST -> "goal"
    AssetKind.LOAN -> "receipt"
    AssetKind.OTHER -> "folder"
    else -> "bank"
}

internal fun signedWon(amount: Long) = (if (amount > 0) "+" else if (amount < 0) "−" else "") + bankWon(abs(amount))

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
            Secondary("첫 자산 적기") { c.open(Page.ASSET_FORM) }
        }
        return
    }
    val month = state.currentMonth
    val owned = items.filterNot { it.kind.debt }.sumOf { it.amount }
    val owed = items.filter { it.kind.debt }.sumOf { it.amount }
    Panel {
        Note(if (owed > 0) "순자산" else "자산 합계")
        Gap(4)
        HeroAmount(owned - owed)
        val change = items.change(month)
        if (change != null) {
            Gap(4)
            val before = "${month.minusMonths(1).monthValue}월 말"
            Note(if (change.amount == 0L) "${before}과 같아요" else "${before}보다 ${signedWon(change.amount)}", color = ink)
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
        LineItem("AI에게 묻기", "자산 공간에서만 답변", icon = "chat", accent = true) { c.open(Page.ASSISTANT, Space.ASSET.key) }
    }
    Gap(12)
    Composition(items)
    val months = items.months(month, 6)
    if (months.size > 1) {
        Panel(bottom = 18) {
            Section("월별 ${if (owed > 0) "순자산" else "자산"}")
            Gap(12)
            MonthBars(months)
        }
        Gap(12)
    }
    val (held, closed) = items.partition { it.amount > 0 }
    Panel(top = 8, bottom = 8) {
        for (item in held) HoldingRow(c, item)
        if (closed.isNotEmpty()) {
            if (held.isNotEmpty()) Rule()
            Gap(10)
            Note("정리한 항목")
            for (item in closed) HoldingRow(c, item)
        }
        TextAction("자산 추가") { c.open(Page.ASSET_FORM) }
    }
}

@Composable
private fun HoldingRow(c: Concept, item: Holding) {
    val today = c.state.today
    val maturity = item.maturity?.takeIf { item.amount > 0 }?.let { if (it < today) "만기 지남" else "만기 ${date(it, today)}" }
    val checked = if (item.stale(today)) "${date(item.checkedDay, today)} 뒤로 확인 안 함" else "${date(item.checkedDay, today)} 확인"
    LineItem(item.name, listOfNotNull(item.kind.label.takeIf { it != item.name }, maturity, checked).joinToString(" · "),
        bankWon(if (item.kind.debt) -item.amount else item.amount), item.kind.icon()) { c.open(Page.ASSET_FORM, item.id) }
}

/** Share of each kind. The rows under the bar name every segment, so colour is never the only key. */
@Composable
private fun Composition(items: List<Holding>) {
    val parts = AssetKind.entries.filterNot { it.debt }.map { kind -> kind to items.filter { it.kind == kind }.sumOf { it.amount } }.filter { it.second > 0 }
    if (parts.size < 2) return
    val total = parts.sumOf { it.second }
    Panel(bottom = 14) {
        Section("자산 구성")
        Gap(14)
        Row(Modifier.fillMaxWidth().height(20.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            // A tiny share still needs a visible sliver. The number beside it stays exact.
            for ((kind, amount) in parts) Box(Modifier.weight((amount.toFloat() / total).coerceAtLeast(.012f)).fillMaxHeight().background(kind.color))
        }
        Gap(8)
        for ((kind, amount) in parts) {
            // 반올림한다. 다른 자산이 남아 있으면 100%라고 쓰지 않는다.
            val share = ((amount * 1000 + total / 2) / total).coerceAtMost(if (amount < total) 999 else 1000)
            FlowRow(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(kind.color, CircleShape))
                    Gap(8)
                    Text(kind.label, color = ink, style = MaterialTheme.typography.titleSmall)
                    Gap(6)
                    Note(if (share == 0L) "0.1% 미만" else "${share / 10}.${share % 10}%")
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
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        for ((m, amount) in months) {
            val selected = m == picked
            Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).selectable(selected, role = Role.RadioButton) { picked = m }
                .semantics(mergeDescendants = true) { contentDescription = "${m.year}년 ${m.monthValue}월 ${bankWon(amount)}" }
                .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val color = if (selected) blue else lastMonth
                val height = 104
                if (high > 0) Box(Modifier.height((height * high / span).dp), contentAlignment = Alignment.BottomCenter) {
                    if (amount > 0) Box(Modifier.width(22.dp).height((height * amount / span).coerceAtLeast(2f).dp)
                        .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(line))
                if (low > 0) Box(Modifier.height((height * low / span).dp), contentAlignment = Alignment.TopCenter) {
                    if (amount < 0) Box(Modifier.width(22.dp).height((height * -amount / span).coerceAtLeast(2f).dp)
                        .background(color, RoundedCornerShape(bottomStart = 4.dp, bottomEnd = 4.dp)))
                }
                Gap(6)
                Note("${m.monthValue}월", color = if (selected) ink else muted)
            }
        }
    }
    Gap(8)
    Note("그달에 마지막으로 적은 금액이에요. 확인하지 않은 달은 앞서 적은 금액으로 이어서 계산해요.")
}

@Composable
internal fun AssetForm(c: Concept) {
    val existing = c.state.holdings.find { it.id == c.route.id }
    Gap(18)
    if (c.route.id.isNotEmpty() && existing == null) {
        Title("이 자산은 삭제됐어요")
        Gap(12)
        Secondary("돌아가기", onClick = c::back)
        return
    }
    val draft = c.route.draft.asset ?: AssetDraft(existing).also { c.route.draft.asset = it }
    var kind by draft.kind
    var name by draft.name
    var amountText by draft.amount
    var maturity by draft.maturity
    var dated by draft.dated
    var remind by draft.remind
    var deleting by draft.deleting
    val saving = c.vm.saving
    val focus = LocalFocusManager.current
    val requestPermission = rememberNotificationRequest(c)
    val title = name.trim().ifEmpty { kind.label }
    val amount = amountText.toLongOrNull()?.takeIf { it in (if (existing == null) 1L else 0L)..MAX_ASSET }
    val duplicate = c.state.holdings.any { it.id != existing?.id && it.name == title }
    val end = maturity.takeIf { dated && kind.matures }

    Title(if (existing == null) "지금 금액을 적어 주세요" else "금액을 확인하고 고쳐요")
    Gap(8)
    Note(if (existing == null) "금융사 앱에서 본 금액을 그대로 적으세요. 계좌를 연결하지 않고 이 휴대폰에만 저장해요."
        else "저장하면 오늘 확인한 금액으로 기록해요. 지난달까지 적은 금액은 그대로 남아요.")
    if (c.state.demo) Note("예시에만 반영돼요.", color = blue)
    Gap(16)
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in AssetKind.entries) {
            val selected = kind == option
            Box(Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) blue else wash)
                .selectable(selected, enabled = !saving, role = Role.RadioButton) { kind = option }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                Text(option.label, style = MaterialTheme.typography.titleSmall, color = if (selected) paper else ink)
            }
        }
    }
    Gap(16)
    val nameProblem = when {
        name.isNotBlank() && !validAssetName(title) -> "24자 이내로 적어 주세요. 계좌번호는 적지 마세요."
        duplicate -> "같은 이름의 자산이 있어요. 구분할 이름을 적어 주세요."
        else -> null
    }
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        OutlinedTextField(
            value = name, isError = nameProblem != null, onValueChange = { name = it.take(40) },
            label = { Text("이름 (선택)") }, placeholder = { Text(kind.label) }, singleLine = true, enabled = !saving,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next), shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("assetName"),
        )
    }
    Gap(6)
    Note(nameProblem ?: "예: 청년 적금, 비상금. 계좌번호는 적지 마세요.", color = if (nameProblem != null) danger else muted)
    Gap(12)
    ExpenseNumber(if (kind.debt) "남은 대출금" else if (kind == AssetKind.INVEST) "평가액" else "잔액", "원", "assetAmount", amountText, !saving, ImeAction.Done,
        if (amountText.isEmpty() || amount != null) null
        else if (existing == null) "1원부터 1조 원 미만까지 숫자로 적어 주세요." else "0원부터 1조 원 미만까지 숫자로 적어 주세요.",
    ) { amountText = it }
    Gap(6)
    if (amount != null && amount > 0) Note(listOfNotNull(koreanAmount(amount), existing?.let { item ->
        (amount - item.amount).takeIf { it != 0L }?.let { "적어 둔 금액보다 ${signedWon(it)}" }
    }).joinToString(" · "), color = blue)
    else Note(if (amount == 0L) "정리한 항목으로 옮기고 지난 기록은 남겨요." else "외화 자산은 원화로 바꿔 적어 주세요.")
    if (kind.matures) {
        Gap(8)
        ToggleRow("만기일 적기", if (kind.debt) "연장이나 상환을 준비할 수 있게 알려드려요." else "만기 뒤에는 이자가 줄 수 있어 미리 알려요.", dated) {
            focus.clearFocus()
            dated = it
        }
        if (dated) {
            DateField("만기일", maturity, c.state.today) { if (!saving) maturity = it }
            if (!c.state.demo) {
                ToggleRow("만기 알림", if (remind && !c.state.reminders) "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
                    else "일주일 전과 만기일 오전 9시 무렵에 알려드려요.", remind) {
                    focus.clearFocus()
                    remind = it
                    if (it && c.state.reminders) requestPermission()
                }
                if (remind && c.state.reminders) NotificationAccess(c)
            }
        }
    }
    if (existing != null) {
        val months = listOf(existing).months(c.state.currentMonth, 12).reversed().drop(1)
        if (months.isNotEmpty()) {
            Gap(18)
            Section("지난 기록")
            Gap(6)
            for ((month, _) in months) Note("${month.year}년 ${month.monthValue}월  ·  ${bankWon(existing.at(month)!!)}", Modifier.padding(vertical = 4.dp), ink)
        }
        Gap(12)
        TextAction("자산 삭제", danger = true) { if (!saving) deleting = true }
        if (deleting) AlertDialog(
            onDismissRequest = { deleting = false }, containerColor = paper,
            title = { Section("${existing.name} 항목을 삭제할까요?") },
            text = { Note("지난 기록도 함께 지워져서 월별 금액이 다시 계산돼요. 통장을 해지했다면 삭제하지 말고 금액을 0원으로 저장하세요.") },
            confirmButton = { TextAction("삭제", danger = true) {
                deleting = false
                c.vm.deleteHolding(existing.id) { c.back() }
            } },
            dismissButton = { TextAction("취소") { deleting = false } },
        )
    }
    Gap(24)
    val ready = amount != null && nameProblem == null && (!dated || !kind.matures || maturity != null)
    FixedAction {
        Primary(if (existing == null) "자산 저장" else "오늘 금액으로 저장", enabled = !saving && ready) {
            if (!ready || amount == null || c.vm.saving) return@Primary
            focus.clearFocus()
            val today = c.state.today
            val base = existing ?: Holding(UUID.randomUUID().toString(), kind, title, mapOf(c.state.currentMonth to amount), today)
            c.vm.saveHolding(base.copy(kind = kind, name = title, maturity = end, remind = remind && end != null).record(amount, today)) { c.back() }
        }
    }
}

/** Large balances are easy to mistype by a digit. "1억 2,000만 원" is easier to check than zeros. */
internal fun koreanAmount(amount: Long): String {
    val eok = amount / 100_000_000
    val man = amount % 100_000_000 / 10_000
    val rest = amount % 10_000
    val parts = listOfNotNull("%,d억".format(eok).takeIf { eok > 0 }, "%,d만".format(man).takeIf { man > 0 }, "%,d".format(rest).takeIf { rest > 0 })
    return parts.joinToString(" ").ifEmpty { "0" } + if (rest > 0) "원" else " 원"
}
