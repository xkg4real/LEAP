/// 목표와 점검 일정. 규칙은 공용 코어가 정하고 여기에는 화면에 적을 글만 둔다.
struct GoalBook: Equatable, Sendable {
    var goals: [GoalRow] = []
    /// 이번 달 자금 계획에서 검토할 저축 목표의 식별자.
    var planGoals: [String] = []
    /// 자금 계획에서 목표로 가는 단추의 말.
    var planLabel = "목표 만들기"
    /// 끝내지 않은 점검. 확인할 날이 가까운 순서다.
    var tasks: [TaskRow] = []
    /// 검토를 마친 기록. 최근 것부터다. 매월 되풀이하는 점검은 마칠 때마다 하나씩 남는다.
    var checked: [CheckedTask] = []
    /// 이번 달에 아직 확인하지 않은 입출금 일정.
    var openPlans: [GoalPlan] = []
}

struct GoalRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// 목표의 종류. "통합 저축"
    let kind: String
    /// 줄이려는 상한 목표다. 아니면 모으는 목표다.
    let isCap: Bool
    /// 막대를 채울 비율. 0부터 1까지다.
    let progress: Double
    /// "800,000원 / 1,250,000원  ·  64% 달성"
    let summary: String
    let isOver: Bool
    /// "통합 저축 · 2027년 3월까지"
    let caption: String
    /// 남은 금액과 이번 달 목표, 개수에서 뺀 구독. 여러 줄일 수 있다.
    let status: String
    /// 금액이 아니라 구독의 개수를 세는 상한이다.
    let countsSubscriptions: Bool
    /// 이번 달에 직접 확인한 납입액.
    let confirmed: String
    /// 연결한 입출금 일정.
    let plans: [GoalPlan]
    /// 연결한 일정이 없는 저축 목표에서 새로 만들 일정의 종류.
    let missingPlan: String?
    /// 달마다 확인한 금액. 최근 달부터다.
    let months: [NamedAmount]

    var mark: String { isCap ? "receipt" : "savings" }
}

/// 목표에서 보는 입출금 일정.
struct GoalPlan: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    let note: String
    /// 이번 달 거래를 직접 확인했다.
    let isChecked: Bool
}

struct TaskRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
    /// "9월 5일 · 미확인 · 매월 5일"
    let when: String
    /// 연결한 목표.
    let goalID: String?
    /// 오늘이거나 이미 지난 점검이다.
    let isDue: Bool
    /// 확인할 날. "9월 5일"
    let day: String
    /// 오늘 검토를 마치면 다시 확인할 날. 한 번만 하는 점검에는 없다.
    let next: String?
    let reminds: Bool
    /// 제안에서 만든 점검이면 그 제안.
    let ideaKey: String?
}

/// 검토를 마친 날 하나.
struct CheckedTask: Identifiable, Equatable, Sendable {
    let id: String
    let taskID: String
    let title: String
    /// "9월 5일"
    let day: String
}

/// 한 번만 하는 점검을 마친 뒤의 모습. 고칠 수 없고 지울 수만 있다.
struct FinishedTask: Equatable, Sendable {
    let title: String
    let days: [String]
    let goalID: String?
}

/// 점검을 만든 제안과 그 제안이 여는 화면.
struct TaskSource: Equatable, Sendable {
    let title: String
    let reason: String
    let action: String
    let mark: String
    let place: Destination
}

// MARK: 입력

struct GoalDraft: Equatable, Sendable {
    var id: String?
    /// 공용 코어의 `GoalKind` 이름. 바꿀 때는 `choose`를 쓴다.
    var kind = "COMBINED"
    var title = ""
    var amount = ""
    /// 이번 달을 넣은 남은 개월 수.
    var months = "12"
    /// 연결할 입출금 일정.
    var plans: Set<String> = []

    /// 금액이 아니라 구독의 개수를 세는 상한이다.
    var countsSubscriptions: Bool { kind == Self.count }
    private static let count = "SUBSCRIPTION_CAP"

    /// 종류를 바꾸면 단위가 달라진 금액과 앞서 고른 일정을 비운다.
    mutating func choose(_ next: String) {
        guard next != kind else { return }
        if countsSubscriptions != (next == Self.count) { amount = "" }
        kind = next
        plans = []
    }
}

struct GoalCheck: Equatable, Sendable {
    let kind: String
    let isCap: Bool
    let titleProblem: String?
    let amountProblem: String?
    let monthsProblem: String?
    /// "2027년 3월 말까지"
    let until: String?
    /// 이 종류의 목표에 연결할 수 있는 입출금 일정.
    let plans: [GoalPlan]
    let isReady: Bool
}

/// 목표를 저장하거나 지운 결과. 하지 못했으면 까닭을, 했으면 되돌리는 일을 담는다.
struct GoalChange {
    var problem: String?
    var id: String?
    var undo: (@MainActor () async -> String?)?
}

struct TaskDraft: Equatable, Sendable {
    var id: String?
    var title = ""
    var due: Int64
    var isMonthly = false
    var reminds = false
    /// 이번 달 자금 계획도 공간에 보관한다.
    var keepsPlan = false
    var goalID: String?
    var ideaKey: String?
}

struct TaskCheck: Equatable, Sendable {
    let titleProblem: String?
    let dateProblem: String?
    /// 얼마나 자주 확인하는지 설명하는 말.
    let frequency: String
    /// 연결한 목표의 이름.
    let goal: String?
    /// 자금 계획을 함께 보관할 수 있으면 그 공간의 이름.
    let space: String?
    /// 고른 날. "9월 5일"
    let day: String
    let isReady: Bool
}
