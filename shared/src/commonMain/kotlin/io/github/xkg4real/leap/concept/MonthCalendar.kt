package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.LedgerView

/** 이번 달 뒤로 달력을 넘겨 볼 수 있는 달 수. 언제 등록했는지 모르는 일정이 있어 지난달은 보여 주지 않는다. */
const val CALENDAR_MONTHS = 12L

/** 내 기록의 일정 곁에 적는 말. */
const val SCHEDULE_NOTE = "직접 등록한 일정이에요. 실제 결제 여부는 명세서에서 확인해 주세요."

private const val MAX_DOTS = 4

/** 달력의 점 하나가 뜻하는 일정. */
enum class DayMark(val label: String) { PAYMENT("결제"), INCOME("들어올 돈"), SAVING("저축·이체·만기") }

/** 달력의 하루. [payments]만 정기지출 합계에 들어간다. */
class CalendarDay(
    val date: LocalDate, private val today: LocalDate, private val demo: Boolean,
    val payments: List<Expense>, val income: List<BankPlan>, val transfers: List<BankPlan>, val maturing: List<Holding>,
) {
    val isToday = date == today
    private val gone = date < today
    /** 결제가 끝난 것으로 보는 날. 예시에서는 [Expense.past]처럼 오늘도 들어간다. */
    val past = gone || demo && isToday
    /** 날짜 아래에 찍는 점. 네 건까지는 한 건에 하나씩이고, 더 많으면 세 개만 찍고 나머지 건수를 [more]에 둔다. */
    val marks: List<DayMark>
    val more: Int
    val count = payments.size + income.size + transfers.size + maturing.size

    init {
        val all = payments.map { DayMark.PAYMENT } + income.map { DayMark.INCOME } + (transfers + maturing).map { DayMark.SAVING }
        // 점을 줄여도 그날 있는 종류는 모두 보여 준다.
        val kinds = all.distinct()
        val rest = all.toMutableList().apply { kinds.forEach(::remove) }
        marks = if (count <= MAX_DOTS) all else (kinds + rest.take(MAX_DOTS - 1 - kinds.size)).sorted()
        more = count - marks.size
    }

    private val name = "${date.monthValue}월 ${date.dayOfMonth}일"

    /** 달력 아래에 적는 제목. 내 기록의 지난 날은 일정이 있었다고만 하고 결제됐다고 하지 않는다. */
    val title: String get() {
        val day = if (isToday) "오늘" else name
        val was = if (gone) "있었어요" else "있어요"
        return when {
            payments.isNotEmpty() -> "$day ${if (gone && !demo) "결제 일정이" else "결제가"} ${payments.size}건 $was"
            count > 0 -> "$day 일정이 ${count}건 $was"
            else -> "${day}은 나갈 돈이 ${if (gone) "없었어요" else "없어요"}"
        }
    }

    /** 화면을 읽어 주는 기능이 날짜마다 말하는 문장. 통화가 다르면 더하지 않고 나란히 말한다. */
    val spoken: String get() = buildList {
        add(if (isToday) "오늘 $name" else name)
        fun say(label: String, count: Int, amount: String) { if (count > 0) add("$label ${count}건, $amount") }
        say("결제", payments.size, payments.sums().text())
        say("들어올 돈", income.size, won(income.sumOf { it.amount }))
        say("저축·이체", transfers.size, won(transfers.sumOf { it.amount }))
        say("만기", maturing.size, won(maturing.sumOf { it.amount }))
        if (count == 0) add("일정 없음")
    }.joinToString()

    /** 결제가 두 건 이상일 때 제목 아래에 적는 합계. */
    val sumNote: String? get() = if (payments.size > 1) "합계 ${payments.sums().text()}" else null

    fun note(payment: Expense): String {
        val kind = payment.autoDebit?.takeIf { demo }?.let { "${it.label} 자동이체" } ?: if (payment.fixed) "고정비" else "구독료"
        return "$kind · " + if (date > today) "예정" else payment.status(today, demo)
    }

    fun note(plan: BankPlan): String {
        // 확인 여부는 이번 달 거래만 기록한다.
        val status = if (YearMonth.from(date) == YearMonth.from(today)) plan.status(today) else "예정"
        return listOf(plan.kind.title, status).filter { it != plan.label }.joinToString(" · ")
    }

    fun note(holding: Holding) = "${holding.kind.label} 만기"

    /** 들어올 돈에는 +를 붙인다. */
    fun price(plan: BankPlan) = (if (plan in income) "+" else "") + won(plan.amount)
}

/** 오늘 화면의 한 달 달력. 결제는 [MonthSchedule]과 같은 규칙으로 골라 건수와 합계가 정기지출 화면과 같다. */
class MonthCalendar(book: LedgerView, val month: YearMonth, val today: LocalDate, private val demo: Boolean = false) {
    private val schedule = MonthSchedule(book.expenses, month.atDay(1))
    val total = schedule.total
    val foreign = schedule.foreign
    val days: List<CalendarDay>
    /** 첫 주에서 이 달이 아닌 칸의 수. */
    val lead: Int
    /** 일요일에 시작하는 주. 이 달이 아닌 칸은 비워 둔다. */
    val weeks: List<List<CalendarDay?>>

    init {
        val payments = schedule.billed.groupBy { it.day }
        val plans = book.bankPlans.groupBy { it.on(month) }
        val maturing = book.holdings.filter { it.amount > 0 }.groupBy { it.maturity }
        days = (1..month.lengthOfMonth()).map { number ->
            val date = month.atDay(number)
            val (income, transfers) = plans[number].orEmpty().partition { it.kind == BankKind.SALARY || it.kind == BankKind.DEPOSIT }
            CalendarDay(date, today, demo, payments[number].orEmpty(), income, transfers, maturing[date.toEpochDay()].orEmpty())
        }
        // 1970년 1월 1일은 목요일이다.
        lead = (month.atDay(1).toEpochDay() + 4).mod(7)
        weeks = (List(lead) { null } + days).chunked(7).map { week -> week + List(7 - week.size) { null } }
    }

    val payments = schedule.billed.size
    /** 예정일이 지난 원화 결제와 앞으로 남은 원화 결제. */
    val passed = days.filter { it.past }.sumOf { it.payments.wonTotal() }
    val left = total - passed
    /** 이 달에 있는 종류. 색 설명은 이것만 적는다. */
    val marks = days.flatMap { it.marks }.distinct().sorted()

    /** 달을 넘겼을 때 먼저 고르는 날. 이번 달은 오늘이고 다른 달은 첫 결제일이다. */
    val opening: CalendarDay = days.find { it.isToday } ?: days.find { it.payments.isNotEmpty() } ?: days.find { it.count > 0 } ?: days.first()

    val isCurrent = month == YearMonth.from(today)
    val name: String get() = "${month.monthValue}월".let { if (month.year == today.year) it else "${month.year}년 $it" }
    val heading: String get() = if (isCurrent) "이번 달 정기지출" else "${month.monthValue}월 정기지출"
    /** 합계 아래에 적는 말. 한 줄에 다 들어가지 않으면 이 자리에서 줄을 바꾼다. */
    val summary: List<String> get() = when {
        payments == 0 -> listOf("예정된 결제가 없어요")
        !isCurrent -> listOf("결제 ${payments}건 예정")
        demo -> listOf("결제 ${won(passed)}", "예정 ${won(left)}")
        else -> listOf("지난 일정 ${won(passed)}", "오늘부터 ${won(left)}")
    }
}

/** 달력에 보여 줄 일정이 하나라도 있는지. 없으면 첫 안내를 보여 준다. */
fun LedgerView.hasCalendar(today: LocalDate): Boolean {
    val month = YearMonth.from(today)
    return expenses.any { it.activeIn(month) } || bankPlans.isNotEmpty() || holdings.any { item ->
        item.amount > 0 && item.maturity?.let { YearMonth.from(LocalDate.ofEpochDay(it)) in month..month.plusMonths(CALENDAR_MONTHS) } == true
    }
}

/** 가장 먼저 오는 결제일과 그날의 결제. */
class NextPayment(val date: LocalDate, val items: List<Expense>) {
    /** "12월 22일 전기요금 30,000원". 같은 날 여러 건이면 이름 대신 건수를 적는다. */
    fun text(today: LocalDate): String =
        "${shortDate(date.toEpochDay(), today.toEpochDay())} ${items.singleOrNull()?.title ?: "${items.size}건"} ${items.sums().text()}"

    /** 달력을 넘겨서 볼 수 있는 날인지. */
    fun reachable(today: LocalDate) = YearMonth.from(today).monthsUntil(YearMonth.from(date)) <= CALENDAR_MONTHS
}

fun LedgerView.nextPayment(from: LocalDate): NextPayment? =
    expenses.mapNotNull { item -> item.nextCharge(from)?.let { it to item } }.groupBy({ it.first }, { it.second })
        .minByOrNull { it.key }?.let { NextPayment(it.key, it.value) }
