package io.github.xkg4real.leap.concept

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.text

internal enum class Space(val key: String, val title: String, val icon: String, val color: Color, val preset: BankKind?) {
    EXPENSE("expense", "정기지출", "receipt", Color(0xFF3978DE), null),
    BANK("bank", "수입·이체", "income", Color(0xFF16866B), BankKind.SALARY),
    SAVINGS("savings", "예·적금", "savings", Color(0xFF168A92), BankKind.SAVINGS),
    ASSET("asset", "자산", "bank", Color(0xFF425B86), BankKind.CMA);

    fun plans(state: ConceptUiState) = state.bankPlans.filter {
        when (it.kind) {
            BankKind.SAVINGS -> this == SAVINGS
            BankKind.CMA -> this == ASSET
            else -> this == BANK
        }
    }
}

// Only the four built-in keys are eligible for plain display preferences. No user labels or amounts.
internal data class SpaceLayout(
    val order: List<Space> = Space.entries,
    val hidden: Set<Space> = emptySet(),
    val pinned: Space? = null,
) {
    val visible get() = (listOfNotNull(pinned) + order).distinct().filterNot { it in hidden }

    fun toggle(item: Space) = when {
        item in hidden -> copy(hidden = hidden - item)
        visible.size == 1 -> this
        else -> copy(hidden = hidden + item, pinned = pinned?.takeUnless { it == item })
    }

    fun moveUp(item: Space): SpaceLayout {
        val previous = visible.getOrNull(visible.indexOf(item) - 1) ?: return this
        if (previous == pinned) return this
        return copy(order = order.toMutableList().apply {
            remove(item)
            add(indexOf(previous), item)
        })
    }

    fun encode() = order.joinToString(",") {
        (if (it == pinned) "+" else if (it in hidden) "-" else "") + it.key
    }

    companion object {
        fun decode(value: String): SpaceLayout {
            val keys = value.split(",")
            val items = keys.map { key ->
                Space.entries.find { it.key == key.trimStart('+', '-') } ?: return SpaceLayout()
            }
            if (items.size != Space.entries.size || items.toSet().size != items.size) return SpaceLayout()
            val hidden = items.filterIndexed { index, _ -> keys[index].startsWith("-") }.toSet()
            if (hidden.size == items.size) return SpaceLayout()
            return SpaceLayout(items, hidden, items.getOrNull(keys.indexOfFirst { it.startsWith("+") }))
        }
    }
}

@Composable
internal fun Spaces(c: Concept) {
    val preferences = if (c.state.demo) null else LocalContext.current.getSharedPreferences("spaces", Context.MODE_PRIVATE)
    var settings by rememberSaveable { mutableStateOf(preferences?.getString("layout", null).orEmpty()) }
    var editing by rememberSaveable { mutableStateOf(false) }
    val layout = remember(settings) { SpaceLayout.decode(settings) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Title("나의 공간", Modifier.weight(1f))
        TextAction(if (editing) "완료" else "편집") { editing = !editing }
    }
    if (editing) {
        EditSpaces(layout) { updated ->
            if (updated == layout) c.feedback("공간을 하나 이상 표시해 주세요.")
            else {
                val before = settings
                fun save(value: String) {
                    settings = value
                    preferences?.edit { putString("layout", value) }
                }
                save(updated.encode())
                c.feedback("공간 배치를 바꿨어요") { save(before) }
            }
        }
    } else {
        val columns = if (roomy) 2 else 1
        layout.visible.chunked(columns).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                group.forEach { space ->
                    Box(Modifier.weight(1f)) {
                        Panel(top = 16, bottom = 16, onClick = { c.open(Page.SPACE_DETAIL, space.key) }) {
                            SpaceMetric(c.state, space, layout.pinned == space, opens = true)
                        }
                    }
                }
                if (group.size < columns) Spacer(Modifier.weight(1f))
            }
            Gap(10)
        }
        Panel(top = 4, bottom = 4) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Page.SUBS, Page.FIXED, Page.BANK).forEach { page ->
                    TextAction(page.label) { c.open(page) }
                }
            }
        }
        Gap(12)
        CustomSpaces(c)
    }
    Gap(18)
}

@Composable
private fun EditSpaces(layout: SpaceLayout, change: (SpaceLayout) -> Unit) {
    Panel {
        Section("공간 표시 순서")
        Gap(6)
        Note("한 공간을 맨 앞에 고정할 수 있어요. 숨겨도 기록과 계산에는 영향을 주지 않아요.")
        (layout.visible + layout.hidden).forEach { item ->
            val visible = item !in layout.hidden
            val pinned = layout.pinned == item
            ToggleRow(item.title, if (pinned) "맨 앞에 고정" else null, visible) { change(layout.toggle(item)) }
            if (visible) Row {
                TextAction(if (pinned) "고정 해제" else "맨 앞에 고정", accessibilityLabel = item.title + if (pinned) " 고정 해제" else " 고정") {
                    change(layout.copy(pinned = if (pinned) null else item))
                }
                if (layout.moveUp(item) != layout) {
                    TextAction("위로", accessibilityLabel = "${item.title} 위로") { change(layout.moveUp(item)) }
                }
            }
        }
    }
}

private fun BankPlan.income() = kind == BankKind.SALARY || kind == BankKind.DEPOSIT

/** Deposits and savings typed into 자산. Null when none are held, so the card falls back to this month's payments. */
internal fun ConceptUiState.savingsBalance() = holdings
    .filter { it.amount > 0 && (it.kind == AssetKind.DEPOSIT || it.kind == AssetKind.SAVINGS) }
    .takeIf { it.isNotEmpty() }?.sumOf { it.amount }

internal fun Space.metric(state: ConceptUiState): Pair<String, String> {
    val plans = plans(state)
    val checked = plans.filter { it.checkedMonth == state.currentMonth.toString() }
    return when (this) {
        Space.EXPENSE -> state.thisMonth.sums().text() to
            if (state.expenses.isEmpty()) "등록한 지출이 없어요" else "이번 달 일정 ${state.thisMonth.size}건"
        Space.BANK -> bankWon(plans.filter { it.income() }.sumOf { it.amount }) to
            if (plans.isEmpty()) "등록한 일정이 없어요" else "입금 예정액 · 전체 ${plans.size}건"
        Space.SAVINGS -> {
            val paid = "납입 확인 ${checked.size}/${plans.size}건".takeIf { plans.isNotEmpty() }
            state.savingsBalance()?.let { bankWon(it) to listOfNotNull("직접 적은 금액", paid).joinToString(" · ") }
                ?: (bankWon(checked.sumOf { it.amount }) to (paid ?: "등록한 일정이 없어요"))
        }
        Space.ASSET -> state.holdings.net(state.currentMonth)?.let { net ->
            bankWon(net) to if (state.holdings.any { it.kind.debt && it.amount > 0 }) "직접 적은 순자산" else "직접 적은 자산 합계"
        } ?: (bankWon(checked.sumOf { it.amount }) to if (plans.isEmpty()) "적은 자산이 없어요" else "CMA 이체 확인 ${checked.size}건")
    }
}

@Composable
private fun SpaceMetric(state: ConceptUiState, space: Space, pinned: Boolean, opens: Boolean) {
    val accent = if (backdrop.luminance() < .25f) blue else space.color
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).background(accent.copy(alpha = .12f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) { Symbol(space.icon, 20, accent) }
        Gap(8)
        Text(space.title, color = ink, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (opens) Symbol("next", 16, muted)
    }
    Gap(14)
    val (value, hint) = space.metric(state)
    AnimatedContent(value, label = "공간 금액") { amount ->
        Text(amount, color = ink, style = if (amount.length > 10) MaterialTheme.typography.titleSmall
            else MaterialTheme.typography.titleLarge)
    }
    Gap(4)
    Note(if (pinned) "고정 · $hint" else hint)
}

@Composable
internal fun SpaceDetail(c: Concept) {
    val space = Space.entries.firstOrNull { it.key == c.route.id } ?: return
    val state = c.state
    val plans = space.plans(state)
    val balance = state.savingsBalance()
    Gap(6)
    if (space == Space.ASSET) {
        Assets(c)
        Gap(12)
    }
    // Once balances are recorded, the monthly transfer is a detail below them. Without either, 첫 자산 적기 says enough.
    val metric = space != Space.ASSET || state.holdings.isEmpty() && plans.isNotEmpty()
    if (metric) Panel {
        SpaceMetric(state, space, pinned = false, opens = false)
        Gap(12)
        Note(when (space) {
            Space.EXPENSE -> "이번 달 등록한 구독료와 고정비의 합계예요."
            Space.BANK -> "월급과 기타 입금 일정만 더했어요. 이체와 출금은 따로 확인하세요."
            Space.SAVINGS -> if (balance == null) "이번 달 적금 일정 중 직접 납입을 확인한 금액이에요."
                else "자산에 직접 적은 예금과 적금의 합계예요." + if (plans.isEmpty()) "" else " 이번 달에 확인한 납입액은 " +
                    "${bankWon(plans.filter { it.checkedMonth == state.currentMonth.toString() }.sumOf { it.amount })}이에요."
            Space.ASSET -> "이번 달 직접 확인한 CMA 이체만 더했어요. 잔액과 평가액은 은행이나 증권사에서 확인하세요."
        })
        Gap(8)
        LineItem("AI에게 묻기", when (space) {
            Space.EXPENSE -> "이번 달 정기지출 얼마야?"
            Space.BANK -> "월급 300만원 25일"
            Space.SAVINGS -> "적금 납입일 알려줘"
            Space.ASSET -> "예금 500만원 있어"
        }, icon = "chat", accent = true) { c.open(Page.ASSISTANT) }
    }
    if (metric) Gap(12)
    Panel(top = 8, bottom = 8) {
        if (space == Space.EXPENSE) {
            LineItem("구독", value = state.thisMonth.filterNot { it.fixed }.sums().text(), icon = "subs") { c.open(Page.SUBS) }
            LineItem("고정비", value = state.thisMonth.filter { it.fixed }.sums().text(), icon = "fixed") { c.open(Page.FIXED) }
            LineItem("이번 달 정기지출", icon = "calendar") { c.open(Page.MONEY) }
        } else {
            plans.sortedBy { it.on(state.currentMonth) }.forEach { plan ->
                val status = if (plan.checkedMonth == state.currentMonth.toString()) "확인 완료"
                    else if (plan.on(state.currentMonth) <= state.dayOfMonth) "미확인" else "예정"
                LineItem(plan.label, "${plan.on(state.currentMonth)}일 · ${plan.kind.title} · $status",
                    bankWon(plan.amount), space.icon) { c.open(Page.BANK_FORM, "plan:${plan.id}") }
            }
            if (space == Space.SAVINGS) LineItem("예금·적금 잔액과 만기", "자산 공간에 적은 금액이에요.", icon = "bank") {
                c.open(Page.SPACE_DETAIL, Space.ASSET.key)
            }
            LineItem("입출금 전체 보기", "다른 일정과 알림 확인", icon = "history") { c.open(Page.BANK) }
        }
    }
    Gap(14)
    if (space == Space.ASSET) Secondary("CMA 이체 일정 추가") { c.open(Page.BANK_FORM, "new:${BankKind.CMA.name}") }
    else if (space.preset != null) Primary("${space.title} 일정 추가") { c.open(Page.BANK_FORM, "new:${space.preset.name}") }
    else if (!state.demo) Primary("정기지출 추가") { c.open(Page.EXPENSE) }
    Gap(18)
}
