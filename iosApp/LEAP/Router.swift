import Foundation
import Observation

enum AppTab: Int, CaseIterable, Hashable, Sendable {
    case today, spaces, assistant, goals, more
}

/// 탭의 첫 화면에서 들어가는 화면. 보고 있던 탭 위에 쌓인다.
enum Screen: Hashable, Sendable {
    /// 알림 목록.
    case notices
    // 공간
    /// 정기지출, 수입·이체, 예·적금, 자산. 값은 공용 코어의 `Space.key`다.
    case space(String)
    case customSpace(String)
    /// 이번 달 정기지출의 합계와 일정.
    case month
    /// 구독 목록. `false`면 이용 중, `true`면 해지 기록부터 보여 준다. 공간에서 그냥 들어왔으면 `nil`이고 볼 것이 있는 쪽을 고른다.
    case subscriptions(records: Bool?)
    case fixed, bank
    // 해지
    case record(String)
    case guide(CancelService, CancelRoute)
    // 목표
    /// 목표의 목록. 다른 화면에서 누른 목표를 맨 위에 펼친다.
    case goals(String)
    /// 이번 달 자금 계획과 견주어 볼 목표 하나와, 그런 목표가 여럿일 때 고르는 화면.
    case goal(String), goalPicker
    /// 점검 일정. 먼저 보여 줄 점검을 알면 넘긴다.
    case tasks(String?)
    /// 앱에 하나뿐인 대화. `openPlan`은 열면서 자금 계획을 묻는다.
    case assistant, openPlan
    // 내 정보
    /// 하고 싶은 일마다 누를 곳을 알려 주는 사용법. 해지 안내인 `guide`와 다르다.
    case manual
    case reminders, log, scenarios, data, privacy, policy
    case moneyRules(String)
    case perks, perksInfo, benefit
    case licenses, license(String)
    /// 예시에만 있는 구독과 고정비의 상세.
    case subscription(String), bill(String)
}

/// 위로 올라오는 입력 화면. 식별자가 없으면 새로 추가한다.
enum Sheet: Hashable, Identifiable, Sendable {
    /// `on`은 달력에서 고르고 온 날이다.
    case expense(String?, on: Int64? = nil)
    case asset(String?)
    /// 결제 문구를 붙여 넣어 정기지출을 적는 화면.
    case paste
    /// 새 일정이면 종류(`BankKind`의 이름)를 미리 고를 수 있다.
    case plan(String?, kind: String? = nil)
    /// 해지할 서비스를 고르는 것부터. 서비스를 알면 결제처부터 고른다.
    case cancel(CancelService?, CancelRoute? = nil)
    case followUp(String)
    /// `forPlan`이면 자금 계획에서 왔으므로 저장한 뒤에 그 목표를 검토한다.
    case goal(String?, forPlan: Bool = false)
    case task(TaskStart)
    case customSpace(String?)
    case savePlan(PlanTarget)
    /// 대화에서 읽은 값을 채운 입력 화면. `turn`은 저장한 내용을 이어받을 카드다.
    case spoken(SpokenDraft, turn: Conversation.Turn.ID? = nil)
    case backup, restore

    var id: Self { self }
}

/// 누르면 여는 곳. 목록과 상세는 쌓고, 입력 화면은 위로 올린다.
enum Destination: Hashable, Sendable {
    case screen(Screen), sheet(Sheet)
}

/// 점검 일정을 무엇에서 시작하는지. 제안은 `Idea.key`로 찾는다.
enum TaskStart: Hashable, Sendable {
    case new, edit(String), goal(String), idea(String)
}

/// 자금 계획을 어디에 보관할지.
enum PlanTarget: Hashable, Sendable {
    case any, goal(String), space(String)
}

/// 방금 한 일을 화면 아래에 잠깐 알리는 말.
struct Snack: Identifiable {
    let id = UUID()
    let text: String
    /// 부탁한 것을 저장하거나 마쳤다. 지웠거나, 못 했거나, 알려만 줄 때는 잘됐다는 체크를 붙이지 않는다.
    let isDone: Bool
    /// 되돌릴 수 있으면 그 일. 하지 못하면 까닭을 돌려준다.
    let undo: (@MainActor () async -> String?)?
}

@MainActor
@Observable
final class Router {
    /// 탭마다 마지막으로 메뉴를 골랐을 때의 방향과 차례. 뒤로 가거나 시트를 닫을 때는 그대로다.
    private(set) var visits: [AppTab: TabVisit] = [.today: TabVisit()]
    var tab = AppTab.today {
        didSet {
            guard tab != oldValue else { return }
            var visit = TabVisit(from: oldValue, to: tab, previous: visits[tab])
            visit.coveredByDetail = !self[path: tab].isEmpty
            visits[tab] = visit
            snack = nil
        }
    }
    var sheet: Sheet? {
        // 닫히는 동안 앞 화면으로 되돌아가 보이지 않게, 비우는 일은 다음에 열 때 한다.
        didSet { if sheet != nil, sheet != oldValue { steps = [] } }
    }
    /// 정기지출을 추가하는 시트 안에 쌓인 화면.
    var steps: [ExpenseStep] = [] {
        didSet { if steps != oldValue { snack = nil } }
    }
    /// 공간의 순서를 바꾸는 중이다. 그동안에는 누르면 열리는 카드가 없어 처음 안내를 감춘다.
    var isEditingSpaces = false
    /// 다른 화면에서 구독 목록을 보러 온 횟수. 이미 열려 있는 구독 화면의 갈래를 바꾸는 데 쓴다.
    private(set) var subscriptionVisit = 0
    private(set) var snack: Snack?
    private var paths: [AppTab: [Screen]] = [:]

    /// 탭마다 따로 쌓인 화면.
    subscript(path tab: AppTab) -> [Screen] {
        get { paths[tab] ?? [] }
        set {
            guard newValue != paths[tab] ?? [] else { return }
            paths[tab] = newValue
            // 탭과 상세를 한 번에 열어도 뒤로 갈 때 첫 화면이 새로 떠오르지 않는다.
            if !newValue.isEmpty { visits[tab]?.coveredByDetail = true }
            snack = nil
        }
    }

    /// 보고 있는 탭 위에 화면을 연다. 입력 화면이 떠 있으면 먼저 닫는다.
    func open(_ screen: Screen) {
        sheet = nil
        // 대화는 하나뿐이므로 지나온 화면에 있으면 새로 쌓지 않고 그리로 돌아간다.
        if screen == .assistant, let index = self[path: tab].lastIndex(where: { $0 == .assistant || $0 == .openPlan }) {
            self[path: tab] = Array(self[path: tab][...index])
        } else if screen == .assistant, tab == .assistant {
            self[path: tab] = []
        } else {
            self[path: tab].append(screen)
        }
    }

    func open(_ destination: Destination) {
        switch destination {
        case .screen(let screen): open(screen)
        case .sheet(let next): sheet = next
        }
    }

    /// 보고 있는 화면을 닫는다. 시트 안에서 이어 보던 화면이면 시트 안에서 한 단계만 돌아간다.
    func back() {
        if sheet == nil { _ = self[path: tab].popLast() } else { _ = steps.popLast() }
    }

    /// 탭의 첫 화면으로 간다.
    func select(_ next: AppTab) {
        sheet = nil
        isEditingSpaces = false
        self[path: next] = []
        tab = next
    }

    /// 다른 탭에서 와도 공간 탭의 구독 목록을 연다.
    func showSubscriptions(records: Bool) {
        select(.spaces)
        self[path: .spaces] = [.subscriptions(records: records)]
        subscriptionVisit += 1
    }

    /// 지운 기록의 화면을 모든 탭과 시트에서 닫는다.
    func close(_ screen: Screen) {
        if case .record(let id) = screen { steps.removeAll { $0 == .record(id) } }
        for tab in AppTab.allCases { self[path: tab].removeAll { $0 == screen } }
    }

    /// 내 기록과 예시를 오갈 때 이전 기록의 화면을 모두 닫는다.
    func reset() {
        for tab in AppTab.allCases { self[path: tab] = [] }
        select(.today)
        snack = nil
    }

    /// 화면을 옮긴 뒤에 부른다. 옮기면 앞의 말은 사라진다.
    func say(_ text: String, isDone: Bool = false, undo: (@MainActor () async -> String?)? = nil) {
        snack = Snack(text: text, isDone: isDone, undo: undo)
    }

    func dismiss(_ shown: Snack) {
        if snack?.id == shown.id { snack = nil }
    }

    // MARK: 여러 화면이 함께 쓰는 길

    /// 자금 계획에서 목표로 가는 길. 이번 달에 해당하는 목표가 하나면 바로 검토한다.
    func openPlanGoal(_ book: RecordBook) {
        switch book.goals.planGoals.count {
        case 0: sheet = .goal(nil, forPlan: true)
        case 1: open(.goal(book.goals.planGoals[0]))
        default: open(.goalPicker)
        }
    }

    /// 목표의 다음 점검을 연다. 없으면 새로 예약한다.
    func openGoalCheck(_ goal: String, _ book: RecordBook) {
        if let task = book.goals.tasks.first(where: { $0.goalID == goal }) { open(.tasks(task.id)) } else { sheet = .task(.goal(goal)) }
    }

    /// 사용법에서 고른 일을 하는 화면.
    func open(_ target: ManualRow.Target) {
        switch target {
        case .open(let destination): open(destination)
        case .tab(let tab): select(tab)
        case .records: showSubscriptions(records: true)
        }
    }

    /// 답에서 고른 화면. 여는 것만으로는 기록이 바뀌지 않는다.
    func open(_ action: Conversation.Action, _ book: RecordBook) {
        switch action {
        case .guide(let id, let channel):
            let service = CancelService.all.first { $0.id == id }
            sheet = .cancel(service, service?.routes.first { $0.id == channel })
        case .record(let id): open(.record(id))
        case .records: showSubscriptions(records: true)
        case .services: sheet = .cancel(nil)
        case .month: open(.month)
        case .addExpense: sheet = .expense(nil)
        case .subscriptions: showSubscriptions(records: false)
        case .fixed: open(.fixed)
        case .bank: open(.bank)
        case .assets: open(.space("asset"))
        case .goals: select(.goals)
        case .goal(let id): open(.goal(id))
        case .idea(let key):
            if let idea = book.board.ideas.first(where: { $0.id == key }) {
                open(idea.target)
            } else {
                say("이미 처리했거나 숨긴 제안이에요")
            }
        case .task(let id): open(.tasks(id))
        case .addTask(let goal): sheet = .task(goal.map { .goal($0) } ?? .new)
        }
    }
}
