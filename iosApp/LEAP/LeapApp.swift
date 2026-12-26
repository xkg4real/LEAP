import SwiftUI

@main
struct LeapApp: App {
    @State private var model: LedgerModel
    @State private var router = Router()
    @State private var reminders = Reminders()
    @State private var conversation = Conversation()

    init() {
        Pretendard.register()
        ReminderTap.shared.listen()
        // 저장할 위치를 고르다가 앱이 끝났으면 남은 임시 백업을 지운다.
        BackupFile.discard()
        #if DEBUG
        _model = State(initialValue: DebugStart.usesTemporaryFile ? LedgerModel(file: DebugStart.temporaryFile()) : LedgerModel())
        #else
        _model = State(initialValue: LedgerModel())
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(router)
                .environment(reminders)
                .environment(conversation)
        }
    }
}
