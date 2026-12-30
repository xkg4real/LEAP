import SwiftUI

/// 같은 거리만큼 작아져도 작은 그림에서 더 잘 보이도록 종류마다 배율을 다르게 둔다.
enum PressKind: Double {
    case card = 0.98, button = 0.97, row = 0.96, text = 0.94, icon = 0.90

    func scale(pressed: Bool, still: Bool) -> Double { pressed && !still ? rawValue : 1 }
}

struct PressStyle: ButtonStyle {
    var kind: PressKind = .row
    var plate = true

    func makeBody(configuration: Configuration) -> some View {
        configuration.label.modifier(PressEffect(pressed: configuration.isPressed, kind: kind, plate: plate))
    }
}

extension ButtonStyle where Self == PressStyle {
    static var press: PressStyle { PressStyle() }
    static func press(_ kind: PressKind) -> PressStyle { PressStyle(kind: kind, plate: false) }
}

/// 짧은 누름도 rapid 스프링이 70%를 넘는 80ms까지 보인다. 단추의 동작은 기다리지 않는다.
struct PressEffect: ViewModifier {
    let pressed: Bool
    let kind: PressKind
    var plate = false

    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.isFocused) private var focused
    @Environment(\.isEnabled) private var enabled
    @State private var hovered = false
    @State private var pulse: Int?
    @State private var held = false

    func body(content: Content) -> some View {
        let down = enabled && (pressed || pulse != nil)
        let tint = focused ? 0.12 : down ? 0.07 : hovered ? 0.05 : 0
        let motion: Animation? = still ? nil : down ? Feel.rapid : Feel.quick
        content
            .background {
                if plate {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(Palette.ink.opacity(tint))
                        .padding(.horizontal, -8)
                        .allowsHitTesting(false)
                        .animation(motion, value: down)
                }
            }
            // 크기가 바뀌어도 손가락 아래의 누르는 넓이는 그대로 둔다.
            .animation(motion) { view in
                view.opacity(down && !plate ? 0.75 : 1)
                    .scaleEffect(kind.scale(pressed: down, still: still))
            }
            .contentShape(.rect)
            .onHover { hovered = $0 }
            .onChange(of: pressed) { _, down in
                if down {
                    held = true
                    pulse = (pulse ?? 0) + 1
                } else {
                    held = false
                }
            }
            // 스크롤 안에서 같은 장면에 눌렀다 떼면 isPressed가 바뀌지 않기도 한다.
            // 동작은 Button에만 맡기고 여기서는 눌린 모습만 보여 준다.
            .simultaneousGesture(TapGesture().onEnded {
                if enabled && !held { pulse = (pulse ?? 0) + 1 }
            })
            .task(id: pulse) {
                guard pulse != nil, (try? await Task.sleep(for: .milliseconds(80))) != nil else { return }
                pulse = nil
            }
    }
}
