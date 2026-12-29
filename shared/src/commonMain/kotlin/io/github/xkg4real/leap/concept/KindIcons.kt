package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.followup.LedgerView
import io.github.xkg4real.leap.guide.ManualPlace

// 앱이 정한 종류마다 앞에 놓는 그림의 이름. 그림 파일은 kindPictures에 적는다. 뜻이 같은 종류는 어느 화면에서나 같은 그림을 쓴다.

val AssetKind.icon get() = when (this) {
    AssetKind.DEPOSIT -> "deposit"
    AssetKind.SAVINGS -> "savings"
    AssetKind.CMA -> "cma"
    AssetKind.INVEST -> "invest"
    AssetKind.CASH -> "cash"
    AssetKind.OTHER -> "asset"
    AssetKind.LOAN -> "loan"
}

val BankKind.icon get() = when (this) {
    BankKind.SALARY -> "income"
    BankKind.SAVINGS -> "savings"
    BankKind.CMA -> "cma"
    BankKind.TRANSFER -> "transfer"
    BankKind.DEPOSIT -> "incoming"
    BankKind.WITHDRAWAL -> "outgoing"
}

val GoalKind.icon get() = when (this) {
    GoalKind.COMBINED -> "together"
    GoalKind.SAVINGS -> "savings"
    GoalKind.CMA -> "cma"
    GoalKind.EXPENSE_CAP -> "cap"
    GoalKind.SUBSCRIPTION_CAP -> "subs"
}

/** 공용 코어의 [Space.icon]은 두 앱이 함께 쓴다. 자산 공간만 통장 대신 지갑을 써서 입출금 일정과 구별한다. */
val Space.picture get() = if (this == Space.ASSET) "cash" else icon

/** 사용법의 줄 앞에 놓는 그림. */
val ManualPlace.icon get() = when (this) {
    ManualPlace.EXPENSE -> "receipt"
    ManualPlace.PASTE -> "paste"
    ManualPlace.DETECTION -> "detect"
    ManualPlace.BANK -> "income"
    ManualPlace.ASSET -> Space.ASSET.picture
    ManualPlace.MONTH -> "calendar"
    ManualPlace.ASSISTANT -> "chat"
    ManualPlace.REMINDERS -> "bell"
    ManualPlace.CANCEL -> "guide"
    ManualPlace.RECORDS -> "check"
    ManualPlace.GOAL -> "goal"
    ManualPlace.DATA -> "storage"
}

/** [Idea.icon]은 만기에 모두 저금통을, 목표에 모두 과녁을 쓴다. 목록에서 본 그림과 같도록 그 자산과 목표의 그림을 찾는다. */
fun LedgerView.icon(idea: Idea) = when (idea.page) {
    IdeaPage.ASSET_FORM -> holdings.find { it.id == idea.id }?.kind?.icon
    IdeaPage.GOAL_REVIEW -> goals.find { it.id == idea.id }?.kind?.icon
    else -> null
} ?: idea.icon

/** 종류와 메뉴의 이름마다 그림 파일. 두 앱에 같은 그림이 있다. 안드로이드의 파일 이름은 -가 _다. */
val kindPictures = listOf("savings", "bank", "subs", "goal", "calendar", "deposit", "cma", "invest", "cash", "loan", "asset",
    "transfer", "incoming", "outgoing", "fixed", "together", "cap", "task", "history", "detect", "search", "chat", "bell", "lock",
    "gift", "space", "storage", "sample", "guide", "paste").associateWith { "kind-$it" } +
    mapOf("income" to "kind-salary", "receipt" to "kind-expense", "check" to "kind-done")
