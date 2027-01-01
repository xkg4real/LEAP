package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 이번 질문에서 나온 값을 적는 곳. 여기에 없는 금액, 비율, 날짜를 쓴 답은 보여 주지 않는다. */
internal interface Facts {
    /** 실제로 보낸 행의 이름과 금액·날짜. 같은 질문에서만 서로 대조한다. */
    fun item(handle: String, name: String, value: ItemValue) {}
    fun amount(value: Long, currency: Currency = Currency.KRW)
    /** "13.7%"처럼 앱이 적은 비율. */
    fun rate(text: String)
    fun date(day: LocalDate)
    fun month(month: YearMonth)
    /** 매달 며칠에 나가는 결제일. */
    fun monthDay(day: Int)
    fun count(value: Long)
    /** 사용자가 한 말에 든 값. 단위 없이 말한 "월급 300"도 읽는다. */
    fun said(text: String)
    /** 비서가 정한 가정. 답 아래에 가정이라고 적는다. */
    fun assume(value: Long, currency: Currency)
    fun knows(value: Long, currency: Currency): Boolean
}

/** 도구가 돌려줄 글. */
internal class ToolText(val content: String, val failed: Boolean = false, val kinds: Map<String, Int> = emptyMap())

/** 도구 묶음. 한 질문에 하나를 만들고 버린다. */
internal interface Toolbox {
    val budget: BudgetDraft? get() = null
    fun amountBatch(question: String, previous: Said?): AmountBatch? = null
    fun asked(question: String, previous: List<Card> = emptyList()) {}
    val specs: List<ToolSpec>
    /** 모르는 도구나 잘못된 인자도 던지지 않고 까닭을 돌려준다. */
    fun run(call: ToolCall): ToolResult
    /** "정기지출을 확인하고 있어요"처럼 화면에 보일 한 줄. */
    fun doing(name: String): String
    val checked: List<Checked>
    val cards: List<Card>
    /** 제안 도구가 비서에게 보여 준 카드만 앞말에 남긴다. */
    val maskedCards: List<Card> get() = emptyList()
    /** 답 아래에 띄울, 해지할지 묻는 카드. */
    val cancel: CancelOffer? get() = null
    /** 답에 붙일 화면. 마지막으로 확인한 기록이나 해지 안내다. */
    val link: AssistantLink?
    /** `report_today`를 불렀을 때만 있다. */
    val today: List<TodayItem>?
    /** 번호를 아직 이름으로 바꾸지 않은 모델의 글. 글꾸밈을 먼저 걷어 내고 이름을 한 번만 되돌린다. */
    val maskedToday: List<TodayItem>? get() = today
}

internal enum class HandleKind(val letter: Char) { CHARGE('c'), PLAN('p'), ASSET('a'), GOAL('g'), TASK('t'), RECORD('r'), IDEA('i') }

/** 앱 안의 식별자를 "c1"처럼 짧은 번호로 바꾼다. 식별자는 밖으로 나가지 않는다. 자산은 이름이 식별자다. */
internal class Handles(book: LedgerView) {
    private val ids = mapOf(
        HandleKind.CHARGE to book.expenses.map { it.id }, HandleKind.PLAN to book.bankPlans.map { it.id },
        HandleKind.ASSET to book.holdings.map { it.name }, HandleKind.GOAL to book.goals.map { it.id },
        HandleKind.TASK to book.tasks.map { it.id }, HandleKind.RECORD to book.records.map { it.id },
    ).mapValuesTo(mutableMapOf()) { it.value.toMutableList() }

    /** 제안의 번호는 도구가 제안을 꺼낼 때 매긴다. */
    fun of(kind: HandleKind, id: String): String {
        val known = ids.getOrPut(kind) { mutableListOf() }
        if (id !in known) known += id
        return "${kind.letter}${known.indexOf(id) + 1}"
    }

    fun find(kind: HandleKind, handle: String): String? = handle.trim().lowercase().takeIf { it.firstOrNull() == kind.letter }
        ?.drop(1)?.toIntOrNull()?.let { ids[kind]?.getOrNull(it - 1) }
}
