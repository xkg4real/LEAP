package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.monthlyPlan
import java.time.LocalDate
import java.time.YearMonth

/** A personal collection of references. Its links and snapshots never contribute to totals. */
internal data class CustomSpace(
    val id: String,
    val title: String,
    val goalIds: Set<String> = emptySet(),
    val planIds: Set<String> = emptySet(),
    val snapshots: List<PlanSnapshot> = emptyList(),
) {
    init {
        require(id.isNotBlank() && title.isNotBlank() && title.length <= 24)
        require(title.none { it.isISOControl() } && !PrivateInput.mayContainSecret(title))
        require(goalIds.none { it.isBlank() } && planIds.none { it.isBlank() })
        require(snapshots.distinctBy { it.day }.size == snapshots.size)
    }

    // The confirmation screen explicitly distinguishes replacing today's result from a first save.
    fun withSnapshot(result: PlanSnapshot) = copy(
        snapshots = (snapshots.filterNot { it.day == result.day } + result).sortedByDescending { it.day },
    )
}

/** One full monthly calculation, deliberately omitting chat, individual records and source names. */
internal data class PlanSnapshot(
    val day: Long,
    val salary: Long,
    val expenses: Long,
    val savings: Long?,
    val cma: Long?,
) {
    val month: YearMonth = YearMonth.from(LocalDate.ofEpochDay(day))

    init {
        require(month.year in 1..9999)
        // The three deducted categories must also fit in a signed sum.
        require(salary > 0 && listOfNotNull(expenses, savings, cma).all { it in 1L..Long.MAX_VALUE / 3 })
    }

    val unallocated get() = salary - expenses - (savings ?: 0) - (cma ?: 0)

    fun matches(current: PlanSnapshot?) =
        current != null && month == current.month && copy(day = current.day) == current
}

internal fun ConceptUiState.planSnapshot(): PlanSnapshot? {
    val charges = thisMonth.map { SampleCharge(it.id, it.name, it.amount, it.day, it.fixed, it.previous) }
    val plan = monthlyPlan(charges, bankPlans) ?: return null
    return PlanSnapshot(today, plan.salary, plan.expenses, plan.savings, plan.cma)
}
