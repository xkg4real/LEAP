package io.github.xkg4real.leap.concept

import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.PersistableBundle
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.followup.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.launch

private val fullDate = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
private fun reviewDay(day: Long) = LocalDate.ofEpochDay(day).format(fullDate)
private val fullTime = DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm", Locale.KOREAN)
private fun reviewTime(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(fullTime)

@Composable
internal fun ServiceScreen(c: Concept) {
    var selectedId by rememberSaveable(c.route.id) { mutableStateOf(c.route.id) }
    Gap(24)
    Title("어떤 구독을 해지하나요?")
    Gap(8)
    Note("서비스와 결제처에 맞는 해지 방법을 알려드려요.")
    Gap(20)
    subscriptionServices.forEach { service ->
        LineItem(service.name, icon = service.id) { selectedId = service.id }
    }
    Gap(24)
    val selected = subscriptionServices.find { it.id == selectedId }
    if (selected != null) {
        BillingSheet(selected, current = null, dismiss = { selectedId = "" }) {
            selectedId = ""
            c.open(Page.GUIDE, selected.id, it)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BillingSheet(
    service: SubscriptionService,
    current: BillingChannel?,
    dismiss: () -> Unit,
    select: (BillingChannel) -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = dismiss, sheetState = sheet, containerColor = paper,
        modifier = Modifier.semantics { paneTitle = "결제처 선택" },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
        ) {
            Section("어디에서 결제했나요?")
            Gap(8)
            Note("${service.name} 영수증에 표시된 결제처를 선택하세요.")
            Gap(12)
            service.routes.forEach { route ->
                LineItem(
                    route.channel.label,
                    value = if (current == route.channel) "선택됨" else null,
                    accent = true,
                ) {
                    scope.launch {
                        sheet.hide()
                        select(route.channel)
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceHeading(service: SubscriptionService, caption: String? = null) {
    Gap(24)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Mark(service.id, size = 48)
        Column(Modifier.weight(1f)) {
            Title(service.name, Modifier.joinName())
            if (caption != null) Note(caption)
        }
    }
}

@Composable
internal fun GuideScreen(c: Concept) {
    val service = subscriptionServices.find { it.id == c.route.id } ?: return MissingRecord(c)
    var channel by rememberSaveable(c.route.id, c.route.channel) {
        mutableStateOf(c.route.channel ?: BillingChannel.UNKNOWN)
    }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val route = service.routes.find { it.channel == channel } ?: return MissingRecord(c)
    ServiceHeading(service)
    Gap(16)
    LineItem("결제처", subtitle = channel.label, value = "변경") { choosing = true }
    Rule()
    Gap(22)
    Column(Modifier.fillMaxWidth().animateContentSize(tween(180))) {
        Section(if (channel == BillingChannel.UNKNOWN) "결제처 찾기" else "해지 순서")
        route.steps.forEachIndexed { index, step ->
            Gap(14)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${index + 1}", style = MaterialTheme.typography.titleMedium, color = blue)
                Text(step, style = MaterialTheme.typography.bodyLarge, color = ink, modifier = Modifier.weight(1f))
            }
        }
    }
    GuideLink(c, route)
    Gap(16)
    if (choosing) {
        BillingSheet(service, channel, dismiss = { choosing = false }) {
            choosing = false
            channel = it
        }
    }
    when {
        c.fromReview -> FixedAction { Primary("기록으로 돌아가기") { c.back() } }
        channel == BillingChannel.UNKNOWN -> FixedAction { Primary("결제처 다시 선택") { choosing = true } }
        else -> {
            Note(if (c.state.demo) "해지는 결제처에서 직접 신청해요. 여기서는 예시 날짜로 기록만 남길 수 있어요."
                else "결제처에서 해지 신청을 마친 뒤 날짜를 기록하세요. 이 앱은 해지나 환불을 대신 신청하지 않아요.")
            FixedAction { Primary("해지 신청 기록하기") { c.open(Page.FORM, service.id, channel) } }
        }
    }
    Gap(24)
}

/** 공용 목록의 고정 주소만 연다. 외부 앱에서 돌아와도 해지를 추정하거나 기록을 추가하지 않는다. */
@Composable
private fun GuideLink(c: Concept, route: CancelRoute) {
    val uri = route.url?.let(Uri::parse) ?: return
    if (uri.scheme != "https" || uri.host.isNullOrBlank() || uri.userInfo != null) return
    val context = LocalContext.current
    Gap(24)
    Secondary(route.linkLabel) {
        val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            c.feedback("링크를 열 브라우저가 없어요. 위 안내를 참고해 주세요.")
        } catch (_: SecurityException) {
            c.feedback("이 기기에서 링크를 열 수 없어요. 위 안내를 참고해 주세요.")
        }
    }
    Gap(8)
    Note("실제 결제처 사이트에서 열려요 · ${uri.host}")
}

@Composable
internal fun FormScreen(c: Concept) {
    val editing = c.route.channel == null
    val existing = if (editing) c.state.records.find { it.id == c.route.id } else null
    if (editing && existing?.outcome != Outcome.WAITING) return MissingRecord(c)
    val service = existing?.service ?: subscriptionServices.find { it.id == c.route.id } ?: return MissingRecord(c)
    val channel = existing?.channel ?: c.route.channel ?: return MissingRecord(c)
    if (channel == BillingChannel.UNKNOWN || service.routes.none { it.channel == channel }) return MissingRecord(c)
    val today = c.state.today
    val id = rememberSaveable(c.route.id, channel) { existing?.id ?: UUID.randomUUID().toString() }
    var requested by rememberSaveable(id) { mutableLongStateOf(existing?.requestedDay ?: today) }
    var due by rememberSaveable(id) { mutableStateOf(existing?.dueDay ?: c.route.draft.due) }
    var remind by rememberSaveable(id) { mutableStateOf(existing?.remind ?: false) }
    val error = when {
        requested > today -> "신청일은 오늘까지 선택할 수 있어요."
        (due ?: requested) < requested -> "결제 예정일은 신청일과 같거나 늦어야 해요."
        else -> null
    }

    ServiceHeading(service, channel.label)
    Gap(24)
    Note(if (c.state.demo) "체험 기준일 · ${reviewDay(today)}" else "오늘 · ${reviewDay(today)}")
    DateField("해지 신청일", requested, today) { requested = it }
    Rule()
    DateField("다음 결제 예정일", due, today) { due = it }
    if (error != null) {
        Note(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = danger)
    } else {
        Note("해지 전에 예정돼 있던 다음 결제일을 선택해 주세요. 지난 날짜도 선택할 수 있어요.")
    }
    Gap(24)
    Rule()
    val requestPermission = rememberNotificationRequest(c)
    ToggleRow("결제일 알림", when {
        remind && !c.state.reminders -> "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
        c.state.demo -> "체험용 설정으로 실제 알림은 울리지 않아요."
        else -> "확인일 오전 9시 무렵에 한 번 알려드려요. 기기 상태에 따라 늦어질 수 있어요."
    }, remind) {
        remind = it
        if (it && c.state.reminders) requestPermission()
    }
    if (remind && c.state.reminders) NotificationAccess(c)
    Gap(24)
    FixedAction {
        Primary(if (editing) "수정 저장" else "기록 저장", enabled = due != null && error == null && !c.vm.saving) {
            val dueDay = due ?: return@Primary
            val record = FollowUp(id, service.id, channel, requested, dueDay, remind)
            if (!c.vm.save(record) {
                c.saved(id)
                c.feedback(if (editing) "확인 일정을 수정했어요." else "해지 신청을 기록했어요.")
            }) {
                c.feedback("같은 서비스와 결제처에 같은 날짜로 남긴 기록이 있어요.")
            }
        }
    }
}

@Composable
internal fun DateField(label: String, day: Long?, today: Long, onSelect: (Long) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    LineItem(label, subtitle = day?.let(::reviewDay) ?: "날짜 선택", icon = "calendar") { open = true }
    if (open) {
        val context = LocalContext.current
        val dialogTheme = if (paper.luminance() < 0.5f) android.R.style.Theme_Material_Dialog_Alert
            else android.R.style.Theme_Material_Light_Dialog_Alert
        DisposableEffect(context, dialogTheme) {
            val initial = LocalDate.ofEpochDay(day ?: today)
            val dialog = DatePickerDialog(context, dialogTheme, { _, year, month, date ->
                onSelect(LocalDate.of(year, month + 1, date).toEpochDay())
            }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
            dialog.setOnDismissListener { open = false }
            dialog.show()
            onDispose {
                dialog.setOnDismissListener(null)
                dialog.dismiss()
            }
        }
    }
}

@Composable
internal fun ReviewScreen(c: Concept) {
    val record = c.state.records.find { it.id == c.route.id } ?: return MissingRecord(c)
    val stage = record.stage(c.state.today)
    var deleting by rememberSaveable(record.id) { mutableStateOf(false) }
    fun status(stage: Stage) = when (stage) {
        Stage.DUE -> "명세서 확인 필요"
        Stage.UPCOMING -> "확인 예정"
        Stage.CHARGED -> "추가 결제 확인"
        Stage.NO_CHARGE -> "확인 시점까지 청구 없음"
        Stage.RESOLVED -> "문의 해결"
    }
    fun update(outcome: Outcome) {
        val after = c.vm.reviewResult(record, outcome)
        if (after == null) {
            c.feedback("휴대폰 날짜와 해지 신청일, 결제 예정일을 확인해 주세요.")
            return
        }
        val message = when (outcome) {
            Outcome.NO_CHARGE -> "지금까지 청구가 없다고 기록했어요."
            Outcome.CHARGED -> "추가 결제를 기록했어요."
            Outcome.RESOLVED -> "문의를 해결했다고 기록했어요."
            Outcome.WAITING -> "확인 전으로 되돌렸어요."
        }
        c.vm.save(after) {
            c.feedback(message) {
                if (after in c.vm.state.records) c.vm.save(record)
            }
        }
    }

    CompositionLocalProvider(LocalMarkKey provides "review-${record.id}") {
        ServiceHeading(record.service, record.channel.label)
    }
    Gap(24)
    AnimatedContent(stage, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        transitionSpec = {
            (fadeIn(tween(200)) + slideInVertically(tween(200)) { it / 3 }) togetherWith fadeOut(tween(100))
        }, label = "Review status") { current ->
        val complete = current == Stage.NO_CHARGE || current == Stage.RESOLVED
        val color = current.tone()
        Row(Modifier.background(color.copy(alpha = .11f), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (complete) {
                Symbol("done", 17, color)
                Gap(5)
            }
            Note(status(current), color = color)
        }
    }
    Gap(12)
    val lateApproval = if (stage == Stage.NO_CHARGE) {
        c.vm.signals.firstOrNull { it.reviewId == record.id }?.payment
    } else null
    when (stage) {
        Stage.DUE, Stage.UPCOMING -> {
            val due = stage == Stage.DUE
            Section(if (due) "추가로 결제된 내역이 있나요?" else "결제 예정일에 다시 확인해 주세요")
            Gap(10)
            Note("${reviewDay(record.dueDay)} 전후 명세서에서 결제처와 이용 기간을 확인해 주세요.")
            Gap(20)
            if (due) {
                Primary("결제 내역이 없어요") { update(Outcome.NO_CHARGE) }
                Gap(10)
            }
            Secondary("결제 내역이 있어요") { update(Outcome.CHARGED) }
        }
        Stage.CHARGED -> {
            Inquiry(c, record)
            Gap(10)
            Secondary("문의가 해결됐어요") { update(Outcome.RESOLVED) }
        }
        Stage.NO_CHARGE, Stage.RESOLVED -> {
            if (lateApproval != null) {
                Section("확인 후 승인 알림이 왔어요")
                Gap(10)
                Note("${reviewTime(lateApproval.atMillis)} · ${lateApproval.price}")
                Note("기존 기록은 그대로예요. 명세서에서 결제처와 이용 기간을 다시 확인해 주세요.")
                Gap(18)
                Primary("다시 확인해도 청구가 없어요") { update(Outcome.NO_CHARGE) }
            } else {
                Section(if (stage == Stage.NO_CHARGE) "명세서 확인을 마쳤어요" else "문의를 마쳤어요")
                Gap(10)
                Note("나중에 결제 내역을 발견하면 이 기록에서 다시 확인할 수 있어요.")
            }
            Gap(18)
            Secondary("추가 결제가 있었어요") { update(Outcome.CHARGED) }
        }
    }
    if (stage == Stage.NO_CHARGE && lateApproval == null) RecurringChoice(c, record)
    if (record.outcome != Outcome.WAITING) {
        TextAction("확인 전으로 되돌리기") { update(Outcome.WAITING) }
    }
    Gap(24)
    Rule()
    Gap(18)
    ReviewInfo("해지 신청일", reviewDay(record.requestedDay))
    ReviewInfo("결제 예정일", reviewDay(record.dueDay))
    val checked = record.checkedDay
    if (checked == null) {
        val reminder = when {
            !record.remind -> "꺼짐"
            !c.state.reminders -> "전체 알림 꺼짐"
            c.state.demo -> "켜짐 · 체험용"
            !c.vm.notificationAllowed -> "휴대폰 알림 꺼짐"
            c.vm.notificationIssue -> "예약 확인 필요"
            else -> "켜짐 · 오전 9시 무렵"
        }
        ReviewInfo("결제일 알림", reminder)
        TextAction("날짜 및 알림 수정") { c.open(Page.FORM, record.id) }
    } else {
        ReviewInfo("직접 확인한 때", record.checkedAtMillis?.let(::reviewTime) ?: reviewDay(checked))
    }
    Gap(12)
    Rule()
    LineItem("해지 방법 보기", icon = "help") { c.open(Page.GUIDE, record.serviceId, record.channel) }
    TextAction("기록 삭제", danger = true) { deleting = true }
    Gap(24)
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            containerColor = paper,
            title = { Section("기록을 삭제할까요?") },
            text = { Note("${record.service.name}의 이 기록만 지워요. 실제 구독에는 영향이 없어요.") },
            confirmButton = {
                TextAction("삭제", danger = true) {
                    deleting = false
                    c.vm.delete(record.id) {
                        c.back()
                        c.feedback("기록을 삭제했어요.")
                    }
                }
            },
            dismissButton = { TextAction("취소") { deleting = false } },
        )
    }
}

@Composable
private fun RecurringChoice(c: Concept, record: FollowUp) {
    if (c.state.demo && c.state.scenario != Scenario.DETECTION) return
    // Only the user knows which account was cancelled. Offer each registered one separately.
    c.state.expenses.filter { !it.fixed && it.service == record.serviceId }.forEach { key(it.id) { ExpenseChoice(c, record, it) } }
}

@Composable
private fun ExpenseChoice(c: Concept, record: FollowUp, item: Expense) {
    val excluded = item.excludedFrom
    var kept by rememberSaveable(record.id, item.id, excluded) { mutableStateOf(false) }
    Gap(16)
    Panel {
        Section("${item.title} 정기지출")
        Gap(6)
        Note(if (item.included) item.cycle else "${item.cycle} · ${item.price}")
        Gap(10)
        when {
            excluded != null -> {
                Note("${excluded.year}년 ${excluded.monthValue}월부터 합계와 알림에서 제외돼요.")
                TextAction("일정 다시 포함") {
                    c.vm.saveExpense(item.copy(excludedFrom = null)) {
                        c.feedback("정기지출 일정과 기존 알림 설정을 복원했어요.")
                    }
                }
            }
            kept -> {
                Note("일정과 알림 설정을 유지해요.")
                TextAction("다시 선택") { kept = false }
            }
            else -> {
                Note("제외하면 다음 달부터 LEAP의 합계와 결제일 알림에서 빠져요. 이번 달 일정과 실제 구독은 그대로예요.")
                Gap(12)
                Secondary("다음 달부터 제외", enabled = !c.vm.saving) {
                    c.vm.saveExpense(item.copy(excludedFrom = c.state.currentMonth.plusMonths(1))) {
                        c.feedback("다음 달부터 ${item.title} 일정을 제외해요.")
                    }
                }
                TextAction("유지") { if (!c.vm.saving) kept = true }
            }
        }
    }
}

@Composable
private fun ReviewInfo(label: String, value: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Note(label, Modifier.padding(end = 10.dp))
        Text(value, color = ink, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Inquiry(c: Concept, record: FollowUp) {
    val context = LocalContext.current
    val draft = record.inquiry(::reviewDay)
    Section("문의 초안")
    Gap(10)
    Text(draft, style = MaterialTheme.typography.bodyLarge, color = ink)
    Gap(12)
    Note("복사하면 기기 클립보드에 남아요. 내용은 직접 검토해 주세요. 자동으로 전송되지 않아요.")
    Gap(18)
    Primary("문구 복사하기") {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("LEAP 문의 초안", draft)
        // Android 13부터 시스템 복사 알림에 문구가 노출되지 않도록 표시한다.
        clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
        try {
            if (clipboard != null) {
                clipboard.setPrimaryClip(clip)
                c.feedback("문의 문구를 복사했어요.")
            } else {
                c.feedback("이 기기에서는 복사할 수 없어요.")
            }
        } catch (_: SecurityException) {
            c.feedback("이 기기에서는 복사할 수 없어요.")
        }
    }
}

@Composable
private fun MissingRecord(c: Concept) {
    Gap(24)
    Title("기록을 찾을 수 없어요")
    Gap(16)
    Secondary("이전 화면으로 돌아가기") { c.back() }
}
