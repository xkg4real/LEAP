package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.followup.BankReservation

enum class BankKind(val title: String) {
    SALARY("월급"), SAVINGS("적금"), CMA("CMA"), TRANSFER("정기이체"), DEPOSIT("기타 입금"), WITHDRAWAL("기타 출금"),
}

internal const val MAX_BANK_AMOUNT = 9_999_999_999L

/** 출처는 사용자가 선택한 앱 ID다. 거래 상대방, 계좌번호, 잔액, 알림 원문은 남기지 않는다. */
data class BankEvent(
    val id: String,
    val source: String,
    val kind: BankKind,
    val amount: Long,
    val day: Long,
    val atMillis: Long,
    val incoming: Boolean,
) {
    init {
        require(id.isNotBlank() && source.isNotBlank())
        require(amount in 1L..MAX_BANK_AMOUNT)
        require(atMillis >= 0)
    }
}

/** 사용자가 등록한 월별 일정이다. 이름은 사용자가 정하며 알림에서 가져오지 않는다. */
data class BankPlan(
    val id: String,
    val kind: BankKind,
    val label: String,
    val amount: Long,
    val day: Int,
    val remind: Boolean = false,
    val eventId: String? = null,
    val checkedMonth: String? = null,
    val reservation: BankReservation? = null,
) {
    init {
        require(id.isNotBlank())
        require(label.isNotBlank() && label.length <= 24)
        require(amount in 1L..MAX_BANK_AMOUNT)
        require(day in 1..31)
    }
}
