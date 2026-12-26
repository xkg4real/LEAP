import SwiftUI
import UIKit

struct RootView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(Conversation.self) private var conversation
    @Environment(\.scenePhase) private var scenePhase
    @State private var cover = PrivacyCover()

    var body: some View {
        content
            .modifier(ReminderHost())
            .tint(Palette.blue)
            .onAppear { Theme.shared.applyToWindows() }
            .task { await start() }
            .onChange(of: scenePhase) { _, phase in
                // 알림을 허용할지 묻는 창이 떠도 활성 상태를 벗어난다. 그때는 적던 화면을 가리지 않는다.
                cover.isShown = phase == .background || phase == .inactive && !reminders.isAsking
                if phase == .active { reload() }
            }
            // 대화 화면이 닫혀 있어도 지난 기록으로 나눈 말을 남기지 않는다.
            .onChange(of: model.run) { conversation.refresh(model) }
            // 자정이 지나거나 시간대가 바뀌면 오늘 할 일도 바뀐다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in reload() }
            // 휴대폰이 잠긴 채로 앱이 켜졌다면 잠금이 풀린 뒤에 읽는다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in reload() }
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
}

private struct MainTabs: View {
    @Environment(Router.self) private var router
    @Environment(\.accessibilityVoiceOverEnabled) private var isReading

    var body: some View {
        @Bindable var router = router
        TabView(selection: $router.tab) {
            Tab("오늘", image: Icon.home.name, value: AppTab.today) { stack(.today) { TodayView() } }
            Tab("공간", image: Icon.subs.name, value: AppTab.spaces) { stack(.spaces) { SpacesView() } }
            Tab("LEAP AI", image: Icon.chat.name, value: AppTab.assistant) { stack(.assistant) { AssistantView() } }
            Tab("목표", image: Icon.goal.name, value: AppTab.goals) { stack(.goals) { GoalsView() } }
            Tab("내 정보", image: Icon.more.name, value: AppTab.more) { stack(.more) { MoreView() } }
        }
        .sheet(item: $router.sheet) { sheet in
            NavigationStack { SheetContent(sheet: sheet) }
        }
        .sensoryFeedback(.success, trigger: router.snack?.id) { _, shown in shown != nil }
        .task(id: router.snack?.id) { await showSnack() }
    }

    /// 방금 한 일을 소리로도 알리고 잠시 뒤에 지운다. 되돌릴 수 있거나 화면을 읽는 중이면 더 오래 둔다.
    private func showSnack() async {
        guard let snack = router.snack else { return }
        AccessibilityNotification.Announcement(snack.text).post()
        let seconds = isReading ? 20 : snack.undo == nil ? 4 : 10
        guard (try? await Task.sleep(for: .seconds(seconds))) != nil else { return }
        router.dismiss(snack)
    }

    private func stack(_ tab: AppTab, @ViewBuilder root: () -> some View) -> some View {
        @Bindable var router = router
        return NavigationStack(path: $router[path: tab]) {
            root().navigationDestination(for: Screen.self) { ScreenContent(screen: $0) }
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
        case .goal(let id): GoalReview(id: id)
        case .goalPicker: GoalPicker()
        case .tasks(let id): TasksView(first: id)
        case .assistant: AssistantView()
        case .openPlan: AssistantView(asksPlan: true)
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
        case .expense(let id): ExpenseSheet(id: id)
        case .plan(let id, let kind): PlanSheet(id: id, kind: kind)
        case .asset(let id): AssetSheet(id: id)
        case .cancel(let service, let route): CancelSheet(service: service, route: route)
        case .followUp(let id): FollowUpSheet(id: id)
        case .goal(let id, let forPlan): GoalSheet(id: id, forPlan: forPlan)
        case .task(let start): TaskSheet(start: start)
        case .customSpace(let id): SpaceSheet(id: id)
        case .savePlan(let target): SavePlanSheet(target: target)
        case .spoken(let draft): SpokenSheet(draft: draft)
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
        case .expense(let draft): ExpenseForm(draft)
        case .plan(let draft): PlanForm(draft)
        case .asset(let draft): AssetForm(draft)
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
