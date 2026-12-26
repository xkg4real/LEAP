import Foundation
import Shared

/// 알림 한 건을 읽은 결과. 원문은 담지 않는다.
struct Reading: Equatable, Sendable {
    enum Kind: Sendable {
        case paid, cancelled, partlyCancelled
    }

    let merchant: String
    let price: String
    let kind: Kind
}

/// 안드로이드와 같은 공용 코어로 알림을 읽는다. 화면은 Kotlin 타입을 직접 쓰지 않는다.
enum PaymentReader {
    /// 끝난 결제나 취소가 아니면 `nil`을 돌려준다.
    static func read(
        app: String,
        title: String?,
        body: String?,
        at date: Date = .now,
        timeZone: TimeZone = .current
    ) -> Reading? {
        // Kotlin의 기본값은 Swift로 넘어오지 않아 모두 적는다.
        let raw = RawNotification(
            platform: .ios,
            sourceApp: app,
            postedAtEpochMillis: Int64(date.timeIntervalSince1970 * 1000),
            title: title,
            text: body,
            bigText: nil,
            subText: nil,
            channelId: nil,
            key: nil,
            isOngoing: false,
            isGroupSummary: false
        )
        guard let payment = PaymentParser.shared.parse(
            raw: raw,
            id: UUID().uuidString,
            day: localDay(date, in: timeZone),
            includeShops: true
        ) else { return nil }

        let kind: Reading.Kind = payment.partial ? .partlyCancelled : payment.cancelled ? .cancelled : .paid
        return Reading(merchant: payment.displayMerchant, price: payment.price, kind: kind)
    }

    /// 1970년 1월 1일부터 센 날짜. 공용 코어의 `Payment.day`와 같은 기준으로, 기기의 시간대를 따른다.
    static func localDay(_ date: Date, in timeZone: TimeZone) -> Int64 {
        let seconds = date.timeIntervalSince1970 + Double(timeZone.secondsFromGMT(for: date))
        return Int64((seconds / 86_400).rounded(.down))
    }
}
