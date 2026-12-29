package io.github.xkg4real.leap.entry

// 저장하거나 지운 뒤 화면 아래에 알리는 말. 이름은 저장된 이름이다.

fun savedExpense(title: String, adding: Boolean, resumed: Boolean) = "$title " + when {
    resumed -> "일정을 다시 포함했어요."
    adding -> "지출을 저장했어요."
    else -> "지출을 수정했어요."
}
fun removedExpense(title: String) = "$title 지출을 삭제했어요."

fun savedAsset(name: String, adding: Boolean) = if (adding) "$name, 자산에 적었어요." else "$name 금액을 저장했어요."
fun removedAsset(name: String) = "$name 자산을 삭제했어요."

fun savedPlan(label: String, adding: Boolean) = if (adding) "$label 일정을 저장했어요." else "$label 일정을 수정했어요."
fun removedPlan(label: String) = "$label 일정을 삭제했어요."

// 되돌렸을 때 활동 기록에 남기는 말.
const val EXPENSE_UNDONE = "정기지출 변경 되돌리기"
const val ASSET_UNDONE = "자산 변경 되돌리기"
const val PLAN_UNDONE = "입출금 변경 되돌리기"
