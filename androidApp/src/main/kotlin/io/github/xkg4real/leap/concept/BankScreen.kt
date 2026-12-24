package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.*
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val BankKind.title get() = when (this) {
    BankKind.SALARY -> "월급"
    BankKind.SAVINGS -> "적금"
    BankKind.CMA -> "CMA"
    BankKind.TRANSFER -> "정기이체"
    BankKind.DEPOSIT -> "기타 입금"
    BankKind.WITHDRAWAL -> "기타 출금"
}

internal val BankKind.icon get() = when (this) {
    BankKind.SALARY, BankKind.DEPOSIT -> "income"
    BankKind.SAVINGS -> "savings"
    else -> "bank"
}

internal fun bankWon(amount: Long) = NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원"
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA)

@Composable
internal fun BankHome(c: Concept) {
    val state = c.state
    val plans = state.bankPlans
    if (plans.isEmpty() && c.vm.bankEvents.isEmpty()) return
    Panel(top = 6, bottom = 6) {
        val remaining = plans.count { it.checkedMonth != state.currentMonth.toString() }
        val summary = if (plans.isEmpty()) "입출금 알림에서 매월 일정을 찾아보세요"
            else "${state.month}월 일정 ${plans.size}건 · 미확인 ${remaining}건"
        LineItem("월급과 정기이체", summary, icon = "bank", accent = true) { c.open(Page.BANK) }
    }
    Gap(12)
}

@Composable
internal fun BankScreen(c: Concept, modifier: Modifier) {
    val state = c.state
    val plans = state.bankPlans
    val rows = c.vm.bankRows
    val access = detectionAccess(c, bank = true)
    val canRead = access != DetectionAccess.FAILED && access != DetectionAccess.LOADING
    var history by rememberSaveable { mutableStateOf(plans.isEmpty() && rows.isNotEmpty()) }
    val candidates = remember(rows, state.today) {
        rows.filter {
            it.previous != null && it.linked == null && it.similar == null && state.today - it.event.day in 0..34
        }.distinctBy { minOf(it.event.id, it.opposite?.id ?: it.event.id) }
    }
    var onlyRepeats by rememberSaveable { mutableStateOf(false) }
    val filtered = onlyRepeats && candidates.isNotEmpty()
    val planScroll = rememberLazyListState()
    val eventScroll = rememberLazyListState()
    LazyColumn(modifier.testTag("bank-feed"), state = if (history) eventScroll else planScroll,
        contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "bank-heading") {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Title("입출금", Modifier.weight(1f))
                    if (state.demo) TextAction("내 기록으로 돌아가기") { c.resumeLive() }
                    else TextAction("감지 설정") { c.open(Page.BANK_SETTINGS) }
                }
                Gap(6)
                Row(Modifier.selectableGroup().background(wash, RoundedCornerShape(20.dp)).padding(4.dp)) {
                    listOf("매월 일정", "입출금 내역").forEachIndexed { i, label ->
                        val selected = history == (i == 1)
                        val shape = RoundedCornerShape(16.dp)
                        Box(Modifier.weight(1f).clip(shape).background(if (selected) paper else wash)
                            .selectable(selected, role = Role.Tab) { history = i == 1 }
                            .heightIn(min = 48.dp).padding(6.dp), contentAlignment = Alignment.Center) {
                            Text(label, style = MaterialTheme.typography.titleSmall, color = if (selected) blue else muted)
                        }
                    }
                }
            }
        }
        if (history) {
            item(key = "status") {
                Column {
                    Panel(bottom = 16) {
                        Section(if (state.demo) "예시 입출금 알림" else when (access) {
                            DetectionAccess.FAILED -> "감지 기록 확인이 필요해요"
                            DetectionAccess.LOADING -> detectionSummary(c)
                            DetectionAccess.PAUSED -> "입출금 감지가 꺼져 있어요"
                            DetectionAccess.PERMISSION -> "알림 접근을 기다리고 있어요"
                            DetectionAccess.READY -> "선택한 앱 ${c.vm.journal.bankApps.size}개의 새 알림"
                        })
                        Gap(6)
                        Note(when {
                            access == DetectionAccess.FAILED -> "감지 설정에서 상태를 확인해 주세요. 직접 저장한 일정은 그대로예요."
                            !canRead -> "잠시만 기다려 주세요."
                            access == DetectionAccess.PAUSED || access == DetectionAccess.PERMISSION ->
                                "감지 설정에서 앱을 선택하고 알림 접근을 허용해 주세요. 이전에 저장한 알림만 볼 수 있어요."
                            rows.isEmpty() -> "표시할 입출금 알림이 없어요. 실제 거래는 거래내역에서 확인하세요."
                            else -> "알림을 보고 추정했어요. 내 계좌끼리 옮긴 돈은 한쪽만 일정으로 등록하세요."
                        })
                        if (candidates.isNotEmpty()) {
                            TextAction(if (filtered) "전체 알림 보기" else "반복 후보 ${candidates.size}건만 보기") {
                                onlyRepeats = !filtered
                            }
                        }
                        if (canRead && c.vm.journal.dismissed.any { it.startsWith("bank:") }) {
                            TextAction("숨긴 입출금 다시 보기") { c.vm.restoreBanks() }
                        }
                    }
                    if (canRead && rows.isEmpty() && !state.demo) {
                        Gap(12)
                        Secondary("예시 입출금 보기") { c.reset(Scenario.BANK) }
                    }
                }
            }
            items(if (filtered) candidates else rows, key = { "event-${it.event.id}" }) { BankReceipt(c, it) }
        } else {
            item(key = "bank-overview") { BankOverview(c) { history = true } }
            items(plans, key = { "plan-${it.id}" }) { plan ->
                val done = plan.checkedMonth == state.currentMonth.toString()
                val day = plan.on(state.currentMonth)
                val status = when {
                    done -> "확인 완료"
                    day < state.dayOfMonth -> "미확인"
                    day == state.dayOfMonth -> "오늘"
                    else -> "예정"
                }
                val hint = rows.firstOrNull {
                    it.similar?.id == plan.id && it.event.day >= state.currentMonth.atDay(1).toEpochDay()
                }
                Panel(top = 4, bottom = 4) {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).testTag("bank-plan-${plan.id}")
                        .clickable(role = Role.Button) { c.open(Page.BANK_FORM, "plan:${plan.id}") }) {
                        LineItem(plan.label, "${day}일 · ${plan.kind.title} · $status", bankWon(plan.amount), icon = plan.kind.icon,
                            valueColor = if (done) mint else ink)
                        if (!done && hint != null) {
                            Note("${date(hint.event.day, c.state.today)}에 비슷한 알림이 왔어요. 거래를 확인해 주세요.",
                                Modifier.padding(bottom = 12.dp), color = blue)
                        }
                    }
                }
            }
            if (state.demo && plans.isNotEmpty()) item {
                Secondary("AI에게 묻기") { c.open(Page.ASSISTANT) }
            }
            if (plans.isEmpty() && !state.demo) item {
                Secondary("예시 입출금 보기") { c.reset(Scenario.BANK) }
            }
        }
    }
}

@Composable
private fun BankOverview(c: Concept, openHistory: () -> Unit) {
    val state = c.state
    val plans = state.bankPlans
    Panel(top = if (plans.isEmpty()) 20 else 8, bottom = if (plans.isEmpty()) 18 else 10) {
        if (plans.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("월급부터 적금까지\n한눈에 관리해요", Modifier.weight(1f))
                if (roomy) CalendarMark(state.dayOfMonth)
            }
            Gap(10)
            Note("월급일과 적금 납입일, CMA 이체일을 기록하세요. 허용한 앱의 입출금 알림에서도 일정을 찾을 수 있어요.")
        } else {
            val checked = plans.count { it.checkedMonth == state.currentMonth.toString() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Section("${state.month}월 확인  $checked / ${plans.size}건", Modifier.weight(1f))
                TextAction("일정 추가") { c.open(Page.BANK_FORM) }
            }
            Gap(6)
            LinearProgressIndicator(progress = { checked.toFloat() / plans.size },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = mint, trackColor = wash, drawStopIndicator = {})
            Gap(12)
            for ((kind, group) in plans.groupBy { it.kind }.toSortedMap()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Note("${kind.title} 예정", Modifier.weight(1f))
                    Text(bankWon(group.sumOf { it.amount }), style = MaterialTheme.typography.titleMedium, color = ink)
                }
            }
            Gap(8)
            Note("예정 금액은 정기지출 합계에서 제외해요.")
        }
        if (c.vm.bankEvents.isNotEmpty()) {
            Gap(6)
            LineItem("알림에서 일정 찾기", "최근 입출금 알림 ${c.vm.bankEvents.size}건", icon = "bank", accent = true, onClick = openHistory)
        }
        if (plans.isEmpty()) {
            Gap(16)
            Primary("일정 추가") { c.open(Page.BANK_FORM) }
        }
    }
}

@Composable
private fun BankReceipt(c: Concept, row: BankRow) {
    val event = row.event
    val direction = if (event.incoming) "입금" else "출금"
    val kind = when (event.kind) {
        BankKind.TRANSFER -> "이체"
        BankKind.DEPOSIT, BankKind.WITHDRAWAL -> "일반"
        else -> event.kind.title
    }
    val time = clock.format(Instant.ofEpochMilli(event.atMillis).atZone(ZoneId.systemDefault()))
    Panel(top = 6, bottom = 14) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note("${date(event.day, c.state.today)} $time · ${bankSources[event.source] ?: "금융 앱"}", Modifier.weight(1f))
            TextAction("숨기기", accessibilityLabel = "$kind $direction ${bankWon(event.amount)} 알림 숨기기") {
                c.vm.hideBank(event)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mark(if (event.source == "com.hanabank.oqf") "hana" else event.kind.icon, 36)
            Gap(10)
            Column(Modifier.weight(1f)) {
                Note("$kind $direction", color = if (event.incoming) mint else blue)
                Section(bankWon(event.amount))
            }
            val plan = row.linked ?: row.similar
            TextAction(when {
                row.linked != null -> "일정 보기"
                plan != null -> "일정 대조"
                else -> "일정 등록"
            }) {
                c.open(Page.BANK_FORM, when {
                    row.similar != null -> "match:${event.id}"
                    plan != null -> "plan:${plan.id}"
                    else -> "event:${event.id}"
                })
            }
        }
        row.previous?.let {
            Gap(10)
            Note("매월 반복 추정 · ${date(it.day, c.state.today)}에도 ${bankWon(it.amount)}", color = mint)
        }
        row.opposite?.let {
            Gap(8)
            Note("같은 금액의 ${if (it.incoming) "입금" else "출금"} 알림이 2분 안에 왔어요. 한 번의 이체인지 확인하세요.")
        }
        row.similar?.let {
            Gap(8)
            Note("‘${it.label}’ 일정과 비슷해요. 다른 거래라면 매월 일정에서 따로 추가하세요.")
        }
    }
}
