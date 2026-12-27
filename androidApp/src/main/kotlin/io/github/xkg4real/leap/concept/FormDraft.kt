package io.github.xkg4real.leap.concept

import androidx.compose.runtime.mutableStateOf
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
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

// Each navigation entry owns its draft. Keep only editable values, never a receipt, activity or Bundle.
internal class FormDraft {
    var bank: BankDraft? = null
    var expense: ExpenseDraft? = null
    /** 붙여 넣은 결제 문구. 저장하지 않고 이 화면을 벗어나면 사라진다. */
    val paste = mutableStateOf("")
    var asset: AssetDraft? = null
    /** 대화에서 읽은 값으로 채워 여는 목표 화면. */
    var goal: Entry.Goal? = null
    /** 대화에서 읽은 다음 결제일. */
    var due: Long? = null
    val receipts = mutableStateOf(ReceiptFilter())
}

internal class BankDraft(plan: BankPlan?, event: BankEvent?, preset: BankKind?) {
    val planId = plan?.id
    val kind = mutableStateOf(plan?.kind ?: event?.kind ?: preset ?: BankKind.SALARY)
    val label = mutableStateOf(plan?.label.orEmpty())
    val amount = mutableStateOf((plan?.amount ?: event?.amount)?.toString().orEmpty())
    val day = mutableStateOf((plan?.day ?: event?.let { LocalDate.ofEpochDay(it.day).dayOfMonth })?.toString().orEmpty())
    val checkedMonth = mutableStateOf(plan?.checkedMonth)
    val remind = mutableStateOf(plan?.remind ?: false)
    val deleting = mutableStateOf(false)
}

internal class AssetDraft(item: Holding?) {
    val kind = mutableStateOf(item?.kind ?: AssetKind.DEPOSIT)
    val name = mutableStateOf(item?.name.orEmpty())
    val amount = mutableStateOf(item?.amount?.toString().orEmpty())
    val dated = mutableStateOf(item?.maturity != null)
    val maturity = mutableStateOf(item?.maturity)
    val remind = mutableStateOf(item?.remind ?: false)
    val deleting = mutableStateOf(false)
}

/**
 * [paidDay]와 [paidEvery]는 [payment]에서 읽은 결제일과 주기다. 붙여 넣은 글에 날짜가 없으면 [paidDay]가 null이다.
 * [pasted]면 글에서 읽은 가맹점을 이름 칸에만 넣는다. 사용자가 이름을 고치면 원래 이름은 어디에도 남기지 않는다.
 */
internal class ExpenseDraft(
    service: String, item: Expense?, payment: Payment?, today: Long, paidDay: Long? = payment?.day, paidEvery: Int? = null, pasted: Boolean = false,
) {
    /** 결제에서 읽은 값으로 채웠는지. */
    val filled = payment != null
    val service = mutableStateOf(item?.service ?: if (service == SHOP) CUSTOM_SERVICE else service)
    // Keep the shop name even if the user renames the item. Later charges are matched by it.
    val merchant = item?.merchant ?: payment?.shop?.takeUnless { pasted }.orEmpty()
    val name = mutableStateOf(item?.name ?: payment?.shop.orEmpty())
    val fixed = mutableStateOf(item?.fixed ?: false)
    val label = mutableStateOf(item?.label.orEmpty())
    val currency = mutableStateOf(payment?.currency ?: item?.currency ?: Currency.KRW)
    val amount = mutableStateOf(payment?.let { it.currency.plain(it.amount) } ?: item?.let { it.currency.plain(it.amount) } ?: "")
    // 다른 요금에 포함된 구독의 결제일은 형식만 맞춘 1일이라 쓰지 않는다.
    val day = mutableStateOf((item?.takeUnless { it.included && filled }?.day ?: paidDay?.let { LocalDate.ofEpochDay(it).dayOfMonth })?.toString().orEmpty())
    val every = mutableStateOf(paidEvery ?: item?.every ?: 1)
    // A charge for an included subscription means it is paid separately now.
    val included = mutableStateOf(item?.included == true && payment == null)
    val trial = mutableStateOf(item?.inTrial(today) ?: false)
    /** The date shown for [Expense.first]. Saving it unchanged keeps the original day, such as the 31st. */
    val shown = item?.let { ExpenseInput.shownDate(it, today) }
    val next = mutableStateOf(shown ?: paidDay)
    val aliases = mutableStateOf(item?.aliases.orEmpty())
    val choosingCycle = mutableStateOf(false)
    val resumeFrom = mutableStateOf<YearMonth?>(null)
    val remind = mutableStateOf(item?.remind ?: false)
    // Set when a detected charge belongs to another account of a registered service.
    val separate = mutableStateOf(false)
    val choosing = mutableStateOf(false)
    val choosingCurrency = mutableStateOf(false)
    val deleting = mutableStateOf(false)
}
