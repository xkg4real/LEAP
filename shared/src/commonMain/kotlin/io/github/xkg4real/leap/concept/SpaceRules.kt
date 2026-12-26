package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 앱이 처음부터 보여 주는 네 공간. [preset]은 이 공간에서 새로 만드는 일정의 종류다. */
enum class Space(
    val key: String, val title: String, val icon: String, val preset: BankKind?,
    /** 대화에 묻거나 적을 말의 예. */
    val prompt: String,
) {
    EXPENSE("expense", "정기지출", "receipt", null, "이번 달 정기지출 얼마야?"),
    BANK("bank", "수입·이체", "income", BankKind.SALARY, "월급 300만원 25일"),
    SAVINGS("savings", "예·적금", "savings", BankKind.SAVINGS, "적금 납입일 알려줘"),
    ASSET("asset", "자산", "bank", BankKind.CMA, "예금 500만원 있어");

    fun plans(book: LedgerView): List<BankPlan> = book.bankPlans.filter {
        when (it.kind) {
            BankKind.SAVINGS -> this == SAVINGS
            BankKind.CMA -> this == ASSET
            else -> this == BANK
        }
    }
}

/** 공간을 보여 줄 순서. 네 공간의 이름만 담고 사용자가 적은 이름이나 금액은 담지 않는다. */
data class SpaceLayout(
    val order: List<Space> = Space.entries,
    val hidden: Set<Space> = emptySet(),
    val pinned: Space? = null,
) {
    val visible get() = (listOfNotNull(pinned) + order).distinct().filterNot { it in hidden }

    /** 숨기거나 다시 보여 준다. 마지막 하나는 숨기지 않는다. */
    fun toggle(item: Space) = when {
        item in hidden -> copy(hidden = hidden - item)
        visible.size == 1 -> this
        else -> copy(hidden = hidden + item, pinned = pinned?.takeUnless { it == item })
    }

    fun pin(item: Space?) = copy(pinned = item)

    fun moveUp(item: Space): SpaceLayout {
        val previous = visible.getOrNull(visible.indexOf(item) - 1) ?: return this
        if (previous == pinned) return this
        return copy(order = order.toMutableList().apply {
            remove(item)
            add(indexOf(previous), item)
        })
    }

    fun encode() = order.joinToString(",") {
        (if (it == pinned) "+" else if (it in hidden) "-" else "") + it.key
    }

    companion object {
        /** 알아볼 수 없는 값은 처음 순서로 되돌린다. */
        fun decode(value: String): SpaceLayout {
            val keys = value.split(",")
            val items = keys.map { key ->
                Space.entries.find { it.key == key.trimStart('+', '-') } ?: return SpaceLayout()
            }
            if (items.size != Space.entries.size || items.toSet().size != items.size) return SpaceLayout()
            val hidden = items.filterIndexed { index, _ -> keys[index].startsWith("-") }.toSet()
            if (hidden.size == items.size) return SpaceLayout()
            return SpaceLayout(items, hidden, items.getOrNull(keys.indexOfFirst { it.startsWith("+") }))
        }
    }
}

/** 자산에 직접 적은 예금과 적금. 적은 금액이 없으면 null이고, 그때는 이번 달 납입액을 대신 보여 준다. */
fun LedgerView.savingsBalance(): Long? = holdings
    .filter { it.amount > 0 && (it.kind == AssetKind.DEPOSIT || it.kind == AssetKind.SAVINGS) }
    .takeIf { it.isNotEmpty() }?.sumOf { it.amount }

/** 공간 카드에 크게 보여 줄 금액과 그 아래 설명. */
data class SpaceMetric(val value: String, val hint: String)

fun Space.metric(book: LedgerView, today: Long): SpaceMetric {
    val date = LocalDate.ofEpochDay(today)
    val month = YearMonth.from(date)
    val plans = plans(book)
    val checked = plans.filter { it.checkedMonth == month.toString() }
    val confirmed = won(checked.sumOf { it.amount })
    return when (this) {
        Space.EXPENSE -> {
            val billed = MonthSchedule(book.expenses, date).billed
            SpaceMetric(billed.sums().text(), if (book.expenses.isEmpty()) "등록한 지출이 없어요" else "이번 달 일정 ${billed.size}건")
        }
        Space.BANK -> SpaceMetric(won(plans.filter { it.kind == BankKind.SALARY || it.kind == BankKind.DEPOSIT }.sumOf { it.amount }),
            if (plans.isEmpty()) "등록한 일정이 없어요" else "입금 예정액 · 전체 ${plans.size}건")
        Space.SAVINGS -> {
            val paid = "납입 확인 ${checked.size}/${plans.size}건".takeIf { plans.isNotEmpty() }
            book.savingsBalance()?.let { SpaceMetric(won(it), listOfNotNull("직접 적은 금액", paid).joinToString(" · ")) }
                ?: SpaceMetric(confirmed, paid ?: "등록한 일정이 없어요")
        }
        Space.ASSET -> book.holdings.net(month)?.let { net ->
            SpaceMetric(won(net), if (book.holdings.any { it.kind.debt && it.amount > 0 }) "직접 적은 순자산" else "직접 적은 자산 합계")
        } ?: SpaceMetric(confirmed, if (plans.isEmpty()) "적은 자산이 없어요" else "CMA 이체 확인 ${checked.size}건")
    }
}

/** 공간을 열었을 때 금액 아래에 적는 설명. 앱이 확인한 잔액이 아니라는 점을 늘 함께 적는다. */
fun Space.basis(book: LedgerView, today: Long): String = when (this) {
    Space.EXPENSE -> "이번 달 등록한 구독료와 고정비의 합계예요."
    Space.BANK -> "월급과 기타 입금 일정만 더했어요. 이체와 출금은 따로 확인하세요."
    Space.SAVINGS -> {
        val plans = plans(book)
        val month = YearMonth.from(LocalDate.ofEpochDay(today)).toString()
        if (book.savingsBalance() == null) "이번 달 적금 일정 중 직접 납입을 확인한 금액이에요."
        else "자산에 직접 적은 예금과 적금의 합계예요." + if (plans.isEmpty()) "" else
            " 이번 달에 확인한 납입액은 ${won(plans.filter { it.checkedMonth == month }.sumOf { it.amount })}이에요."
    }
    Space.ASSET -> "이번 달 직접 확인한 CMA 이체만 더했어요. 잔액과 평가액은 은행이나 증권사에서 확인하세요."
}
