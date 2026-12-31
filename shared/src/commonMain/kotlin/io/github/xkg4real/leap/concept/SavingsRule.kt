package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.MAX_BANK_AMOUNT

/** 선택한 순서로 공동 한도를 사용한다. 월급 확인 전에는 계산하지 않으며 이체 권한은 없다. */
data class SavingsRule(
    val goalId: String,
    val reserve: Long,
    val monthlyLimit: Long,
    val following: List<String> = emptyList(),
    val livingFloor: Long = 0L,
    val pauseAbove: Long? = null,
    val medicalOnly: Boolean = false,
    val priorityUntilFull: Boolean = false,
    val pauseMonth: io.github.xkg4real.leap.date.YearMonth? = null,
) {
    val orderedIds get() = listOf(goalId) + following
    companion object {
        const val MAX_AMOUNT: Long = MAX_BANK_AMOUNT
    }

    init {
        require(orderedIds.all { it.isNotBlank() } && orderedIds.distinct().size == orderedIds.size)
        require(livingFloor in 0L..MAX_AMOUNT)
        require(pauseAbove == null || pauseAbove in 0L..MAX_AMOUNT)
        require(pauseAbove != null || !medicalOnly && pauseMonth == null)
        require(!priorityUntilFull || following.isNotEmpty())
        require(reserve in 0L..MAX_AMOUNT)
        require(monthlyLimit in 1L..MAX_AMOUNT)
    }
}
