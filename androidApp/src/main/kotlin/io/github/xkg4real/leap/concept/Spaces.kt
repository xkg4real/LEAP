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

internal val Space.color get() = when (this) {
    Space.EXPENSE -> Color(0xFF3978DE)
    Space.BANK -> Color(0xFF16866B)
    Space.SAVINGS -> Color(0xFF168A92)
    Space.ASSET -> Color(0xFF425B86)
}

internal fun Space.metric(state: ConceptUiState) = metric(state, state.today).let { it.value to it.hint }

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
                    change(layout.pin(item.takeUnless { pinned }))
                }
                if (layout.moveUp(item) != layout) {
                    TextAction("위로", accessibilityLabel = "${item.title} 위로") { change(layout.moveUp(item)) }
                }
            }
        }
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
    val preset = space.preset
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
        Note(space.basis(state, state.today))
        Gap(8)
        LineItem("AI에게 묻기", "${space.title} 공간에서만 답변", icon = "chat", accent = true) {
            c.open(Page.ASSISTANT, space.key)
        }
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
    else if (preset != null) Primary("${space.title} 일정 추가") { c.open(Page.BANK_FORM, "new:${preset.name}") }
    else if (!state.demo) Primary("정기지출 추가") { c.open(Page.EXPENSE) }
    Gap(18)
}
