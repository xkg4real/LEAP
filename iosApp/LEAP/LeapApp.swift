import SwiftUI

@main
struct LeapApp: App {
    @State private var model: LedgerModel
    @State private var router = Router()
    @State private var reminders = Reminders()
    @State private var conversation: Conversation
    @State private var guide: FirstGuide

    init() {
        Pretendard.register()
        ReminderTap.shared.listen()
        // 저장할 위치를 고르다가 앱이 끝났으면 남은 임시 백업을 지운다.
        BackupFile.discard()
        #if DEBUG
        _model = State(initialValue: DebugStart.usesTemporaryFile ? LedgerModel(file: DebugStart.temporaryFile()) : LedgerModel())
        _guide = State(initialValue: DebugStart.usesTemporaryFile ? FirstGuide(shows: DebugStart.showsGuide) : FirstGuide())
        _conversation = State(initialValue: DebugStart.keepsWaiting ? Conversation(pause: .seconds(600)) : Conversation())
        #else
        _model = State(initialValue: LedgerModel())
        _guide = State(initialValue: FirstGuide())
        _conversation = State(initialValue: Conversation())
        #endif
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .environment(router)
                .environment(reminders)
                .environment(conversation)
                .environment(guide)
        }
    }
}
