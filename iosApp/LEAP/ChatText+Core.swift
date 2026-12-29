import Shared

/// 대화 화면의 문구. 안드로이드와 글자까지 같게 공용 코어의 것을 쓴다.
enum ChatText {
    /// 첫 말풍선의 안내. 묻는 말을 이 아이폰 밖으로 보내지 않는다.
    static let note = ChatTextKt.chatNote(outside: false)
    static let examples = ChatTextKt.EXAMPLES_LINE
    static let asks = ChatTextKt.ASKS_LINE
    static let checkFailed = ChatTextKt.CHECK_FAILED
    static let inputHint = ChatTextKt.INPUT_HINT
    static let tooLong = ChatTextKt.TOO_LONG
    static let heldBack = ChatTextKt.HELD_BACK
    static let answerMoved = ChatTextKt.ANSWER_MOVED
    static let cardMoved = ChatTextKt.CARD_MOVED

    // 화면 읽기만 읽는 말.
    static let typing = ChatTextKt.TYPING_LABEL
    static let sent = ChatTextKt.SENT_LABEL
    static let edit = ChatTextKt.EDIT_LABEL
    static let undone = ChatTextKt.UNDONE_LABEL

    /// 머리글 아래에 적는 말.
    static func place(isExample: Bool) -> String { ChatTextKt.chatPlace(demo: isExample) }
    static func moreAsks(_ count: Int) -> String { ChatTextKt.moreAsks(count: Int32(count)) }
    static func heardAs(_ question: String) -> String { ChatTextKt.heardAs(question: question) }
}
