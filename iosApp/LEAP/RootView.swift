import SwiftUI
import UIKit

struct RootView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(Conversation.self) private var conversation
    @Environment(FirstGuide.self) private var guide
    @Environment(\.scenePhase) private var scenePhase
    @State private var cover = PrivacyCover()

    var body: some View {
        content
            .modifier(ReminderHost())
            .modifier(LaunchScene(isReady: model.phase != .loading))
            .tint(Palette.blue)
            .onAppear { Theme.shared.applyToWindows() }
            .task { await start() }
            .onChange(of: scenePhase) { _, phase in
                // 알림을 허용할지 묻는 창이 떠도 활성 상태를 벗어난다. 그때는 적던 화면을 가리지 않는다.
                cover.isShown = phase == .background || phase == .inactive && !reminders.isAsking
                if phase == .active {
                    reload()
                    conversation.comeBack()
                }
            }
            // 대화 화면이 닫혀 있어도 지난 기록으로 나눈 말을 남기지 않는다.
            .onChange(of: model.run) { conversation.refresh(model) }
            // 기록을 처음 읽었을 때 처음 안내를 시작할지 정한다.
            .onChange(of: guide.isUndecided && model.phase == .ready && !model.isExample, initial: true) { _, isReady in
                if isReady { guide.decide(hasRecords: !model.counts.isEmpty) }
            }
            // 자정이 지나거나 시간대가 바뀌면 오늘 할 일도 바뀐다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in reloadIfVisible() }
            // 휴대폰이 잠긴 채로 앱이 켜졌다면 잠금이 풀린 뒤에 읽는다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in reloadIfVisible() }
    }

    @ViewBuilder
    private var content: some View {
        switch model.phase {
        case .loading:
            ProgressView()
                .accessibilityLabel("기록을 여는 중")
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background { Backdrop() }
        case .locked:
            Page { EmptyPanel(title: "휴대폰 잠금을 풀어 주세요", note: "기록은 잠금을 푼 동안에만 열 수 있어요.") {} }
        case .unreadable:
            UnreadableView()
        case .ready:
            MainTabs()
        }
    }

    private func start() async {
        await model.reload()
        #if DEBUG
        await DebugStart.prepare(model, router)
        #endif
    }

    private func reload() {
        Task { await model.reload() }
    }

    /// 앱이 배경에 있으면 읽지 않는다. 읽으면 오늘 할 일을 본 것으로 쳐서 오늘 아침에 울릴 알림이 지워진다. 앱을 열 때 다시 읽는다.
    private func reloadIfVisible() {
        if scenePhase != .background { reload() }
    }
}

private struct MainTabs: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Conversation.self) private var conversation
    @Environment(FirstGuide.self) private var guide
    @Environment(\.accessibilityVoiceOverEnabled) private var isReading
    @AppStorage(SpaceOrder.key) private var spaces = ""
    @State private var isTyping = false
    /// 닫기 동작이 끝나기 전까지는 가려진 금액을 본 것으로 세지 않는다.
    @State private var coversValues = false
    /// 안내 카드까지 넣은 첫 화면의 높이.
    @State private var room: CGFloat = 0
    /// 마지막으로 알린 카드의 탭. 하위 화면에서 돌아올 때마다 같은 제목을 되풀이하지 않는다.
    @State private var announced: AppTab?

    var body: some View {
        @Bindable var router = router
        TabView(selection: $router.tab) {
            Tab("오늘", image: Icon.home.name, value: AppTab.today) { stack(.today) { TodayView() } }
            Tab("공간", image: Icon.subs.name, value: AppTab.spaces) { stack(.spaces) { SpacesView() } }
            Tab("LEAP AI", image: Icon.chat.name, value: AppTab.assistant) { stack(.assistant) { AssistantView().modifier(PageMotion(slidesOnly: true)) } }
            Tab("목표", image: Icon.goal.name, value: AppTab.goals) { stack(.goals) { GoalsView() } }
            Tab("내 정보", image: Icon.more.name, value: AppTab.more) { stack(.more) { MoreView() } }
        }
        .modifier(ValueMotionHost(covered: router.sheet != nil || coversValues))
        .onChange(of: router.sheet != nil, initial: true) { _, isOpen in
            if isOpen { coversValues = true }
        }
        .sheet(item: $router.sheet, onDismiss: { coversValues = false }) { sheet in
            switch sheet {
            case .expense(nil, _), .paste, .spoken: NavigationStack(path: $router.steps) { SheetContent(sheet: sheet) }
            default: NavigationStack { SheetContent(sheet: sheet) }
            }
        }
        .sensoryFeedback(.success, trigger: router.snack?.id) { _, _ in router.snack?.isDone == true }
        .task(id: router.snack?.id) { await showSnack() }
        .task(id: step?.tab) { await arrive() }
        // 대화를 시작한 LEAP AI에는 카드를 띄우지 않는다. 본 것으로 세지 않으면 `다음`이 카드 없는 탭으로 되돌아가 끝낼 수 없다.
        .onChange(of: guide.isWaiting(for: .assistant) && !model.isExample && !conversation.turns.isEmpty, initial: true) { _, isTalking in
            if isTalking { guide.visit(.assistant) }
        }
        // 안내 카드가 글자판과 같은 빠르기로 드나들어야 그 위의 입력란이 내려갔다 올라오지 않는다.
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in
            withAnimation(Self.keyboard) { isTyping = true }
        }
        .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
            withAnimation(Self.keyboard) { isTyping = false }
        }
    }

    /// 시스템 글자판이 오르내리는 빠르기.
    private static let keyboard = Animation.interpolatingSpring(mass: 3, stiffness: 1000, damping: 500)

    /// 지금 보여 줄 안내. 탭의 첫 화면에서만 보여 주고, 예시를 보거나 글을 적거나 공간의 순서를 바꾸거나 대화를 시작한 뒤에는 감춘다.
    private var step: GuideCardStep? {
        guard !model.isExample, !isTyping, router[path: router.tab].isEmpty,
              router.tab != .assistant || !conversation.hasStarted,
              router.tab != .spaces || !router.isEditingSpaces else { return nil }
        // 숨긴 공간은 화면에 없으므로 누르라고 하지 않는다.
        let hidden = router.tab == .spaces ? SpaceOrder(spaces).items.filter { !$0.isShown }.map(\.title) : []
        return guide.step(on: router.tab, without: hidden, isRecorded: model.book.fillsToday)
    }

    /// 카드가 바뀐 것을 한 곳에서만 알린다. 안내가 데려왔으면 카드의 제목으로 초점을 옮기고, 탭을 직접 눌렀으면 말로만 알린다.
    private func arrive() async {
        guard let step else { return }
        // 모두 지우거나 다시 보기로 처음부터 시작했으면 전에 알린 탭도 새로 알린다.
        if guide.isWaiting(for: step.tab) { announced = nil }
        guide.visit(step.tab)
        // 새 화면과 카드가 놓이고 탭의 이름을 읽은 뒤에 알린다.
        guard (try? await Task.sleep(for: .milliseconds(500))) != nil else { return }
        if !guide.land(on: step.tab), announced != step.tab {
            AccessibilityNotification.Announcement("처음 안내, \(step.title)").post()
        }
        announced = step.tab
    }

    private func skip() {
        guide.finish()
        router.say("‘내 정보 → 사용법’에서 다시 볼 수 있어요")
    }

    /// 방금 한 일을 소리로도 알리고 잠시 뒤에 지운다. 되돌릴 수 있거나 화면을 읽는 중이면 더 오래 둔다.
    private func showSnack() async {
        guard let snack = router.snack else { return }
        // 시트가 닫히면 VoiceOver가 뒤의 화면으로 초점을 옮기며 앞의 말을 끊는다. 옮긴 뒤에 끊기지 않게 알린다.
        if isReading { guard (try? await Task.sleep(for: .milliseconds(500))) != nil else { return } }
        var words = AttributedString(snack.text)
        words.accessibilitySpeechAnnouncementPriority = .high
        AccessibilityNotification.Announcement(words).post()
        let seconds = isReading ? 20 : snack.undo == nil ? 4 : 10
        guard (try? await Task.sleep(for: .seconds(seconds))) != nil else { return }
        router.dismiss(snack)
    }

    private func stack(_ tab: AppTab, @ViewBuilder root: () -> some View) -> some View {
        @Bindable var router = router
        let step = tab == router.tab ? step : nil
        return NavigationStack(path: $router[path: tab]) {
            root()
                .environment(\.guideStep, step)
                .environment(\.tabVisit, router.visits[tab] ?? TabVisit())
                .environment(\.isFrontPage, tab == router.tab && router[path: tab].isEmpty)
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if let step {
                        GuideCard(step: step, room: room, skip: skip) { router.select(guide.advance(from: tab)) }
                    }
                }
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { room = $0 }
                .navigationDestination(for: Screen.self) { screen in
                    ScreenContent(screen: screen)
                        .environment(\.isFrontPage, tab == router.tab && router[path: tab].last == screen)
                }
        }
    }
}

private struct ScreenContent: View {
    let screen: Screen

    var body: some View {
        switch screen {
        case .notices: NoticesView()
        case .space(let key): SpaceDetail(key: key)
        case .customSpace(let id): CustomSpaceDetail(id: id)
        case .month: MonthView()
        case .subscriptions(let records): SubscriptionsView(showsRecords: records)
        case .fixed: FixedView()
        case .bank: BankView()
        case .record(let id): ReviewView(id: id)
        case .guide(let service, let route): GuideView(service: service, route: route)
        case .goals(let id): GoalsView(first: id)
        case .goal(let id): GoalReview(id: id)
        case .goalPicker: GoalPicker()
        case .tasks(let id): TasksView(first: id)
        case .assistant: AssistantView()
        case .openPlan: AssistantView(asksPlan: true)
        case .manual: ManualView()
        case .reminders: ReminderSettings()
        case .log: ActivityLog()
        case .scenarios: ScenariosView()
        case .data: DataView()
        case .privacy: PrivacyView()
        case .policy: PolicyView()
        case .perks: PerksView()
        case .perksInfo: PerksInfo()
        case .benefit: BenefitDetail()
        case .licenses: LicenseList()
        case .license(let name): LicenseText(name: name)
        case .subscription(let id): SubscriptionDetail(id: id)
        case .bill(let id): BillDetail(id: id)
        }
    }
}

private struct SheetContent: View {
    let sheet: Sheet

    var body: some View {
        switch sheet {
        case .expense(let id, let day): ExpenseSheet(id: id, day: day)
        case .paste: PasteSheet()
        case .plan(let id, let kind): PlanSheet(id: id, kind: kind)
        case .asset(let id): AssetSheet(id: id)
        case .cancel(let service, let route): CancelSheet(service: service, route: route)
        case .followUp(let id): FollowUpSheet(id: id)
        case .goal(let id, let forPlan): GoalSheet(id: id, forPlan: forPlan)
        case .task(let start): TaskSheet(start: start)
        case .customSpace(let id): SpaceSheet(id: id)
        case .savePlan(let target): SavePlanSheet(target: target)
        case .spoken(let draft, let turn): SpokenSheet(draft: draft).environment(\.chatTurn, turn)
        case .backup: BackupSheet()
        case .restore: RestoreSheet()
        }
    }
}

/// 대화에서 읽은 값을 채운 입력 화면. 저장은 여기에서 직접 한다.
private struct SpokenSheet: View {
    let draft: SpokenDraft

    var body: some View {
        switch draft {
        case .expense(let draft): ExpenseForm(draft, isHanded: true).expenseSteps()
        case .plan(let draft): PlanForm(draft, isHanded: true)
        case .asset(let draft): AssetForm(draft, isHanded: true)
        case .followUp(let draft): FollowUpForm(draft)
        }
    }
}

/// 앱 전환 화면에 금액이 남지 않게 가린다. 입력 화면까지 덮으려고 창을 따로 띄운다.
@MainActor
private final class PrivacyCover {
    private var window: UIWindow?

    var isShown = false {
        didSet {
            guard isShown != oldValue else { return }
            window?.isHidden = true
            window = isShown ? makeWindow() : nil
        }
    }

    private func makeWindow() -> UIWindow? {
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return nil }
        let window = UIWindow(windowScene: scene)
        window.windowLevel = .alert + 1
        window.isUserInteractionEnabled = false
        window.overrideUserInterfaceStyle = Theme.shared.style
        window.rootViewController = UIHostingController(rootView: Backdrop()
            .overlay { BrandTitle() }
            .accessibilityHidden(true))
        window.isHidden = false
        return window
    }
}
