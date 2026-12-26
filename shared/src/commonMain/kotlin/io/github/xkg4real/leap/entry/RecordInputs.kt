package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.MAX_BANK_AMOUNT
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_ASSET
import io.github.xkg4real.leap.concept.validAssetName
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp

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

    /** [checkedMonth]는 사용자가 직접 확인을 마친 달이다. */
    fun plan(id: String, remind: Boolean, eventId: String?, checkedMonth: String?): BankPlan? {
        if (!ready || amount == null || day == null) return null
        return BankPlan(id, kind, label.trim().ifEmpty { kind.title }, amount, day, remind, eventId, checkedMonth)
    }
}

/** 자산 금액 입력 화면의 판단. [dated]는 만기일을 적겠다고 켠 상태다. */
class HoldingInput(
    private val kind: AssetKind, name: String, amountText: String, private val dated: Boolean, private val maturity: Long?,
    private val existing: Holding?, holdings: List<Holding>,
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

    /** 저장하면 [today]에 확인한 금액으로 적는다. 지난달까지 적은 금액은 그대로 둔다. */
    fun holding(id: String, remind: Boolean, today: Long): Holding? {
        if (!ready || amount == null) return null
        val end = maturity.takeIf { dated && kind.matures }
        val base = existing ?: Holding(id, kind, title, mapOf(YearMonth.from(LocalDate.ofEpochDay(today)) to amount), today)
        return base.copy(kind = kind, name = title, maturity = end, remind = remind && end != null).record(amount, today)
    }
}

/** 해지 신청 기록 입력 화면의 판단. */
class FollowUpInput(private val serviceId: String, private val channel: BillingChannel, private val requested: Long, private val due: Long?, today: Long) {
    val problem = when {
        requested > today -> "신청일은 오늘까지 선택할 수 있어요."
        (due ?: requested) < requested -> "결제 예정일은 신청일과 같거나 늦어야 해요."
        else -> null
    }
    val ready = due != null && problem == null && channel != BillingChannel.UNKNOWN

    fun record(id: String, remind: Boolean): FollowUp? =
        if (!ready || due == null) null else FollowUp(id, serviceId, channel, requested, due, remind)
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
