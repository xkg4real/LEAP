package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.record
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 화면을 떠나기 전에 남기는 결과 확인용 표식. 재실행할 명령, 사용자 입력, URL은 저장하지 않는다. */
data class CancelCheck(val chargeId: String, val serviceId: String, val channel: BillingChannel, val nextBill: Long) {
    init {
        require(chargeId.isNotBlank())
        require(channel != BillingChannel.UNKNOWN && service.routes.any { it.channel == channel })
        require(LocalDate.ofEpochDay(nextBill).year in 1..9999)
    }

    val service: SubscriptionService get() = requireNotNull(subscriptionServices.find { it.id == serviceId })
}

/** 등록된 구독 중 결제처와 다음 결제일이 확실한 것만 복구한다. 이 단계에서는 해지 기록이 없다. */
@Throws(LedgerProblem::class)
fun LedgerView.cancelCheckpoint(offer: CancelOffer, today: Long, id: String): CheckTask? {
    val date = LocalDate.ofEpochDay(today)
    val charge = offer.chargeId
    val service = offer.serviceId
    if (tasks.any { task -> task.cancelCheck?.let {
        if (charge != null) it.chargeId == charge else it.serviceId == service
    } == true }) throw LedgerProblem("먼저 점검 일정에서 이전 해지 결과를 확인해 주세요.")
    if (charge == null || service == null) return null
    val expense = expenses.singleOrNull { it.id == charge && it.service == service }
    if (expense == null || expense.nextCharge(date)?.toEpochDay() != offer.due)
        throw LedgerProblem("구독이나 결제일이 바뀌었어요. 최신 기록을 확인해 주세요.")
    val stop = offer.record(date) as? Entry.Stop ?: return null
    if (records.any { it.serviceId == service && it.channel == stop.channel && it.dueDay == stop.due })
        throw LedgerProblem("같은 결제처와 날짜의 해지 기록을 먼저 확인해 주세요.")
    val mark = CancelCheck(charge, service, stop.channel, stop.due)
    return CheckTask(id, "구독 해지 결과 확인", today, cancelCheck = mark)
}

/** 이전에 열었던 화면은 다시 호출하지 않는다. 사용자의 확인이나 브라우저의 완료 증거만 이 경로로 받는다. */
@Throws(LedgerProblem::class)
fun Ledger.resolveCancellation(task: CheckTask, today: Long, remind: Boolean, id: String): Ledger {
    val mark = task.cancelCheck ?: throw LedgerProblem("확인할 해지가 없어요.")
    if (task !in tasks || today < task.dueDay || records.any { it.id == id }) throw LedgerProblem("점검 기록이 바뀌었어요. 다시 확인해 주세요.")
    val charge = expenses.singleOrNull { it.id == mark.chargeId && it.service == mark.serviceId }
    if (charge?.nextCharge(LocalDate.ofEpochDay(task.dueDay))?.toEpochDay() != mark.nextBill)
        throw LedgerProblem("구독이나 결제일이 바뀌었어요. 결제처에서 결과를 확인한 뒤 직접 기록해 주세요.")
    if (records.any { it.serviceId == mark.serviceId && it.channel == mark.channel && it.dueDay == mark.nextBill })
        throw LedgerProblem("같은 해지 기록이 있어요. 기존 기록을 확인해 주세요.")
    return withoutTask(task.id).withRecord(FollowUp(id, mark.serviceId, mark.channel, task.dueDay, mark.nextBill, remind))
}

/** 은행 앱을 열거나 돌아온 것만으로 호출하지 않는다. 이달 예정일이 지난 같은 회차만 묶는다. */
fun LedgerView.canReviewPayment(plan: BankPlan, task: CheckTask, today: Long): Boolean {
    val date = LocalDate.ofEpochDay(today)
    val month = YearMonth.from(date)
    if (plan.kind !in setOf(BankKind.SAVINGS, BankKind.CMA, BankKind.TRANSFER) || plan.confirmed(month)) return false
    if (plan !in bankPlans || task !in tasks || task.done || task.ideaKey != plan.reviewKey) return false
    val due = month.atDay(plan.on(month)).toEpochDay()
    return due <= today && task.nextDue(today) == due && tasks.count { !it.done && it.ideaKey == plan.reviewKey } == 1
}

@Throws(LedgerProblem::class)
fun Ledger.reviewPayment(plan: BankPlan, task: CheckTask, today: Long): Ledger {
    if (!canReviewPayment(plan, task, today)) throw LedgerProblem("일정이 바뀌었어요. 이번 달 금액과 점검일을 확인해 주세요.")
    return recording(listOf(Entry.Check(plan.id, this), Entry.Finish(task.id, this)), today, false) {
        error("기존 두 기록만 고칩니다.")
    }
}
