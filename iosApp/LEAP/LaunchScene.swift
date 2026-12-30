import SwiftUI
import UIKit

enum LaunchPhase: Sendable {
    case waiting, revealed, skipped
}

extension EnvironmentValues {
    @Entry var launchPhase: LaunchPhase = .revealed
}

/// 캐시에는 앱을 켠 날짜만 남는다. 백업과 기기 이전에 들어가지 않으며, 지워지면 긴 장면을 다시 본다.
enum LaunchDay {
    private static let file = URL.cachesDirectory.appending(path: "launch-day")

    static func begin(today: Int64, at url: URL = file) -> Opening {
        guard url.isFileURL else { return .full }
        let day = Data(String(today).utf8)
        if (try? Data(contentsOf: url)) == day { return .short }
        try? day.write(to: url, options: .atomic)
        return .full
    }

    @MainActor static func clear(at url: URL = file) {
        #if DEBUG
        if url == file && DebugStart.usesTemporaryFile { return }
        #endif
        try? FileManager.default.removeItem(at: url)
    }
}

/// 앱을 새로 켠 한 번만 그린다. 배경에서 돌아오거나 창이 새로 만들어져도 반복하지 않는다.
@MainActor @Observable
final class LaunchSession {
    static let shared = LaunchSession(opening: first())
    private(set) var opening: Opening?
    var phase: LaunchPhase

    init(opening: Opening?) {
        self.opening = opening
        phase = opening == nil ? .revealed : .waiting
    }

    private static func first() -> Opening? {
        #if DEBUG
        // 임시 기록으로 특정 화면을 바로 여는 경우에도 실제로 열어 본 날짜를 바꾸지 않는다.
        if DebugStart.usesTemporaryFile {
            return UserDefaults.standard.string(forKey: "launch").flatMap(Opening.init(rawValue:))
        }
        // 단위 시험이 앱을 띄워도 실제로 열어 본 날짜를 덮어쓰지 않는다.
        if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil { return nil }
        #endif
        // 알림이나 접근성 때문에 장면을 보이지 않는 날도 센다.
        return LaunchDay.begin(today: LocalDay.today)
    }

    func visible(reduceMotion: Bool, voiceOver: Bool) -> Opening? {
        reduceMotion || voiceOver ? nil : opening
    }

    func advance(to milliseconds: Double) {
        guard let opening else { return }
        if milliseconds >= opening.duration { finish() }
        else if milliseconds >= opening.reveal && phase == .waiting { phase = .revealed }
    }

    func finish(skipped: Bool = false) {
        guard opening != nil else { return }
        opening = nil
        phase = skipped ? .skipped : .revealed
    }
}

struct LaunchScene: ViewModifier {
    let isReady: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var reading
    @Environment(\.scenePhase) private var scene
    private let launch = LaunchSession.shared

    /// 알림이 첫 화면보다 일찍 도착해도 곧바로 해당 기록으로 간다.
    static func skipForReminder() { LaunchSession.shared.finish() }

    func body(content: Content) -> some View {
        let shown = launch.visible(reduceMotion: reduceMotion, voiceOver: reading)
        let reset = launch.phase == .skipped && isReady
        content
            .environment(\.launchPhase, shown == nil && launch.phase == .waiting ? .revealed : launch.phase)
            .accessibilityHidden(shown != nil)
            .overlay {
                if let opening = shown {
                    LaunchCanvas(opening: opening, ready: isReady)
                        .ignoresSafeArea()
                        .accessibilityHidden(true)
                }
            }
            .onChange(of: reduceMotion || reading || scene == .background, initial: true) { _, stop in
                if stop { launch.finish() }
            }
            .task(id: reset) {
                // 처음 놓인 카드만 바로 제자리에 놓고, 다음 화면으로 건너뛰기를 물려주지 않는다.
                guard reset, (try? await Task.sleep(for: .milliseconds(60))) != nil else { return }
                launch.phase = .revealed
            }
    }
}

/// 시계와 그리기는 이 뷰 안에 둔다. 매 장면마다 뒤에 있는 화면을 다시 계산하지 않는다.
private struct LaunchCanvas: UIViewRepresentable {
    let opening: Opening
    let ready: Bool

    func makeUIView(context: Context) -> Surface { Surface(opening: opening) }

    func updateUIView(_ view: Surface, context: Context) { view.ready = ready }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: Surface, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }

    static func dismantleUIView(_ view: Surface, coordinator: ()) { view.stop() }

    final class Surface: UIView, UIGestureRecognizerDelegate {
        private let opening: Opening
        private var clock = LaunchClock()
        private var milliseconds = 0.0
        private var link: CADisplayLink?
        private var bands: [LaunchBand] = []
        private let touch = UITapGestureRecognizer()
        var ready = false

        init(opening: Opening) {
            self.opening = opening
            super.init(frame: .zero)
            backgroundColor = .clear
            isOpaque = false
            contentMode = .redraw
            touch.delegate = self
            touch.cancelsTouchesInView = false
        }

        required init?(coder: NSCoder) { return nil }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            stop()
            guard let window else { return }
            window.addGestureRecognizer(touch)
            let link = CADisplayLink(target: self, selector: #selector(advance))
            link.add(to: .main, forMode: .common)
            self.link = link
        }

        func stop() {
            link?.invalidate()
            link = nil
            touch.view?.removeGestureRecognizer(touch)
        }

        @objc private func advance(_ link: CADisplayLink) {
            milliseconds = clock.elapsed(at: link.timestamp * 1_000, ready: ready)
            LaunchSession.shared.advance(to: milliseconds)
            if milliseconds >= opening.duration { stop() }
            else if milliseconds > 0 { setNeedsDisplay() }
        }

        override func draw(_ rect: CGRect) {
            guard let context = UIGraphicsGetCurrentContext() else { return }
            context.translateBy(x: bounds.midX, y: bounds.midY)
            bands = LaunchFrame(opening, milliseconds: milliseconds, size: bounds.size).bands
            for band in bands {
                context.setFillColor(UIColor(band.color).cgColor)
                context.addPath(band.path.cgPath)
                context.fillPath()
            }
        }

        /// 가려진 곳만 여기서 받는다. 이미 열린 곳은 뒤의 단추가 처음부터 누름을 받는다.
        override func point(inside point: CGPoint, with event: UIEvent?) -> Bool {
            guard bounds.contains(point) else { return false }
            let at = CGPoint(x: point.x - bounds.midX, y: point.y - bounds.midY)
            return milliseconds < opening.parting || bands.contains { $0.hides(at) }
        }

        /// 보이는 곳의 누름까지 알기 위해 창에서 손이 닿은 순간만 보고, 제스처는 가로채지 않는다.
        func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
            if bounds.contains(touch.location(in: self)) { LaunchSession.shared.finish(skipped: true) }
            return false
        }
    }
}
