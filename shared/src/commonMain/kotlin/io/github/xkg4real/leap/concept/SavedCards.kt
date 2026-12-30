package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger

/** 화면에서 저장한 내용. 대화의 확인 카드와 같은 줄로 적는다. [before]는 고친 기록이다. */
fun Expense.card(before: Expense?) = Card(Entry.Charge(before?.id, service, name, label, fixed), title,
    listOf("구분" to if (fixed) "고정비" else "구독") + if (included) listOf("금액" to cycle) else listOf("금액" to price, "결제일" to cycle))
fun BankPlan.card(before: BankPlan?) = Card(Entry.Plan(before?.id, kind, label), label,
    listOf("구분" to kind.title, "금액" to won(amount), "날짜" to "매월 ${day}일"))
fun Holding.card(before: Holding?) = Card(Entry.Asset(before?.name, kind, name), name,
    listOfNotNull("구분" to kind.label, "금액" to won(amount), maturity?.let { "만기" to fullDate(it) }))
fun FollowUp.card() = Card(Entry.Stop(serviceId, channel, requestedDay, dueDay), service.name,
    listOf("결제처" to channel.label, "해지 신청일" to fullDate(requestedDay), "확인할 날" to fullDate(dueDay)))

/** 화면에서 지운 내용. */
fun Expense.removed() = Card(Entry.Remove(Shelf.CHARGE, id), title, listOf("지우기" to if (included) cycle else "$cycle $price"))
fun BankPlan.removed() = Card(Entry.Remove(Shelf.PLAN, id), label, listOf("지우기" to "매월 ${day}일 ${won(amount)}"))
fun Holding.removed() = Card(Entry.Remove(Shelf.ASSET, name), name, listOf("지우기" to won(amount)))

/**
 * 대화의 카드 [entry]에서 연 입력 화면이 한 일. [before]와 [after]는 그 화면에서 저장하기 전과 뒤의 원장이다.
 * 고치던 기록이 없어졌으면 지운 카드이고, 새로 적은 것도 고치던 것도 없으면 null이다.
 */
fun savedCard(entry: Entry, before: Ledger, after: Ledger): Card? = when (entry) {
    is Entry.Charge -> {
        val old = before.expenses.find { it.id == entry.id }
        kept(old, before.expenses, after.expenses) { it.id }?.card(old) ?: old?.removed()
    }
    is Entry.Plan -> {
        val old = before.bankPlans.find { it.id == entry.id }
        kept(old, before.bankPlans, after.bankPlans) { it.id }?.card(old) ?: old?.removed()
    }
    is Entry.Asset -> {
        val old = before.holdings.find { it.name == entry.before }
        kept(old, before.holdings, after.holdings) { it.id }?.card(old) ?: old?.removed()
    }
    is Entry.Stop -> kept(null, before.records, after.records) { it.id }?.card()
    is Entry.Goal, is Entry.Task, is Entry.Check, is Entry.Finish, is Entry.Remove -> null
}

/** 고치던 기록이면 같은 id를, 새로 적었으면 전에 없던 id를 찾는다. */
private fun <T : Any> kept(old: T?, before: List<T>, after: List<T>, id: (T) -> String): T? {
    val known = before.map(id)
    return after.find { if (old != null) id(it) == id(old) else id(it) !in known }
}

/** 화면에서 바꾼 것을 되돌렸을 때 활동 기록에 적는 말. */
val Entry.undoEvent get() = when (this) {
    is Entry.Plan -> "입출금 변경 되돌리기"
    is Entry.Asset -> "자산 변경 되돌리기"
    is Entry.Stop -> "해지 기록 되돌리기"
    else -> "정기지출 변경 되돌리기"
}
