/// 입력 화면이 쥐고 있는 값. 적은 그대로 두고, 맞는지는 공용 코어가 판단한다.
struct ExpenseDraft: Hashable, Sendable {
    /// 고치는 항목의 식별자. 새로 추가할 때는 `nil`이다.
    var id: String?
    /// 아직 고르지 않았으면 비어 있다.
    var service = ""
    var name = ""
    var label = ""
    var isFixed = false
    var currency = "KRW"
    var amount = ""
    var day = ""
    /// 몇 달에 한 번 내는지. 0은 다른 요금에 포함된 구독이다.
    var cycle = 1
    /// '따로 내지 않음'을 고르기 전의 주기. 고정비로 바꾸면 이 주기로 돌아간다.
    var cycleBefore: Int?
    var isTrial = false
    var next: Int64?
    /// 체험을 켠 동안 고른 첫 결제일. 체험을 끄면 `next`가 그대로 남는다.
    var trialDate: Int64?
    /// 화면을 열 때 보여 준 결제일. 바꾸지 않으면 처음 적은 날짜를 그대로 둔다.
    var shown: Int64?
    /// 합계에서 뺀 항목이면 언제부터 빠지는지.
    var exclusion: String?
    var resumes = false
    var reminds = false
    /// 안드로이드에서 이 항목에 연결한 결제처의 이름.
    var aliases: Set<String> = []
    /// 붙여 넣은 글에서 읽은 값으로 채웠는지. 저장하지 않는다.
    var isPasted = false
    /// 글의 날짜로 채운 결제일이 있을 때만 있다. 저장하지 않는다.
    var kept: KeptDates?

    /// 따로 낼 때의 주기(개월).
    var every: Int { cycle > 0 ? cycle : cycleBefore ?? 1 }
}

extension ExpenseDraft: StepDraft {
    /// 체험과 알림은 모두 꺼져 있을 때만 건너뛸 수 있어 비울 것이 없다.
    mutating func skip(_ key: String) {
        if key == "label" { label = "" }
    }
}

/// 붙여 넣은 글로 채운 결제일이 주기를 바꿀 때 어떻게 달라지는지. 뜻과 규칙은 공용 코어의 `MovedDates`에 있다.
struct KeptDates: Hashable, Sendable {
    struct Dates: Hashable, Sendable {
        let day: String
        let next: Int64?
    }

    let cycle: Int
    let written: Dates
    let read: Dates
    let filled: Dates
}

/// 정기지출을 추가하는 시트 안에서 넘어가는 화면.
enum ExpenseStep: Hashable, Sendable {
    case form(ExpenseDraft)
    case paste
    /// 해지를 신청한 기록. 보고 돌아와도 붙여 넣은 글이 남아 있게 시트 안에서 연다.
    case record(String)
    /// 그 기록에서 이어 보는 해지 방법과 일정 수정.
    case guide(CancelService, CancelRoute)
    case followUp(String)
}

/// 붙여 넣은 결제 문구에서 읽어 입력란에 채울 값. 원문은 담지 않는다.
struct PaidCharge: Hashable, Sendable {
    let currency: String
    let amount: String
    /// 글에 적힌 결제일. 없으면 짐작해서 채우지 않는다.
    let day: Int64?
    /// 글에 적힌 결제 주기(개월).
    let every: Int?
}

/// 붙여 넣은 글을 읽은 결과.
enum PastedRead: Equatable, Sendable {
    /// 채울 수 없는 까닭과 다음에 할 일.
    case problem(String)
    case payment(PastedCharge)
}

struct PastedCharge: Equatable, Sendable {
    /// 같은 곳의 결제로 보이는, 이미 적어 둔 항목.
    struct Match: Identifiable, Equatable, Sendable {
        let title: String
        let note: String
        let action: String
        let mark: String
        /// 누르면 열 입력 화면의 처음 값.
        let draft: ExpenseDraft
        var id: ExpenseDraft { draft }
    }

    /// 해지를 신청한 뒤에 결제됐는지 확인할 기록.
    struct Review: Equatable, Sendable {
        let id: String
        let note: String
    }

    let title: String
    let detail: String
    let price: String
    let mark: String
    let notes: [String]
    let matches: [Match]
    let review: Review?
    /// 새로 적는 단추의 말과, 누르면 여는 화면.
    let action: String
    /// 이미 적어 둔 항목이 있을 때 단추 위에 적는 말. 새로 적으면 같은 지출이 둘이 될 수 있다.
    let actionNote: String?
    let next: ExpenseStep
}

/// 무엇을 내는지 고른 것.
enum ServicePick: Hashable, Sendable {
    /// 목록에 있는 서비스.
    case listed(String)
    /// 월세나 관리비. 이름과 구분까지 고른 셈이다.
    case housing(String)
    /// 직접 입력. 찾던 이름이 있으면 그 이름으로 적기 시작한다.
    case custom(String)
}

/// 무엇을 내는지 고르는 자리에 보일 것.
struct ServiceChoices: Sendable {
    struct Section: Identifiable, Sendable {
        let title: String
        /// 합계에서 뺀 일정. 새로 적지 않고 그 일정을 되살리거나 지우게 한다.
        let excluded: [Excluded]
        let tiles: [StepChoice<ServicePick>]
        var id: String { title }
    }

    struct Excluded: Identifiable, Sendable {
        let id: String
        let title: String
        let mark: String
    }

    /// 앞뒤 띄어쓰기를 뺀 찾는 이름.
    let typed: String
    let isMissing: Bool
    /// 직접 적는 줄의 이름.
    let custom: String
    let sections: [Section]
}

struct ExpenseCheck: Equatable, Sendable {
    /// 확인 화면 카드의 첫 줄. 고치는 지출이면 구독인지 고정비인지를 덧붙인다.
    let mark: String
    let header: String
    let subtitle: String?
    /// 구분 이름까지 붙인 이름.
    let fullTitle: String
    /// 고정비인지. 고정비에는 '따로 내지 않음'이 없다.
    let isBill: Bool
    /// 이름만 보면 고정비 같은지. 미리 골라 두기만 한다.
    let seemsBill: Bool
    /// 지금 고른 주기. 0은 다른 요금에 포함된 구독이다.
    let cycle: Int
    let isOnTrial: Bool
    /// 날짜 칸에 보여 줄 날. 체험 중이면 첫 결제일이다.
    let date: Int64?
    /// 금액 뒤에 붙이는 글자. 통화의 이름은 한 칸 띄운다.
    let unit: String
    let usesDecimals: Bool
    let summary: String?
    let isMonthEnd: Bool
    /// 저장한 뒤에 알리는 말.
    let message: String
    let isReady: Bool
}

struct PlanDraft: Hashable, Sendable {
    var id: String?
    // 다른 금액이나 날짜로 고친 일정에는 이전 확인을 이어 쓰지 않는다.
    var kind = "SALARY" { didSet { if oldValue != kind { isChecked = false } } }
    var label = ""
    var amount = "" {
        didSet { if AmountText.typed(oldValue) != AmountText.typed(amount) { isChecked = false } }
    }
    var day = "" { didSet { if oldValue != day { isChecked = false } } }
    var isChecked = false
    var reminds = false
}

extension PlanDraft: StepDraft {
    mutating func skip(_ key: String) {
        switch key {
        case "label": label = ""
        case StepItem.alarm: reminds = false
        default: break
        }
    }

    mutating func acceptAlarm() { reminds = true }
}

struct PlanCheck: Equatable, Sendable {
    /// 확인 화면 카드의 첫 줄.
    let mark: String
    let header: String
    let isMonthEnd: Bool
    /// 이번 달이 기간 안에 있는 목표에 연결했다.
    let isLinked: Bool
    let hasReservation: Bool
    let clearsReservation: Bool
    /// 저장한 뒤에 알리는 말.
    let message: String
    let isReady: Bool
}

struct AssetDraft: Hashable, Sendable {
    var id: String?
    var kind = "DEPOSIT"
    var name = ""
    var amount = ""
    var hasMaturity = false
    var maturity: Int64?
    var reminds = false
}

extension AssetDraft: StepDraft {
    /// 만기일을 고르거나 비운다. `hasMaturity`는 늘 날짜가 있는지와 같다.
    mutating func mature(on day: Int64?) {
        (maturity, hasMaturity) = (day, day != nil)
        if day == nil { reminds = false }
    }

    mutating func skip(_ key: String) {
        switch key {
        case "name": name = ""
        case "maturity": mature(on: nil)
        default: break
        }
    }
}

struct AssetCheck: Equatable, Sendable {
    /// 확인 화면 카드의 첫 줄. 고치는 자산이면 언제 얼마로 확인했는지를 덧붙인다.
    let mark: String
    let header: String
    let subtitle: String?
    /// 저장한 뒤에 알리는 말.
    let message: String
    let isReady: Bool
}

/// 대화에서 읽은 값을 채운 입력 화면. 저장은 사용자가 그 화면에서 한다.
enum SpokenDraft: Hashable, Sendable {
    case expense(ExpenseDraft), plan(PlanDraft), asset(AssetDraft), followUp(FollowUpDraft)
}

enum ReviewResult: Sendable {
    case noCharge, charged, resolved, undo
}
