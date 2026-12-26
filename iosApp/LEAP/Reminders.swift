import SwiftUI

/// 결제 알림의 전체 스위치와 휴대폰의 알림 권한.
@MainActor
@Observable
final class Reminders {
    enum Access: Sendable {
        /// 아직 묻지 않았다. 사용자가 알림을 켤 때 묻는다.
        case unknown
        case allowed
        /// 휴대폰 설정에서 껐다.
        case blocked
    }

    private(set) var access = Access.unknown
    /// 내 기록의 전체 스위치.
    private(set) var isEnabled = true
    /// 허용했는데도 예약하지 못했다.
    private(set) var hasFailed = false

    /// 지금 보고 있는 기록의 전체 스위치. 예시에서 바꾼 값은 내 기록에 영향을 주지 않는다.
    func isOn(_ model: LedgerModel) -> Bool { model.isExample ? model.exampleReminders : isEnabled }
}

/// 기록이나 날짜가 바뀌면 알림을 다시 예약한다.
struct ReminderHost: ViewModifier {
    func body(content: Content) -> some View { content }
}

/// 입력 화면의 알림 스위치. 켤 때 권한을 묻고, 권한이 없으면 까닭과 설정으로 가는 길을 보여 준다.
struct ReminderSwitch: View {
    let title: String
    let note: String
    /// 전체 스위치가 꺼져 있을 때 대신 보여 줄 말.
    var offNote = "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
    @Binding var isOn: Bool

    var body: some View { SwitchRow(title: title, note: note, isOn: $isOn) }
}

/// 내 정보 → 결제 알림.
struct ReminderSettings: View {
    var body: some View { Page(isQuiet: true) {}.barTitle("결제 알림") }
}
