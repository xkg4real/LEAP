import CryptoKit
import Foundation
import Observation
import Shared
import UserNotifications

/// 언제 무엇을 알릴지는 안드로이드와 같은 코드가 정한다. 여기서는 그 결과를 아이폰의 알림 센터에 맡긴다.
extension LedgerModel {
    func reminderBook(at now: Date = .now) -> ReminderBook {
        let plan = reminderPlan(at: now)
        return ReminderBook(
            last: hasRung(at: now) ? today : today - 1, due: Self.sealed(plan.dueKeys),
            days: plan.upcoming.map { ReminderBook.Day(day: $0.day, keys: Self.sealed($0.keys)) }, lasts: plan.lasting
        )
    }

    /// 알림을 눌렀을 때 갈 곳. 알림이 뜬 뒤에 기록이 바뀌었을 수 있어 지금 기록으로 정한다.
    func reminderTarget(at now: Date = .now) -> ReminderTarget {
        let plan = reminderPlan(at: now)
        if plan.opensList { return .list }
        return plan.record.map { .record($0) } ?? .records
    }

    /// 오늘 알릴 시각이 지났는지.
    private func hasRung(at now: Date) -> Bool {
        now >= LocalDay.date(of: today).addingTimeInterval(Double(ReminderEventsKt.REMINDER_HOUR - 12) * 3_600)
    }

    private func reminderPlan(at now: Date) -> ReminderPlan {
        // 아이폰은 앱마다 64건까지만 맡아 준다. 넘쳤을 때 먼 날이 남지 않게 가까운 날부터 직접 자른다.
        return ReminderPlan(book: ledger, today: LocalDate.companion.ofEpochDay(epochDay: today), late: hasRung(at: now), limit: 60)
    }

    /// 열쇠에는 서비스 이름과 날짜가 들어 있다. 기록 파일 밖에 남는 값이므로 알아볼 수 없게 바꾼다.
    private static func sealed(_ keys: [String]) -> Set<String> {
        Set(keys.map { Data(SHA256.hash(data: Data($0.utf8))).base64EncodedString() })
    }
}

/// 아이폰의 알림 센터. 앱이 꺼져 있어도 울리도록 날마다 하나씩 미리 맡긴다.
///
/// 맡긴 내용은 잠금으로 보호되는 기록 파일 밖에 남고 잠금 화면에도 보인다. 날짜 말고는 아무것도 넣지 않는다.
struct SystemReminderCenter: ReminderCenter {
    private static let prefix = "reminder-"
    private var center: UNUserNotificationCenter { .current() }

    func access() async -> Reminders.Access {
        let settings = await center.notificationSettings()
        switch settings.authorizationStatus {
        case .notDetermined: return .unknown
        case .denied: return .blocked
        default:
            // 허용했더라도 보일 곳을 모두 꺼 두었으면 볼 수 없다.
            let places = [settings.alertSetting, settings.lockScreenSetting, settings.notificationCenterSetting]
            return places.contains(.enabled) ? .allowed : .blocked
        }
    }

    func ask() async { _ = try? await center.requestAuthorization(options: [.alert, .sound]) }

    func pending() async -> Set<Int64> { Set(await center.pendingNotificationRequests().compactMap { Self.day($0.identifier) }) }
    func shown() async -> Set<Int64> { Set(await center.deliveredNotifications().compactMap { Self.day($0.request.identifier) }) }

    func cancel(_ days: Set<Int64>) async { center.removePendingNotificationRequests(withIdentifiers: days.map(Self.name)) }
    func clear(_ days: Set<Int64>) async { center.removeDeliveredNotifications(withIdentifiers: days.map(Self.name)) }

    func add(_ day: Int64, now: Bool) async -> Bool {
        do {
            try await center.add(Self.request(day, now: now))
            return true
        } catch {
            return false
        }
    }

    static func request(_ day: Int64, now: Bool) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        content.title = ReminderEventsKt.REMINDER_TITLE
        content.body = ReminderEventsKt.REMINDER_TEXT
        content.sound = .default
        let date = LocalDate.companion.ofEpochDay(epochDay: day)
        // 해를 불기로 세는 기기에서도 같은 날이 되게 서기로 적는다.
        let nine = DateComponents(
            calendar: Calendar(identifier: .gregorian), year: Int(date.year), month: Int(date.monthValue), day: Int(date.dayOfMonth),
            hour: Int(ReminderEventsKt.REMINDER_HOUR), minute: 0
        )
        let trigger = now ? nil : UNCalendarNotificationTrigger(dateMatching: nine, repeats: false)
        return UNNotificationRequest(identifier: name(day), content: content, trigger: trigger)
    }

    private static func name(_ day: Int64) -> String { "\(prefix)\(day)" }
    private static func day(_ name: String) -> Int64? { name.hasPrefix(prefix) ? Int64(name.dropFirst(prefix.count)) : nil }
}

/// 알림을 눌렀는지. 화면을 열 수 있을 때까지 들고 있는다.
@MainActor
@Observable
final class ReminderTap: NSObject, UNUserNotificationCenterDelegate {
    static let shared = ReminderTap()

    var isWaiting = false

    /// 앱이 시작하기 전에 불러야 한다. 늦으면 알림을 눌러 앱을 켰을 때 눌렀다는 것을 알 수 없다.
    func listen() { UNUserNotificationCenter.current().delegate = self }

    /// 앱을 보는 중에도 보여 준다. 때가 지난 뒤에 알림을 켜면 바로 알린다고 안내했다.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .list, .sound])
    }

    // async로 적으면 끝났다는 답이 메인 스레드 밖에서 나가 앱이 멈출 수 있다.
    nonisolated func userNotificationCenter(
        _ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        Task { @MainActor in ReminderTap.shared.isWaiting = true }
        completionHandler()
    }
}
