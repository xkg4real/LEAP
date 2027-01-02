package io.github.xkg4real.leap.concept

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.bankSources
import io.github.xkg4real.leap.automation.detectionGranted
import io.github.xkg4real.leap.followup.BankReservation
import io.github.xkg4real.leap.followup.ReservationStatus
import io.github.xkg4real.leap.followup.canReviewReservation
import io.github.xkg4real.leap.followup.reservationDates
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner

/** 직접 연결한 출금 알림만 쓴다. 금액이 비슷한 알림과 반대쪽 계좌의 알림은 근거로 쓰지 않는다. */
internal fun BankPlan.bankShortcut(access: DetectionAccess, rows: List<BankRow>, selected: Set<String>): String? {
    if (!canReviewReservation || access != DetectionAccess.READY || eventId == null) return null
    val row = rows.singleOrNull { it.event.id == eventId } ?: return null
    if (row.linked != this || row.event.incoming || row.event.kind != kind) return null
    return row.event.source.takeIf { it in selected && it in bankSources }
}

/** 설치 목록을 읽거나 이체 정보를 보내지 않는다. true는 실행 요청을 보냈다는 뜻이다. */
internal fun openBankApp(context: Context, source: String): Boolean {
    if (source !in bankSources) return false
    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setPackage(source).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        context.startActivity(launch)
        true
    } catch (_: RuntimeException) {
        // 미설치, 사용 중지, 프로필 제한 등. 다른 앱이나 브라우저를 임의로 열지 않는다.
        false
    }
}

private const val CHECK_EXISTING = "기존 자동이체의 금액과 날짜를 확인하세요. 새로 등록하면 두 번 출금될 수 있어요."

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BankHandoff(c: Concept, plan: BankPlan) {
    if (c.state.demo || !plan.canReviewReservation) return
    val context = LocalContext.current
    val access = if (plan.eventId == null) DetectionAccess.NONE else detectionAccess(c, bank = true)
    val rows = if (access == DetectionAccess.READY) c.vm.bankRows else emptyList()
    val selected = if (access == DetectionAccess.READY) c.vm.journal.bankApps else emptySet()
    val shortcut = remember(plan, access, rows, selected) { plan.bankShortcut(access, rows, selected) }
    val mark = plan.reservation
    val dates = remember(plan, c.state.today) { plan.reservationDates(c.state.today) }
    var first by remember(plan, dates) { mutableStateOf(dates.firstOrNull()) }
    var choosing by remember(plan) { mutableStateOf(false) }
    var preparing by remember(plan) { mutableStateOf(false) }
    var launched by remember(plan.id, LocalResumeCount.current) { mutableStateOf(false) }

    fun choose(prepare: Boolean) {
        if (launched || c.vm.saving) return
        preparing = prepare
        choosing = true
    }

    fun open(source: String, expected: BankPlan) {
        if (!c.showing || c.vm.state.demo || launched || expected !in c.vm.state.bankPlans ||
            (context as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == false) return
        launched = openBankApp(context, source)
        if (!launched) c.feedback("${bankSources[source]} 앱을 열 수 없어요. 설치 상태를 확인하거나 다른 앱을 선택하세요.")
    }

    fun launch(source: String?, suggested: Boolean = false) {
        if (!c.showing || c.vm.state.demo || c.vm.saving || launched || plan !in c.vm.state.bankPlans) return
        if (suggested && (!detectionGranted(context) || !c.vm.journal.enabled ||
                plan.bankShortcut(access, c.vm.bankRows, c.vm.journal.bankApps) != source)) {
            choose(false)
            return
        }
        val start = choosing && preparing && mark == null
        choosing = false
        preparing = false
        if (start) {
            val due = first ?: return
            if (due !in plan.reservationDates(c.vm.state.today)) {
                c.feedback("일정이 바뀌었어요. 첫 적용 예정일을 다시 선택하세요.")
                return
            }
            // 저장에 실패하면 열지 않는다. 돌아왔을 때나 재시작 시에도 완료를 추정하지 않는다.
            c.vm.saveBankReservation(plan, BankReservation(plan.amount, due, c.state.today)) { saved ->
                if (source != null) open(source, saved)
                else c.feedback("은행에서 기존 예약을 확인한 뒤 결과를 기록하세요.")
            }
        } else if (source != null) open(source, plan)
    }

    if (mark != null) {
        ReservationResult(c, plan, mark)
        if (mark.status == ReservationStatus.MATCHED) return
    } else if (dates.isNotEmpty()) {
        TextAction("예약 변경 준비", accessibilityLabel = "${plan.label} 예약 변경 준비", flush = true) { choose(true) }
    }
    if (shortcut == null) {
        val label = if (mark == null) "은행 앱 선택" else "기존 예약 조회할 앱 선택"
        TextAction(label, accessibilityLabel = "${plan.label} $label", flush = true) { choose(false) }
    } else {
        if (mark == null) Note(CHECK_EXISTING)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val open = "${bankSources.getValue(shortcut)} 열기"
            TextAction(open, accessibilityLabel = "${plan.label} $open", flush = true) { launch(shortcut, true) }
            TextAction("다른 앱 선택", accessibilityLabel = "${plan.label} 다른 앱 선택") { choose(false) }
        }
    }
    if (choosing && c.showing) {
        ModalBottomSheet(
            onDismissRequest = { choosing = false; preparing = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = paper,
            modifier = Modifier.semantics { paneTitle = "은행 앱 선택" },
        ) {
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
                item {
                    Section(plan.label, "닫기") { choosing = false; preparing = false }
                    Note("매월 ${plan.day}일 · 예정액 ${bankWon(plan.amount)}", color = blue)
                    Gap(8)
                    if (preparing) ReservationPreparation(dates, first, pick = { first = it }) { launch(null) }
                    else Note(if (mark == null) CHECK_EXISTING else RECHECK_EXISTING)
                    Gap(8)
                    Note("앱만 열어요. 일정 정보는 보내지 않아요.")
                }
                bankSources.entries.sortedByDescending { it.key == shortcut }.forEach { (source, name) ->
                    item(key = source) {
                        LineItem(name, value = "열기", accent = true) { launch(source) }
                    }
                }
            }
        }
    }
}
