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

    @Test(arguments: ["MICROSOFT*365 12,500원 승인", "MICROSOFT\t365\u{202F}12,500원\u{00A0} \t승인"])
    func readsMerchantWithSeparator(_ body: String) {
        let result = PaymentReader.read(app: Example.app, title: nil, body: body)
        #expect(result == Reading(merchant: "Microsoft 365", price: "12,500원", kind: .paid))
    }
}
