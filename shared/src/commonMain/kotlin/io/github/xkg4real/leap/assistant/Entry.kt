package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

enum class Shelf { CHARGE, PLAN, ASSET, GOAL }

/**
 * 대화에서 읽은 기록 하나. 사용자가 확인하기 전에는 어디에도 저장하지 않는다.
 * [Charge.id], [Plan.id], [Asset.before]가 있으면 그 기록을 고치는 것이고, 이때 비어 있는 값은 그대로 둔다는 뜻이다.
 */
sealed interface Entry {
    data class Charge(
        val id: String?, val service: String, val name: String, val label: String = "", val fixed: Boolean = false,
        val amount: Long? = null, val currency: Currency? = null, val day: Int? = null, val every: Int? = null,
        /** 첫 결제일. 매달 내는 돈이 아니거나 무료 체험일 때만 있다. */
        val first: Long? = null, val trial: Boolean = false,
    ) : Entry
    data class Plan(val id: String?, val kind: BankKind, val label: String, val amount: Long? = null, val day: Int? = null) : Entry
    data class Asset(val before: String?, val kind: AssetKind, val name: String, val amount: Long? = null, val maturity: Long? = null) : Entry
    /** [planIds]는 새 목표에 모으는 것으로 볼 적금과 CMA 일정이다. [id]가 있으면 그 목표의 금액과 기한만 고친다. */
    data class Goal(val title: String, val target: Long, val deadline: YearMonth, val planIds: Set<String> = emptySet(), val id: String? = null) : Entry
    /** 이번 달 일정을 직접 확인했다는 표시. */
    data class Check(val planId: String) : Entry
    /** 해지를 신청했다는 기록. 다음 결제일에 청구가 없는지 확인하게 한다. */
    data class Stop(val service: String, val channel: BillingChannel, val requested: Long, val due: Long) : Entry
    data class Remove(val shelf: Shelf, val id: String) : Entry
}

/** 저장 결과. [undo]는 그 뒤에 다른 기록이 바뀌지 않았을 때만 되돌리고 성공 여부를 알려 준다. */
sealed interface Recorded {
    class Done(val undo: ((Boolean) -> Unit) -> Unit) : Recorded
    data class Failed(val reason: String) : Recorded
}

/** 확인 카드에 그대로 보여 줄 내용. 저장할 값은 모두 여기에 적는다. */
class Card(val entry: Entry, val title: String, val rows: List<Pair<String, String>>)

/** 목표 화면이 계산한 문장. 대화는 숫자를 다시 계산하지 않는다. */
data class GoalView(
    val id: String, val title: String, val detail: String, val planIds: Set<String> = emptySet(),
    /** 모으는 목표일 때만 있다. 지출 상한처럼 기한이 없는 목표는 대화에서 고치지 않는다. */
    val target: Long? = null, val deadline: YearMonth? = null,
)

internal enum class Slot { AMOUNT, DAY, DATE, SHELF, WHICH }

internal enum class Deed { WRITE, CHECK, STOP, REMOVE }

/** 읽는 중인 기록. 말하지 않은 값은 비워 두고 하나씩 되묻는다. */
internal data class Draft(
    val shelf: Shelf, val name: String,
    val deed: Deed = Deed.WRITE,
    /** 고칠 기록의 id. 자산은 이름이다. */
    val target: String? = null,
    /** 이미 있는 기록 가운데 어느 것인지 아직 모르면 고를 수 있는 것들. */
    val options: List<String> = emptyList(),
    val service: String = CUSTOM_SERVICE, val label: String = "", val fixed: Boolean? = null,
    val bank: BankKind? = null, val asset: AssetKind? = null,
    val amount: Long? = null, val currency: Currency = Currency.KRW,
    /** 지금 금액에 더하거나 뺄 때 1 또는 -1. */
    val step: Int = 0,
    val day: Int? = null, val every: Int? = null, val date: LocalDate? = null, val month: YearMonth? = null,
    val trial: Boolean = false, val included: Boolean = false,
    /** 금액이나 날짜를 바꾸겠다고만 말했다. */
    val wants: Slot? = null,
    val channel: BillingChannel? = null,
    /** 매달 넣는 돈인지 모아 둔 돈인지 모른다. */
    val unclear: Boolean = false,
    /** 한 번 쓴 돈처럼 말했다. */
    val once: Boolean = false,
)
