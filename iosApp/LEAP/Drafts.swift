/// 입력 화면이 쥐고 있는 값. 적은 그대로 두고, 맞는지는 공용 코어가 판단한다.
struct ExpenseDraft: Hashable, Sendable {
    /// 고치는 항목의 식별자. 새로 추가할 때는 `nil`이다.
    var id: String?
    var service: String
    var name = ""
    var label = ""
    var isFixed = false
    var currency = "KRW"
    var amount = ""
    var day = ""
    /// 몇 달에 한 번 내는지. 0은 다른 요금에 포함된 구독이다.
    var cycle = 1
    var isTrial = false
    var next: Int64?
    /// 화면을 열 때 보여 준 결제일. 바꾸지 않으면 처음 적은 날짜를 그대로 둔다.
    var shown: Int64?
    /// 합계에서 뺀 항목이면 그 안내.
    var exclusion: String?
    var resumes = false
    var reminds = false
}

struct ExpenseCheck: Equatable, Sendable {
    let title: String
    let isCustom: Bool
    let isFixed: Bool
    let isIncluded: Bool
    let isOnTrial: Bool
    /// 매달 같은 날이 아니라 날짜를 골라야 한다.
    let needsDate: Bool
    /// 같은 서비스를 이미 등록했다. 다른 계정이면 구분할 이름이 필요하다.
    let needsLabel: Bool
    let unit: String
    let usesDecimals: Bool
    let nameProblem: String?
    let labelProblem: String?
    let amountProblem: String?
    let dayProblem: String?
    let summary: String?
    let isMonthEnd: Bool
    let isReady: Bool
}

struct Cycle: Identifiable, Hashable, Sendable {
    /// 몇 달에 한 번인지.
    let id: Int
    let title: String
}

struct PlanDraft: Equatable, Sendable {
    var id: String?
    var kind = "SALARY"
    var label = ""
    var amount = ""
    var day = ""
    var isChecked = false
    var reminds = false
}

struct PlanCheck: Equatable, Sendable {
    let title: String
    let labelProblem: String?
    let amountProblem: String?
    let dayProblem: String?
    let summary: String?
    let isMonthEnd: Bool
    let isReady: Bool
}

struct AssetDraft: Equatable, Sendable {
    var id: String?
    var kind = "DEPOSIT"
    var name = ""
    var amount = ""
    var hasMaturity = false
    var maturity: Int64?
    var reminds = false
}

struct AssetCheck: Equatable, Sendable {
    let title: String
    let amountTitle: String
    let canMature: Bool
    let nameProblem: String?
    let amountProblem: String?
    /// "1억 2,000만 원"처럼 자릿수를 확인하기 쉽게 읽은 금액.
    let reading: String?
    let isReady: Bool
}

struct FollowUpDraft: Equatable, Sendable {
    var id: String?
    let service: String
    let channel: String
    var requested: Int64
    var due: Int64?
    var reminds = false
}

struct FollowUpCheck: Equatable, Sendable {
    let problem: String?
    let isReady: Bool
}

enum ReviewResult: Sendable {
    case noCharge, charged, resolved, undo
}
