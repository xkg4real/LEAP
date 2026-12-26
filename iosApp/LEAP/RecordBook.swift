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

    /// 이번 달에 나가는 구독이나 고정비. 합계는 `Month`에 있다.
    struct Category: Equatable, Sendable {
        /// 날짜 순서다. 설명에는 결제일과 상태를 적는다.
        var rows: [ExpenseRow] = []
        /// 원화 합계에 넣지 않은 외화.
        var foreign: String?
        /// 오늘부터 남은 금액. 예시에서는 내일부터다. 외화도 나란히 적는다.
        var rest = ""
        /// 몇 달에 한 번 내는 항목이 있을 때의 월평균. 이번 달에 나가지 않는 항목도 넣는다.
        var average: String?
    }

    var month = Month()
    var expenses: [ExpenseRow] = []
    /// 오늘부터 말일까지 나갈 정기지출. 날짜 순서다.
    var upcoming: [ExpenseRow] = []
    /// 예정일이 지난 정기지출. 최근 날짜부터다. 결제됐다는 뜻은 아니다.
    var passed: [ExpenseRow] = []
    /// 이번 달에 나가지 않는 정기지출. 다음 결제일이 가까운 순서다.
    var absent: [ExpenseRow] = []
    var subscriptions = Category()
    var bills = Category()
    /// 고정비를 지난달과 견준 값. 지난달 금액이 있는 예시에만 있다.
    var billTrend: BillTrend?
    var plans: [PlanRow] = []
    /// 입출금 화면의 카드. `plans`와 순서가 같다.
    var monthPlans: [BankPlanRow] = []
    var planTotal = PlanTotal()
    var assets: [AssetRow] = []
    var assetTotal = AssetTotal()
    var records: [RecordRow] = []
    /// `records`를 볼 일이 남은 기록과 확인을 마친 기록으로 나눈 것.
    var reviewing: [RecordRow] = []
    var reviewed: [RecordRow] = []
    var goals = GoalBook()
    var spaces = SpaceBook()
    /// 오늘 화면과 알림 목록.
    var board = TodayBook()
    /// 알림을 켜 둔 기록 가운데 오늘 볼 것이 있다.
    var hasReminder = false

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
    var note: String
    let group: Group
    /// 이번 달에 나가는 날. "오늘" 또는 "28일".
    let day: String?
    /// 예정일이 지났다. 예시에서는 오늘 것도 결제가 끝난 것으로 본다.
    let isPast: Bool
    var mark: String
    let isFixed: Bool
}

/// 날짜마다 쌓이는 고정비를 지난달과 견준 값.
struct BillTrend: Equatable, Sendable {
    struct Step: Equatable, Sendable {
        let day: Int
        let amount: Int64
        let before: Int64
    }

    /// 날짜 순서다.
    let steps: [Step]
    let day: Int
    /// 이번 달의 날수.
    let days: Int
    let month: Int
    let lastMonth: Int
    let before: Won
    /// 오늘까지 낸 금액과 남은 금액.
    let paid: Won
    let left: Won
    /// 지난달 합계보다 늘어난 금액.
    let growth: Int64
    /// "지난달보다 4,000원 늘었어요"
    let change: String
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

/// 입출금 화면의 일정 카드.
struct BankPlanRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// 부호를 붙이지 않은 예정 금액.
    let price: String
    /// 이번 달의 날짜와 종류, 상태. "27일 · 적금 · 미확인"
    let note: String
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
    /// 금액을 0원으로 적어 정리한 항목.
    let isClosed: Bool
}

struct AssetTotal: Equatable, Sendable {
    var title = "자산 합계"
    var amount = ""
    /// 지난달과 달라진 금액. "11월 말보다 +100,000원"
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
    /// 화면 읽기에서 쓰는 이름. "2026년 12월"
    let fullTitle: String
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
    /// 목록의 오른쪽에 짧게 적는 상태나 할 일.
    let chip: String
    /// 목록에서 이름 아래에 적는 확인일과 결제처. "어제 · 직접 결제"
    let caption: String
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
