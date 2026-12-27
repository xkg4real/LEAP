package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind

// 앱이 정한 종류마다 앞에 놓는 그림의 이름. 그림은 Icons.kt에서 찾는다. 뜻이 같은 종류는 어느 화면에서나 같은 그림을 쓴다.

internal val AssetKind.icon get() = when (this) {
    AssetKind.DEPOSIT -> "deposit"
    AssetKind.SAVINGS -> "savings"
    AssetKind.CMA -> "cma"
    AssetKind.INVEST -> "invest"
    AssetKind.CASH -> "cash"
    AssetKind.OTHER -> "asset"
    AssetKind.LOAN -> "loan"
}

internal val BankKind.icon get() = when (this) {
    BankKind.SALARY -> "income"
    BankKind.SAVINGS -> "savings"
    BankKind.CMA -> "cma"
    BankKind.TRANSFER -> "transfer"
    BankKind.DEPOSIT -> "incoming"
    BankKind.WITHDRAWAL -> "outgoing"
}

internal val GoalKind.icon get() = when (this) {
    GoalKind.COMBINED -> "together"
    GoalKind.SAVINGS -> "savings"
    GoalKind.CMA -> "cma"
    GoalKind.EXPENSE_CAP -> "cap"
    GoalKind.SUBSCRIPTION_CAP -> "subs"
}

/** 공용 코어의 [Space.icon]은 두 앱이 함께 쓴다. 자산 공간만 통장 대신 지갑을 써서 입출금 일정과 구별한다. */
internal val Space.picture get() = if (this == Space.ASSET) "cash" else icon
