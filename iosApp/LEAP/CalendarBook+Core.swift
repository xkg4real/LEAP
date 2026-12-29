import Shared

extension ExpenseDraft {
    /// 달력에서 고른 날의 일을 매월 결제일로 적는다.
    mutating func fill(on day: Int64) { self.day = "\(LocalDate.companion.ofEpochDay(epochDay: day).dayOfMonth)" }
}
