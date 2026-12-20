package io.github.xkg4real.leap.concept

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.savingsAdvice
import io.github.xkg4real.leap.automation.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun hasAccess(): Boolean {
    val context = LocalContext.current
    return remember(context, LocalResumeCount.current) { detectionGranted(context) }
}

@Composable
internal fun detectionSummary(c: Concept): String {
    val count = c.vm.signals.size
    return when {
        c.state.demo -> "예시 알림 · 확인할 항목 ${count}건"
        c.vm.detection.failed -> "감지 내역을 열 수 없어요"
        count > 0 -> "확인할 항목 ${count}건"
        !c.vm.journal.enabled -> "카드 알림으로 반복 지출 찾기"
        !hasAccess() -> "알림 접근 허용이 필요해요"
        else -> "금융 앱 ${c.vm.journal.sources.size}개 선택 · 새 알림부터 확인"
    }
}

@Composable
internal fun DetectionHome(c: Concept) {
    if (c.state.demo && c.state.scenario != Scenario.DETECTION) return
    val choice = c.vm.signals.firstOrNull()
    Gap(12)
    Panel(top = 8, bottom = if (choice == null) 8 else 16) {
        LineItem("결제 자동 감지", detectionSummary(c), icon = choice?.merchantId ?: "shield",
            value = if (choice != null) "보기" else null, accent = true) { c.open(Page.INSIGHTS) }
        if (choice != null) {
            Gap(4)
            Note(savingsAdvice(c.vm.signals, emptyList()), color = ink)
        }
    }
}

@Composable
internal fun DetectionFeed(c: Concept) {
    val controller = c.vm.detection
    val journal = c.vm.journal
    val signals = c.vm.signals
    val demo = c.state.demo
    val missed by PaymentListener.missed.collectAsState()
    Gap(6)
    Panel(bottom = 18) {
        if (demo) {
            Note("결제 감지 체험 · 예시 알림", color = mint)
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val status = when {
                    controller.failed -> "기록 확인 필요"
                    !journal.enabled -> "자동 감지 꺼짐"
                    !hasAccess() -> "알림 접근 꺼짐"
                    else -> "금융 앱 ${journal.sources.size}개 선택"
                }
                Note(status, Modifier.weight(1f), color = mint)
                TextAction("감지 설정") { c.open(Page.DETECTION_SETTINGS) }
            }
        }
        Gap(8)
        when {
            !demo && controller.failed -> {
                Section("감지 내역을 읽지 못했어요")
                Note("설정에서 다시 시도해 주세요. 직접 저장한 지출은 그대로예요.")
            }
            signals.isNotEmpty() -> {
                Title("확인할 결제가 ${signals.size}건 있어요")
                Gap(12)
                Rule()
                Gap(8)
                LineItem("AI 절약 제안", savingsAdvice(signals, emptyList()), icon = "chat") {
                    c.open(Page.ASSISTANT)
                }
            }
            journal.payments.isEmpty() -> {
                Title("반복 결제와\n달라진 금액을 찾아요")
                Gap(10)
                Note("정기결제, 가격 인상, 중복 결제와 해지 후 재청구가 의심되면 이곳에 표시해요.")
                if (!demo && (!journal.enabled || !hasAccess())) {
                    Gap(16)
                    Primary(if (!journal.enabled) "감지 시작하기" else "알림 접근 확인하기") {
                        c.open(Page.DETECTION_SETTINGS)
                    }
                }
            }
            else -> {
                Title("새로 확인할 항목이 없어요")
                Gap(10)
                Note("감지한 알림만 확인해요. 알림이 없어도 실제 결제가 있을 수 있어요.")
                if (c.state.expenses.isNotEmpty()) LineItem("AI 절약 제안",
                    savingsAdvice(emptyList(), c.state.thisMonth.map {
                        SampleCharge(it.id, it.name, it.amount, it.day, it.fixed, it.previous)
                    }), icon = "chat") { c.open(Page.ASSISTANT) }
            }
        }
        if (!demo && missed) {
            Gap(8)
            Note("일부 알림을 처리하지 못했어요. 명세서도 함께 확인해 주세요.", color = danger)
        }
    }
    if (signals.isNotEmpty()) {
        Gap(16)
        Note("알림으로 추정한 내역이에요. 직접 저장한 금액만 합계에 반영해요.", Modifier.padding(horizontal = 12.dp))
        signals.forEach { signal ->
            key(signal.id) {
                Gap(12)
                SignalCard(c, signal)
            }
        }
    }
    if (journal.dismissed.isNotEmpty()) {
        Gap(8)
        TextAction("숨긴 항목 다시 보기") { c.vm.restoreSignals() }
    }
    if (journal.payments.isNotEmpty()) {
        Gap(16)
        Panel {
            Section("최근 결제 알림")
            Gap(6)
            Note("수신 시각 기준 · 승인과 취소를 함께 표시해요.")
            var count by rememberSaveable { mutableIntStateOf(5) }
            val format = remember { DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREA) }
            journal.payments.sortedByDescending { it.atMillis }.take(count).forEach { item ->
                val time = Instant.ofEpochMilli(item.atMillis).atZone(ZoneId.systemDefault())
                val label = if (item.cancelled) "취소" else "승인"
                LineItem(merchantName(item.merchantId), "${format.format(time)} · $label",
                    value = won(item.amount), icon = item.merchantId, valueColor = if (item.cancelled) muted else ink)
            }
            if (count < journal.payments.size) TextAction("알림 더 보기") { count += 10 }
        }
    }
    Gap(16)
    if (demo) {
        Secondary("내 기록으로 돌아가기") { c.resumeLive() }
    } else if (journal.payments.isEmpty()) {
        Secondary("예시 알림으로 체험하기") { c.reset(Scenario.DETECTION) }
    }
    Gap(18)
}

@Composable
private fun SignalCard(c: Concept, signal: Signal) {
    val payment = signal.payment
    val kind = signal.kind
    val tag = when (kind) {
        SignalKind.RECHARGE -> "해지 후 재청구 의심"
        SignalKind.DUPLICATE -> "중복 결제 의심"
        SignalKind.INCREASE -> "가격 인상 의심"
        SignalKind.RECURRING -> "정기결제 후보"
    }
    val tracked = c.state.expenses.find { it.id == payment.merchantId }
    Panel(top = 10, bottom = 14) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Note(tag, Modifier.weight(1f), color = if (kind == SignalKind.RECURRING) mint else blue)
            TextAction("숨기기") { c.vm.dismiss(signal) }
        }
        LineItem(merchantName(payment.merchantId), date(payment.day), won(payment.amount), icon = payment.merchantId)
        val detail = when (kind) {
            SignalKind.RECHARGE -> "해지 신청 후 예정일 무렵에 승인 알림이 왔어요. 이용 기간을 대조해 주세요."
            SignalKind.DUPLICATE -> "24시간 안에 같은 금액의 승인 알림이 두 번 왔어요. 명세서에서 실제 청구 횟수를 확인하세요."
            SignalKind.INCREASE -> {
                val prior = requireNotNull(signal.previousAmount)
                "직전 ${won(prior)}보다 ${won(payment.amount - prior)} 늘었어요. 요금제나 할인 기간이 바뀌었는지 확인해 보세요."
            }
            SignalKind.RECURRING -> "한 달 간격으로 ${signal.count}회 승인 알림이 왔어요. 매달 나가는 돈인지 확인해 보세요."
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
                    val format = DateTimeFormatter.ofPattern("M월 d일 HH:mm", Locale.KOREA)
                    for (time in listOfNotNull(signal.earlierMillis, payment.atMillis)) {
                        val date = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
                        LineItem(format.format(date), "알림 수신", won(payment.amount), icon = "history")
                    }
                }
                Secondary(if (compare) "접기" else "승인 시각 비교") { compare = !compare }
            }
            else -> Secondary(if (tracked == null) "정기지출 등록" else "등록 금액 검토") {
                c.open(Page.DETECTED_EXPENSE, signal.id)
            }
        }
    }
}

@Composable
internal fun DetectionSettings(c: Concept) {
    if (c.state.demo) return
    val control = c.vm.detection
    val data = control.data
    val context = LocalContext.current
    val granted = hasAccess()
    var confirm by rememberSaveable { mutableStateOf(false) }
    Gap(6)
    Panel(bottom = 16) {
        Section("읽을 알림을 직접 선택해요")
        Gap(8)
        Note("Android의 알림 접근은 여러 앱에 적용돼요. LEAP은 아래에서 선택한 금융 앱의 새 결제 알림만 분석해요.")
        Gap(12)
        Note("서비스, 금액, 수신 시각과 취소 여부를 기기에 암호화해 보관해요. 원문은 저장하거나 전송하지 않아요.")
        Gap(8)
        Rule()
        ToggleRow("결제 자동 감지", if (data.sources.isEmpty()) "먼저 아래에서 금융 앱을 골라 주세요."
            else "선택한 앱 ${data.sources.size}개 · ${if (granted) "알림 접근 허용됨" else "알림 접근 필요"}", data.enabled) {
            if (data.sources.isEmpty()) c.feedback("감지할 앱을 먼저 선택해 주세요.")
            else if (!control.failed) control.enable(it)
        }
        if (data.enabled || granted) {
            if (!granted) Note("휴대폰 설정에서 ‘LEAP 결제 자동 감지’를 허용하면 시작해요.", color = blue)
            else if (!data.enabled) Note("앱 안의 감지는 꺼져 있어요. 휴대폰의 접근 권한도 아래에서 해제할 수 있어요.")
            Gap(12)
            Secondary("알림 접근 설정 열기") {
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
        }
        if (control.failed) {
            Note("감지 기록을 열거나 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = danger)
            TextAction("다시 시도") { control.retry() }
        }
    }
    Gap(12)
    Panel {
        Section("금융 앱 선택")
        Gap(6)
        Note("사용 중인 앱만 선택하세요. 설치 목록은 조회하지 않아요.")
        paymentSources.forEach { (source, label) ->
            ToggleRow(label, null, source in data.sources) {
                if (!control.failed) control.select(source, it)
            }
        }
    }
    Gap(12)
    Panel {
        Section("감지 내역 관리")
        Gap(8)
        Note("최근 90일 안의 알림을 최대 500건 보관하고 앱 실행과 수신 시 정리해요. 감지를 꺼도 기존 기록은 남아요.")
        Gap(10)
        Note("지원 항목은 ChatGPT, Claude, YouTube, 넷플릭스, Spotify, 통신비, 전기요금, 보험료예요. 금액과 서비스가 분명한 원화 알림만 처리해요.")
        Gap(8)
        TextAction("감지 내역 삭제", danger = true) { confirm = true }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("감지 내역을 삭제할까요?") },
        text = { Text("자동 감지를 끄고 앱 선택과 감지 내역을 모두 지워요. 직접 저장한 정기지출과 해지 기록은 유지돼요. 휴대폰의 알림 접근 권한은 설정에서 해제할 수 있어요.") },
        confirmButton = { TextButton(onClick = { confirm = false; control.clear() }) { Text("삭제", color = danger) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("취소") } })
    Gap(20)
}
