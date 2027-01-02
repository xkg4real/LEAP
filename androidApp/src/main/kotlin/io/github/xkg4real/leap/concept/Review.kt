package io.github.xkg4real.leap.concept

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.entry.FollowUpInput
import io.github.xkg4real.leap.entry.FollowUpQuestions
import io.github.xkg4real.leap.followup.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

private fun reviewDay(day: Long) = fullDate(day)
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
        LineItem(service.name, icon = service.mark) { selectedId = service.id }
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
        Mark(service.mark, size = 48)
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
                else "결제처에서 해지 신청을 마친 뒤 날짜를 기록하세요. 환불은 결제처에 직접 문의해야 해요.")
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
    val draft = c.route.draft.stop ?: StopDraft(existing, c.route.draft.due, today).also { c.route.draft.stop = it }
    val requestPermission = rememberNotificationRequest(c)
    fun input() = FollowUpInput(service.id, channel, draft.requested.value, draft.due.value, today)

    fun remind(on: Boolean) {
        draft.remind.value = on
        if (on && c.state.reminders) requestPermission()
    }

    fun questions() = input().questions(c.state.demo, draft.remind.value, c.state.reminders).map { q ->
        when (q.key) {
            "requested" -> q.toStep({ input().requestedReady }, holds = listOf(draft.requested)) { asking ->
                MonthGrid(draft.requested.value, today, "requestedDate", asking) {
                    draft.requested.value = it
                    asking.done()
                }
                Gap(10)
                Under(q.problem, null, q.hint)
            }
            "due" -> q.toStep({ input().dueReady }, holds = listOf(draft.due)) { asking ->
                MonthGrid(draft.due.value, today, "dueDate", asking) {
                    draft.due.value = it
                    asking.done()
                }
                Gap(10)
                Under(q.problem, null, q.hint)
            }
            "askAlarm" -> q.toStep(skip = { remind(false) }, onAction = { remind(true) }) { Hint(q.hint.orEmpty()) }
            else -> q.toStep(skip = {}, row = { q.row?.let { SwitchLine(it.title, it.note, draft.remind.value, ::remind) } })
        }
    }

    StepFlow(c, draft.steps, ::questions, Saving(if (editing) "수정 저장" else "기록 저장", { input().ready }) {
        val record = input().record(draft.id, draft.remind.value)
        if (record != null && !c.vm.save(record) { undo ->
            c.saved(draft.id)
            c.route.draft.chat?.invoke(record.card(), undo)
            c.done(FollowUpQuestions.saved(fresh = !editing))
        }) c.feedback("같은 서비스와 결제처에 같은 날짜로 남긴 해지 기록이 있어요.")
    }, reviewTitle(!editing, draft.steps), service.mark, service.name, channel.label, about = "${service.name} · ${channel.label}") {
        if (draft.remind.value && c.state.reminders) NotificationAccess(c)
    }
}

@Composable
internal fun ReviewScreen(c: Concept) {
    val record = c.state.records.find { it.id == c.route.id } ?: return MissingRecord(c)
    val stage = record.stage(c.state.today)
    var deleting by rememberSaveable(record.id) { mutableStateOf(false) }
    fun update(outcome: Outcome) {
        if (record !in c.vm.state.records) return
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
            val takeBack = { if (after in c.vm.state.records) c.vm.save(record) }
            // 또 결제된 것은 잘된 일이 아니므로 기록했어도 체크를 붙이지 않는다.
            if (outcome == Outcome.NO_CHARGE || outcome == Outcome.RESOLVED) c.done(message, takeBack) else c.feedback(message, takeBack)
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
        val (tile, color) = softly(current.tone())
        Row(Modifier.background(tile, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            if (complete) {
                Symbol("done", 17, color)
                Gap(5)
            }
            Note(current.label, color = color)
        }
    }
    Gap(12)
    val lateApproval = if (stage == Stage.NO_CHARGE) {
        c.vm.signals.firstOrNull { it.reviewId == record.id }?.payment
    } else null
    // 결과를 적으면 같은 자리에 다른 결과의 단추가 놓인다. 급하게 두 번 눌러 반대로 적히지 않게 한다.
    val tap = remember(record.id) { LastTap() }
    Column(Modifier.fillMaxWidth().ignoreSecondTap(tap, "$stage ${lateApproval != null} ${record.refund != null}")) {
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
                if (record.refund == null) {
                    Inquiry(c, record)
                    Gap(10)
                    RefundEntry(c, record) { update(Outcome.RESOLVED) }
                } else RefundReview(c, record)
                InquirySchedule(c, record)
            }
            Stage.NO_CHARGE, Stage.RESOLVED -> {
                if (lateApproval != null) {
                    Section("확인 후 승인 알림이 왔어요")
                    Gap(10)
                    Note("${reviewTime(lateApproval.atMillis)} · ${lateApproval.price}")
                    Note("기존 기록은 그대로예요. 명세서에서 결제처와 이용 기간을 다시 확인해 주세요.")
                    Gap(18)
                    Primary("다시 확인해도 청구가 없어요") { update(Outcome.NO_CHARGE) }
                } else if (record.refund != null) {
                    Section("약속한 환불액을 모두 확인했어요")
                    Gap(10)
                    RefundSummary(requireNotNull(record.refund))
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
            TextAction("확인 전으로 되돌리기", flush = true) { update(Outcome.WAITING) }
        }
    }
    Gap(24)
    Rule()
    Gap(18)
    InfoRow("해지 신청일", reviewDay(record.requestedDay))
    InfoRow("결제 예정일", reviewDay(record.dueDay))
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
        InfoRow("결제일 알림", reminder)
        TextAction("날짜 및 알림 수정", flush = true) { c.open(Page.FORM, record.id) }
    } else {
        InfoRow("직접 확인한 때", record.checkedAtMillis?.let(::reviewTime) ?: reviewDay(checked))
    }
    Gap(12)
    Rule()
    LineItem("해지 방법 보기", icon = "guide") { c.open(Page.GUIDE, record.serviceId, record.channel) }
    TextAction("기록 삭제", danger = true, flush = true) { deleting = true }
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
                        c.feedback(FollowUpQuestions.REMOVED)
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
                TextAction("일정 다시 포함", flush = true) {
                    c.vm.saveExpense(item.copy(excludedFrom = null)) {
                        c.done("정기지출 일정과 기존 알림 설정을 복원했어요.")
                    }
                }
            }
            kept -> {
                Note("일정과 알림 설정을 유지해요.")
                TextAction("다시 선택", flush = true) { kept = false }
            }
            else -> {
                Note("제외하면 다음 달부터 LEAP의 합계와 결제일 알림에서 빠져요. 이번 달 일정과 실제 구독은 그대로예요.")
                Gap(12)
                Secondary("다음 달부터 제외", enabled = !c.vm.saving) {
                    c.vm.saveExpense(item.copy(excludedFrom = c.state.currentMonth.plusMonths(1))) {
                        c.feedback("다음 달부터 ${item.title} 일정을 제외해요.")
                    }
                }
                TextAction("유지", flush = true) { if (!c.vm.saving) kept = true }
            }
        }
    }
}

@Composable
private fun Inquiry(c: Concept, record: FollowUp) {
    val context = LocalContext.current
    val journal = c.vm.journal
    val ready = detectionAccess(c) == DetectionAccess.READY
    val candidate = remember(record, ready, journal, c.state.records, c.state.contracts, c.state.today) {
        if (!ready) null else record.inquiryCandidate(
            c.vm.payments, c.state.records, c.state.contracts, journal.sources.mapNotNull(paymentSources::get).toSet(),
            journal.dismissed, c.state.today,
        )
    }
    // 원본 알림, 문구, 결제 선택은 저장하거나 비서에게 전달하지 않는다.
    var matched by remember(record, candidate) { mutableStateOf(false) }
    val selected = candidate?.takeIf { matched }
    val draft = inquiryBody(record, selected)
    Section("문의 초안")
    if (candidate != null) {
        ToggleRow("이 결제의 날짜와 금액 넣기",
            "${reviewDay(candidate.day)} · ${candidate.price}\n같은 결제인지 명세서에서 확인한 뒤 켜세요.", matched) { matched = it }
    }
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
                c.done("문의 문구를 복사했어요.")
            } else {
                c.feedback("이 기기에서는 복사할 수 없어요.")
            }
        } catch (_: SecurityException) {
            c.feedback("이 기기에서는 복사할 수 없어요.")
        }
    }
    if (!c.state.demo) {
        if (record.inquiryEmail != null) InquiryMail(c, record, selected, draft)
        val link = when (record.channel) {
            BillingChannel.WEB -> record.service.routes.find { it.channel == BillingChannel.UNKNOWN }?.url
            BillingChannel.APPLE -> "https://support.apple.com/ko-kr/118428"
            BillingChannel.GOOGLE_PLAY -> "https://support.google.com/googleplay/answer/7018481?hl=ko"
            else -> null
        }
        if (link != null) GuideLink(c, CancelRoute(record.channel, emptyList(), link, "공식 구독 도움말 열기"))
        else {
            Gap(10)
            Note("영수증에 표시된 결제처의 고객센터에 문의해 주세요.")
        }
    }
}

private fun inquiryBody(record: FollowUp, selected: Payment?) =
    if (selected == null) record.inquiry(::reviewDay) else record.inquiryWith(selected, ::reviewDay)

/** 수신처와 제목을 모델이나 사용자 입력에서 가져오지 않는다. 이 인텐트는 메일 작성만 연다. */
internal fun inquiryMailIntent(record: FollowUp, selected: Payment?): Intent? {
    val address = record.inquiryEmail ?: return null
    val subject = Uri.encode("${record.service.name} 구독 해지 후 결제 문의")
    return Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$address?subject=$subject&body=${Uri.encode(inquiryBody(record, selected))}"))
}

@Composable
private fun InquiryMail(c: Concept, record: FollowUp, selected: Payment?, draft: String) {
    val address = record.inquiryEmail ?: return
    val context = LocalContext.current
    var preview by remember(record, selected) { mutableStateOf(false) }
    Gap(10)
    Secondary("메일 초안 검토") { preview = true }
    if (preview) AlertDialog(
        onDismissRequest = { preview = false },
        containerColor = paper,
        title = { Section("받는 주소와 내용을 확인하세요") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(address, style = MaterialTheme.typography.titleMedium, color = ink)
                Gap(8)
                Note("이전에 공개된 왓챠 결제 문의 주소예요. 현재 고객센터 안내와 일치할 때만 메일 앱을 여세요.")
                Gap(16)
                Text(draft, style = MaterialTheme.typography.bodyLarge, color = ink)
                Gap(12)
                Note("주소와 초안을 메일 앱에 전달해요. 보내기는 직접 해 주세요.")
            }
        },
        confirmButton = {
            TextAction("메일 앱 열기") {
                preview = false
                val intent = inquiryMailIntent(record, selected)
                if (intent != null && record in c.vm.state.records && !c.vm.state.demo) {
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        c.feedback("메일 앱이 없어요. 문구를 복사해 고객센터에 문의해 주세요.")
                    } catch (_: SecurityException) {
                        c.feedback("메일 앱을 열지 못했어요. 문구를 복사해 주세요.")
                    }
                }
            }
        },
        dismissButton = { TextAction("닫기") { preview = false } },
    )
}

@Composable
private fun InquirySchedule(c: Concept, record: FollowUp) {
    val due = record.inquiryDueDay
    val today = c.state.today
    fun change(next: FollowUp) {
        val saved = record in c.vm.state.records && c.vm.save(next) {
            c.feedback(if (next.inquiryDueDay == null) "점검 일정만 지웠어요." else "문의 점검일을 정했어요.")
        }
        if (!saved) c.feedback("기록을 저장하지 못했어요. 다시 확인해 주세요.")
    }
    Gap(20)
    Section(if (record.refund == null) "문의 진행 확인" else "환불 점검 일정")
    Gap(6)
    if (due != null) {
        Note(if (record.refund != null) {
            if (due <= today) "환불 내역을 확인할 때예요. 아직 처리 중이면 점검을 미룰 수 있어요."
            else "${reviewDay(due)}에 환불 내역을 다시 확인해요."
        } else if (due <= today) "문의 결과를 확인할 때예요. 아직 답변이 없으면 점검을 미룰 수 있어요."
            else "${reviewDay(due)}에 다시 확인해요. 메일 발송 여부나 답변 내용은 읽지 않아요.")
        when {
            c.state.demo -> Note("예시 기록에는 휴대폰 알림이 오지 않아요.")
            !record.remind || !c.state.reminders || !c.vm.notificationAllowed -> Note("알림이 꺼져 있어요. 앱에서 확인해 주세요.")
            c.vm.notificationIssue -> Note("알림 예약을 확인하지 못했어요. 앱에서 확인해 주세요.")
        }
        TextAction("점검 일정 지우기", flush = true) { change(record.copy(inquiryDueDay = null)) }
    } else Note("추가 결제 기록은 남아 있어요. 필요할 때 다시 확인할 수 있어요.")
    if ((due == null || due <= today) && today >= requireNotNull(record.checkedDay)) {
        val next = record.recheckInquiry(today)
        if (next.inquiryDueDay != null) {
            TextAction(if (next.inquiryDueDay == today + 3) "3일 뒤 다시 확인" else "환불 예정일에 다시 확인", flush = true) { change(next) }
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
