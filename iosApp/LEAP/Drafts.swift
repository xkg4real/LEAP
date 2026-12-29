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
    /// 어떤 항목인지 고른다. 결제에서 읽은 값이 있으면 고른 항목에 채운다.
    case pick(PaidCharge?)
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

/// 새로 추가할 항목이나, 합계에서 빼 둔 일정.
struct ExpensePick: Identifiable, Equatable, Sendable {
    let title: String
    let note: String?
    let mark: String
    /// 고르면 열 입력 화면의 처음 값.
    let draft: ExpenseDraft
    var id: ExpenseDraft { draft }
}

struct ExpenseCheck: Equatable, Sendable {
    /// 알림 스위치의 이름과 설명.
    struct Reminder: Equatable, Sendable {
        let title: String
        let note: String
    }

    let title: String
    /// 구분 이름까지 붙인 이름.
    let fullTitle: String
    let mark: String
    let isCustom: Bool
    let isFixed: Bool
    let isIncluded: Bool
    let isOnTrial: Bool
    /// 매달 같은 날이 아니라 날짜를 골라야 한다.
    let needsDate: Bool
    /// 날짜 칸에 보여 줄 날. 체험 중이면 첫 결제일이다.
    let date: Int64?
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
    /// 따로 내지 않거나 이미 제외한 일정은 알릴 것이 없다.
    let reminder: Reminder?
    let isReady: Bool
}

struct Cycle: Identifiable, Hashable, Sendable {
    /// 몇 달에 한 번인지.
    let id: Int
    let title: String
}

struct PlanDraft: Hashable, Sendable {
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
    /// 이번 달이 기간 안에 있는 목표에 연결했다.
    let isLinked: Bool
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

struct AssetCheck: Equatable, Sendable {
    let title: String
    let amountTitle: String
    let canMature: Bool
    /// 만기일을 적으면 좋은 까닭.
    let maturityNote: String
    let nameProblem: String?
    let amountProblem: String?
    /// "1억 2,000만 원"처럼 자릿수를 확인하기 쉽게 읽은 금액과, 적어 둔 금액에서 달라진 만큼.
    let reading: String?
    /// 읽어 줄 금액이 없을 때의 안내.
    let hint: String
    let isReady: Bool
}

struct FollowUpDraft: Hashable, Sendable {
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

/// 대화에서 읽은 값을 채운 입력 화면. 저장은 사용자가 그 화면에서 한다.
enum SpokenDraft: Hashable, Sendable {
    case expense(ExpenseDraft), plan(PlanDraft), asset(AssetDraft), followUp(FollowUpDraft)
}

enum ReviewResult: Sendable {
    case noCharge, charged, resolved, undo
}
