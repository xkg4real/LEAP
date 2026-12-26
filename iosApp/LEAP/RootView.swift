import SwiftUI
import UIKit

struct RootView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Conversation.self) private var conversation
    @Environment(\.scenePhase) private var scenePhase
    @State private var cover = PrivacyCover()

    var body: some View {
        content
            .task { await start() }
            .onChange(of: scenePhase) { _, phase in
                cover.isShown = phase != .active
                if phase == .active { reload() }
            }
            // 자정이 지나거나 시간대가 바뀌면 오늘 할 일도 바뀐다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in reload() }
            // 휴대폰이 잠긴 채로 앱이 켜졌다면 잠금이 풀린 뒤에 읽는다.
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.protectedDataDidBecomeAvailableNotification)) { _ in reload() }
    }

    @ViewBuilder
    private var content: some View {
        switch model.phase {
        case .loading:
            ProgressView("기록을 여는 중")
        case .locked:
            ContentUnavailableView(
                "휴대폰 잠금을 풀어 주세요", systemImage: "lock",
                description: Text("기록은 잠금을 푼 동안에만 열 수 있어요.")
            )
        case .unreadable:
            ContentUnavailableView {
                Label("기록을 읽지 못했어요", systemImage: "exclamationmark.triangle")
            } description: {
                Text("파일은 지우거나 바꾸지 않았어요. 앱을 업데이트한 뒤에 다시 읽어 보세요.")
            } actions: {
                Button("다시 읽기", action: reload)
                    .buttonStyle(.borderedProminent)
            }
        case .ready:
            MainTabs()
        }
    }

    private func start() async {
        await model.reload()
        #if DEBUG
        await DebugStart.prepare(model, router, conversation)
        #endif
    }

    private func reload() {
        Task { await model.reload() }
    }
}

private struct MainTabs: View {
    @Environment(Router.self) private var router

    var body: some View {
        @Bindable var router = router
        TabView(selection: $router.tab) {
            Tab("오늘", systemImage: "calendar", value: AppTab.today) { TodayView() }
            Tab("기록", systemImage: "list.bullet.rectangle", value: AppTab.records) { RecordsView() }
            Tab("LEAP AI", systemImage: "bubble.left.and.text.bubble.right", value: AppTab.assistant) { AssistantView() }
        }
        .sheet(item: $router.sheet) { sheet in
            NavigationStack {
                switch sheet {
                case .expense(let id): ExpenseSheet(id: id)
                case .plan(let id): PlanSheet(id: id)
                case .asset(let id): AssetSheet(id: id)
                case .cancel(let service): CancelSheet(service: service)
                case .followUp(let id): FollowUpSheet(id: id)
                }
            }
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
        window.rootViewController = UIHostingController(rootView: Color(uiColor: .systemBackground)
            .overlay { Image(systemName: "lock.fill").font(.largeTitle).foregroundStyle(.secondary) }
            .ignoresSafeArea()
            .accessibilityHidden(true))
        window.isHidden = false
        return window
    }
}
