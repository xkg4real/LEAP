import SwiftUI
import UIKit

/// 잠깐 두는 실험. LEAP AI 화면에서 부분을 빼 보며 `더 보기`가 짚이지 않게 하는 것을 찾는다. 답을 찾으면 지운다.
enum Cut {
    static let numbers = Set((UserDefaults.standard.string(forKey: "cut") ?? "").split(separator: ",").compactMap { Int($0) })
    static func has(_ number: Int) -> Bool { numbers.contains(number) }

    /// 시험이 파일에 적은 자리를 짚어, 무엇이 나오는지 파일에 적는다. 시뮬레이터의 앱은 맥의 임시 폴더를 함께 쓴다.
    @MainActor
    static func watch() async {
        while !Task.isCancelled {
            if let text = try? String(contentsOfFile: "/tmp/leap-point.txt", encoding: .utf8) {
                let parts = text.split(separator: " ").compactMap { Double($0) }
                if parts.count == 2 { try? report(CGPoint(x: parts[0], y: parts[1])).write(toFile: "/tmp/leap-hit.txt", atomically: true, encoding: .utf8) }
            }
            try? await Task.sleep(for: .milliseconds(300))
        }
    }

    @MainActor
    private static func report(_ point: CGPoint) -> String {
        var lines: [String] = []
        for scene in UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }) {
            for window in scene.windows {
                lines.append("창 \(type(of: window)) 숨김 \(window.isHidden)")
                lines.append("  누름 \(chain(window.hitTest(point, with: nil)))")
                #if canImport(ObjectiveC)
                for name in ["accessibilityHitTest:event:", "_accessibilityHitTest:withEvent:", "accessibilityHitTest:withEvent:"] {
                    let call = NSSelectorFromString(name)
                    guard window.responds(to: call), let found = window.method(for: call) else { continue }
                    typealias Hit = @convention(c) (AnyObject, Selector, CGPoint, UIEvent?) -> AnyObject?
                    let item = unsafeBitCast(found, to: Hit.self)(window, call, point, nil)
                    lines.append("  읽기 \(name) \(chain(item))")
                }
                #endif
            }
        }
        return lines.joined(separator: "\n")
    }

    @MainActor
    private static func chain(_ item: AnyObject?) -> String {
        var names: [String] = [], next = item
        while let now = next, names.count < 9 {
            let label = (now as? NSObject)?.accessibilityLabel ?? "", frame = (now as? NSObject)?.accessibilityFrame ?? .zero
            names.append("\(String(describing: type(of: now)).prefix(48))[\(label.prefix(14))|\(Int(frame.minX)),\(Int(frame.minY)),\(Int(frame.width)),\(Int(frame.height))]")
            if let view = now as? UIView {
                next = view.superview
            } else {
                next = (now as? UIAccessibilityElement)?.accessibilityContainer as AnyObject?
            }
        }
        return names.isEmpty ? "없음" : names.joined(separator: " < ")
    }
}

extension View {
    @ViewBuilder
    func unless(_ number: Int, @ViewBuilder _ change: (Self) -> some View) -> some View {
        if Cut.has(number) { self } else { change(self) }
    }
}
