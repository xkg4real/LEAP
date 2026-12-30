import Foundation
import Shared

/// 하나씩 묻는 화면의 값을 공용 코어와 잇는다. 묻는 말과 차례, 틀의 말은 안드로이드와 같은 코드가 정한다.
extension StepItem {
    init(_ question: FormQuestion) {
        self.init(
            key: question.key, ask: question.ask, name: question.name, answer: question.answer, mark: question.mark,
            isReady: question.ready, canSkip: question.skips, action: question.action, isTyping: question.typing,
            problem: question.problem, reading: question.reading, hint: question.hint, prompt: question.placeholder,
            row: question.row.map { Switch(title: $0.title, note: $0.note) }, isAsked: question.asked, isListed: question.listed
        )
    }

    /// 답이 없을 때 그 자리에 적는 말.
    var blank: String { canSkip ? FormQuestionKt.STEP_NOTHING : FormQuestionKt.STEP_NEEDED }
}

extension StepTrail {
    private var core: FormSteps { FormSteps(saved: isSaved, handed: isHanded, passed: passed, trail: path) }
    private init(_ core: FormSteps) {
        self.init(isSaved: core.saved, isHanded: core.handed, passed: core.passed, path: core.trail)
    }

    /// 차례대로 묻는 중인지. 적힌 것을 먼저 보여 주는 화면에는 진행 줄이 없다.
    var counts: Bool { core.counting }

    /// 시작 자리를 정한다. 이미 정했으면 그대로다.
    func begun(_ items: [StepItem]) -> StepTrail { StepTrail(core.begin(questions: items.keys)) }
    /// 묻고 있는 질문. 빈 글자면 확인 화면이다.
    func current(_ items: [StepItem]) -> String { core.current(questions: items.keys) }
    /// `key`에 답하고 넘어간다. `items`는 이 답으로 달라진 목록이다.
    func passing(_ key: String, _ items: [StepItem]) -> StepTrail { StepTrail(core.pass(key: key, questions: items.keys)) }
    func answering(_ keys: Set<String>) -> StepTrail { StepTrail(core.answered(keys: keys)) }
    func asking(_ keys: Set<String>) -> StepTrail { StepTrail(core.askAgain(keys: keys)) }
    func going(to key: String) -> StepTrail { StepTrail(core.goTo(key: key)) }
    func canGoBack(_ items: [StepItem]) -> Bool { core.canGoBack(questions: items.keys) }
    func goingBack(_ items: [StepItem]) -> StepTrail { StepTrail(core.back(questions: items.keys)) }
    /// 남은 질문이 모두 건너뛸 수 있는 것이면 여기서 바로 저장해도 된다.
    func savesEarly(_ item: StepItem, _ items: [StepItem], canSave: Bool) -> Bool {
        core.shortcut(key: item.key, questions: items.keys, savable: canSave, hasAction: item.action != nil)
    }
    /// 확인 화면의 제목.
    var reviewTitle: String { FormQuestionKt.reviewTitle(adding: !isSaved, handed: isHanded) }
}

private extension [StepItem] {
    var keys: [StepKey] { map { StepKey(key: $0.key, ready: $0.isReady, skips: $0.canSkip, asked: $0.isAsked) } }
}

/// 묻는 화면이 폼과 관계없이 쓰는 말.
enum StepText {
    static let skip = FormQuestionKt.STEP_SKIP
    static let saveNow = FormQuestionKt.STEP_SAVE_NOW
    static let change = FormQuestionKt.STEP_CHANGE
    static let clear = FormQuestionKt.STEP_CLEAR
    static let monthEnd = FormQuestionKt.MONTH_END_DAYS

    /// 진행 줄을 읽는 말. `index`는 0부터 센 자리다.
    static func progress(_ index: Int, of count: Int) -> String { FormQuestionKt.stepProgress(at: Int32(index), count: Int32(count)) }
}

/// 금액 칸의 글자.
enum AmountText {
    /// 쉼표와 띄어쓰기, 단위를 뺀 글.
    static func typed(_ text: String) -> String { AmountsKt.typedAmount(text: text) }
    /// 세 자리마다 쉼표를 넣은 글.
    static func grouped(_ text: String) -> String { AmountsKt.groupedAmount(text: text) }
}

extension MonthPage {
    static func holding(_ day: Int64) -> MonthPage {
        MonthPage(YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: day)))
    }

    func moved(by months: Int) -> MonthPage {
        MonthPage(YearMonth.companion.from(date: LocalDate.companion.ofEpochDay(epochDay: first)).plusMonths(count: Int64(months)))
    }

    /// 날짜 하나를 읽는 말.
    static func spoken(_ day: Int64) -> String { DateTextKt.fullDate(day: day) }

    private init(_ month: YearMonth) {
        let first = month.atDay(day: 1).toEpochDay()
        // 1970년 1월 1일은 목요일이다.
        self.init(
            year: Int(month.year), month: Int(month.monthValue), first: first, lead: Int(((first + 4) % 7 + 7) % 7), count: Int(month.lengthOfMonth())
        )
    }
}
