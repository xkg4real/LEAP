import Foundation

/// 화면이 보는 기록. 공용 코어의 타입을 화면에 넘기지 않으려고 따로 둔다.
struct RecordBook: Equatable, Sendable {
    /// 이번 달 정기지출. 외화를 뺀 원화만 더한다.
    struct Month: Equatable, Sendable {
        var number = 1
        /// 오늘 날짜.
        var day = 1
        /// 이번 달에 나가는 항목의 수.
        var count = 0
        var total = Won()
        /// 원화 합계에 넣지 않은 외화.
        var foreign: String?
        /// 어제까지의 일정과 오늘부터의 일정.
        var past = Won()
        var rest = Won()
        var subscriptions = Won()
        var fixed = Won()
        /// 몇 달에 한 번 내는 항목이 있을 때의 월평균.
        var average: String?
    }

    /// 이번 달 입출금 일정.
    struct PlanTotal: Equatable, Sendable {
        /// 아직 확인하지 않은 일정의 수.
        var left = 0
        /// 종류마다의 예정 금액.
        var sums: [NamedAmount] = []
    }

    var month = Month()
    var checks: [CheckRow] = []
    var expenses: [ExpenseRow] = []
    /// 오늘부터 말일까지 나갈 정기지출. 날짜 순서다.
    var upcoming: [ExpenseRow] = []
    /// 예정일이 지난 정기지출. 최근 날짜부터다. 결제됐다는 뜻은 아니다.
    var passed: [ExpenseRow] = []
    var plans: [PlanRow] = []
    var planTotal = PlanTotal()
    var assets: [AssetRow] = []
    var assetTotal = AssetTotal()
    var records: [RecordRow] = []
    /// LEAP AI에 물을 만한 질문.
    var suggestions: [String] = []

    var isEmpty: Bool { expenses.isEmpty && plans.isEmpty && assets.isEmpty && records.isEmpty }
}

/// 그림으로 견줄 금액과 화면에 적을 글.
struct Won: Equatable, Sendable {
    var amount: Int64 = 0
    var text = "0원"
}

/// 이름을 붙인 금액.
struct NamedAmount: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let price: String
}

/// 직접 확인해야 할 일.
struct CheckRow: Identifiable, Equatable, Sendable {
    enum Kind: Sendable { case record, expense, asset }

    let kind: Kind
    let recordID: String
    let title: String
    let detail: String
    /// 색 타일에 넣을 서비스나 아이콘의 이름.
    let mark: String

    var action: String {
        switch kind {
        case .record: "확인"
        case .expense: "일정 확인"
        case .asset: "확인하기"
        }
    }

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
    /// 예정일이 어제보다 앞이다.
    let isPast: Bool
    let mark: String
}

struct PlanRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// 들어오는 돈은 +, 나가는 돈은 -를 붙인다.
    let price: String
    let note: String
    /// 이번 달 거래를 직접 확인했다.
    let isChecked: Bool
    let mark: String
}

struct AssetRow: Identifiable, Equatable, Sendable {
    let id: String
    let name: String
    /// 대출은 -를 붙인다.
    let price: String
    let note: String
    let mark: String
}

struct AssetTotal: Equatable, Sendable {
    var title = "자산 합계"
    var amount = ""
    /// 지난달과 달라진 금액.
    var change: String?
    /// 이번 달에 처음 적어 지난달과 견주지 않은 항목의 수.
    var added = 0
    /// 대출이 있을 때의 자산 합계와 대출.
    var sides: [NamedAmount] = []
    var parts: [AssetPart] = []
    /// 여섯 달까지의 합계. 오래된 달부터다.
    var months: [MonthTotal] = []
    /// 한 달 넘게 확인하지 않은 항목의 수.
    var stale = 0
}

/// 자산 종류 하나의 몫.
struct AssetPart: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let amount: Int64
    let price: String
    let share: String
    /// 종류마다 정해 둔 색의 차례.
    let color: Int
}

struct MonthTotal: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let amount: Int64
    let price: String
    /// "12월 현재 · 전달보다 +100,000원"
    let note: String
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

/// 이름과 저장할 값의 짝. 공용 코어의 분류를 선택 칸에 보여 줄 때 쓴다.
struct Choice: Identifiable, Hashable, Sendable {
    let id: String
    let title: String
}
