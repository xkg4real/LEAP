package io.github.xkg4real.leap.assistant

/** 첫 화면과 대화의 맨 위에 늘 남기는 안내. [outside]면 외부 AI에 보낸 문장이 남는다는 것도 함께 말한다. */
fun chatNote(outside: Boolean) = "대화는 저장하지 않아요. " + (if (outside) "외부 AI에 보낸 문장만 이 휴대폰에 90일까지 적어 둬요. " else "") +
    "계좌·카드번호는 적지 마세요."

/** 머리글 아래에 적는 말. 묻는 말을 밖으로 보내지 않을 때만 쓴다. */
fun chatPlace(demo: Boolean) = (if (demo) "예시 내역" else "내 기록") + " · 기기에서만 처리"

/** 말로 기록하는 예 앞에 붙이는 말. */
const val EXAMPLE_LEAD = "기록 예"

// 첫 화면에서 덜어 낸 것을 모은 창.
const val MORE = "더 보기"
const val PRIVACY_TITLE = "대화와 개인정보"
const val PRIVACY_TEXT = "대화는 저장하지 않아요. 앱을 닫으면 사라져요. 계좌번호나 카드번호는 입력하지 마세요."
const val WRITE_TITLE = "말로 기록하기"
const val WRITE_TEXT = "읽은 내용을 먼저 보여 드리고, 확인한 것만 기록해요."
const val ASK_TITLE = "물어보기"

/** 이 창에서 지금 고를 수 없는 까닭. 쓰던 글을 덮어쓰거나 고른 말이 사라지지 않게 한다. */
fun holdNote(waiting: Boolean, written: Boolean) = when {
    waiting -> "답이 나온 뒤에 고를 수 있어요."
    written -> "쓰던 말을 보내거나 지운 뒤에 고를 수 있어요."
    else -> null
}

/** 앱이 스스로 해 본 계산이 틀렸을 때만 보인다. */
const val CHECK_FAILED = "앱이 스스로 해 본 계산이 맞지 않아요. 답에 나온 금액을 직접 확인해 주세요."

const val INPUT_HINT = "묻거나 기록할 내용을 적어 주세요"
const val TOO_LONG = "질문은 ${IntentModel.MAX_LENGTH}자까지 입력할 수 있어요."
/** 번호나 이메일을 대화에 남기지 않았을 때. */
const val HELD_BACK = "번호나 이메일처럼 보이는 내용이 있어 입력을 지웠어요. 금액이면 ‘17,000원’처럼 ‘원’을 붙여 주세요."

/** 물은 말을 다르게 읽었을 때 답 위에 적는 말. */
fun heardAs(question: String) = "‘$question’로 읽었어요."
const val ANSWER_MOVED = "이 답 뒤에 기록이 바뀌었어요."
const val CARD_MOVED = "그 사이에 기록이 바뀌었어요."

// 화면 읽기만 읽는 말.
const val TYPING_LABEL = "답을 준비하고 있어요"
const val SENT_LABEL = "보낸 말"
const val EDIT_LABEL = "질문 수정하기"
const val UNDONE_LABEL = "되돌린 내용"
const val INPUT_LABEL = "질문 입력란"
const val PLACE_LABEL = "대화와 개인정보 안내 보기"
const val MORE_LABEL = "할 수 있는 일 모두 보기"
const val MORE_TITLE = "할 수 있는 일"
fun fillLabel(example: String) = "$example 입력란에 넣기"
