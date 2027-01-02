package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BankReservation
import io.github.xkg4real.leap.followup.ReservationStatus

internal const val RECHECK_EXISTING = "기존 자동이체 목록에서 먼저 조회하세요. 결과가 불분명하면 다시 신청하거나 차액을 따로 보내지 마세요."

@Composable
internal fun ReservationPreparation(dates: List<Long>, first: Long?, pick: (Long) -> Unit, manual: () -> Unit) {
    Note("은행에서 기존 예약 한 건만 수정하세요. 새로 만들면 두 번 출금될 수 있어요.")
    Gap(8)
    InfoRow("첫 적용 예정일", first?.let(::fullDate).orEmpty())
    if (dates.size == 2) {
        val other = dates.first { it != first }
        TextAction("${fullDate(other)}로 바꾸기", flush = true) { pick(other) }
    }
    Gap(8)
    Note("은행의 마감 시각과 휴일에 따라 실제 적용일이 달라질 수 있어요. 아래 앱을 고르면 점검을 먼저 저장해요.")
    TextAction("직접 확인할 점검만 저장", flush = true, onClick = manual)
}

private enum class ReviewDialog { REVIEW, RESET, REMOVE }

@Composable
internal fun ReservationResult(c: Concept, plan: BankPlan, mark: BankReservation) {
    var dialog by remember(plan) { mutableStateOf<ReviewDialog?>(null) }
    val matched = mark.status == ReservationStatus.MATCHED
    Gap(10)
    val heading = when (mark.status) {
        ReservationStatus.UNKNOWN -> "은행 예약 결과 미확정"
        ReservationStatus.DIFFERENT -> "은행 예약과 일정이 달라요"
        ReservationStatus.MATCHED -> "은행 예약 일치 · 직접 확인"
    }
    Section(heading, "지우기", accessibilityLabel = "${plan.label} 예약 점검 지우기") { dialog = ReviewDialog.REMOVE }
    Gap(8)
    InfoRow("대조 금액", bankWon(mark.amount))
    InfoRow("첫 적용 예정일", fullDate(mark.firstDay))
    mark.reviewedDay?.let { Note("${fullDate(it)}에 직접 확인했어요.") }
    if (!matched) {
        Note(RECHECK_EXISTING)
        Gap(6)
    }
    Note("실제 출금은 별도로 확인해요. 목표 납입액은 그대로예요.")
    Gap(8)
    if (!matched) Secondary("예약 조회 결과 기록", enabled = !c.vm.saving) { dialog = ReviewDialog.REVIEW }
    else TextAction("예약 다시 확인", flush = true) { dialog = ReviewDialog.RESET }
    val mode = dialog ?: return
    var amount by remember(mode) { mutableStateOf(false) }
    var date by remember(mode) { mutableStateOf(false) }

    fun save(status: ReservationStatus?) {
        if (!c.showing || c.vm.saving || plan !in c.vm.state.bankPlans) return
        if (status != null && c.state.today < (mark.reviewedDay ?: mark.startedDay)) {
            dialog = null
            c.feedback("휴대폰 날짜가 이전 점검일보다 빨라요. 날짜를 확인하세요.")
            return
        }
        val next = status?.let {
            mark.copy(status = it, reviewedDay = c.state.today.takeUnless { status == ReservationStatus.UNKNOWN })
        }
        c.vm.saveBankReservation(plan, next) {
            dialog = null
            c.feedback(when (status) {
                null -> "LEAP에서 예약 점검만 지웠어요."
                ReservationStatus.UNKNOWN -> "기존 예약을 다시 조회해 주세요."
                ReservationStatus.DIFFERENT -> "은행에서 확인한 차이를 기록했어요."
                ReservationStatus.MATCHED -> "예약이 일치한다고 기록했어요. 출금은 별도로 확인하세요."
            })
        }
    }

    AlertDialog(
        onDismissRequest = { dialog = null }, containerColor = paper,
        title = { Section(when (mode) {
            ReviewDialog.REVIEW -> "은행의 기존 예약을 조회했나요?"
            ReviewDialog.RESET -> "예약을 다시 확인할까요?"
            ReviewDialog.REMOVE -> "예약 점검을 지울까요?"
        }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (mode) {
                    ReviewDialog.REMOVE -> Note("LEAP의 이 점검 기록만 지워요. 은행에 등록된 예약은 그대로예요.")
                    ReviewDialog.RESET -> Note("직접 확인한 표시를 지우고 기존 예약을 다시 대조해요. 은행에는 요청을 보내지 않아요.")
                    ReviewDialog.REVIEW -> {
                        Note("접수 화면을 닫은 뒤 은행의 자동이체 목록에서 다시 조회한 내용과 비교하세요.")
                        ToggleRow("예약 1건 · ${bankWon(mark.amount)}", "대상 계좌와 월 이체액을 확인했어요.", amount) { amount = it }
                        ToggleRow("첫 적용일 · ${fullDate(mark.firstDay)}", "은행이 표시한 첫 적용일과 같아요.", date) { date = it }
                        if (mark.status != ReservationStatus.DIFFERENT) {
                            TextAction("금액·날짜가 다르거나 중복돼요") { save(ReservationStatus.DIFFERENT) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (mode) {
                ReviewDialog.REMOVE -> TextAction("점검만 지우기", danger = true) { save(null) }
                ReviewDialog.RESET -> TextAction("미확정으로 되돌리기") { save(ReservationStatus.UNKNOWN) }
                ReviewDialog.REVIEW -> TextButton(enabled = amount && date && !c.vm.saving,
                    onClick = { save(ReservationStatus.MATCHED) }) { Text("예약 일치 기록") }
            }
        },
        dismissButton = { TextAction(if (mode == ReviewDialog.REVIEW) "나중에 확인" else "취소") { dialog = null } },
    )
}
