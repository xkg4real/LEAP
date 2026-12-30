package io.github.xkg4real.leap.assistant

/** 확인 카드가 지금 어디까지 왔는지. */
enum class CardState { WAITING, SAVING, SAVED, UNDONE, DECLINED, REPLACED, FAILED }

/** 카드 위의 띠에 적는 말. [entered]면 카드의 단추가 아니라 입력 화면에서 저장했다. */
fun List<Card>.statusLabel(state: CardState, entered: Boolean) = when (state) {
    CardState.WAITING -> "저장 전이에요"
    CardState.SAVING -> "저장하고 있어요"
    CardState.SAVED -> (if (entered) "화면에서 " else "") + savedLabel
    CardState.UNDONE -> "되돌렸어요"
    CardState.DECLINED -> "기록하지 않았어요"
    CardState.REPLACED -> "아래에서 고친 내용을 확인해 주세요"
    CardState.FAILED -> "기록하지 못했어요"
}
