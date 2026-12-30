import Foundation
import Shared

/// 대화 화면의 문구. 안드로이드와 글자까지 같게 공용 코어의 것을 쓴다.
enum ChatText {
    /// 첫 화면과 대화의 맨 위에 늘 남기는 안내. 묻는 말을 이 아이폰 밖으로 보내지 않는다.
    static let note = ChatTextKt.chatNote(outside: false)
    static let checkFailed = ChatTextKt.CHECK_FAILED
    static let inputHint = ChatTextKt.INPUT_HINT
    static let tooLong = ChatTextKt.lengthNote(limit: LedgerAssistant.companion.MAX_LENGTH)
    static let heldBack = ChatTextKt.HELD_BACK
    static let answerMoved = ChatTextKt.ANSWER_MOVED
    static let cardMoved = ChatTextKt.CARD_MOVED
    static let exampleLead = ChatTextKt.EXAMPLE_LEAD
    static let more = ChatTextKt.MORE

    // 첫 화면에서 덜어 낸 것을 모은 창.
    static let privacyTitle = ChatTextKt.PRIVACY_TITLE
    static let privacy = ChatTextKt.PRIVACY_TEXT
    static let writeTitle = ChatTextKt.WRITE_TITLE
    static let write = ChatTextKt.WRITE_TEXT
    static let askTitle = ChatTextKt.ASK_TITLE

    // 화면 읽기만 읽는 말.
    static let typing = ChatTextKt.TYPING_LABEL
    static let sent = ChatTextKt.SENT_LABEL
    static let edit = ChatTextKt.EDIT_LABEL
    static let undone = ChatTextKt.UNDONE_LABEL
    static let openPrivacy = ChatTextKt.PLACE_LABEL
    static let openMore = ChatTextKt.MORE_LABEL
    static let moreTitle = ChatTextKt.MORE_TITLE
    static func fill(_ example: String) -> String { ChatTextKt.fillLabel(example: example) }

    /// 머리글 아래에 적는 말.
    static func place(isExample: Bool) -> String { ChatTextKt.chatPlace(demo: isExample) }
    static func heardAs(_ question: String) -> String { ChatTextKt.heardAs(question: question) }
    /// 덜어 낸 것을 모은 창에서 지금 고를 수 없는 까닭.
    static func hold(isWaiting: Bool, isWritten: Bool) -> String? { ChatTextKt.holdNote(waiting: isWaiting, written: isWritten) }
}

/// 대화를 처음 열었을 때의 인사. 시간대의 인사와 도울 일을 묻는 말이다.
struct Greeting: Equatable, Sendable {
    let hello: String
    let offer: String

    init(at date: Date = LocalDay.now) {
        let greeting = GreetingKt.greeting(day: LocalDay.day(of: date), hour: Int32(Calendar.current.component(.hour, from: date)))
        hello = greeting.hello
        offer = greeting.offer
    }
}
