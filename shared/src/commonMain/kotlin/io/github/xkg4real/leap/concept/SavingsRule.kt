package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.MAX_BANK_AMOUNT

/**
 * 한 저축 목표의 월별 검토 조건. [reserve]는 지출 외에 남겨 둘 돈이고 [monthlyLimit]은
 * 이미 잡힌 정기 납입과 별개로 추가 저축을 검토할 수 있는 월 상한이다. 이체 권한은 없다.
 */
data class SavingsRule(val goalId: String, val reserve: Long, val monthlyLimit: Long) {
    companion object {
        const val MAX_AMOUNT: Long = MAX_BANK_AMOUNT
    }

    init {
        require(goalId.isNotBlank())
        require(reserve in 0L..MAX_AMOUNT)
        require(monthlyLimit in 1L..MAX_AMOUNT)
    }
}
