package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind

// 앱이 정한 종류마다 앞에 놓는 그림의 이름. 그림은 Icons.kt에서 찾는다.

internal val AssetKind.icon get() = when (this) {
    AssetKind.DEPOSIT, AssetKind.SAVINGS -> "savings"
    AssetKind.INVEST -> "goal"
    AssetKind.LOAN -> "receipt"
    AssetKind.OTHER -> "folder"
    else -> "bank"
}

internal val BankKind.icon get() = when (this) {
    BankKind.SALARY, BankKind.DEPOSIT -> "income"
    BankKind.SAVINGS -> "savings"
    else -> "bank"
}

internal val GoalKind.icon get() = when (this) {
    GoalKind.COMBINED, GoalKind.SAVINGS -> "savings"
    GoalKind.CMA -> "bank"
    GoalKind.EXPENSE_CAP -> "receipt"
    GoalKind.SUBSCRIPTION_CAP -> "subs"
}
