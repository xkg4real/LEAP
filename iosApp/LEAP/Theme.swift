import SwiftUI
import UIKit

/// 사용자가 고르는 화면 모드. 저장하는 이름은 안드로이드와 같다.
enum DisplayMode: String, CaseIterable, Identifiable, Sendable {
    case system = "SYSTEM", glass = "GLASS", light = "LIGHT", gray = "GRAY", dark = "DARK"

    var id: Self { self }

    var title: String {
        switch self {
        case .system: "기기 설정"
        case .glass: "화이트 글래스"
        case .light: "라이트"
        case .gray: "그레이"
        case .dark: "다크"
        }
    }
}

/// 지금 화면 모드. 어느 화면이든 `Palette`의 색을 읽으면 모드를 바꿀 때 함께 다시 그려진다.
@MainActor
@Observable
final class Theme {
    /// 실제로 칠하는 모양. 기기 설정을 따르는 모드는 밝으면 라이트, 어두우면 다크다.
    enum Look: Sendable { case glass, light, gray, dark }

    static let shared = Theme()
    private static let key = "mode"

    var mode: DisplayMode {
        didSet {
            guard mode != oldValue else { return }
            UserDefaults.standard.set(mode.rawValue, forKey: Self.key)
            tones = Tones(mode)
            applyToWindows()
        }
    }
    fileprivate(set) var tones: Tones

    private init() {
        let mode = UserDefaults.standard.string(forKey: Self.key).flatMap(DisplayMode.init(rawValue:)) ?? .glass
        self.mode = mode
        tones = Tones(mode)
    }

    func look(_ scheme: ColorScheme) -> Look {
        switch mode {
        case .system: scheme == .dark ? .dark : .light
        case .glass: .glass
        case .light: .light
        case .gray: .gray
        case .dark: .dark
        }
    }

    /// 자판, 메뉴, 달력처럼 시스템이 그리는 부분을 모드에 맞춘다.
    var style: UIUserInterfaceStyle {
        switch mode {
        case .system: .unspecified
        case .glass, .light, .gray: .light
        case .dark: .dark
        }
    }

    func applyToWindows() {
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            for window in scene.windows { window.overrideUserInterfaceStyle = style }
        }
    }
}

/// 모드 하나의 색. 안드로이드의 `concept/Design.kt`에서 옮겼으므로 한쪽을 바꾸면 다른 쪽도 바꾼다.
struct Tones: Sendable {
    let ink, muted, blue, onBlue, sky, onSky, mint, mintWash, amber, danger: Color
    let paper, wash, line, outline, base: Color
    let chartBlue, chartMint, chartOrange, lastMonth: Color
    let assets: [Color]

    init(_ mode: DisplayMode) {
        func tone(_ glass: UInt32, _ light: UInt32, _ gray: UInt32, _ dark: UInt32) -> Color {
            Self.color(mode, glass, light, gray, dark)
        }
        ink = tone(0x12243B, 0x191F28, 0x151E2A, 0xF4F5F7)
        muted = tone(0x465872, 0x5F6978, 0x323E4D, 0xA7ACB8)
        blue = tone(0x1055BF, 0x1761D3, 0x103A85, 0x75AEFF)
        onBlue = tone(0xFFFFFF, 0xFFFFFF, 0xF2F6FF, 0x071933)
        sky = tone(0xD6E9FF, 0xE7F0FF, 0xCEDFF8, 0x212F49)
        onSky = tone(0x124C9E, 0x124C9E, 0x103A85, 0xABCFFF)
        mint = tone(0x006B59, 0x00765F, 0x004D41, 0x54D9B4)
        mintWash = tone(0xDAF6EE, 0xDAF6EE, 0xB0D7CD, 0x183D36)
        amber = tone(0xA45C00, 0xA45C00, 0x6A3800, 0xFFBC62)
        danger = tone(0xAE2F44, 0xC13346, 0x75162A, 0xFF7886)
        paper = tone(0xFFFFFF, 0xFFFFFF, 0xC3CAD3, 0x1C1D21)
        wash = tone(0xE4EDF6, 0xEFF2F6, 0xB0BAC7, 0x2B2D34)
        line = tone(0xD4E1EE, 0xE7EAF0, 0xA0ABBA, 0x33363C)
        outline = tone(0x818C99, 0x818C99, 0x536173, 0x8C929D)
        base = tone(0xF4F8FC, 0xFFFFFF, 0xA1ABB7, 0x101114)
        chartBlue = tone(0x267EE0, 0x267EE0, 0x0F55C0, 0x4B95F0)
        chartMint = tone(0x00917A, 0x00917A, 0x00664F, 0x00A888)
        chartOrange = tone(0xE65C1E, 0xE65C1E, 0xA03C06, 0xF16B2D)
        lastMonth = tone(0x838B96, 0x838B96, 0x656D79, 0x6A707B)
        // 예금, 적금, CMA, 투자, 현금, 기타의 차례다. 옆 목록의 그림과 같은 계열이고 안드로이드의 `concept/Assets.kt`와 같다.
        assets = [
            tone(0x267EE0, 0x267EE0, 0x2A66C4, 0x4B95F0), tone(0xC07C00, 0xC07C00, 0x694800, 0xF6B41C),
            tone(0xE8509A, 0xE8509A, 0x74083C, 0xF08FB5), tone(0xB03606, 0xB03606, 0xB5501D, 0xD65012),
            tone(0x0A866A, 0x0A866A, 0x007D65, 0x009A7B), tone(0x4A5568, 0x4A5568, 0x4B5768, 0x5E6B80),
        ]
    }

    static func color(_ mode: DisplayMode, _ glass: UInt32, _ light: UInt32, _ gray: UInt32, _ dark: UInt32) -> Color {
        switch mode {
        case .glass: Color(argb: 0xFF00_0000 | glass)
        case .light: Color(argb: 0xFF00_0000 | light)
        case .gray: Color(argb: 0xFF00_0000 | gray)
        case .dark: Color(argb: 0xFF00_0000 | dark)
        case .system: Color(uiColor: UIColor { UIColor(rgb: $0.userInterfaceStyle == .dark ? dark : light) })
        }
    }
}

/// 지금 모드의 색.
@MainActor
enum Palette {
    private static var tones: Tones { Theme.shared.tones }

    static var ink: Color { tones.ink }
    static var muted: Color { tones.muted }
    static var blue: Color { tones.blue }
    static var onBlue: Color { tones.onBlue }
    static var sky: Color { tones.sky }
    static var onSky: Color { tones.onSky }
    static var mint: Color { tones.mint }
    static var mintWash: Color { tones.mintWash }
    static var amber: Color { tones.amber }
    static var danger: Color { tones.danger }
    static var paper: Color { tones.paper }
    static var wash: Color { tones.wash }
    static var line: Color { tones.line }
    static var outline: Color { tones.outline }
    static var base: Color { tones.base }
    static var chartBlue: Color { tones.chartBlue }
    static var chartMint: Color { tones.chartMint }
    static var chartOrange: Color { tones.chartOrange }
    /// 견주려고 옆에 두는, 고르지 않은 달. 카드 위에서 겨우 3:1을 넘겨 고른 달보다 앞에 나서지 않게 한다.
    static var lastMonth: Color { tones.lastMonth }
    /// 자산 종류의 색. 금액 순서가 바뀌어도 같은 종류는 같은 색이다.
    static var assets: [Color] { tones.assets }
}

extension Color {
    nonisolated init(argb: UInt32) {
        func part(_ shift: UInt32) -> Double { Double(argb >> shift & 0xFF) / 255 }
        self.init(.sRGB, red: part(16), green: part(8), blue: part(0), opacity: part(24))
    }
}

extension UIColor {
    fileprivate convenience init(rgb: UInt32) {
        func part(_ shift: UInt32) -> CGFloat { CGFloat(rgb >> shift & 0xFF) / 255 }
        self.init(red: part(16), green: part(8), blue: part(0), alpha: 1)
    }
}
