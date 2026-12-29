package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.MAX_BANK_AMOUNT
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_ASSET
import io.github.xkg4real.leap.concept.icon
import io.github.xkg4real.leap.concept.signedWon
import io.github.xkg4real.leap.concept.validAssetName
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp

val BankKind.question get() = when (this) {
    BankKind.SALARY, BankKind.DEPOSIT -> "얼마가 들어오나요?"
    BankKind.SAVINGS, BankKind.CMA -> "얼마를 넣나요?"
    BankKind.TRANSFER, BankKind.WITHDRAWAL -> "얼마가 나가나요?"
}
/** 매월 오가는 금액에 더하는 단추. */
val BANK_CHIPS = wonChips(listOf(10_000, 100_000, 1_000_000))

/** 매월 입출금 일정 입력 화면의 판단. */
class BankPlanInput(private val kind: BankKind, private val label: String, amountText: String, dayText: String) {
    private val amount = amountText.toLongOrNull()?.takeIf { it in 1..MAX_BANK_AMOUNT }
    val day = dayText.toIntOrNull()?.takeIf { it in 1..31 }
    val labelProblem = when {
        PrivateInput.mayContainSecret(label) -> "번호와 이메일을 빼고 일정 이름을 적어 주세요."
        label.trim().length > 24 -> "24자 이내로 적어 주세요."
        else -> null
    }
    val amountProblem = if (amountText.isEmpty() || amount != null) null else "1원부터 9,999,999,999원까지 숫자로 입력하세요."
    val dayProblem = if (dayText.isEmpty() || day != null) null else "1일부터 31일 사이로 입력하세요."
    val summary = if (amount == null || day == null) null else "매월 ${day}일 · ${Currency.KRW.format(amount)}"
    val ready = labelProblem == null && amount != null && day != null

    /** 차례로 물을 것. [alarms]는 알림을 줄 수 있는 때인지(예시가 아닌지), [remind]는 이 일정의 알림, [reminders]는 전체 알림이다. */
    fun questions(alarms: Boolean, remind: Boolean, reminders: Boolean): List<FormQuestion> = buildList {
        val note = "예정일 오전 9시 무렵에 알려드려요."
        add(FormQuestion("kind", "무엇을 적을까요?", "종류", kind.title, kind.icon))
        add(FormQuestion("amount", kind.question, "금액", amount?.let(Currency.KRW::format), ready = amount != null, action = STEP_NEXT, typing = true,
            problem = amountProblem, reading = amountReading(amount), hint = "매월 오가는 금액을 적어 주세요."))
        add(FormQuestion("day", "매월 며칠인가요?", "날짜", day?.let { "매월 ${it}일" }, ready = day != null))
        add(FormQuestion("label", "어떤 이름으로 부를까요?", "이름", label.trim().ifEmpty { kind.title }, ready = labelProblem == null, skips = true,
            action = STEP_NEXT, typing = true, problem = labelProblem, hint = "계좌번호나 실명은 입력하지 마세요.", placeholder = kind.title))
        add(switchRow("checked", "이번 달 확인 완료", "직접 확인하면 이번 달 알림은 건너뛰어요."))
        if (!alarms) return@buildList
        add(FormQuestion("askAlarm", "예정일에 알려드릴까요?", "알림", skips = true, action = STEP_ALARM, hint = if (reminders) note else ALARMS_OFF_ASKING, listed = false))
        add(switchRow("alarm", "매월 일정 알림", if (remind && !reminders) "내 정보에서 결제 알림을 켜세요." else note))
    }

    /** [checkedMonth]는 사용자가 직접 확인을 마친 달이다. */
    fun plan(id: String, remind: Boolean, eventId: String?, checkedMonth: String?): BankPlan? {
        if (!ready || amount == null || day == null) return null
        return BankPlan(id, kind, label.trim().ifEmpty { kind.title }, amount, day, remind, eventId, checkedMonth)
    }
}

val AssetKind.question get() = when (this) {
    AssetKind.LOAN -> "얼마가 남았나요?"
    AssetKind.INVEST -> "지금 얼마가 됐나요?"
    AssetKind.OTHER -> "지금 얼마인가요?"
    else -> "얼마가 들어 있나요?"
}
val AssetKind.amountName get() = if (debt) "남은 대출금" else if (this == AssetKind.INVEST) "평가액" else "잔액"
/** 금액에 더하는 단추. 종류마다 자주 적는 자릿수가 다르다. */
val AssetKind.chips get() = wonChips(when (this) {
    AssetKind.CMA, AssetKind.CASH, AssetKind.OTHER -> listOf(10_000, 100_000, 1_000_000)
    AssetKind.LOAN -> listOf(1_000_000, 10_000_000, 100_000_000)
    else -> listOf(100_000, 1_000_000, 10_000_000)
})
/** 만기일을 뒤로 옮기는 단추. */
val AssetKind.maturityChips get() = termChips(if (debt) listOf(12, 60, 120) else listOf(1, 6, 12))

/** 자산 금액 입력 화면의 판단. [dated]는 만기일을 적겠다고 켠 상태다. */
class HoldingInput(
    private val kind: AssetKind, private val name: String, amountText: String, private val dated: Boolean, private val maturity: Long?,
    private val existing: Holding?, private val holdings: List<Holding>,
) {
    private val title = name.trim().ifEmpty { kind.label }
    // 새 항목은 0원으로 시작하지 않는다. 있던 항목은 0원으로 정리할 수 있다.
    val amount = amountText.toLongOrNull()?.takeIf { it in (if (existing == null) 1L else 0L)..MAX_ASSET }
    val nameProblem = when {
        name.isNotBlank() && !validAssetName(title) -> "24자 이내로 적어 주세요. 계좌번호는 적지 마세요."
        holdings.any { it.id != existing?.id && it.name == title } -> "같은 이름의 자산이 있어요. 구분할 이름을 적어 주세요."
        else -> null
    }
    val amountProblem = when {
        amountText.isEmpty() || amount != null -> null
        existing == null -> "1원부터 1조 원 미만까지 숫자로 적어 주세요."
        else -> "0원부터 1조 원 미만까지 숫자로 적어 주세요."
    }
    val ready = amount != null && nameProblem == null && (!dated || !kind.matures || maturity != null)

    /** 차례로 물을 것. 인자는 [BankPlanInput.questions]와 같다. */
    fun questions(alarms: Boolean, remind: Boolean, reminders: Boolean): List<FormQuestion> = buildList {
        val change = if (existing == null || amount == null || amount == 0L) 0L else amount - existing.amount
        // 이름을 비우면 종류의 이름으로 저장한다. 그 이름이 이미 있으면 비워 둘 수 없다.
        val duplicate = holdings.any { it.id != existing?.id && it.name == kind.label }
        val end = maturity.takeIf { dated }
        add(FormQuestion("kind", "무엇을 적을까요?", "종류", kind.label, kind.icon))
        add(FormQuestion("amount", kind.question, kind.amountName, amount?.let(Currency.KRW::format), ready = amount != null, action = STEP_NEXT, typing = true,
            problem = amountProblem, hint = if (amount == 0L) "정리한 항목으로 옮기고 지난 기록은 남겨요." else "금융사 앱에서 본 금액을 원화로 적어 주세요.",
            reading = listOfNotNull(amountReading(amount), if (change != 0L) "적어 둔 금액보다 ${signedWon(change)}" else null).joinToString(" · ").ifEmpty { null }))
        add(FormQuestion("name", "어떤 이름으로 부를까요?", "이름", name.trim().ifEmpty { if (duplicate) null else kind.label }, ready = nameProblem == null,
            skips = !duplicate, action = STEP_NEXT, typing = true, problem = nameProblem, hint = "예: 청년 적금, 비상금. 계좌번호는 적지 마세요.", placeholder = kind.label))
        if (kind.matures) add(FormQuestion("maturity", if (kind.debt) "언제까지 갚나요?" else "만기가 언제인가요?", "만기일", end?.let(::fullDate), ready = end != null,
            skips = true, action = STEP_NEXT, hint = if (kind.debt) "연장이나 상환을 준비할 수 있게 알려드려요." else "만기 뒤에는 이자가 줄 수 있어 미리 알려요."))
        if (end != null && alarms) add(switchRow("alarm", "만기 알림", if (remind && !reminders) ALARMS_OFF else "일주일 전과 만기일 오전 9시 무렵에 알려드려요."))
    }

    /** 저장하면 [today]에 확인한 금액으로 적는다. 지난달까지 적은 금액은 그대로 둔다. */
    fun holding(id: String, remind: Boolean, today: Long): Holding? {
        if (!ready || amount == null) return null
        val end = maturity.takeIf { dated && kind.matures }
        val base = existing ?: Holding(id, kind, title, mapOf(YearMonth.from(LocalDate.ofEpochDay(today)) to amount), today)
        return base.copy(kind = kind, name = title, maturity = end, remind = remind && end != null).record(amount, today)
    }
}

/** 해지 신청 기록 입력 화면의 판단. */
class FollowUpInput(
    private val serviceId: String, private val channel: BillingChannel, private val requested: Long, private val due: Long?, private val today: Long,
) {
    val requestedProblem = if (requested > today) "신청일은 오늘까지 선택할 수 있어요." else null
    /** 신청일이 틀린 동안에는 예정일을 탓하지 않는다. */
    val dueProblem = if (requestedProblem == null && due != null && due < requested) "결제 예정일은 신청일과 같거나 늦어야 해요." else null
    val problem = requestedProblem ?: dueProblem
    val requestedReady = requestedProblem == null
    val dueReady = due != null && dueProblem == null
    val ready = requestedReady && dueReady && channel != BillingChannel.UNKNOWN

    fun record(id: String, remind: Boolean): FollowUp? =
        if (!ready || due == null) null else FollowUp(id, serviceId, channel, requested, due, remind)

    /** 차례로 물을 것. [remind]는 이 기록의 알림, [reminders]는 전체 알림이다. */
    fun questions(demo: Boolean, remind: Boolean, reminders: Boolean): List<FormQuestion> {
        val note = if (demo) "체험용 설정으로 실제 알림은 울리지 않아요." else "확인일 오전 9시 무렵에 한 번 알려드려요. 기기 상태에 따라 늦어질 수 있어요."
        return listOf(
            FormQuestion("requested", "언제 해지를 신청했나요?", "해지 신청일", fullDate(requested), ready = requestedReady, action = STEP_NEXT,
                problem = requestedProblem, hint = "${if (demo) "체험 기준일" else "오늘"} · ${fullDate(today)}"),
            FormQuestion("due", "다음 결제 예정일이 언제인가요?", "다음 결제 예정일", due?.let(::fullDate), ready = dueReady,
                problem = dueProblem, hint = "해지 전에 예정돼 있던 다음 결제일을 선택해 주세요. 지난 날짜도 선택할 수 있어요."),
            alarmQuestion("결제일에 알려드릴까요?", note, reminders),
            switchRow("alarm", "결제일 알림", if (remind && !reminders) "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요." else note),
        )
    }
}

/** 해지 신청 기록을 저장하고 지운 뒤의 말. */
object FollowUpQuestions {
    const val REMOVED = "기록을 삭제했어요."
    fun saved(fresh: Boolean) = if (fresh) "해지 신청을 기록했어요." else "확인 일정을 수정했어요."
}

/** Large balances are easy to mistype by a digit. "1억 2,000만 원" is easier to check than zeros. */
fun koreanAmount(amount: Long): String {
    fun grouped(value: Long) = Currency.KRW.format(value).removeSuffix("원")
    val eok = amount / 100_000_000
    val man = amount % 100_000_000 / 10_000
    val rest = amount % 10_000
    val parts = listOfNotNull("${grouped(eok)}억".takeIf { eok > 0 }, "${grouped(man)}만".takeIf { man > 0 }, grouped(rest).takeIf { rest > 0 })
    return parts.joinToString(" ").ifEmpty { "0" } + if (rest > 0) "원" else " 원"
}
