import Foundation

/// 입력 화면의 질문 하나. 답은 초안에 두고, 여기에는 묻는 말과 지금 답만 적는다. 말은 공용 코어의 `FormQuestion`에서 온다.
struct StepItem: Identifiable, Equatable, Sendable {
    let key: String
    var ask = ""
    /// 답한 줄과 확인 화면에서 답 앞에 적는 이름.
    var name = ""
    /// 지금 답. 아직 없으면 `nil`이다.
    var answer: String?
    /// 답 옆에 두는 그림의 이름.
    var mark: String?
    /// 넘어가도 되는 답인지.
    var isReady = true
    var canSkip = false
    /// 아래에 붙는 단추의 말. 고르면 바로 넘어가는 질문에는 없다.
    var action: String?
    /// 자판으로 적는 질문.
    var isTyping = false
    /// 답하는 칸 아래의 한 줄. 문제, 읽은 값, 도움말 순으로 하나만 보인다.
    var problem: String?
    var reading: String?
    var hint: String?
    /// 비었을 때의 본보기.
    var prompt = ""
    /// 확인 화면에서 답 대신 두는 스위치.
    var row: Switch?
    /// 차례에 넣어 묻는다. 아니면 확인 화면에만 있다.
    var isAsked = true
    /// 확인 화면에 줄로 보인다.
    var isListed = true

    struct Switch: Equatable, Sendable {
        let title: String
        let note: String
    }

    /// 알려 줄지 묻는 질문. 받겠다고 하면 휴대폰의 알림 권한을 청한다.
    static let alarm = "askAlarm"

    var id: String { key }
    /// 답이 없으면 저장할 수 없다.
    var isMissing: Bool { !canSkip && !isReady }
}

/// 묻는 화면이 어디까지 왔는지. 규칙은 공용 코어의 `FormSteps`에 있고, 폼이 `@State`로 쥔다.
struct StepTrail: Hashable, Sendable {
    /// 저장해 둔 기록을 열었다.
    var isSaved = false
    /// 대화나 붙여 넣기, 다른 화면에서 값이 넘어왔다.
    var isHanded = false
    /// 답한 질문.
    var passed: Set<String> = []
    /// 지나온 자리. 빈 글자가 확인 화면이다.
    var path: [String] = []
}

/// 질문마다 비우는 것이 다르다. 폼의 초안이 스스로 안다.
protocol StepDraft: Hashable, Sendable {
    /// 건너뛰거나 지웠을 때 비울 것.
    mutating func skip(_ key: String)
    /// 알려 줄지 묻는 질문에서 받겠다고 했을 때 켤 것.
    mutating func acceptAlarm()
}

extension StepDraft {
    mutating func acceptAlarm() {}
}

/// 확인 화면의 저장 단추.
struct Saving {
    let label: String
    let isReady: Bool
    /// 저장한다. 하지 못했으면 까닭을 돌려준다. 빈 글이면 아직 할 일이 남은 것이라 말없이 머문다.
    let save: @MainActor () async -> String?
    /// 화면을 닫은 뒤에 할 일. 갈 화면을 열거나 알리는 말을 띄운다.
    var saved: @MainActor () -> Void = {}
}

/// 급하게 두 번 누른 것을 한 번으로 센다. 첫 번째에 질문이 바뀌면, 두 번째는 같은 자리에 막 놓인 답이나 저장 단추를 누르게 된다.
/// 다른 자리는 막지 않는다. 움직임이 끝나기 전에도 다음 답을 고를 수 있어야 한다.
struct TapMemory: Sendable {
    private var time = -Double.infinity
    private var place = CGPoint.zero
    private var tapped: String?
    private var step: String?
    /// iOS는 한 번의 누름을 여러 번 물어본다. 같은 때면 같은 답을 한다.
    private var last: (time: Double, drops: Bool)?

    /// 질문이 바뀌었다. 단추는 손을 뗄 때 일하므로 이때가 앞의 누름이 끝난 때다.
    mutating func move(to next: String, at now: Double) {
        if step != nil, step != next { time = max(time, now) }
        step = next
    }

    /// `point`에 닿은 이 누름을 버릴지.
    mutating func drops(at point: CGPoint, time now: Double) -> Bool {
        if let last, last.time == now { return last.drops }
        let again = tapped != nil && tapped != step && now - time < 0.3 && hypot(point.x - place.x, point.y - place.y) < 48
        // 멈추지 않고 이어서 누르는 동안은 모두 같은 한 번이다.
        time = now
        if !again { (place, tapped) = (point, step) }
        last = (now, again)
        return again
    }
}

/// 금액 칸에 글자를 넣거나 지운 결과. 칸에는 쉼표를 넣어 보이고, 초안에는 쉼표가 없는 글을 둔다.
enum AmountTyping {
    /// `shown`의 `range`를 `typed`로 바꾼다. `point`는 이 지역의 자판이 넣는 소수점이다.
    /// 돌려주는 `caret`은 쉼표를 다시 넣은 글에서 커서가 설 자리다.
    static func change(
        shown: String, range: NSRange, with typed: String, decimals: Bool, point: String? = Locale.current.decimalSeparator
    ) -> (raw: String, caret: Int) {
        let text = shown as NSString
        var from = range.location
        // 쉼표만 지우면 도로 생긴다. 그 앞의 숫자를 지운다.
        if typed.isEmpty, range.length == 1, from > 0, text.substring(with: range) == "," { from -= 1 }
        // 소수점을 쉼표로 적는 지역에서는 숫자판의 쉼표가 소수점이다. 붙여 넣은 쉼표는 자릿수를 나눈 것이다.
        let head = text.substring(to: from) + (decimals && typed == "," && point == "," ? "." : typed)
        let raw = AmountText.typed(head + text.substring(from: range.location + range.length))
        return (raw, place(after: AmountText.typed(head).utf16.count, in: AmountText.grouped(raw)))
    }

    /// 쉼표를 빼고 셌을 때 앞에 `count`글자가 있는 자리.
    private static func place(after count: Int, in shown: String) -> Int {
        let comma = UInt16(UInt8(ascii: ","))
        var left = count
        for (index, unit) in shown.utf16.enumerated() {
            if left == 0 { return index }
            if unit != comma { left -= 1 }
        }
        return shown.utf16.count
    }
}

/// 달력 한 장. 날짜 계산은 공용 코어가 한다.
struct MonthPage: Hashable, Sendable {
    let year: Int
    let month: Int
    /// 1일의 날짜.
    let first: Int64
    /// 1일 앞의 빈칸 수. 일요일이 첫 칸이다.
    let lead: Int
    /// 그달의 날 수.
    let count: Int
}
