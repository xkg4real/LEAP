import Foundation
import Testing
@testable import LEAP

struct LocalDayTests {
    /// 한국 시간 자정 전후의 결제가 하루 밀리지 않아야 한다.
    @Test func countsDaysInLocalTime() throws {
        let seoul = try #require(TimeZone(identifier: "Asia/Seoul"))
        let midnight = Date(timeIntervalSince1970: 15 * 3600) // 1970-01-02 00:00 KST
        #expect(LocalDay.day(of: midnight, in: seoul) == 1)
        #expect(LocalDay.day(of: midnight.addingTimeInterval(-1), in: seoul) == 0)
    }

    /// 달력에서 고른 날짜가 서머타임이나 먼 시간대에서도 같은 날로 돌아와야 한다.
    @Test(arguments: ["Asia/Seoul", "Pacific/Kiritimati", "Pacific/Pago_Pago", "America/New_York", "Africa/Cairo", "America/Santiago"])
    func pickedDateKeepsItsDay(_ name: String) throws {
        let zone = try #require(TimeZone(identifier: name))
        for day in Int64(10_957)...25_000 {
            #expect(LocalDay.day(of: LocalDay.date(of: day, in: zone), in: zone) == day)
        }
    }

    /// 2026년 12월 31일을 골랐으면 매월 31일로 적는다.
    @Test func pickedDayBecomesTheMonthlyDay() {
        var draft = ExpenseDraft(service: "netflix")
        draft.fill(on: 20_818)
        #expect(draft.day == "31" && draft.next == nil)
    }
}
