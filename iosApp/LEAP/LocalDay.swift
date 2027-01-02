import Foundation

/// 1970년 1월 1일부터 센 날짜. 공용 코어와 같은 기준이며 기기의 시간대를 따른다.
/// 기기에서 불기나 이슬람력을 쓰더라도 저장하는 값은 달라지지 않는다.
enum LocalDay {
    static var today: Int64 { day(of: now) }

    #if DEBUG
    /// 같은 시각에 실행되는 다른 시험과 앱의 날짜 설정에 영향을 주지 않는다.
    @TaskLocal static var testDay: Int64?
    #endif

    /// 지금. 화면을 찍을 때 날짜를 고정하면 그날 정오다. 예: `-today 2026-12-20`
    static var now: Date {
        #if DEBUG
        if let testDay { return date(of: testDay) }
        if let text = UserDefaults.standard.string(forKey: "today"), let day = try? Date(text, strategy: .iso8601.year().month().day()) {
            return date(of: Int64(day.timeIntervalSince1970 / 86_400))
        }
        #endif
        return .now
    }

    static func day(of date: Date, in timeZone: TimeZone = .autoupdatingCurrent) -> Int64 {
        let seconds = date.timeIntervalSince1970 + Double(timeZone.secondsFromGMT(for: date))
        return Int64((seconds / 86_400).rounded(.down))
    }

    /// 그날 정오. 서머타임으로 한 시간이 바뀌어도 다른 날로 넘어가지 않는다.
    static func date(of day: Int64, in timeZone: TimeZone = .autoupdatingCurrent) -> Date {
        let noon = Date(timeIntervalSince1970: Double(day) * 86_400 + 43_200)
        return noon.addingTimeInterval(-Double(timeZone.secondsFromGMT(for: noon)))
    }
}
