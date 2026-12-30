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
            days: plan.upcoming.map { ReminderBook.Day(slot: .schedule($0.day), keys: Self.sealed($0.keys)) }, lasts: plan.lasting
        )
    }

    /// 내일부터 60일 동안의 아침 알림. 울릴 때 앱의 코드를 돌릴 수 없어 미리 센다. `reminders`는 결제일 알림을 켰는지다.
    /// 앱을 여는 사이에 화면이 멈추지 않게 화면 밖에서 센다.
    func mornings(reminders: Bool) async -> [ReminderBook.Day] {
        // 만든 뒤에 바뀌지 않는 Kotlin 객체라 다른 스레드로 넘겨도 된다.
        nonisolated(unsafe) let (ledger, day) = (ledger, LocalDate.companion.ofEpochDay(epochDay: today))
        return await Task.detached {
            MorningsKt.mornings(ledger, today: day, reminders: reminders, days: 60).map {
                ReminderBook.Day(slot: .morning($0.day, count: Int($0.count)))
            }
        }.value
    }

    /// 누른 알림이 가리키는 곳. 결제일 알림은 뜬 뒤에 기록이 바뀌었을 수 있어 지금 기록으로 정한다.
    func reminderTarget(_ slot: ReminderSlot, at now: Date = .now) -> ReminderTarget {
        if case .morning = slot { return .today }
        let plan = reminderPlan(at: now)
        if plan.opensList { return .list }
        return plan.record.map { .record($0) } ?? .records
    }

    /// 오늘 알릴 시각이 지났는지.
    private func hasRung(at now: Date) -> Bool {
        now >= LocalDay.date(of: today).addingTimeInterval(Double(ReminderEventsKt.REMINDER_HOUR - 12) * 3_600)
    }

    private func reminderPlan(at now: Date) -> ReminderPlan {
        ReminderPlan(
            book: ledger, today: LocalDate.companion.ofEpochDay(epochDay: today), late: hasRung(at: now), limit: Int32(ReminderBook.limit)
        )
    }

    /// 열쇠에는 서비스 이름과 날짜가 들어 있다. 기록 파일 밖에 남는 값이므로 알아볼 수 없게 바꾼다.
    private static func sealed(_ keys: [String]) -> Set<String> {
        Set(keys.map { Data(SHA256.hash(data: Data($0.utf8))).base64EncodedString() })
    }
}

/// 아이폰의 알림 센터. 앱이 꺼져 있어도 울리도록 날마다 하나씩 미리 맡긴다.
///
/// 맡긴 내용은 잠금으로 보호되는 기록 파일 밖에 남고 잠금 화면에도 보인다. 날짜와, 아침 살펴보기의 몇 가지인지 말고는 아무것도 넣지 않는다.
struct SystemReminderCenter: ReminderCenter {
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

    func pending() async -> Set<ReminderSlot> { Set(await center.pendingNotificationRequests().compactMap { Self.slot($0.identifier) }) }
    func shown() async -> Set<ReminderSlot> { Set(await center.deliveredNotifications().compactMap { Self.slot($0.request.identifier) }) }

    func cancel(_ slots: Set<ReminderSlot>) async { center.removePendingNotificationRequests(withIdentifiers: slots.map(Self.name)) }
    func clear(_ slots: Set<ReminderSlot>) async { center.removeDeliveredNotifications(withIdentifiers: slots.map(Self.name)) }

    func add(_ slot: ReminderSlot, now: Bool) async -> Bool {
        do {
            try await center.add(Self.request(slot, now: now))
            return true
        } catch {
            return false
        }
    }

    static func request(_ slot: ReminderSlot, now: Bool) -> UNNotificationRequest {
        let content = UNMutableNotificationContent()
        (content.title, content.body) = switch slot {
        case .schedule: (ReminderEventsKt.REMINDER_TITLE, ReminderEventsKt.REMINDER_TEXT)
        case .morning(_, let count): (MorningsKt.morningTitle(count: Int32(count)), MorningsKt.MORNING_TEXT)
        }
        content.sound = .default
        let date = LocalDate.companion.ofEpochDay(epochDay: slot.day)
        // 해를 불기로 세는 기기에서도 같은 날이 되게 서기로 적는다.
        let nine = DateComponents(
            calendar: Calendar(identifier: .gregorian), year: Int(date.year), month: Int(date.monthValue), day: Int(date.dayOfMonth),
            hour: Int(ReminderEventsKt.REMINDER_HOUR), minute: 0
        )
        let trigger = now ? nil : UNCalendarNotificationTrigger(dateMatching: nine, repeats: false)
        return UNNotificationRequest(identifier: name(slot), content: content, trigger: trigger)
    }

    private static func name(_ slot: ReminderSlot) -> String {
        switch slot {
        case .schedule(let day): "reminder-\(day)"
        case .morning(let day, let count): "morning-\(day)-\(count)"
        }
    }

    /// 알림의 이름에서 되찾은 값. LEAP이 지은 이름이 아니면 `nil`이다.
    static func slot(_ name: String) -> ReminderSlot? {
        let parts = name.split(separator: "-"), numbers = parts.dropFirst().compactMap { Int64($0) }
        switch (parts.first, numbers.count) {
        case ("reminder", 1): return .schedule(numbers[0])
        case ("morning", 2): return .morning(numbers[0], count: Int(numbers[1]))
        default: return nil
        }
    }
}

/// 누른 알림. 화면을 열 수 있을 때까지 들고 있는다.
@MainActor
@Observable
final class ReminderTap: NSObject, UNUserNotificationCenterDelegate {
    static let shared = ReminderTap()

    var slot: ReminderSlot?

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
        let slot = SystemReminderCenter.slot(response.notification.request.identifier)
        Task { @MainActor in
            LaunchScene.skipForReminder()
            ReminderTap.shared.slot = slot
        }
        completionHandler()
    }
}
