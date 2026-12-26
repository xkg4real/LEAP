import Observation

enum AppTab: Hashable, Sendable {
    case today, records, assistant
}

/// 기록 탭에서 들어가는 화면.
enum Screen: Hashable, Sendable {
    case expenses, cancellations, plans, assets
    case record(String)
    case guide(CancelService, CancelRoute)
    case licenses, license(String)
}

/// 위로 올라오는 입력 화면. 식별자가 없으면 새로 추가한다.
enum Sheet: Hashable, Identifiable, Sendable {
    case expense(String?), plan(String?), asset(String?)
    /// 해지할 서비스를 고르는 것부터. 서비스를 알면 결제처부터 고른다.
    case cancel(CancelService?)
    case followUp(String)

    var id: Self { self }
}

@MainActor
@Observable
final class Router {
    var tab = AppTab.today
    /// 기록 탭의 경로.
    var path: [Screen] = []
    var sheet: Sheet?

    func show(_ screens: Screen...) {
        tab = .records
        path = screens
    }

    func open(_ check: CheckRow) {
        switch check.kind {
        case .record: show(.cancellations, .record(check.recordID))
        case .expense: sheet = .expense(check.recordID)
        case .asset: sheet = .asset(check.recordID)
        }
    }

    func open(_ action: Conversation.Action) {
        switch action {
        case .guide(let id): sheet = .cancel(CancelService.all.first { $0.id == id })
        case .record(let id): show(.cancellations, .record(id))
        case .cancellations: show(.cancellations)
        case .services: sheet = .cancel(nil)
        case .month: tab = .today
        case .addExpense: sheet = .expense(nil)
        case .expenses: show(.expenses)
        case .plans: show(.plans)
        case .assets: show(.assets)
        }
    }
}
