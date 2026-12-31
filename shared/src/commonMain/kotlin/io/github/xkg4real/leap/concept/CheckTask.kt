package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.CancelCheck

/** A review is independent of any transfer or confirmed payment. Only explicit reviews enter history. */
data class CheckTask(
    val id: String,
    val title: String,
    val dueDay: Long,
    val monthly: Boolean = false,
    val remind: Boolean = false,
    val goalId: String? = null,
    val anchorDay: Int = LocalDate.ofEpochDay(dueDay).dayOfMonth,
    val completedDays: List<Long> = emptyList(),
    val ideaKey: String? = null,
    val cancelCheck: CancelCheck? = null,
) {
    init {
        require(id.isNotBlank() && validTaskTitle(title))
        require(goalId == null || goalId.isNotBlank())
        require(ideaKey == null || ideaKey.isNotBlank() && ':' !in ideaKey)
        if (cancelCheck != null) {
            require(!monthly && !remind && goalId == null && ideaKey == null && completedDays.isEmpty())
            require(dueDay <= cancelCheck.nextBill)
        }
        require(anchorDay in 1..31)
        val first = LocalDate.ofEpochDay(dueDay)
        require(!monthly || first.dayOfMonth == minOf(first.lengthOfMonth(), anchorDay))
        require(completedDays.size <= 120 && completedDays.zipWithNext().all { (a, b) -> a > b })
        require(completedDays.all { LocalDate.ofEpochDay(it).year in 1..9999 })
        require(first.year in 1..9999)
        require(!monthly || completedDays.all { it < dueDay })
    }

    val done get() = !monthly && completedDays.any { it >= dueDay }

    private fun occurrence(month: YearMonth) = month.atDay(minOf(anchorDay, month.lengthOfMonth())).toEpochDay()

    // A missed month does not create a growing queue or an automatic completion.
    fun nextDue(today: Long): Long {
        if (!monthly || today <= dueDay) return dueDay
        val month = YearMonth.from(LocalDate.ofEpochDay(today))
        val day = occurrence(month)
        return if (day <= today) day else occurrence(month.minusMonths(1))
    }

    /** First future occurrence, preserving e.g. the 31st through February. */
    fun nextAfter(today: Long): Long {
        require(monthly)
        if (dueDay > today) return dueDay
        val month = YearMonth.from(LocalDate.ofEpochDay(today))
        val day = occurrence(month)
        return if (day > today) day else occurrence(month.plusMonths(1))
    }

    fun complete(today: Long): CheckTask {
        if (cancelCheck != null || done || today < dueDay) return this
        return copy(
            dueDay = if (monthly) nextAfter(today) else dueDay,
            completedDays = (listOf(today) + completedDays).take(120),
        )
    }
}

fun validTaskTitle(title: String) =
    title.isNotBlank() && title.length <= 32 && !title.any { it.isISOControl() } && !PrivateInput.mayContainSecret(title)
