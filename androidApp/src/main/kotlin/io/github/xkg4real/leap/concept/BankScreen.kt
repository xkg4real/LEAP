package io.github.xkg4real.leap.concept

import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.date.LocalDate
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun bankWon(amount: Long) = NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원"
private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.KOREA)

@Composable
internal fun BankHome(c: Concept) {
    val state = c.state
    val plans = state.bankPlans
    if (plans.isEmpty() && c.vm.bankEvents.isEmpty()) return
    Panel(top = 8, bottom = 8) {
        val remaining = plans.count { !it.confirmed(state.currentMonth) }
        val summary = if (plans.isEmpty()) "입출금 알림에서 매월 일정을 찾아보세요"
            else "${state.month}월 일정 ${plans.size}건 · 미확인 ${remaining}건"
        LineItem("월급과 정기이체", summary, icon = "bank", accent = true) { c.open(Page.BANK) }
    }
    Gap(12)
}

@Composable
internal fun BankScreen(c: Concept, modifier: Modifier) {
    val state = c.state
    // 목표에서 미확정 예약을 열면 해당 건부터 보여 준다. 확인 직후에도 같은 줄이 제자리에 남는다.
    val plans = remember(state.bankPlans, c.route.id) {
        if (c.route.id.isEmpty()) state.bankPlans else state.bankPlans.sortedByDescending { it.id == c.route.id }
    }
    val rows = c.vm.bankRows
    val access = detectionAccess(c, bank = true)
    val canRead = access != DetectionAccess.FAILED && access != DetectionAccess.LOADING
    val apps = c.vm.journal.bankApps
    val activeRows = remember(rows, access, apps, state.demo) {
        when {
            access != DetectionAccess.READY -> emptyList()
            state.demo -> rows
            else -> rows.filter { it.event.source in apps }
        }
    }
    val today = LocalDate.ofEpochDay(state.today)
    val reviews = remember(access, activeRows, plans, today, state.tasks) {
        if (access == DetectionAccess.READY) transferReviews(activeRows, plans, today, state.tasks) else emptyMap()
    }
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
        contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "bank-heading") {
            Column {
                if (state.demo) PageTitle("입출금", "내 기록으로 돌아가기") { c.resumeLive() }
                else PageTitle("입출금", "감지 설정") { c.open(Page.BANK_SETTINGS) }
                PillTabs(listOf(false to "매월 일정", true to "입출금 내역"), history) { history = it }
            }
        }
        if (history) {
            item(key = "status") {
                Column {
                    Panel(bottom = 20) {
                        Section(if (state.demo) "예시 입출금 알림" else when (access) {
                            DetectionAccess.FAILED -> "감지 기록 확인이 필요해요"
                            DetectionAccess.LOADING -> detectionSummary(c)
                            DetectionAccess.PAUSED, DetectionAccess.NONE -> "입출금 감지가 꺼져 있어요"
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
                            TextAction(if (filtered) "전체 알림 보기" else "반복 후보 ${candidates.size}건만 보기", flush = true) {
                                onlyRepeats = !filtered
                            }
                        }
                        if (canRead && c.vm.journal.dismissed.any { it.startsWith("bank:") }) {
                            TextAction("숨긴 입출금 다시 보기", flush = true) { c.vm.restoreBanks() }
                        }
                    }
                    if (canRead && rows.isEmpty() && !state.demo) {
                        Gap(12)
                        Secondary("예시 입출금 보기") { c.reset(Scenario.BANK) }
                    }
                }
            }
            items(if (filtered) candidates else rows, key = { "event-${it.event.id}" }) {
                // 후보만 추리면 남는 카드가 제자리로 올라온다.
                Box(Modifier.animateItem(tween(160), spring(1f, 400f, IntOffset.VisibilityThreshold), tween(80))) { BankReceipt(c, it) }
            }
        } else {
            item(key = "bank-overview") { BankOverview(c) { history = true } }
            if (plans.isNotEmpty()) item(key = "plans") {
                Panel(top = 8, bottom = 8) {
                    for (plan in plans) {
                        val done = plan.confirmed(state.currentMonth)
                        val day = plan.on(state.currentMonth)
                        val review = reviews[plan.id]
                        // 출금 일정은 출처까지 확인한 대조 결과만 쓴다. 수동 일정에 같은 금액의 알림을 붙이지 않는다.
                        val hint = if (plan.reviewableTransfer) null else activeRows.firstOrNull {
                            it.similar?.id == plan.id && it.event.day in state.currentMonth.atDay(1).toEpochDay()..state.today
                        }
                        Column(Modifier.fillMaxWidth().testTag("bank-plan-${plan.id}")
                            .clickable(null, PressPlate(), role = Role.Button) { c.open(Page.BANK_FORM, "plan:${plan.id}") }) {
                            LineItem(plan.label, "${day}일 · ${plan.kind.title} · ${plan.status(today)}", bankWon(plan.amount), icon = plan.kind.icon,
                                arrow = true, valueColor = if (done) mint else ink)
                            if (!done && review == null && hint != null) {
                                Note("${date(hint.event.day, c.state.today)}에 비슷한 알림이 왔어요. 거래를 확인해 주세요.",
                                    Modifier.padding(start = 54.dp, bottom = 12.dp), color = blue)
                            }
                        }
                        if (review != null) {
                            val check = state.tasks.singleOrNull {
                                !it.done && it.ideaKey == plan.reviewKey && it.nextDue(state.today) == review.dueDay
                            }
                            ReviewNotices(plan, review, state.today,
                                openReview = check?.let { { c.open(Page.TASKS, it.id) } },
                            ) {
                                onlyRepeats = false
                                history = true
                            }
                        }
                        BankHandoff(c, plan)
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
private fun ReviewNotices(
    plan: BankPlan, review: PlanReview, today: Long, openReview: (() -> Unit)?, openHistory: () -> Unit,
) {
    val notices = review.notices
    var expanded by remember(plan, review) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(start = if (compact) 0.dp else 54.dp, bottom = 8.dp)) {
        val due = date(review.dueDay, today)
        val summary = when (review.status) {
            PlanReviewStatus.PREVIOUS_AMOUNT -> {
                val amount = notices.single().amount
                val difference = if (amount < plan.amount) "${bankWon(plan.amount - amount)} 적어요"
                    else "${bankWon(amount - plan.amount)} 많아요"
                "이전 금액 ${bankWon(amount)}의 출금 알림이 있어요. 예정액보다 $difference."
            }
            PlanReviewStatus.EXPECTED_AMOUNT -> "예정액과 같은 출금 알림이 있어요. 이 일정의 거래인지 확인해 주세요."
            PlanReviewStatus.MULTIPLE -> "비슷한 출금 알림이 ${notices.size}건 있어요. 같은 거래의 알림일 수 있어요."
            PlanReviewStatus.UNCLEAR -> "어느 일정의 출금인지 구분하기 어려워요. 은행에서 거래내역을 확인하세요."
            PlanReviewStatus.NO_MATCH -> "대조할 출금 알림이 없어요. 실제 출금 여부는 은행에서 확인하세요."
        }
        Note("$due 예정 · $summary", color = blue)
        if (expanded) {
            Gap(8)
            Note("예정액 · ${bankWon(plan.amount)}", color = ink)
            for (event in notices.take(3)) {
                val time = clock.format(Instant.ofEpochMilli(event.atMillis).atZone(ZoneId.systemDefault()))
                Note("${date(event.day, today)} $time · ${bankSources[event.source] ?: "금융 앱"} · ${bankWon(event.amount)}")
            }
            if (notices.size > 3) TextAction("입출금 내역 전체 보기", flush = true, onClick = openHistory)
            Gap(8)
            Note("출금 알림만으로 납입 여부를 확인할 수 없어요.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (notices.isNotEmpty()) {
                val label = if (expanded) "대조 내역 접기" else "출금 알림 대조하기"
                TextAction(label, accessibilityLabel = "${plan.label} $label", flush = true) { expanded = !expanded }
            }
            if (openReview != null) TextAction("점검 보기", accessibilityLabel = "${plan.label} 점검 보기", onClick = openReview)
        }
    }
}

@Composable
private fun BankOverview(c: Concept, openHistory: () -> Unit) {
    val state = c.state
    val plans = state.bankPlans
    Panel(bottom = if (plans.isEmpty()) 20 else 12) {
        if (plans.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Title("월급부터 적금까지\n한눈에 관리해요", Modifier.weight(1f))
                if (roomy) CalendarMark(state.dayOfMonth)
            }
            Gap(10)
            Note("월급일과 적금 납입일, CMA 이체일을 기록하세요. 허용한 앱의 입출금 알림에서도 일정을 찾을 수 있어요.")
        } else {
            val checked = plans.count { it.confirmed(state.currentMonth) }
            Section("${state.month}월 확인  $checked / ${plans.size}건", "일정 추가") { c.open(Page.BANK_FORM) }
            Gap(12)
            val ratio = checked.toFloat() / plans.size
            val length = rememberLength(ratio, state.book)
            LinearProgressIndicator(progress = { length.value },
                modifier = Modifier.reached(ratio).fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = mint, trackColor = wash, gapSize = 0.dp, drawStopIndicator = {})
            Gap(12)
            for ((kind, group) in plans.groupBy { it.kind }.toSortedMap()) {
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Note("${kind.title} 예정", Modifier.weight(1f))
                    Text(bankWon(group.sumOf { it.amount }), style = MaterialTheme.typography.titleMedium, color = ink)
                }
            }
            Gap(8)
            Note("예정 금액은 정기지출 합계에서 제외해요.")
            Gap(if (c.vm.bankEvents.isEmpty()) 8 else 4)
        }
        if (c.vm.bankEvents.isNotEmpty()) {
            LineItem("알림에서 일정 찾기", "최근 입출금 알림 ${c.vm.bankEvents.size}건", icon = "search", accent = true, onClick = openHistory)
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
    Panel(top = 6, bottom = 16) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note("${date(event.day, c.state.today)} $time · ${bankSources[event.source] ?: "금융 앱"}", Modifier.weight(1f))
            TextAction("숨기기", accessibilityLabel = "$kind $direction ${bankWon(event.amount)} 알림 숨기기", flush = true) {
                c.vm.hideBank(event)
            }
        }
        val plan = row.linked ?: row.similar
        val open = @Composable {
            TextAction(when {
                row.linked != null -> "일정 보기"
                plan != null -> "일정 대조"
                else -> "일정 등록"
            }, flush = true) {
                c.open(Page.BANK_FORM, when {
                    row.similar != null -> "match:${event.id}"
                    plan != null -> "plan:${plan.id}"
                    else -> "event:${event.id}"
                })
            }
        }
        val name = @Composable { Note("$kind $direction", color = if (event.incoming) mint else blue) }
        if (compact) {
            // 나란히 두면 금액이 숫자 가운데에서 끊긴다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mark(event.kind.icon)
                Gap(12)
                name()
            }
            Section(bankWon(event.amount))
            open()
        } else Row(verticalAlignment = Alignment.CenterVertically) {
            Mark(event.kind.icon)
            Gap(12)
            Column(Modifier.weight(1f)) {
                name()
                Section(bankWon(event.amount))
            }
            open()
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
