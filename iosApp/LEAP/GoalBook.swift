/// 목표와 점검 일정. 규칙은 공용 코어가 정하고 여기에는 화면에 적을 글만 둔다.
struct GoalBook: Equatable, Sendable {
    var goals: [GoalRow] = []
    /// 이번 달 자금 계획에서 검토할 저축 목표의 식별자.
    var planGoals: [String] = []
    /// 자금 계획에서 목표로 가는 단추의 말.
    var planLabel = "목표 만들기"
    /// 끝내지 않은 점검. 확인할 날이 가까운 순서다.
    var tasks: [TaskRow] = []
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

    var mark: String { isCap ? "receipt" : "savings" }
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
}
