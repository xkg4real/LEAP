import SwiftUI
import UIKit

/// 기록 화면은 그대로 두고 그 장면에만 별도의 불투명한 창을 올린다.
/// 화면 공유·녹화와 달리 한 장만 찍는 스크린샷은 공유 상태를 바꾸지 않는다.
struct PrivacyCover: UIViewRepresentable {
    let phase: ScenePhase
    let askingPermission: Bool

    enum Mode { case visible, hidden, sharing }

    func mode(sharing: Bool, locked: Bool) -> Mode {
        if sharing { return .sharing }
        // 알림 권한을 묻는 동안에만 잠깐 비활성 상태여도 편집 화면을 그대로 보여 준다.
        if locked || phase == .background || phase == .inactive && !askingPermission { return .hidden }
        return .visible
    }

    func makeUIView(context: Context) -> Monitor {
        let monitor = Monitor()
        monitor.isUserInteractionEnabled = false
        let center = NotificationCenter.default
        center.addObserver(monitor, selector: #selector(Monitor.lock), name: UIApplication.protectedDataWillBecomeUnavailableNotification, object: nil)
        center.addObserver(monitor, selector: #selector(Monitor.unlock), name: UIApplication.protectedDataDidBecomeAvailableNotification, object: nil)
        center.addObserver(monitor, selector: #selector(Monitor.closeKeyboard), name: UIResponder.keyboardWillShowNotification, object: nil)
        return monitor
    }

    func updateUIView(_ monitor: Monitor, context: Context) {
        monitor.update(self)
    }

    static func dismantleUIView(_ monitor: Monitor, coordinator: ()) {
        NotificationCenter.default.removeObserver(monitor)
        monitor.detach()
    }

    final class Monitor: UIView {
        private weak var source: UIWindow?
        private var registration: (any UITraitChangeRegistration)?
        private var shield: UIWindow?
        private var settings = PrivacyCover(phase: .inactive, askingPermission: false)
        private var locked = !UIApplication.shared.isProtectedDataAvailable
        private var shown = Mode.visible

        override func didMoveToWindow() {
            super.didMoveToWindow()
            // 전체 화면 시트가 뒤의 뷰를 잠시 떼어 내도 같은 창을 계속 지킨다.
            guard let window, source !== window else { return }
            detach()
            source = window
            registration = window.registerForTraitChanges([UITraitSceneCaptureState.self]) { [weak self] (_: UIWindow, _: UITraitCollection) in
                self?.refresh()
            }
            #if DEBUG && targetEnvironment(simulator)
            if simulatesSharing, let scene = window.windowScene {
                NotificationCenter.default.addObserver(self, selector: #selector(beginSimulation), name: UIScene.didEnterBackgroundNotification, object: scene)
            }
            #endif
            // 이미 공유 중에 연 창에는 상태가 바뀌었다는 알림이 오지 않는다.
            refresh()
        }

        func update(_ settings: PrivacyCover) {
            self.settings = settings
            refresh()
        }

        @objc func lock() {
            locked = true
            refresh()
        }

        @objc func unlock() {
            locked = false
            refresh()
        }

        /// 공유 중 입력란이 새로 열려도 자판 위에 적던 말이 나타나지 않게 한다.
        @objc func closeKeyboard() {
            if shown == .sharing { source?.endEditing(true) }
        }

        func detach() {
            #if DEBUG && targetEnvironment(simulator)
            NotificationCenter.default.removeObserver(self, name: UIScene.didEnterBackgroundNotification, object: nil)
            #endif
            if let registration { source?.unregisterForTraitChanges(registration) }
            registration = nil
            reveal()
            source = nil
        }

        private func reveal() {
            guard shield != nil else { return }
            shield?.isHidden = true
            shield = nil
            source?.accessibilityElementsHidden = false
            shown = .visible
        }

        private func refresh() {
            guard let source, let scene = source.windowScene else { return }
            var sharing = source.traitCollection.sceneCaptureState == .active
            #if DEBUG && targetEnvironment(simulator)
            sharing = sharing || simulated
            #endif
            let next = settings.mode(sharing: sharing, locked: locked)
            guard next != shown else { return }
            guard next != .visible else { return reveal() }
            shown = next
            let cover = shield ?? UIWindow(windowScene: scene)
            if shield == nil {
                shield = cover
                cover.windowLevel = .alert + 1
                cover.backgroundColor = .systemBackground
                cover.overrideUserInterfaceStyle = Theme.shared.style
                cover.accessibilityViewIsModal = true
                source.accessibilityElementsHidden = true
                #if DEBUG && targetEnvironment(simulator)
                if simulatesSharing { cover.addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(endSimulation))) }
                #endif
            }
            cover.rootViewController = UIHostingController(rootView: CoverPage(sharing: sharing))
            // 덮는 창이 터치를 받되 원래 창의 시트와 확인 창은 닫지 않는다.
            cover.isHidden = false
            closeKeyboard()
        }

        #if DEBUG && targetEnvironment(simulator)
        // UI 시험의 임시 기록에서만 홈으로 나갈 때 공유를 시작하고 덮개를 누르면 끝낸다.
        // 실제로 iOS가 알린 공유 상태는 시험에서도 해제할 수 없다.
        private let simulatesSharing = DebugStart.usesTemporaryFile && ProcessInfo.processInfo.arguments.contains("-simulate-sharing")
        private var simulated = false
        @objc private func beginSimulation() {
            simulated = true
            refresh()
        }

        @objc private func endSimulation() {
            simulated = false
            refresh()
        }
        #endif
    }
}

private struct CoverPage: View {
    let sharing: Bool

    var body: some View {
        ZStack {
            Backdrop()
            VStack(spacing: 18) {
                BrandTitle()
                if sharing {
                    Text("화면 공유나 녹화를 마치면 기록이 다시 보여요.")
                        .textStyle(.item)
                        .multilineTextAlignment(.center)
                        .accessibilityIdentifier("sharing-notice")
                }
            }
            .padding(24)
        }
        .accessibilityHidden(!sharing)
    }
}
