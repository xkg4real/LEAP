package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.SpendKind
import io.github.xkg4real.leap.assistant.SpendingReport
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 현금 금액은 며칠만 지나도 달라진다. 이보다 오래된 금액으로는 부족하다고 말하지 않는다. */
const val CASH_DAYS = 7L

/** [until]까지 나갈 돈. [short]는 적어 둔 현금으로 모자라는 금액이고 [from]은 모자라기 시작하는 날이다. */
data class CashOutlook(val held: Long, val leaving: Long, val until: Long, val payday: Boolean, val from: Long, val mostlyBills: Boolean) {
    val short get() = leaving - held
}

private fun LedgerView.active(today: Long) = MonthSchedule(expenses, LocalDate.ofEpochDay(today)).active

/** 이번 달에 확인한 일정은 이미 끝난 것으로 보고 다음 달 날짜를 돌려준다. */
private fun BankPlan.nextOn(today: LocalDate): LocalDate {
    val month = YearMonth.from(today)
    val day = month.atDay(on(month))
    return if (day < today || confirmed(month)) month.plusMonths(1).let { it.atDay(on(it)) } else day
}

/** 다음 월급일(없으면 일주일) 전까지 나갈 돈이 적어 둔 현금보다 많은지. 원화만 더한다. */
fun LedgerView.cashOutlook(today: Long): CashOutlook? {
    val now = LocalDate.ofEpochDay(today)
    val cash = holdings.filter { it.kind == AssetKind.CASH && it.checkedDay >= today - CASH_DAYS }
    if (cash.isEmpty()) return null
    val payday = bankPlans.filter { it.kind == BankKind.SALARY }.minOfOrNull { it.nextOn(now) }?.takeIf { it > now }
    val until = payday ?: now.plusDays(7)
    val bills = active(today).filter { it.currency == Currency.KRW }.mapNotNull { item -> item.nextCharge(now)?.let { it to item.amount } }
    val transfers = bankPlans.filter { it.kind != BankKind.SALARY && it.kind != BankKind.DEPOSIT }.map { it.nextOn(now) to it.amount }
    val leaving = (bills + transfers).filter { it.first < until }.sortedBy { it.first }
    val held = cash.sumOf { it.amount }
    var rest = held
    val from = leaving.firstOrNull { (_, amount) -> rest -= amount; rest < 0 }?.first ?: return null
    return CashOutlook(held, leaving.sumOf { it.second }, until.toEpochDay(), payday != null, from.toEpochDay(),
        bills.filter { it.first < until }.sumOf { it.second } >= transfers.filter { it.first < until }.sumOf { it.second })
}

/** 지난달 같은 기간보다 눈에 띄게 늘었을 때만. 작은 차이는 제안하지 않는다. */
data class SpendingJump(val more: Long, val percent: Int, val kind: SpendKind)

fun LedgerView.spendingJump(today: Long, payments: List<Payment>): SpendingJump? {
    if (payments.isEmpty()) return null
    val now = LocalDate.ofEpochDay(today)
    // 월초 며칠은 결제 한 건으로도 비율이 크게 바뀐다.
    if (now.dayOfMonth < 7) return null
    val report = SpendingReport(payments, expenses.map { it.charge(now) }, now)
    if (!report.comparable || report.partial) return null
    val before = report.same.won
    val more = report.current.won - before
    if (before <= 0 || more < 30_000 || more * 100 < before * 20) return null
    return SpendingJump(more, (more * 100 / before).toInt(), SpendKind.entries.maxBy { report.current.of(it).won - report.same.of(it).won })
}

/** 같은 용도로 겹치기 쉬운 구독. 셋 이상일 때만 말한다. 음악과 AI는 둘부터 겹친다. */
private val overlaps = listOf(
    Triple("동영상", 3, setOf("netflix", "tving", "wavve", "watcha", "disney", "laftel")),
    Triple("음악", 2, setOf("spotify", "melon", "applemusic")),
    Triple("AI", 2, setOf("chatgpt", "claude")),
)

data class Overlap(val label: String, val items: List<Expense>)

fun LedgerView.overlap(today: Long): Overlap? = overlaps.mapNotNull { (label, least, ids) ->
    val items = active(today).filter { it.service in ids && !it.included }
    Overlap(label, items).takeIf { items.map(Expense::service).distinct().size >= least }
}.maxByOrNull { group -> group.items.monthlyAverage()[Currency.KRW] ?: 0L }

/** 앞으로 7일 안에 결제가 몰리는지. 한 달 지출의 3분의 1과 10만원을 모두 넘을 때만 말한다. */
fun LedgerView.busyWeek(today: Long): List<Pair<Expense, Long>>? {
    val now = LocalDate.ofEpochDay(today)
    val schedule = MonthSchedule(expenses, now)
    val week = schedule.active.filter { it.currency == Currency.KRW }
        .mapNotNull { item -> item.nextCharge(now)?.toEpochDay()?.takeIf { it in today + 1..today + 7 }?.let { item to it } }.sortedBy { it.second }
    val sum = week.sumOf { it.first.amount }
    return week.takeIf { it.size >= 3 && sum >= 100_000 && sum * 3 >= schedule.total }
}
