import SwiftUI

@main
struct LeapApp: App {
    @State private var model: LedgerModel
    @State private var router = Router()
    @State private var reminders = Reminders()

    init() {
        Pretendard.register()
        ReminderTap.shared.listen()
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
        }
    }
}
