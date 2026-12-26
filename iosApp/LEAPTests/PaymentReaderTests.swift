import Foundation
import Testing
@testable import LEAP

/// 공용 코어의 규칙은 `shared`의 시험이 확인한다. 여기서는 Swift에서 부른 결과가 그대로 넘어오는지만 본다.
struct PaymentReaderTests {
    private static let expected: [Int: Reading] = [
        1: Reading(merchant: "새봄카페", price: "6,500원", kind: .paid),
        2: Reading(merchant: "넷플릭스", price: "17,000원", kind: .paid),
        3: Reading(merchant: "Claude", price: "USD 20.00", kind: .paid),
        4: Reading(merchant: "새봄카페", price: "6,500원", kind: .cancelled),
        5: Reading(merchant: "새봄마트", price: "5,000원", kind: .partlyCancelled),
    ]

    @Test(arguments: Example.all)
    func readsExample(_ example: Example) {
        let reading = PaymentReader.read(app: Example.app, title: Example.app, body: example.body)
        #expect(reading == Self.expected[example.id])
    }

    @Test func ignoresEmptyNotification() {
        #expect(PaymentReader.read(app: Example.app, title: nil, body: nil) == nil)
    }

    /// 한국 시간 자정 전후의 결제가 하루 밀리지 않아야 한다.
    @Test func countsDaysInLocalTime() throws {
        let seoul = try #require(TimeZone(identifier: "Asia/Seoul"))
        let midnight = Date(timeIntervalSince1970: 15 * 3600) // 1970-01-02 00:00 KST
        #expect(PaymentReader.localDay(midnight, in: seoul) == 1)
        #expect(PaymentReader.localDay(midnight.addingTimeInterval(-1), in: seoul) == 0)
    }
}
