package io.github.xkg4real.leap.concept

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.savingsAdvice
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.followup.subscriptionServices
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun hasAccess(): Boolean {
    val context = LocalContext.current
    return remember(context, LocalResumeCount.current) { detectionGranted(context) }
}

@Composable
internal fun detectionAccess(c: Concept, bank: Boolean = false): DetectionAccess = when {
    c.state.demo -> DetectionAccess.READY
    c.vm.detection.stopping || c.vm.detection.loading -> DetectionAccess.LOADING
    c.vm.detection.failed -> DetectionAccess.FAILED
    !c.vm.journal.enabled -> DetectionAccess.PAUSED
    (if (bank) c.vm.journal.bankApps else c.vm.journal.sources).isEmpty() -> DetectionAccess.PAUSED
    !hasAccess() -> DetectionAccess.PERMISSION
    else -> DetectionAccess.READY
}

@Composable
internal fun detectionSummary(c: Concept, count: Int = c.vm.signals.size, linked: Boolean = false): String {
    val candidates = if (linked) "다른 결제 후보 ${count}건" else "확인할 항목 ${count}건"
    val previous = if (count == 0) "" else if (linked) " · 이전 후보 중 다른 ${count}건" else " · 이전 후보 ${count}건"
    return when (detectionAccess(c)) {
        DetectionAccess.LOADING -> if (c.vm.detection.stopping) "중지 확인 중" else "감지 기록 확인 중"
        DetectionAccess.FAILED -> if (c.vm.detection.stopFailed) "감지 중지 확인 필요" else "감지 기록 확인 필요"
        DetectionAccess.PERMISSION -> "알림 접근 필요$previous"
        DetectionAccess.PAUSED, DetectionAccess.NONE -> if (count == 0 && c.vm.journal.payments.isEmpty()) "카드 알림으로 반복 지출 찾기"
            else "감지 중지$previous"
        DetectionAccess.READY -> when {
            c.state.demo -> "예시 알림 · $candidates"
            count > 0 || linked -> candidates
            else -> "금융 앱 ${c.vm.journal.sources.size}개 선택 · 새 알림부터 확인"
        }
    }
}

@Composable
internal fun DetectionHome(c: Concept, linkedIds: Set<String> = emptySet(), gapBelow: Boolean = false) {
    if (c.state.demo && c.state.scenario != Scenario.DETECTION) return
    val others = c.vm.signals.filterNot { it.id in linkedIds }
    val choice = others.firstOrNull()
    if (!gapBelow) Gap(12)
    Panel(top = 8, bottom = if (choice == null) 8 else 16) {
        LineItem("결제 자동 감지", detectionSummary(c, others.size, linkedIds.isNotEmpty()),
            icon = choice?.payment?.mark ?: "detect", value = if (choice != null) "보기" else null, accent = true) {
            c.open(Page.INSIGHTS)
        }
        if (!c.state.demo && c.state.bankPlans.isEmpty() && c.vm.bankEvents.isEmpty()) {
            LineItem("월급과 정기이체", "월급일, 적금 납입일, CMA 이체일 관리", icon = "bank") {
                c.open(Page.BANK)
            }
        }
    }
    if (gapBelow) Gap(12)
}

private val receiptTime = DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREA)
internal fun receivedAt(millis: Long): String =
    receiptTime.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

@Composable
private fun ReceiptOrigin(payment: Payment) {
    // 모르는 경로는 줄마다 적지 않는다. 결제 상세에서 ‘알림에 없음’으로 알린다.
    val origin = listOfNotNull(payment.channel?.let { "결제 경로 · ${it.label}" }, payment.source?.let { "알림 · $it" })
    val unknown = payment.merchantId == "shop" && payment.shop == null
    if (origin.isEmpty() && !unknown) return
    Column(Modifier.padding(start = if (compact) 0.dp else 54.dp, bottom = 14.dp)) {
        if (origin.isNotEmpty()) Note(origin.joinToString("   /   "))
        if (unknown) Note("결제 경로만 확인됐어요. 실제 판매자는 영수증에서 확인하세요.")
    }
}

@Composable
internal fun DetectionFeed(c: Concept, modifier: Modifier) {
    val journal = c.vm.journal
    val signals = c.vm.signals
    val access = detectionAccess(c)
    val readable = access != DetectionAccess.FAILED && access != DetectionAccess.LOADING
    val target = c.route.id
    val payments = remember(c.vm.payments) { c.vm.payments.sortedByDescending { it.atMillis } }
    val missed = remember(journal, c.state.today) { if (c.state.demo) null else journal.missSummary(c.state.today) }
    LazyColumn(modifier.testTag("detection-feed"), contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp)) {
        item(key = "summary") {
            Column {
                if (target.isNotEmpty() && readable) {
                    if (!c.state.demo && access != DetectionAccess.READY) Note(detectionSummary(c))
                    val match = signals.find { it.id == target }
                    if (match == null) Panel {
                        Section("확인할 항목이 변경됐어요")
                        Gap(8)
                        Note("숨기거나 처리한 항목, 취소되거나 보관 기간이 지난 알림은 목록에서 사라질 수 있어요.")
                    } else SignalCard(c, match)
                    Gap(12)
                    Secondary("모든 감지 내역 보기") { c.open(Page.INSIGHTS) }
                } else {
                    DetectionHeader(c, access)
                    if (readable) {
                        if (journal.dismissed.any { !it.startsWith("bank:") }) Box(Modifier.padding(horizontal = 12.dp)) {
                            TextAction("숨긴 항목 다시 보기", flush = true) { c.vm.restoreSignals() }
                        }
                        if (signals.isNotEmpty()) {
                            Gap(16)
                            Note("알림으로 추정한 내역이에요. 직접 저장한 금액만 합계에 반영해요.", Modifier.padding(horizontal = 12.dp))
                        }
                    }
                }
            }
        }
        if (!readable || target.isNotEmpty()) return@LazyColumn
        items(signals, key = { "signal-${it.id}" }) { signal ->
            Column { Gap(12); SignalCard(c, signal) }
        }
        if (payments.isNotEmpty()) item(key = "compare") {
            Column {
                Gap(12)
                Panel(top = 8, bottom = 8) {
                    LineItem("지난달과 비교", "같은 기간의 결제를 분류별로 보기", icon = "calendar") { c.open(Page.COMPARE) }
                    LineItem("결제 내역 찾기", "이름, 앱, 기간, 금액으로 찾기", icon = "search") { c.open(Page.RECEIPTS) }
                }
            }
        }
        if (missed != null) item(key = "missed") { Column { Gap(12); MissedPanel(missed) } }
        if (c.state.demo || payments.isEmpty()) item(key = "example") {
            Column {
                Gap(16)
                if (c.state.demo) Secondary("내 기록으로 돌아가기") { c.resumeLive() }
                else Secondary("예시 알림으로 체험하기") { c.reset(Scenario.DETECTION) }
            }
        }
        if (payments.isNotEmpty()) {
            item(key = "history") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 16.dp)) {
                    Section("최근 결제 알림")
                    Gap(6)
                    Note("수신 시각 기준 · 가맹점과 결제 경로는 알림에 표시된 정보예요. 알림을 보낸 앱은 결제처와 다를 수 있어요.")
                }
            }
            items(payments, key = { "receipt-${it.id}" }) { item ->
                Box(Modifier.testTag("receipt-${item.id}").padding(bottom = 8.dp)) {
                    Panel(top = 0, bottom = 0) {
                        LineItem(item.displayMerchant, "${receivedAt(item.atMillis)} · ${item.status}",
                            value = item.price, icon = item.mark, valueColor = if (item.cancelled) muted else ink) {
                            c.open(Page.RECEIPT, item.id)
                        }
                        ReceiptOrigin(item)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetectionHeader(c: Concept, access: DetectionAccess) {
    val controller = c.vm.detection
    val journal = c.vm.journal
    val signals = c.vm.signals
    val demo = c.state.demo
    val missed by PaymentListener.missed.collectAsState()
    Panel(top = if (demo) 20 else 8, bottom = 20) {
        if (demo) {
            Note("결제 감지 체험 · 예시 알림", color = mint)
            Gap(8)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val status = when (access) {
                    DetectionAccess.PAUSED, DetectionAccess.NONE -> "결제 알림 감지 꺼짐"
                    DetectionAccess.PERMISSION -> "알림 접근 꺼짐"
                    DetectionAccess.READY -> "금융 앱 ${journal.sources.size}개 선택"
                    else -> detectionSummary(c)
                }
                Note(status, Modifier.weight(1f), color = if (access == DetectionAccess.READY) mint else muted)
                TextAction("감지 설정", flush = true) { c.open(Page.DETECTION_SETTINGS) }
            }
        }
        when {
            access == DetectionAccess.LOADING -> Unit
            access == DetectionAccess.FAILED -> {
                Section(if (controller.stopFailed) "감지 중지를 확인해 주세요" else "감지 기록을 확인하지 못했어요")
                Note("설정에서 다시 시도해 주세요. 직접 저장한 지출은 그대로예요.")
            }
            signals.isNotEmpty() -> {
                Title("확인할 결제가 ${signals.size}건 있어요")
                Gap(8)
                LineItem("AI 절약 제안", "결제 내역에서 절약할 방법 물어보기", icon = "chat") {
                    c.open(Page.ASSISTANT)
                }
            }
            journal.payments.isEmpty() -> {
                Title("반복 결제와\n달라진 금액을 찾아요")
                Gap(10)
                Note("정기결제, 가격 인상, 중복 결제와 해지 후 재청구가 의심되면 이곳에 표시해요.")
                if (!demo && access != DetectionAccess.READY) {
                    Gap(16)
                    Primary(if (access == DetectionAccess.PAUSED) "감지 시작하기" else "알림 접근 확인하기") {
                        c.open(Page.DETECTION_SETTINGS)
                    }
                }
            }
            else -> {
                Title(if (c.vm.hiddenSignals.isEmpty()) "새로 확인할 항목이 없어요" else "숨긴 후보가 ${c.vm.hiddenSignals.size}건 있어요")
                Gap(10)
                Note("감지한 알림만 확인해요. 알림이 없어도 실제 결제가 있을 수 있어요.")
                if (c.state.activeExpenses.isNotEmpty()) {
                    Gap(8)
                    LineItem("AI 절약 제안", savingsAdvice(emptyList(), c.state.charges), icon = "chat") { c.open(Page.ASSISTANT) }
                }
            }
        }
        if (!demo && missed) {
            Gap(8)
            Note("일부 알림을 처리하지 못했어요. 명세서도 함께 확인해 주세요.", color = danger)
        }
    }
}

@Composable
private fun MissedPanel(summary: MissSummary) {
    var byApp by rememberSaveable { mutableStateOf(false) }
    Panel(bottom = 8) {
        Section("이번 달 읽지 못한 결제 알림 ${summary.total}건")
        Gap(8)
        for ((reason, count) in summary.reasons) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics(mergeDescendants = true) {}) {
                Note(reason.label, Modifier.weight(1f), color = ink)
                Gap(12)
                Note("${count}건", color = ink)
            }
        }
        Gap(8)
        Note("확인할 결제를 찾을 때 빠진 알림이에요. 명세서도 함께 확인해 주세요. 알림 내용은 남기지 않고 앱과 이유별 건수만 기록해요.")
        if (byApp) {
            Gap(8)
            for (app in summary.apps) {
                LineItem(app.name, "읽은 결제 ${app.read}건", value = "못 읽음 ${app.missed}건")
            }
        }
        TextAction(if (byApp) "접기" else "앱별로 보기", flush = true) { byApp = !byApp }
    }
}

@Composable
private fun SignalCard(c: Concept, signal: Signal) {
    val payment = signal.payment
    val kind = signal.kind
    val tag = when (kind) {
        SignalKind.RECHARGE -> "해지 후 재청구 의심"
        SignalKind.DUPLICATE -> "중복 결제 의심"
        SignalKind.SEPARATE -> "따로 결제 의심"
        SignalKind.INCREASE -> "가격 인상 의심"
        SignalKind.RECURRING -> "정기결제 후보"
    }
    val tracked = c.state.expenses.find { it.id == signal.contractId }
    val others = c.state.expenses.any { it.service == payment.merchantId }
    Panel(top = 6, bottom = 16) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note(tag, Modifier.weight(1f), color = if (kind == SignalKind.RECURRING) mint else blue)
            TextAction("숨기기", accessibilityLabel = "${signal.name} $tag 숨기기", flush = true) { c.vm.dismiss(signal) }
        }
        LineItem(signal.name, date(payment.day, c.state.today), payment.price, icon = payment.mark)
        ReceiptOrigin(payment)
        val detail = when (kind) {
            SignalKind.RECHARGE -> {
                val record = c.state.records.first { it.id == signal.reviewId }
                "${date(record.requestedDay, c.state.today)} 해지 신청 · ${date(record.dueDay, c.state.today)} 결제 예정\n" +
                    "${receivedAt(payment.atMillis)} 승인 알림을 받았어요. 명세서의 이용 기간을 대조해 주세요."
            }
            SignalKind.DUPLICATE -> "24시간 안에 같은 금액의 승인 알림이 두 번 왔어요. 명세서에서 실제 청구 횟수를 확인하세요."
            SignalKind.SEPARATE -> "다른 요금에 포함된 구독으로 등록했는데 따로 결제됐어요. 제휴가 끝났거나 같은 구독을 두 번 내고 있을 수 있어요."
            SignalKind.INCREASE -> {
                val prior = requireNotNull(signal.previousAmount)
                (signal.earlierMillis?.let(::receivedAt) ?: "등록한 금액") + " · ${payment.currency.format(prior)}\n" +
                    "${receivedAt(payment.atMillis)} · ${payment.price}\n" +
                    "${payment.currency.format(payment.amount - prior)} 늘었어요. 요금제나 할인 기간이 바뀌었는지 확인해 보세요."
            }
            SignalKind.RECURRING -> {
                val prior = signal.previousAmount
                (if (payment.merchantId == SHOP && tracked == null) "매달 비슷한 날짜에 같은 금액이 ${signal.count}회 결제됐어요. 우연히 반복된 구매일 수도 있으니 정기결제인지 확인해 보세요."
                    else "한 달 간격으로 ${signal.count}회 승인 알림이 왔어요. 매달 나가는 돈인지 확인해 보세요.") +
                    if (prior != null && payment.amount > prior) "\n직전 ${payment.currency.format(prior)}보다 ${payment.currency.format(payment.amount - prior)} 많아요." else ""
            }
        }
        Note(detail)
        Gap(14)
        when (kind) {
            SignalKind.RECHARGE -> Secondary("해지 기록 확인") {
                c.open(Page.REVIEW, requireNotNull(signal.reviewId))
            }
            SignalKind.DUPLICATE -> {
                var compare by rememberSaveable(signal.id) { mutableStateOf(false) }
                if (compare) {
                    for (time in listOfNotNull(signal.earlierMillis, payment.atMillis)) {
                        LineItem(receivedAt(time), "알림 수신", payment.price, icon = "history")
                    }
                }
                Secondary(if (compare) "접기" else "승인 시각 비교") { compare = !compare }
            }
            else -> Secondary(if (tracked != null) "등록 금액 검토" else if (others) "다른 계정으로 등록" else "정기지출 등록") {
                c.open(Page.DETECTED_EXPENSE, signal.id)
            }
        }
        val shop = payment.shop.takeIf { kind == SignalKind.RECURRING && tracked == null && payment.merchantId == SHOP }
        if (shop != null && c.state.activeExpenses.isNotEmpty()) {
            var linking by remember(signal.id) { mutableStateOf(false) }
            TextAction("이미 등록한 항목이에요", flush = true) { linking = true }
            if (linking) LinkSheet(c, shop) { linking = false }
        }
    }
}

@Composable
internal fun DetectionSettings(c: Concept) {
    if (!c.state.demo && LocalContext.current.applicationContext is SyntheticDemo) {
        Panel {
            Section("AI 체험판에서는 알림을 읽지 않아요")
            Gap(8)
            Note("실제 결제와 입출금 감지는 인터넷 권한이 없는 LEAP 체험판에서 이용할 수 있어요.")
        }
        return
    }
    if (c.state.demo) return
    val control = c.vm.detection
    val data = control.data
    val granted = hasAccess()
    val bank = c.route.page == Page.BANK_SETTINGS
    val count = (data.sources + data.bankApps).size
    val switch = if (bank) "자동 감지" else "결제 자동 감지"
    var confirm by rememberSaveable { mutableStateOf(false) }
    val waiting = data.enabled && !granted
    val unavailable = control.stopping || control.loading || control.failed
    Gap(6)
    Panel(bottom = if (data.enabled && !unavailable) 12 else 20) {
        Section(if (bank) "입출금 알림을 직접 선택해요" else "읽을 알림을 직접 선택해요")
        if (bank || data.bankApps.isNotEmpty()) {
            Gap(6)
            Note("결제 앱 ${data.sources.size}개 · 입출금 앱 ${data.bankApps.size}개\n자동 감지 스위치는 두 목록에 함께 적용돼요.")
        }
        Gap(8)
        when {
            control.stopping || control.loading -> Note(detectionSummary(c))
            control.failed -> {
                val error = when {
                    control.needsConfirmation -> "이전 감지 설정을 다시 확인해야 해요. ‘다시 시도’로 감지를 끈 뒤 원하면 다시 켜 주세요. 기존 기록은 유지돼요."
                    control.stopFailed -> "중지하지 못했어요. Android 알림 접근을 해제한 뒤 다시 시도해 주세요."
                    else -> "감지 기록을 열거나 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
                }
                Note(error, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = danger)
                TextAction("다시 시도", flush = true) { control.retry() }
                OpenAccessSettings(c)
            }
            waiting -> {
                Note("알림 접근을 기다리고 있어요", color = blue)
                Gap(4)
                Note("선택한 앱 ${count}개 · 휴대폰 설정에서 ‘LEAP 결제 자동 감지’를 허용한 뒤 도착한 새 알림부터 확인해요.")
                Gap(12)
                OpenAccessSettings(c)
                TextAction("감지 요청 취소", flush = true) { control.enable(false) }
            }
            data.enabled -> {
                ToggleRow(switch, "선택한 앱 ${count}개 · 알림 접근 허용됨", true) { control.enable(false) }
                OpenAccessSettings(c)
            }
            else -> {
                Note(if (count == 0) "먼저 아래에서 사용 중인 금융 앱을 골라 주세요."
                    else "선택한 앱 ${count}개 · 수집 범위를 확인한 뒤 감지를 켜 주세요.")
                if (granted) {
                    Note("앱 안의 감지는 꺼져 있어요. Android 알림 접근도 해제할 수 있어요.")
                    Gap(12)
                    OpenAccessSettings(c)
                }
            }
        }
    }
    if (!unavailable) {
        Gap(12)
        if (bank) {
            Panel {
                Section("은행·증권 앱 선택")
                Gap(6)
                Note("선택한 앱에서 새 원화 입출금 알림을 읽어요. 급여, 적금, CMA 외에 일반 입출금도 포함돼요. 자동 감지 중이라면 바로 적용돼요. 입출금 앱을 처음 고를 때는 동의를 받아요.")
                Gap(8)
                Note("원문, 계좌번호, 상대방 이름과 잔액은 저장하지 않아요. 종류·방향·금액·시각·출처를 기기에 암호화해 결제와 합쳐 최대 90일·500건 보관해요.")
                bankSources.forEach { (source, label) ->
                    ToggleRow(label, null, source in data.bankApps) { c.selectBankApp(source, it) }
                }
            }
        } else Panel {
            Section("금융 앱 선택")
            Gap(6)
            Note("설치 목록은 조회하지 않아요. 선택한 앱의 새 결제 알림만 분석해요.")
            Gap(4)
            paymentSources.forEach { (source, label) ->
                ToggleRow(label, null, source in data.sources) { c.selectPaymentApp(source, it) }
            }
            Rule()
            ToggleRow("일반 결제처도 기록", "알림에 명시된 가맹점명이나 알려진 상점, 결제 경로를 기기에 저장해요. 매달 비슷한 날짜에 같은 금액이 세 번 결제되면 정기결제 후보로 보여 드려요.",
                data.includeShops) { c.recordShops(it) }
            LineItem("은행 입출금 알림", "별도 선택 · ${data.bankApps.size}개", icon = "bank") {
                c.open(Page.BANK_SETTINGS)
            }
        }
        Gap(12)
        Panel(bottom = if (!data.enabled && !bank) 12 else 20) {
            Section("수집 범위와 보관 기간")
            Gap(8)
            if (bank) Note("입출금 종류, 방향, 금액, 수신 시각과 출처 앱을 저장해요. 실제 이체를 실행하지 않아요.")
            else Note("구독 ${subscriptionServices.size}종과 고정비 3종의 승인·취소 알림에서 서비스, 금액, 시각, 결제 경로와 알림 앱을 기록해요. 달러 같은 외화는 환산하지 않고 알림에 적힌 금액 그대로 기록해요. 일반 결제처 기록은 별도로 켤 수 있어요.")
            Gap(8)
            Note("결제와 입출금 내역은 기기에 암호화해 합쳐서 최대 90일·500건 보관해요. 앱 실행과 알림 수신 때 정리해요. 원문은 저장하거나 전송하지 않아요.")
            Gap(8)
            if (!bank) {
                Note("결제로 보이지만 읽지 못한 알림은 앱과 이유별 건수만 최근 석 달 동안 보관해요.")
                Gap(8)
            }
            Note("Android 알림 접근은 여러 앱에 적용돼요. 감지를 꺼도 기존 기록은 남아요.")
            if (!data.enabled && !bank) {
                Gap(12)
                Rule()
                ToggleRow(switch, if (granted) "알림 접근 허용됨" else "켜려면 Android 알림 접근이 필요해요", false) {
                    if (count == 0) c.feedback("감지할 앱을 먼저 선택해 주세요.")
                    else c.startDetection()
                }
            }
        }
    }
    if (bank && !unavailable && !data.enabled && data.bankApps.isNotEmpty()) {
        FixedAction {
            ToggleRow(switch, if (granted) "허용한 앱 ${count}개에 적용해요" else "켜려면 Android 알림 접근이 필요해요", false) {
                c.startDetection()
            }
        }
    }
    if (!control.loading && !control.stopping) {
        Gap(8)
        Box(Modifier.padding(horizontal = 12.dp)) { TextAction("감지 내역 삭제", danger = true, flush = true) { confirm = true } }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, containerColor = paper,
        title = { Section("감지 내역을 삭제할까요?") },
        text = { Note("자동 감지를 끄고 결제와 입출금의 앱 선택 및 감지 내역을 모두 지워요. 직접 저장한 일정과 해지 기록은 유지돼요. 휴대폰의 알림 접근 권한은 설정에서 해제할 수 있어요.") },
        confirmButton = { TextAction("삭제", danger = true) { confirm = false; control.clear() } },
        dismissButton = { TextAction("취소") { confirm = false } })
    Gap(20)
}

@Composable
private fun OpenAccessSettings(c: Concept) {
    val context = LocalContext.current
    Secondary("알림 접근 설정 열기") { openAccessSettings(context, c) }
}

internal fun openAccessSettings(context: Context, c: Concept) {
    val screens = buildList {
        if (Build.VERSION.SDK_INT >= 30) add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, listenerComponent(context).flattenToString()))
        add(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }
    val opened = screens.any {
        try { context.startActivity(it); true }
        catch (_: ActivityNotFoundException) { false }
        catch (_: SecurityException) { false }
    }
    if (!opened) c.feedback("휴대폰 설정에서 ‘알림 접근’을 검색해 주세요.")
}
