/// 공간 탭의 카드와 직접 만든 공간, 이번 달 자금 계획.
struct SpaceBook: Equatable, Sendable {
    /// 앱이 처음부터 보여 주는 네 공간. 보여 줄 순서는 `SpaceOrder`에 따로 둔다.
    var presets: [SpaceRow] = []
    var custom: [CustomSpaceRow] = []
    /// 이번 달에 나가는 구독과 고정비. 외화도 나누어 적는다.
    var subscriptions = ""
    var fixed = ""
    /// 이번 달 전체 자금 계획. 월급이나 정기지출이 없으면 계산하지 않는다.
    var plan: PlanValues?
}

struct SpaceRow: Identifiable, Equatable, Sendable {
    /// 공용 코어의 `Space.key`.
    let id: String
    let title: String
    let mark: String
    let amount: String
    /// 아래 줄에 작게 적을 나머지 통화. "USD 20.00". 하나로 이으면 좁은 카드에서 통화와 금액이 따로 떨어진다.
    let foreign: [String]
    let hint: String
    /// 공간을 열었을 때 금액 아래에 적는 설명.
    let basis: String
    /// 대화에 묻거나 적을 말의 예.
    let prompt: String
    /// 이 공간의 입출금 일정. 이번 달 날짜 순서다.
    let plans: [SpacePlanRow]
    /// 이 공간에서 새로 만드는 일정의 종류. 정기지출에는 없다.
    let planKind: String?

    /// 카드에 적을 설명. 반쪽 너비 카드의 한 줄은 열다섯 자 남짓이다. 더 길면 가운뎃점이 줄 끝에 남지 않게 그 자리에서 줄을 바꾼다.
    func caption(isPinned: Bool) -> String {
        let text = isPinned ? "고정 · \(hint)" : hint
        return text.count > 15 ? text.replacing(" · ", with: "\n") : text
    }
}

/// 공간 안의 입출금 일정. 금액에는 부호를 붙이지 않는다.
struct SpacePlanRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let note: String
    let price: String
    let mark: String
}

/// 직접 만든 공간. 연결만 해 두므로 합계에는 영향을 주지 않는다.
struct CustomSpaceRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// "목표 1개 · 일정 2건 · 계획 0개"
    let note: String
    /// 연결한 목표의 식별자.
    let goals: Set<String>
    let plans: [SpacePlanRow]
    /// 연결한 목표의 끝내지 않은 점검. 확인할 날이 가까운 순서다.
    let checks: [SpaceCheckRow]
    /// 연결한 목표에서 가장 최근에 마친 점검.
    let lastCheck: SpaceCheckRow?
    /// 저장한 자금 계획. 최근 것부터다.
    let saved: [SavedPlan]
}

struct SpaceCheckRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let note: String
    let isDue: Bool
}

/// 어느 날 저장한 자금 계획.
struct SavedPlan: Identifiable, Equatable, Sendable {
    /// 계산한 날. 공간마다 하루에 하나만 저장한다.
    let id: Int64
    /// "2026.12.20"
    let date: String
    /// "현재 등록액과 같아요"처럼 지금 금액과 견준 말.
    let status: String
    let values: PlanValues
}

/// 월급에서 정기지출과 저축을 뺀 계산. 금액에는 부호를 붙이지 않는다.
struct PlanValues: Equatable, Sendable {
    /// 월급(`salary`), 정기지출(`expenses`), 적금 납입(`savings`), CMA 이체(`cma`). 등록하지 않은 저축은 "미등록"이다.
    let rows: [NamedAmount]
    /// 적금과 CMA에 배정한 금액. 둘 다 없으면 `nil`이다.
    let reserved: String?
    /// 남는 금액. 월급을 넘었으면 넘은 금액이다.
    let left: String
    let isShort: Bool
}

/// 네 공간을 보여 줄 순서. 규칙은 공용 코어의 `SpaceLayout`에 있고, 저장하는 글도 안드로이드와 같다.
struct SpaceOrder: Equatable, Sendable {
    /// 배치를 저장하는 이름.
    static let key = "spaces.layout"

    struct Item: Identifiable, Equatable, Sendable {
        let id: String
        let title: String
        let isShown: Bool
        let isPinned: Bool
        let canMoveUp: Bool
    }

    let text: String
    /// 보이는 공간 다음에 숨긴 공간을 둔다.
    let items: [Item]
}

/// 공간 설정에서 고르고 있는 값.
struct SpaceDraft: Hashable, Sendable {
    /// 고치는 공간의 식별자. 새로 만들 때는 `nil`이다.
    var id: String?
    var title = ""
    var goals: Set<String> = []
    var plans: Set<String> = []
}

extension SpaceDraft: StepDraft {
    mutating func skip(_ key: String) {
        switch key {
        case "goals": goals = []
        case "plans": plans = []
        default: break
        }
    }
}

struct SpaceCheck: Equatable, Sendable {
    /// 확인 화면 카드의 첫 줄.
    let header: String
    let isReady: Bool
}

/// 이번 달 자금 계획을 어디에 저장할지 고르고 있는 값.
struct SavePlanDraft: Hashable, Sendable {
    /// 함께 연결할 목표.
    let goal: String?
    /// 공간에서 열었으면 다른 공간을 고를 수 없다.
    let isFixed: Bool
    /// 저장할 공간. `nil`이면 새로 만든다.
    var space: String?
    var title = ""
}

extension SavePlanDraft: StepDraft {
    /// 건너뛸 수 있는 질문이 없다.
    mutating func skip(_ key: String) {}
}

struct SavePlanCheck: Equatable, Sendable {
    /// "2026.12.20"
    let date: String
    /// 저장할 공간의 이름. 새로 만들면 "새 공간"이다.
    let header: String
    let isReady: Bool
    /// 오늘 저장한 계산이 이미 있어 바꾼다.
    let replaces: Bool
    /// 저장하면 이 공간에 새로 연결되는 목표의 이름.
    let newGoal: String?
}
