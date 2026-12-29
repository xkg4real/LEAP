package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp

/** 화면에서 저장한 내용. 대화의 확인 카드와 같은 줄로 적는다. [before]는 고친 기록이다. */
internal fun Expense.card(before: Expense?) = Card(Entry.Charge(before?.id, service, name, label, fixed), title,
    listOf("구분" to if (fixed) "고정비" else "구독") + if (included) listOf("금액" to cycle) else listOf("금액" to price, "결제일" to cycle))
internal fun BankPlan.card(before: BankPlan?) = Card(Entry.Plan(before?.id, kind, label), label,
    listOf("구분" to kind.title, "금액" to bankWon(amount), "날짜" to "매월 ${day}일"))
internal fun Holding.card(before: Holding?) = Card(Entry.Asset(before?.name, kind, name), name,
    listOfNotNull("구분" to kind.label, "금액" to bankWon(amount), maturity?.let { "만기" to fullDate(it) }))
internal fun FollowUp.card() = Card(Entry.Stop(serviceId, channel, requestedDay, dueDay), service.name,
    listOf("결제처" to channel.label, "해지 신청일" to fullDate(requestedDay), "확인할 날" to fullDate(dueDay)))

/** 읽은 내용을 채운 입력 화면. 저장은 사용자가 그 화면에서 하고, 저장하면 [saved]로 그 내용과 되돌리기를 알린다. */
internal fun Concept.edit(entry: Entry, saved: (Card, Undo) -> Unit) {
    val s = state
    fun open(page: Page, id: String = "", channel: BillingChannel? = null, fill: FormDraft.() -> Unit = {}) = this.open(page, id, channel) {
        fill()
        chat = saved
    }
    when (entry) {
        is Entry.Charge -> open(Page.EXPENSE, entry.id.orEmpty()) {
            expense = ExpenseDraft("", s.expenses.find { it.id == entry.id }, null, s.today, handed = true).apply {
                service.value = entry.service
                if (entry.id == null) {
                    name.value = entry.name
                    fixed.value = entry.fixed
                }
                entry.rename?.let { name.value = it }
                entry.refixed?.let { fixed.value = it }
                if (entry.label.isNotEmpty()) label.value = entry.label
                entry.amount?.let {
                    included.value = it == 0L
                    currency.value = entry.currency ?: Currency.KRW
                    amount.value = if (it == 0L) "" else currency.value.plain(it)
                }
                entry.day?.let { day.value = it.toString() }
                entry.every?.let { every.value = it }
                entry.first?.let { next.value = it }
                if (entry.trial) trial.value = true
            }
        }
        is Entry.Plan -> open(Page.BANK_FORM, entry.id?.let { "plan:$it" }.orEmpty()) {
            bank = BankDraft(s.bankPlans.find { it.id == entry.id }, null, entry.kind, handed = true).apply {
                kind.value = entry.kind
                (entry.rename ?: entry.label.takeIf { entry.id == null })?.let { name -> label.value = name.takeUnless { it == entry.kind.title }.orEmpty() }
                entry.amount?.let { amount.value = it.toString() }
                entry.day?.let { day.value = it.toString() }
            }
        }
        is Entry.Asset -> {
            val old = s.holdings.find { it.name == entry.before }
            open(Page.ASSET_FORM, old?.id.orEmpty()) {
                asset = AssetDraft(old, handed = true).apply {
                    kind.value = entry.kind
                    name.value = entry.name.takeUnless { it == entry.kind.label }.orEmpty()
                    entry.amount?.let { amount.value = it.toString() }
                    entry.maturity?.let { maturity.value = it }
                }
            }
        }
        is Entry.Goal -> entry.id?.let { open(Page.GOAL_REVIEW, it) } ?: open(Page.GOAL_FORM) { goal = GoalDraft(null, entry, null, s.currentMonth).apply { kind.value = entry.kind } }
        is Entry.Task -> open(Page.TASK_FORM, entry.id.orEmpty())
        is Entry.Check -> open(Page.BANK_FORM, "plan:${entry.planId}")
        is Entry.Finish -> open(Page.TASK_FORM, entry.id)
        is Entry.Stop -> open(Page.FORM, entry.service, entry.channel) { due = entry.due }
        is Entry.Remove -> when (entry.shelf) {
            Shelf.CHARGE -> open(Page.EXPENSE, entry.id)
            Shelf.PLAN -> open(Page.BANK_FORM, "plan:${entry.id}")
            Shelf.ASSET -> s.holdings.find { it.name == entry.id }?.let { open(Page.ASSET_FORM, it.id) }
            Shelf.GOAL -> open(Page.GOAL_REVIEW, entry.id)
            Shelf.TASK -> open(Page.TASK_FORM, entry.id)
        }
    }
}
