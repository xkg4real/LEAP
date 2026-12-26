package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import java.time.ZoneId
import kotlin.math.abs

internal data class BankRow(
    val event: BankEvent,
    val previous: BankEvent?,
    val opposite: BankEvent?,
    val linked: BankPlan?,
    val similar: BankPlan?,
)

internal fun BankPlan.on(month: YearMonth): Int = day.coerceAtMost(month.lengthOfMonth())

// These comparisons are hints. No transfer is inferred to be income, a completed
// plan, or a confirmed intra-account transfer merely from its amount or timing.
internal fun bankHistory(events: List<BankEvent>, plans: List<BankPlan>, hidden: Set<String> = emptySet()): List<BankRow> {
    val ordered = events.sortedByDescending { it.atMillis }
    val byId = ordered.associateBy { it.id }
    val byAmount = ordered.groupBy { it.amount }
    val bound = plans.filter { it.eventId != null }.associateBy { it.eventId }
    val possiblePairs = ordered.associate { event ->
        event.id to byAmount.getValue(event.amount).singleOrNull {
            it.incoming != event.incoming && abs(it.atMillis - event.atMillis) <= 120_000L
        }
    }
    // Hidden events still prevent duplicate links, but never appear in a visible hint.
    val visible = ordered.filterNot { "bank:${it.id}" in hidden }
    return visible.map { event ->
        val opposite = possiblePairs[event.id]?.takeIf { possiblePairs[it.id]?.id == event.id }
        val linked = bound[event.id] ?: opposite?.let { bound[it.id] }
        val date = LocalDate.ofEpochDay(event.day)
        val month = YearMonth.from(date)
        val priorMonth = month.minusMonths(1)
        val previous = visible.singleOrNull { other ->
            other.source == event.source && other.kind == event.kind && other.incoming == event.incoming &&
                (event.kind == BankKind.SALARY || event.amount == other.amount) &&
                event.day - other.day in 24L..35L && LocalDate.ofEpochDay(other.day).let {
                    YearMonth.from(it) == priorMonth && abs(it.dayOfMonth - date.dayOfMonth) <= 4
                }
        }
        val similar = if (linked != null) null else plans.singleOrNull { plan ->
            val basis = byId[plan.eventId]
            val sameType = if (basis != null) {
                basis.source == event.source && basis.kind == event.kind && basis.incoming == event.incoming
            } else plan.kind == event.kind
            val salary = event.kind == BankKind.SALARY && plan.kind == BankKind.SALARY
            sameType && (salary || plan.amount == event.amount) &&
                abs(plan.on(month) - date.dayOfMonth) <= if (salary) 4 else 2
        }
        BankRow(event, previous, opposite?.takeUnless { "bank:${it.id}" in hidden }, linked, similar)
    }
}

internal fun bankExample(today: Long): DetectionState {
    val bank = "com.hanabank.oqf"
    val brokerage = "com.miraeasset.trade"
    fun sample(offset: Long, minute: Long, source: String, message: String): BankEvent {
        val day = today + offset
        val millis = java.time.LocalDate.ofEpochDay(day).atTime(9, 0).plusMinutes(minute)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val raw = RawNotification(Platform.ANDROID, source, millis, text = message)
        return requireNotNull(BankParser.parse(raw, "example-bank-$millis", day))
    }
    return DetectionState(bankEvents = listOf(
        sample(-35, 0, bank, "급여 3,150,000원 입금"),
        sample(-34, 0, bank, "적금 자동이체 500,000원"),
        sample(-33, 0, brokerage, "CMA 입금 300,000원"),
        sample(-5, 0, bank, "월급 입금 3,210,000원"),
        sample(-4, 0, bank, "적금 자동이체 500,000원"),
        sample(-3, 0, bank, "자동이체 300,000원 출금"),
        sample(-3, 1, brokerage, "CMA 입금 300,000원"),
    ))
}
