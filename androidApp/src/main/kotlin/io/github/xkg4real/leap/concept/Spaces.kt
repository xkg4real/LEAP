package io.github.xkg4real.leap.concept

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate

internal fun Space.metric(state: ConceptUiState) = metric(state, state.today).let { it.value to it.hint }

@Composable
internal fun Spaces(c: Concept) {
    val preferences = if (c.state.demo) null else LocalContext.current.getSharedPreferences("spaces", Context.MODE_PRIVATE)
    var settings by rememberSaveable { mutableStateOf(preferences?.getString("layout", null).orEmpty()) }
    val editing = c.editingSpaces
    val layout = remember(settings) { SpaceLayout.decode(settings) }
    SideEffect { c.hideSpaces(layout.hidden.map { it.title }.toSet()) }
    PageTitle("나의 공간", if (editing) "완료" else "편집") { c.editSpaces(!editing) }
    Swap(editing) { arranging -> if (arranging) {
        EditSpaces(layout) { updated ->
            if (updated == layout) c.feedback("공간을 하나 이상 표시해 주세요.")
            else {
                val before = settings
                fun save(value: String) {
                    settings = value
                    preferences?.edit { putString("layout", value) }
                }
                save(updated.encode())
                c.done("공간 배치를 바꿨어요") { save(before) }
            }
        }
    } else {
        val columns = if (roomy) 2 else 1
        layout.visible.chunked(columns).forEach { group ->
            // 설명이 한 줄이든 두 줄이든 나란한 두 카드의 높이를 맞춘다.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                group.forEach { space ->
                    Box(Modifier.weight(1f).fillMaxHeight(), propagateMinConstraints = true) {
                        Panel(top = 18, bottom = 18, onClick = { c.open(Page.SPACE_DETAIL, space.key) }, pressed = if (columns > 1) Pressed.ROW else Pressed.CARD,
                            around = Modifier.guided(space.title, 24.dp, across = 2.dp, along = 2.dp)) {
                            SpaceCard(c.state, space, layout.pinned == space)
                        }
                    }
                }
                if (group.size < columns) Spacer(Modifier.weight(1f))
            }
            Gap(12)
        }
        Panel(top = 8, bottom = 8) {
            Row(Modifier.fillMaxWidth()) {
                for ((page, icon) in listOf(Page.SUBS to "subs", Page.FIXED to "fixed", Page.BANK to "bank")) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button) { c.open(page) }.padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Mark(icon, 40)
                        Gap(6)
                        Text(page.label, color = ink, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        Gap(12)
        CustomSpaces(c)
    } }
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
                TextAction(if (pinned) "고정 해제" else "맨 앞에 고정", accessibilityLabel = item.title + if (pinned) " 고정 해제" else " 고정", flush = true) {
                    change(layout.pin(item.takeUnless { pinned }))
                }
                if (layout.moveUp(item) != layout) {
                    Gap(12)
                    TextAction("위로", accessibilityLabel = "${item.title} 위로") { change(layout.moveUp(item)) }
                }
            }
        }
    }
}

/** 외화는 아래 줄에 둔다. 한 줄에 이으면 좁은 카드에서 통화와 금액이 따로 떨어진다. */
@Composable
private fun SpaceAmount(value: String, of: Any, style: TextStyle) = Rolling(value, of, style) { amount ->
    val parts = amount.split(" + ", limit = 2)
    buildAnnotatedString {
        append(parts[0])
        if (parts.size > 1) withStyle(SpanStyle(fontSize = style.fontSize * .8f)) { append("\n+ ${parts[1]}") }
    }
}

@Composable
private fun SpaceCard(state: ConceptUiState, space: Space, pinned: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Mark(space.picture, 36)
        Gap(10)
        Text(space.title, color = ink, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        Symbol("next", 17, muted)
    }
    Gap(14)
    val (value, hint) = space.metric(state)
    SpaceAmount(value, space to state.book, MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold))
    Gap(2)
    // 반쪽 너비 카드의 한 줄은 열다섯 자 남짓이다. 더 길면 가운뎃점이 줄 끝에 남지 않게 그 자리에서 줄을 바꾼다.
    Note((if (pinned) listOf("고정", hint) else listOf(hint)).joinToString(" · ").let { text ->
        if (text.length > 15) text.replace(" · ", "\n") else text
    })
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
        val (value, hint) = space.metric(state)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mark(space.picture)
            Gap(12)
            Section(space.title)
        }
        Gap(14)
        SpaceAmount(value, state.book, MaterialTheme.typography.headlineMedium)
        Gap(2)
        Note(hint)
        Gap(10)
        Note(space.basis(state, state.today))
        Gap(6)
        LineItem("AI에게 묻기", space.prompt, icon = "chat", accent = true) { c.open(Page.ASSISTANT) }
    }
    if (metric) Gap(12)
    Panel(top = 8, bottom = 8) {
        if (space == Space.EXPENSE) {
            LineItem("구독", value = state.thisMonth.filterNot { it.fixed }.sums().text(), icon = "subs") { c.open(Page.SUBS) }
            LineItem("고정비", value = state.thisMonth.filter { it.fixed }.sums().text(), icon = "fixed") { c.open(Page.FIXED) }
            LineItem("이번 달 정기지출", icon = "calendar") { c.open(Page.MONEY) }
        } else {
            plans.sortedBy { it.on(state.currentMonth) }.forEach { plan ->
                val status = plan.status(LocalDate.ofEpochDay(state.today))
                LineItem(plan.label, "${plan.on(state.currentMonth)}일 · ${plan.kind.title} · $status",
                    bankWon(plan.amount), plan.kind.icon) { c.open(Page.BANK_FORM, "plan:${plan.id}") }
            }
            if (space == Space.SAVINGS) LineItem("예금·적금 잔액과 만기", "자산 공간에 적은 금액이에요.", icon = "deposit") {
                c.open(Page.SPACE_DETAIL, Space.ASSET.key)
            }
            if (space == Space.ASSET) LineItem("CMA 이체 일정 추가", "매월 옮길 날짜와 금액을 정해요.", icon = BankKind.CMA.icon) {
                c.open(Page.BANK_FORM, "new:${BankKind.CMA.name}")
            }
            LineItem("입출금 전체 보기", "다른 일정과 알림 확인", icon = "bank") { c.open(Page.BANK) }
        }
    }
    Gap(14)
    // 적어 둔 자산이 없으면 위의 카드에 '첫 자산 적기'가 있다.
    if (space == Space.ASSET) { if (state.holdings.isNotEmpty()) Primary("자산 추가") { c.open(Page.ASSET_FORM) } }
    else if (preset != null) Primary("${space.title} 일정 추가") { c.open(Page.BANK_FORM, "new:${preset.name}") }
    else if (!state.demo) Primary("정기지출 추가") { c.open(Page.EXPENSE) }
    Gap(18)
}
