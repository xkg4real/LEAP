import CoreText
import SwiftUI
import UIKit

/// 색. 안드로이드의 `concept/Design.kt`에서 옮겼으므로 한쪽을 바꾸면 다른 쪽도 바꾼다.
/// 밝은 화면은 안드로이드의 기본인 유리 모드, 어두운 화면은 어두운 모드와 같다.
enum Palette {
    static let ink = color(0x12243B, 0xF4F5F7)
    static let muted = color(0x465872, 0xA7ACB8)
    static let blue = color(0x1055BF, 0x75AEFF)
    static let onBlue = color(0xFFFFFF, 0x071933)
    static let sky = color(0xD6E9FF, 0x212F49)
    static let onSky = color(0x124C9E, 0xABCFFF)
    static let mint = color(0x006B59, 0x54D9B4)
    static let amber = color(0xA45C00, 0xFFBC62)
    static let danger = color(0xAE2F44, 0xFF7886)
    static let paper = color(0xFFFFFF, 0x1C1D21)
    static let wash = color(0xE4EDF6, 0x2B2D34)
    static let line = color(0xD4E1EE, 0x33363C)
    static let outline = color(0x818C99, 0x8C929D)
    static let base = color(0xF4F8FC, 0x101114)

    static let chartBlue = Color(argb: 0xFF4287F8)
    static let chartMint = Color(argb: 0xFF34C5A2)
    static let chartOrange = Color(argb: 0xFFF1A039)

    /// 자산 종류의 색. 금액 순서가 바뀌어도 같은 종류는 같은 색이다.
    static let assets = [
        color(0x257DE0, 0x338CED), color(0xF47230, 0xE76624), color(0x00B894, 0x00A888), color(0xF2A600, 0xD28E05),
        color(0xEE7FAC, 0xE24D8B), muted,
    ]

    static func color(_ light: UInt32, _ dark: UInt32) -> Color {
        Color(uiColor: UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            func part(_ shift: UInt32) -> CGFloat { CGFloat(rgb >> shift & 0xFF) / 255 }
            return UIColor(red: part(16), green: part(8), blue: part(0), alpha: 1)
        })
    }
}

extension Color {
    init(argb: UInt32) {
        func part(_ shift: UInt32) -> Double { Double(argb >> shift & 0xFF) / 255 }
        self.init(.sRGB, red: part(16), green: part(8), blue: part(0), opacity: part(24))
    }
}

/// Pretendard. 안드로이드와 같은 글꼴 파일을 쓴다.
enum Pretendard: String, CaseIterable {
    case regular = "Regular", medium = "Medium", semibold = "SemiBold", bold = "Bold", heavy = "ExtraBold"

    var face: String { "PretendardVariable-\(rawValue)" }
    /// 줄 간격을 더하지 않은 한 줄의 높이. 글자 크기에 곱한다.
    static let lineHeight: CGFloat = 1.193

    static func register() {
        guard let file = Bundle.main.url(forResource: "pretendard", withExtension: "ttf") else { return }
        CTFontManagerRegisterFontsForURL(file as CFURL, .process, nil)
    }
}

/// 글자 크기, 줄 높이, 굵기의 짝. 사용자가 정한 글자 크기에 따라 함께 커진다.
enum TypeStyle: CaseIterable {
    /// 한 화면에서 가장 큰 금액.
    case hero
    /// 화면의 제목. 카드 안에서 할 말을 크게 적을 때도 쓴다.
    case title
    case heading, amount, section
    /// 행의 제목과 금액.
    case item
    case label, body, note, caption

    fileprivate var spec: (size: CGFloat, line: CGFloat, face: Pretendard, anchor: Font.TextStyle) {
        switch self {
        case .hero: (32, 40, .bold, .largeTitle)
        case .title: (26, 34, .bold, .title)
        case .heading: (22, 30, .bold, .title2)
        case .amount: (20, 28, .bold, .title3)
        case .section: (19, 28, .bold, .title3)
        case .item: (17, 24, .semibold, .headline)
        case .label: (15, 22, .semibold, .subheadline)
        case .body: (16, 25, .regular, .body)
        case .note: (14, 20, .medium, .subheadline)
        case .caption: (13, 19, .medium, .footnote)
        }
    }
}

private struct TypeModifier: ViewModifier {
    private let style: TypeStyle
    private let isLine: Bool
    @ScaledMetric private var size: CGFloat

    init(_ style: TypeStyle, isLine: Bool) {
        self.style = style
        self.isLine = isLine
        _size = ScaledMetric(wrappedValue: style.spec.size, relativeTo: style.spec.anchor)
    }

    func body(content: Content) -> some View {
        let spec = style.spec
        let spacing = max(0, spec.line / spec.size - Pretendard.lineHeight) * size
        content
            .font(.custom(spec.face.face, fixedSize: size))
            .monospacedDigit()
            .tracking(-0.023 * size)
            .lineSpacing(spacing)
            .padding(.vertical, isLine ? 0 : spacing / 2)
    }
}

extension View {
    func textStyle(_ style: TypeStyle, _ color: Color = Palette.ink) -> some View {
        modifier(TypeModifier(style, isLine: false)).foregroundStyle(color)
    }

    /// 입력란처럼 높이를 스스로 정하는 곳에 쓴다. 위아래 여백을 더하지 않는다.
    func typeface(_ style: TypeStyle, _ color: Color = Palette.ink) -> some View {
        modifier(TypeModifier(style, isLine: true)).foregroundStyle(color)
    }
}

/// 화면 전체에 까는 바탕. 카드가 없는 화면은 색을 옅게 해 글이 잘 읽히게 한다.
struct Backdrop: View {
    var isQuiet = false

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Group {
            if scheme == .dark { Palette.base } else { Canvas(opaque: true) { [isQuiet] in Self.paint(&$0, $1, isQuiet) } }
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }

    private nonisolated static func paint(_ context: inout GraphicsContext, _ size: CGSize, _ isQuiet: Bool) {
        let all = Path(CGRect(origin: .zero, size: size))
        let (w, h) = (size.width, size.height)
        func stops(_ values: [(CGFloat, UInt32)]) -> Gradient {
            Gradient(stops: values.map { Gradient.Stop(color: Color(argb: $0.1), location: $0.0) })
        }
        func glow(_ values: [(CGFloat, UInt32)], _ x: CGFloat, _ y: CGFloat, _ radius: CGFloat) -> GraphicsContext.Shading {
            .radialGradient(stops(values), center: CGPoint(x: x, y: y), startRadius: 0, endRadius: radius)
        }
        context.fill(all, with: .linearGradient(
            stops([(0, 0xFFF6_FAFF), (0.42, 0xFFDD_EBFB), (0.75, 0xFFF1_F6FC), (1, 0xFFE3_EEF8)]),
            startPoint: .zero, endPoint: CGPoint(x: 0, y: h)
        ))
        let ice = glow([(0, 0xB579_B7FF), (0.63, 0x539A_D2FF), (1, 0x009A_D2FF)], w * 1.03, h * 0.19, w * 0.83)
        if isQuiet {
            var soft = context
            soft.opacity = 0.4
            soft.fill(all, with: ice)
            context.fill(all, with: .color(.white.opacity(0.56)))
        } else {
            context.fill(all, with: ice)
            context.fill(all, with: glow([(0, 0x8F72_DCCB), (1, 0x0072_DCCB)], w * -0.08, h * 0.63, min(w * 0.75, h * 0.37)))
            context.fill(all, with: glow(
                [(0, 0x00FF_FFFF), (0.69, 0x00FF_FFFF), (0.84, 0x1FFF_FFFF), (0.9, 0x85FF_FFFF), (0.91, 0x60FF_FFFF), (1, 0x00FF_FFFF)],
                w * 1.23, h * -0.24, h * 0.87
            ))
        }
        context.fill(all, with: .color(.white.opacity(0.6)))
    }
}

/// 카드의 바탕. 밝은 화면에서는 뒤의 색이 옅게 비친다.
struct CardSurface: View {
    var radius: CGFloat = 24

    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.accessibilityReduceTransparency) private var isOpaque

    private static let frost = gradient([(0, 0xEE), (0.46, 0xAE), (0.81, 0x94), (1, 0xBD)])
    private static let rim = gradient([(0, 0xFF), (0.34, 0xDB), (0.68, 0x55), (1, 0xFF)])

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius)
        if scheme == .dark || isOpaque || contrast == .increased {
            shape.fill(Palette.paper)
                .overlay { shape.strokeBorder(contrast == .increased ? Palette.outline : scheme == .dark ? .clear : Palette.line) }
        } else {
            shape.fill(Self.frost)
                .shadow(color: Color(argb: 0x2042_6A91), radius: 5, y: 4)
                .overlay { shape.strokeBorder(Self.rim) }
        }
    }

    private static func gradient(_ stops: [(CGFloat, UInt32)]) -> LinearGradient {
        LinearGradient(
            stops: stops.map { Gradient.Stop(color: Color(argb: $0.1 << 24 | 0xFF_FFFF), location: $0.0) },
            startPoint: .topLeading, endPoint: .bottomTrailing
        )
    }
}

/// 누를 수 있는 값과 고른 것을 나타내는 하늘색 바탕.
struct TintSurface: View {
    var radius: CGFloat = 12

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius)
        if scheme == .dark {
            shape.fill(Palette.sky)
        } else {
            shape.fill(LinearGradient(colors: [Color(argb: 0xE1E3_F3FF), Color(argb: 0xDBC1_DEFF)], startPoint: .top, endPoint: .bottom))
                .overlay { shape.strokeBorder(LinearGradient(colors: [.white, Color(argb: 0x5274_AFF3)], startPoint: .top, endPoint: .bottom)) }
        }
    }
}
