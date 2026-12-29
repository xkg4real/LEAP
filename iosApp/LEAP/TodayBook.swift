/// 오늘 화면과 알림 목록에 보여 줄 내용. 무엇을 먼저 보여 줄지는 공용 코어가 정한다.
struct TodayBook: Equatable, Sendable {
    /// 지금 가장 먼저 볼 것. 뜻은 공용 코어의 `Headline`에 있다.
    enum Headline: Sendable {
        case start, due, charged, next, review, noneThisMonth, allPassed, reviewed, explore
    }

    /// 달력이 없을 때 대신 보여 줄 안내.
    enum Guide: Sendable { case review, noneThisMonth, reviewed, explore }

    /// 정기지출, 입출금, 자산 하나와 그 옆에 적을 날짜나 까닭.
    struct Line: Identifiable, Equatable, Sendable {
        let id: String
        let title: String
        let note: String
        /// 다른 요금에 포함된 구독은 금액이 없다.
        let price: String?
        let mark: String
        let target: Destination
    }

    /// 직접 적은 기록에서 고른 제안.
    struct Idea: Identifiable, Equatable, Sendable {
        /// 숨기거나 예약할 때 저장하는 열쇠. 안드로이드와 같은 값이다.
        let id: String
        let title: String
        let reason: String
        let action: String
        let mark: String
        /// 결제된 돈에 관한 제안이라 빨갛게 알린다.
        let isBilling: Bool
        let target: Destination
        /// 점검으로 예약할 때 넘기는 값.
        let start: TaskStart
        /// 이미 예약한 점검.
        let taskID: String?
    }

    /// 이번 달의 달력. 적은 일정이 없으면 없다. 뒤의 달은 `LedgerModel.calendar(ahead:)`가 만든다.
    var calendar: CalendarMonth?
    /// 해지 기록을 모두 확인했다는 안내는 달력이 있어도 나온다. 그때는 화면 아래쪽에 둔다.
    var guide: Guide?
    /// 접었을 때 보여 줄 제안. 같은 종류만 나오지 않게 고른다.
    var picks: [Idea] = []
    var headline = Headline.start
    var due: [RecordRow] = []
    var charged: [RecordRow] = []
    var nextReview: RecordRow?
    /// "12월 24일"
    var nextReviewDay = ""
    /// 이번 달 결제가 하나도 없을 때 그 까닭을 적을 정기지출.
    var absent: [Line] = []
    /// 오늘 것을 뺀 남은 결제의 식별자. 오늘 것은 달력이 이미 말한다.
    var later: Set<String> = []
    /// 안내 카드가 말하지 않은 다음 확인일.
    var reviewLater: RecordRow?
    var ideas: [Idea] = []
    var hasPausedIdeas = false

    // MARK: 알림 목록

    /// 오늘이 예정일이고 아직 확인하지 않은 입출금 일정.
    var plans: [Line] = []
    /// 오늘 나갈 정기지출.
    var payments: [Line] = []
    /// 무료 체험이 끝나거나 오랜만에 갱신되는 정기지출.
    var renewals: [Line] = []
    var maturing: [Line] = []
    /// 알림을 켜 둔 해지 기록 가운데 오늘 볼 것.
    var reviews: [RecordRow] = []
}
