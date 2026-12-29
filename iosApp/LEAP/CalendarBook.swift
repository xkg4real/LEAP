import Foundation

/// 결제 달력의 한 달. 값과 문구는 모두 공용 코어의 `MonthCalendar`가 정한다.
struct CalendarMonth: Identifiable, Equatable, Sendable {
    /// 점 하나가 뜻하는 일정.
    enum Kind: Sendable { case payment, income, saving }

    struct Named: Identifiable, Equatable, Sendable {
        let id: Kind
        let title: String
    }

    struct Day: Identifiable, Equatable, Sendable {
        /// 1970년 1월 1일부터 센 날.
        let id: Int64
        let number: Int
        let isToday: Bool
        /// 결제가 끝난 것으로 보는 날. 예시에서는 오늘도 들어간다.
        let isPast: Bool
        let marks: [Kind]
        /// 점으로 찍지 못한 일정의 수.
        let more: Int
        let title: String
        let spoken: String
        /// "합계 15,000원 + USD 20.00". 결제가 두 건 이상일 때만 있다.
        let sum: String?
        let lines: [TodayBook.Line]
        /// 오늘 나갈 돈이 없을 때 적는 다음 결제.
        let next: Next?
    }

    struct Next: Equatable, Sendable {
        /// "12월 22일 전기요금 30,000원"
        let text: String
        /// 달력을 넘겨서 볼 수 있는 날이면 그날.
        let day: Int64?
    }

    /// 몇 달 뒤인지. 이번 달은 0이다.
    let id: Int
    /// "12월". 해가 다르면 "2027년 1월".
    let name: String
    let heading: String
    let total: String
    /// 원화 합계에 넣지 않은 외화.
    let foreign: String?
    /// 합계 아래에 적는 말. 한 줄에 다 들어가지 않으면 이 자리에서 줄을 바꾼다.
    let summary: [String]
    /// 첫 주에서 이 달이 아닌 칸의 수.
    let lead: Int
    let days: [Day]
    /// 이 달에 있는 종류. 색 설명은 이것만 적는다.
    let kinds: [Named]
    /// 달을 넘겼을 때 먼저 고르는 날.
    let opening: Int64

    /// 일요일에 시작하는 주. 이 달이 아닌 칸은 비워 둔다.
    var weeks: [[Day?]] {
        let cells = [Day?](repeating: nil, count: lead) + days
        return stride(from: 0, to: cells.count, by: 7).map { start in
            (start..<start + 7).map { cells.indices.contains($0) ? cells[$0] : nil }
        }
    }

    func day(_ id: Int64) -> Day? { days.first { $0.id == id } }

    /// 옆으로 민 손짓이 넘길 달. 다음 달은 1, 이전 달은 -1이고 넘기지 않으면 0이다.
    static func turn(_ moved: CGSize, speed: CGFloat) -> Int {
        // 화면을 위아래로 미는 것과 헷갈리지 않게 가로가 뚜렷할 때만 넘긴다.
        guard abs(moved.width) > 56, abs(moved.width) >= abs(moved.height) * 1.5 else { return 0 }
        // 밀다가 반대로 튕기면 마음을 바꾼 것이다.
        guard abs(speed) <= 336 || speed * moved.width > 0 else { return 0 }
        return moved.width < 0 ? 1 : -1
    }
}

/// 달력에서 고른 날. 오늘이 바뀌거나 예시를 시작하고 끝내면 버리고 새 오늘로 돌아온다.
struct PickedDay: Equatable {
    /// 고를 때의 `LedgerModel.run`과 오늘.
    let run: Int
    let today: Int64
    let day: Int64

    static func day(_ picked: PickedDay?, run: Int, today: Int64) -> Int64 {
        guard let picked, picked.run == run, picked.today == today else { return today }
        return picked.day
    }
}
