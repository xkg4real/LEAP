/// 공간 탭의 카드와 직접 만든 공간, 이번 달 자금 계획.
struct SpaceBook: Equatable, Sendable {
    var custom: [CustomSpaceRow] = []
    /// 이번 달 전체 자금 계획. 월급이나 정기지출이 없으면 계산하지 않는다.
    var plan: PlanValues?
}

struct CustomSpaceRow: Identifiable, Equatable, Sendable {
    let id: String
    let title: String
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
