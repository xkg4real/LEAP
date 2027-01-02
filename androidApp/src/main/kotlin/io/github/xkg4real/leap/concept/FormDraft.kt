package io.github.xkg4real.leap.concept

import androidx.compose.runtime.mutableStateOf
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.entry.ExpenseInput
import io.github.xkg4real.leap.entry.GoalInput
import io.github.xkg4real.leap.entry.MovedDates
import io.github.xkg4real.leap.entry.PaidDates
import io.github.xkg4real.leap.followup.FollowUp
import java.util.UUID

// Each navigation entry owns its draft. Keep only editable values, never a receipt, activity or Bundle.
// [handed] marks values that came from the chat. Such a form opens on the review page and asks only what is missing.
internal class FormDraft {
    var bank: BankDraft? = null
    var expense: ExpenseDraft? = null
    /** 붙여 넣은 결제 문구. 저장하지 않고 이 화면을 벗어나면 사라진다. */
    val paste = mutableStateOf("")
    var asset: AssetDraft? = null
    var goal: GoalDraft? = null
    var task: TaskDraft? = null
    var space: SpaceDraft? = null
    var plan: SavePlanDraft? = null
    /** 원본 행 없이 시뮬레이션 입력용 월과 합계만 보관한다. */
    var budget: io.github.xkg4real.leap.agent.BudgetDraft? = null
    var purchaseAmount: Long? = null
    var purchaseLiving: Long? = null
    var purchaseExtra: Long? = null
    var statementMonth: String? = null
    var statementIncome: Long? = null
    var statementSpending: Long? = null
    /** 대화의 저축 점검 초안. 저장 전까지 화면에만 보관한다. */
    var flexibleDraft: io.github.xkg4real.leap.assistant.ui.FlexibleWatchDraft? = null
    var compoundDraft: io.github.xkg4real.leap.assistant.ui.CompoundWatchDraft? = null
    val ruleInput = mutableStateOf(RuleInput())
    var watchDraft: Pair<Long, Long>? = null
    var stop: StopDraft? = null
    var backup: BackupDraft? = null
    /** 대화에서 읽은 다음 결제일. */
    var due: Long? = null
    /** 대화의 확인 카드에서 열었으면, 화면에서 저장한 내용과 되돌리기를 그 카드에 넘긴다. */
    var chat: ((Card, Undo) -> Unit)? = null
    val receipts = mutableStateOf(ReceiptFilter())
}

/** 같은 예시를 다시 골라도 새 편집이다. 긴 붙여넣기는 보관하지 않고 회전 뒤에도 승인을 막는다. */
internal class RuleInput(next: String = "", previous: String = "") {
    val tooLong = next.length > 160
    val text = if (tooLong) previous else next
}

/** 비밀번호는 이 화면이 떠 있는 동안 메모리에만 둔다. */
internal class BackupDraft {
    val password = mutableStateOf("")
    val again = mutableStateOf("")
    val detected = mutableStateOf(false)
    val steps = Steps()
}

internal class BankDraft(plan: BankPlan?, event: BankEvent?, preset: BankKind?, handed: Boolean = false) {
    val planId = plan?.id
    val kind = mutableStateOf(plan?.kind ?: event?.kind ?: preset ?: BankKind.SALARY)
    // 이름을 짓지 않은 일정은 종류의 이름으로 저장된다. 빈칸으로 열어야 종류를 고칠 때 이름도 따라간다.
    val label = mutableStateOf(plan?.label?.takeUnless { it == plan.kind.title }.orEmpty())
    val amount = mutableStateOf((plan?.amount ?: event?.amount)?.toString().orEmpty())
    val day = mutableStateOf((plan?.day ?: event?.let { LocalDate.ofEpochDay(it.day).dayOfMonth })?.toString().orEmpty())
    // 확인 당시의 금액과 날짜가 달라지면 입력 경로(직접 입력, 말로 적기, 칩)와 상관없이 다시 확인한다.
    private data class Checked(val month: String, val kind: BankKind, val amount: Long?, val day: Int?)
    private val checked = mutableStateOf(plan?.checkedMonth?.let { Checked(it, plan.kind, plan.amount, plan.day) })
    private fun current(month: String) = Checked(month, kind.value, amount.value.toLongOrNull(), day.value.toIntOrNull())
    fun confirmed(month: String) = checked.value == current(month)
    fun confirm(month: String, on: Boolean) { checked.value = if (on) current(month) else null }
    val remind = mutableStateOf(plan?.remind ?: false)
    val deleting = mutableStateOf(false)
    val steps = Steps(plan != null, handed || event != null, if (preset != null) setOf("kind") else emptySet())
}

internal class AssetDraft(item: Holding?, handed: Boolean = false) {
    val kind = mutableStateOf(item?.kind ?: AssetKind.DEPOSIT)
    val name = mutableStateOf(item?.name?.takeUnless { it == item.kind.label }.orEmpty())
    val amount = mutableStateOf(item?.amount?.toString().orEmpty())
    val maturity = mutableStateOf(item?.maturity)
    val remind = mutableStateOf(item?.remind ?: false)
    val deleting = mutableStateOf(false)
    val steps = Steps(item != null, handed)
}

/**
 * [paidDay]와 [paidEvery]는 [payment]에서 읽은 결제일과 주기다. 붙여 넣은 글에 날짜가 없으면 [paidDay]가 null이다.
 * [pasted]면 글에서 읽은 가맹점을 이름 칸에만 넣는다. 사용자가 이름을 고치면 원래 이름은 어디에도 남기지 않는다.
 */
internal class ExpenseDraft(
    service: String, item: Expense?, payment: Payment?, today: Long, paidDay: Long? = payment?.day, paidEvery: Int? = null,
    val pasted: Boolean = false, handed: Boolean = false,
) {
    val service = mutableStateOf(item?.service ?: if (service == SHOP) CUSTOM_SERVICE else service)
    val query = mutableStateOf("")
    // Keep the shop name even if the user renames the item. Later charges are matched by it.
    val merchant = item?.merchant ?: payment?.shop?.takeUnless { pasted }.orEmpty()
    val name = mutableStateOf(item?.name ?: payment?.shop.orEmpty())
    val fixed = mutableStateOf(item?.fixed ?: false)
    val label = mutableStateOf(item?.label.orEmpty())
    val currency = mutableStateOf(payment?.currency ?: item?.currency ?: Currency.KRW)
    val amount = mutableStateOf(payment?.let { it.currency.plain(it.amount) } ?: item?.takeUnless { it.included }?.let { it.currency.plain(it.amount) } ?: "")
    /** The date shown for [Expense.first]. Saving it unchanged keeps the original day, such as the 31st. */
    val shown = item?.let { ExpenseInput.shownDate(it, today) }
    /** 글이나 알림에서 읽은 결제일이 주기를 바꿀 때 어떻게 달라지는지. */
    val moved = mutableStateOf(when {
        payment == null -> null
        item == null -> MovedDates.fresh(paidEvery, paidDay)
        else -> MovedDates.of(item, paidEvery, paidDay, today)
    })
    val day = mutableStateOf(moved.value?.filled?.day ?: item?.takeUnless { it.included }?.day?.toString().orEmpty())
    val every = mutableStateOf(paidEvery ?: item?.every ?: 1)
    // A charge for an included subscription means it is paid separately now.
    val included = mutableStateOf(item?.included == true && payment == null)
    val trial = mutableStateOf(item?.inTrial(today) ?: false)
    val next = mutableStateOf(moved.value.let { if (it != null) it.filled.next else shown ?: paidDay })
    /** 체험을 켠 동안 고른 첫 결제일. 체험을 끄면 [next]가 그대로 남는다. */
    val trialDate = mutableStateOf<Long?>(null)
    val aliases = mutableStateOf(item?.aliases.orEmpty())
    val resumeFrom = mutableStateOf<YearMonth?>(null)
    val remind = mutableStateOf(item?.remind ?: false)
    // Set when a detected charge belongs to another account of a registered service.
    val separate = mutableStateOf(false)
    val choosingCurrency = mutableStateOf(false)
    val deleting = mutableStateOf(false)
    val steps = Steps(item != null, handed || payment != null)

    /** 결제 주기를 바꾼다. 글에서 읽은 결제일이 어떻게 달라지는지는 [MovedDates]가 정한다. */
    fun pay(picked: Int) {
        every.value = picked
        moved.value?.pay(picked, PaidDates(day.value, next.value))?.let {
            moved.value = it.moved
            day.value = it.now.day
            next.value = it.now.next
        }
        // Moving between a day and a date keeps what the user already typed.
        if (picked == 1 && day.value.isEmpty()) day.value = next.value?.let { LocalDate.ofEpochDay(it).dayOfMonth.toString() }.orEmpty()
    }
}

/** [spoken]은 대화에서 읽은 목표, [preselected]는 자금 계획에서 넘어온 일정이다. */
internal class GoalDraft(goal: Goal?, spoken: Entry.Goal?, preselected: Set<String>?, month: YearMonth) {
    val kind = mutableStateOf(goal?.kind ?: GoalKind.COMBINED)
    val title = mutableStateOf(goal?.title ?: spoken?.title.orEmpty())
    val amount = mutableStateOf((goal?.target ?: spoken?.target)?.toString().orEmpty())
    private val deadline = goal?.deadline ?: spoken?.deadline
    private var shown = GoalInput.shownMonths(deadline, month)
    val months = mutableStateOf(shown)
    val plans = mutableStateOf(goal?.planIds ?: preselected ?: spoken?.planIds.orEmpty())
    val deleting = mutableStateOf(false)
    val steps = Steps(goal != null, spoken != null, if (preselected != null) setOf("kind", "plans") else emptySet())

    /** 화면을 연 채 달이 바뀌면 남은 달도 함께 준다. 그대로 두면 고치지 않은 기한이 한 달 밀린다. */
    fun follow(month: YearMonth) {
        val now = GoalInput.shownMonths(deadline, month)
        if (months.value == shown) months.value = now
        shown = now
    }
}

/** [ready]는 목표나 제안에서 이름과 날짜가 정해져 온 점검이다. */
internal class TaskDraft(task: CheckTask?, title: String, due: Long, ready: Boolean) {
    val title = mutableStateOf(title)
    val due = mutableStateOf(due)
    val monthly = mutableStateOf(task?.monthly == true)
    val remind = mutableStateOf(task?.remind == true)
    val savePlan = mutableStateOf(false)
    val deleting = mutableStateOf(false)
    val steps = Steps(task != null, handed = task == null && ready)
}

internal class SpaceDraft(space: CustomSpace?) {
    val title = mutableStateOf(space?.title.orEmpty())
    val goals = mutableStateOf(space?.goalIds.orEmpty())
    val plans = mutableStateOf(space?.planIds.orEmpty())
    val steps = Steps(space != null)
}

/** [space]가 비어 있으면 새 공간에 담는다. */
internal class SavePlanDraft(space: String, title: String) {
    val space = mutableStateOf(space)
    val title = mutableStateOf(title)
    val steps = Steps(handed = true)
}

internal class StopDraft(record: FollowUp?, due: Long?, requestedDay: Long) {
    val id = record?.id ?: UUID.randomUUID().toString()
    val requested = mutableStateOf(record?.requestedDay ?: requestedDay)
    val due = mutableStateOf(record?.dueDay ?: due)
    val remind = mutableStateOf(record?.remind ?: false)
    val steps = Steps(record != null, due != null)
}
