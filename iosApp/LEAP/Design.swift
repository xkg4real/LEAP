import CoreText
import SwiftUI
import UIKit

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
    /// 달력의 날. 오늘과 고른 날은 굵게 적는다.
    case day, today
    /// 요일과 타일의 설명, 달력에서 더 있는 일정의 수.
    case mini, count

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
        case .day: (16, 24, .medium, .body)
        case .today: (16, 24, .bold, .body)
        case .mini: (12, 17, .medium, .caption)
        case .count: (11, 14, .medium, .caption2)
        }
    }
}

private struct TypeModifier: ViewModifier {
    private let style: TypeStyle
    private let face: Pretendard?
    private let isLine: Bool
    @ScaledMetric private var size: CGFloat

    init(_ style: TypeStyle, _ face: Pretendard?, isLine: Bool) {
        self.style = style
        self.face = face
        self.isLine = isLine
        _size = ScaledMetric(wrappedValue: style.spec.size, relativeTo: style.spec.anchor)
    }

    func body(content: Content) -> some View {
        let spec = style.spec
        let spacing = max(0, spec.line / spec.size - Pretendard.lineHeight) * size
        content
            .font(.custom((face ?? spec.face).face, fixedSize: size))
            .monospacedDigit()
            .tracking(-0.023 * size)
            .lineSpacing(spacing)
            .padding(.vertical, isLine ? 0 : spacing / 2)
    }
}

extension View {
    /// `face`는 크기는 같고 굵기만 다른 글에만 넘긴다.
    func textStyle(_ style: TypeStyle, _ color: Color = Palette.ink, _ face: Pretendard? = nil) -> some View {
        modifier(TypeModifier(style, face, isLine: false)).foregroundStyle(color)
    }

    /// 입력란처럼 높이를 스스로 정하는 곳에 쓴다. 위아래 여백을 더하지 않는다.
    func typeface(_ style: TypeStyle, _ color: Color = Palette.ink, _ face: Pretendard? = nil) -> some View {
        modifier(TypeModifier(style, face, isLine: true)).foregroundStyle(color)
    }
}

extension String {
    /// 줄 끝에서 "18,000 / 원"처럼 숫자와 단위가 갈라지지 않게 사이에 보이지 않는 글자를 넣는다. 보이는 글에만 쓰고 복사하거나 읽어 주는 글에는 쓰지 않는다.
    var unbroken: String {
        var joined = UnicodeScalarView()
        var isAfterDigit = false
        for letter in unicodeScalars {
            if isAfterDigit, ("가"..."힣").contains(letter) { joined.append("\u{2060}") }
            joined.append(letter)
            isAfterDigit = ("0"..."9").contains(letter)
        }
        return String(joined)
    }
}

/// 화면 전체에 까는 바탕. 카드가 없는 화면은 글이 잘 읽히게 유리 모드에서는 색을 옅게, 나머지에서는 카드와 같은 색으로 칠한다.
struct Backdrop: View {
    var isQuiet = false

    var body: some View { BackdropPicture(isQuiet: isQuiet).ignoresSafeArea().accessibilityHidden(true) }
}

/// 화면 아래에 붙은 것의 뒤에 깐다. 지나가는 글은 가리되 `Backdrop`과 같은 그림을 같은 자리에 그려, 색이 끊긴 띠가 생기지 않게 한다.
struct BackdropFade: View {
    var body: some View {
        GeometryReader { area in
            let place = area.frame(in: .global)
            // 그림은 화면 위부터 그려 이 자리 밖까지 나간다. 잘라 보여도 누름은 받으므로, 이 자리만 한 색이 대신 받는다.
            Palette.base.overlay(alignment: .topLeading) {
                // 시트와 글자판이 드나들 때 전역 좌표가 화면 밖이면 바탕색만 남긴다.
                if place.width.isFinite, place.width > 0, place.minY.isFinite, place.maxY.isFinite, place.maxY > 0 {
                    BackdropPicture(isQuiet: false)
                        .frame(width: place.width, height: place.maxY)
                        .offset(y: -place.minY)
                        .allowsHitTesting(false)
                }
            }
        }
        .mask {
            VStack(spacing: 0) {
                LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: 12)
                Color.black
            }
        }
        .padding(.top, -12)
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }
}

private struct BackdropPicture: View {
    let isQuiet: Bool

    @Environment(\.colorScheme) private var scheme

    var body: some View {
        if Theme.shared.look(scheme) == .glass {
            Canvas(opaque: true) { [isQuiet] in Self.paint(&$0, $1, isQuiet) }
        } else {
            isQuiet ? Palette.paper : Palette.base
        }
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
            stops([(0, 0xFFF6_FAFF), (0.42, 0xFFDD_EBFB), (0.75, 0xFFF1_F6FC), (1, 0xFFE9_F1FA)]),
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
        context.fill(all, with: .color(.white.opacity(0.8)))
    }
}

extension EnvironmentValues {
    /// 배경이 카드와 같은 색인 화면에서는 카드를 구별할 수 있게 옅은 면을 쓴다.
    @Entry var isOnPaper = false
}

// 바탕보다 작게 그린 뒤 흐린다. 반경 5의 그림자는 카드 양옆 여백 12pt 안에서 잦아든다.
private extension RoundedRectangle {
    func shadow(_ color: Color, inset: CGFloat = 4, blur: CGFloat = 5, y: CGFloat = 6) -> some View {
        self.inset(by: inset).fill(color).blur(radius: blur).offset(y: y)
    }
}

/// 카드의 바탕. 유리 모드에서는 뒤의 색이 옅게 비친다.
struct CardSurface: View {
    var radius: CGFloat = 28

    @Environment(\.colorScheme) private var scheme
    @Environment(\.isOnPaper) private var isOnPaper
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.accessibilityReduceTransparency) private var isOpaque

    private static let frost = gradient([(0, 0xF7), (0.46, 0xDE), (0.81, 0xCC), (1, 0xE6)])
    private static let rim = gradient([(0, 0xFF), (0.34, 0xDB), (0.68, 0x55), (1, 0xFF)])

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius)
        let look = Theme.shared.look(scheme)
        if look != .glass || isOpaque || contrast == .increased {
            shape.fill(isOnPaper ? Palette.wash : Palette.paper)
                .overlay { if contrast == .increased { shape.strokeBorder(Palette.outline) } }
        } else {
            shape.fill(Self.frost)
                .background { shape.shadow(Color(argb: 0x1F3A_5F8C)) }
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
    var radius: CGFloat = 24
    static let bottom = Color(argb: 0xF2DC_EBFF)

    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.accessibilityReduceTransparency) private var isOpaque

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius)
        if Theme.shared.look(scheme) != .glass || isOpaque || contrast == .increased {
            shape.fill(Palette.sky)
                .overlay { if contrast == .increased { shape.strokeBorder(Palette.blue) } }
        } else {
            shape.fill(LinearGradient(colors: [Color(argb: 0xF2F2_F8FF), Self.bottom], startPoint: .top, endPoint: .bottom))
                .overlay { shape.strokeBorder(LinearGradient(colors: [.white, Color(argb: 0x5274_AFF3)], startPoint: .top, endPoint: .bottom)) }
        }
    }
}

/// 한 줄에서는 알약이 되고 여러 줄에서는 첫 줄과 끝 줄의 양쪽에 모서리가 닿지 않는다.
struct PrimarySurface: View {
    var radius: CGFloat = 28
    var lift = true
    static let highlight = 0.06

    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .circular)
        shape.fill(Palette.blue)
            .background { if lift { shape.shadow(Palette.blue.opacity(0.32)) } }
            .overlay {
                if contrast != .increased {
                    shape.fill(LinearGradient(colors: [.white.opacity(Self.highlight), .white.opacity(0)], startPoint: .top, endPoint: .bottom))
                    shape.strokeBorder(LinearGradient(stops: [
                        .init(color: .white.opacity(0.5), location: 0),
                        .init(color: .white.opacity(0.08), location: 0.45),
                        .init(color: .white.opacity(0.14), location: 1),
                    ], startPoint: .top, endPoint: .bottom))
                }
            }
    }
}

/// 둘째 단추. 유리 화면에서는 카드보다 맑고, 다른 모드에서는 회색이다.
struct SecondarySurface: View {
    var radius: CGFloat = 28

    @Environment(\.colorScheme) private var scheme
    @Environment(\.colorSchemeContrast) private var contrast
    @Environment(\.accessibilityReduceTransparency) private var isOpaque

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .circular)
        if Theme.shared.look(scheme) == .glass && !isOpaque && contrast != .increased {
            shape.fill(LinearGradient(colors: [.white, Color(argb: 0xD9F1_F6FC)], startPoint: .top, endPoint: .bottom))
                .background { shape.shadow(Color(argb: 0x243A_5F8C), inset: 2, blur: 3, y: 3) }
                .overlay { shape.strokeBorder(LinearGradient(colors: [.white, Color(argb: 0x66A9_C1DD)], startPoint: .top, endPoint: .bottom)) }
        } else {
            shape.fill(Palette.secondaryFill)
                .overlay { if contrast == .increased { shape.strokeBorder(Palette.outline) } }
        }
    }
}

/// 누를 수 있는 값과 짧은 편집·삭제 단추에 쓴다. 글자는 Palette.softText로 맞춘다.
struct SoftSurface: View {
    let color: Color
    var radius: CGFloat = 24

    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        if color == Palette.blue {
            TintSurface(radius: radius)
        } else {
            let shape = RoundedRectangle(cornerRadius: radius)
            let fill = color == Palette.danger ? Palette.dangerWash : color == Palette.mint ? Palette.mintWash : Palette.wash
            shape.fill(fill).overlay { if contrast == .increased { shape.strokeBorder(color) } }
        }
    }
}
