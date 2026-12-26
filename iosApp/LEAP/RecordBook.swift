import Foundation

/// 화면이 보는 기록. 공용 코어의 타입을 화면에 넘기지 않으려고 따로 둔다.
struct RecordBook: Equatable, Sendable {
    /// 이번 달 정기지출.
    struct Month: Equatable, Sendable {
        var number = 1
        var total = ""
        /// 원화 합계에 넣지 않은 외화.
        var foreign: String?
        var remaining = ""
    }

    var month = Month()
    var checks: [CheckRow] = []
    var expenses: [ExpenseRow] = []
    /// 오늘부터 말일까지 나갈 정기지출. 날짜 순서다.
    var upcoming: [ExpenseRow] = []
    var plans: [PlanRow] = []
    var assets: [AssetRow] = []
    var assetTotal = AssetTotal()
    var records: [RecordRow] = []
    /// LEAP AI에 물을 만한 질문.
    var suggestions: [String] = []

    var isEmpty: Bool { expenses.isEmpty && plans.isEmpty && assets.isEmpty && records.isEmpty }
}

/// 직접 확인해야 할 일.
struct CheckRow: Identifiable, Equatable, Sendable {
    enum Kind: Sendable { case record, expense, asset }

    let kind: Kind
    let recordID: String
    let title: String
    let detail: String

    var id: String { "\(kind)-\(recordID)" }
}

struct ExpenseRow: Identifiable, Equatable, Sendable {
    enum Group: CaseIterable, Sendable {
        case subscription, fixed, notThisMonth, excluded

        var title: String {
            switch self {
            case .subscription: "구독"
            case .fixed: "고정비"
            case .notThisMonth: "이번 달에 나가지 않는 항목"
            case .excluded: "합계에서 제외한 항목"
            }
        }
    }

    let id: String
    let title: String
    /// 다른 요금에 포함된 구독은 금액이 없다.
    let price: String?
    let note: String
    let group: Group
    /// 이번 달에 나가는 날. "오늘" 또는 "28일".
    let day: String?
}

struct PlanRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// 들어오는 돈은 +, 나가는 돈은 -를 붙인다.
    let price: String
    let note: String
    /// 이번 달 거래를 직접 확인했다.
    let isChecked: Bool
}

struct AssetRow: Identifiable, Equatable, Sendable {
    let id: String
    let name: String
    /// 대출은 -를 붙인다.
    let price: String
    let note: String
}

struct AssetTotal: Equatable, Sendable {
    var title = "자산 합계"
    var amount = ""
    /// 지난달과 달라진 금액.
    var change: String?
}

/// 해지 신청 기록 하나.
struct RecordRow: Identifiable, Equatable, Sendable {
    enum Stage: Sendable { case due, upcoming, charged, noCharge, resolved }

    struct Expense: Identifiable, Equatable, Sendable {
        let id: String
        let title: String
        let note: String
        /// 다음 달부터 합계에서 뺐다면 그 안내.
        let exclusion: String?
    }

    let id: String
    let service: CancelService
    let channel: CancelRoute
    let stage: Stage
    let status: String
    /// 목록에서 이름 아래에 적는 설명.
    let note: String
    let requested: String
    let due: String
    let checked: String?
    /// 추가 결제를 확인한 기록에만 있다.
    let inquiry: String?
    /// 같은 서비스로 등록한 정기지출. 어느 계정을 해지했는지는 사용자만 안다.
    let expenses: [Expense]
}

/// 해지 안내가 있는 서비스와 결제처.
struct CancelService: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let routes: [CancelRoute]
}

struct CancelRoute: Identifiable, Hashable, Sendable {
    let id: String
    let name: String
    let steps: [String]
    let link: URL?
    let linkTitle: String
    /// "잘 모르겠어요"에는 해지 기록을 남기지 않는다.
    let canRecord: Bool
}

/// 자산 하나의 어느 달 금액.
struct MonthAmount: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let price: String
}

/// 이름과 저장할 값의 짝. 공용 코어의 분류를 선택 칸에 보여 줄 때 쓴다.
struct Choice: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
}
