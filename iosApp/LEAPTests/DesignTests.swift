import CoreText
import SwiftUI
import Testing
import UIKit
@testable import LEAP

/// 글꼴이나 그림이 빠져도 앱은 시스템 글꼴과 빈자리로 조용히 돌아가므로 여기서 확인한다.
@MainActor
struct DesignTests {
    /// 안드로이드 LegibilityUiTest와 같은 기준. 유리 카드는 가장 짙은 곳, 파란 단추는 가장 밝은 곳도 잰다.
    @Test func textAndChartsStandOutInEveryMode() {
        for mode in [DisplayMode.glass, .light, .gray, .dark] {
            let colors = Tones(mode)
            let card = mode == .glass ? Color(argb: 0xFFF7_F9FC) : colors.paper
            let soft = mode == .glass ? over(TintSurface.bottom, card) : colors.sky
            let highlight = over(.white.opacity(PrimarySurface.highlight), colors.blue)
            func check(_ foreground: Color, _ background: Color, minimum: Double = 4.5) {
                let a = luminance(foreground), b = luminance(background)
                let ratio = (max(a, b) + 0.05) / (min(a, b) + 0.05)
                #expect(ratio >= minimum, "\(mode) \(foreground) / \(background) \(ratio)")
            }

            for surface in [card, colors.base, colors.wash] {
                check(colors.ink, surface)
                check(colors.muted, surface)
            }
            for accent in [colors.blue, colors.mint, colors.amber, colors.danger] {
                check(accent, card)
                check(accent, colors.base)
            }
            check(colors.onBlue, colors.blue)
            check(colors.onBlue, highlight)
            check(colors.paper, colors.blue)
            check(colors.ink, colors.secondaryFill)
            check(colors.muted, colors.disabledFill)
            check(colors.blue, soft)
            check(colors.blue, colors.sky)
            check(colors.onSky, colors.sky)
            check(colors.mint, colors.mintWash)
            check(colors.danger, colors.wash)
            check(colors.onDangerWash, colors.dangerWash)
            check(over(colors.muted.opacity(RecordCardView.fadedOpacity), colors.paper), colors.paper)
            #expect(colors.secondaryFill != colors.disabledFill)
            #expect(colors.paper != colors.base && colors.paper != colors.wash)

            for chart in colors.assets + [colors.chartBlue, colors.chartMint, colors.chartOrange, colors.lastMonth, colors.blue] {
                check(chart, card, minimum: 3)
            }
            for progress in [colors.chartBlue, colors.chartMint, colors.danger] {
                check(progress, colors.wash, minimum: 3)
            }
            for mark in [colors.blue, colors.mint, colors.amber] {
                check(over(mark.opacity(CalendarPanel.pastMarkOpacity), card), card, minimum: 3)
            }
        }
    }

    private func over(_ foreground: Color, _ background: Color) -> Color {
        let front = foreground.resolve(in: EnvironmentValues()), back = background.resolve(in: EnvironmentValues())
        func blend(_ a: Float, _ b: Float) -> Double { Double(a * front.opacity + b * (1 - front.opacity)) }
        return Color(.sRGB, red: blend(front.red, back.red), green: blend(front.green, back.green), blue: blend(front.blue, back.blue))
    }

    private func luminance(_ color: Color) -> Double {
        let rgb = color.resolve(in: EnvironmentValues())
        func linear(_ value: Float) -> Double {
            let v = Double(value)
            return v <= 0.04045 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear(rgb.red) + 0.7152 * linear(rgb.green) + 0.0722 * linear(rgb.blue)
    }

    /// 좁은 칸에 긴 글을 넣고 글자를 키우면 단추가 세로로 늘어난다.
    @Test func actionsKeepTheirTouchAreaAndGrowWithTheText() {
        func measure<Style: ButtonStyle>(_ style: Style, _ text: String, _ size: DynamicTypeSize) -> CGSize {
            let button = Button(text) {}.buttonStyle(style).dynamicTypeSize(size)
            return UIHostingController(rootView: button).sizeThatFits(in: CGSize(width: 220, height: 1_000))
        }
        func check<Style: ButtonStyle>(_ style: Style, minimum: CGFloat) {
            let small = measure(style, "추가", .large)
            let large = measure(style, "이번 달 전체 자금 계획 검토", .accessibility3)
            #expect(small.width >= 48 && small.height >= minimum)
            #expect(large.width <= 221 && large.height > small.height)
        }
        check(BlockStyle.primary, minimum: 56)
        check(BlockStyle.secondary, minimum: 56)
        check(SoftActionStyle.editAction, minimum: 48)
        check(SoftActionStyle.dangerAction, minimum: 48)
        check(TextActionStyle.textAction, minimum: 48)
    }

    @Test func everyWeightOfTheFontIsInTheApp() throws {
        let widths = try Pretendard.allCases.map { weight in
            let font = try #require(UIFont(name: weight.face, size: 40), "\(weight.face)")
            #expect(font.familyName.contains("Pretendard"))
            return ("이번 달 정기지출 146,200원" as NSString).size(withAttributes: [.font: font]).width
        }
        // 굵어질수록 넓어진다. 같으면 굵기가 적용되지 않은 것이다.
        #expect(widths == widths.sorted() && Set(widths).count == widths.count, "\(widths)")
    }

    @Test func everyIconAndLicenseIsInTheApp() {
        for icon in Icon.allCases { #expect(UIImage(named: icon.name) != nil, "\(icon.name)") }
        for name in ["Pretendard", "Lucide", "Apache"] {
            #expect(Bundle.main.url(forResource: "\(name)-LICENSE", withExtension: "txt") != nil, "\(name)")
        }
    }

    @Test func everyPayeePictureIsInTheApp() {
        for name in Mark.pictures { #expect(UIImage(named: name) != nil, "\(name)") }
        #expect(CancelService.all.first { $0.id == "netflix" }?.mark == "pay-video")
    }

    /// iOS는 숫자와 한글 사이에서 줄을 바꾼다. 금액과 날짜는 띄어쓰기에서만 바뀌어야 한다.
    @Test func numbersKeepTheirUnits() throws {
        #expect("2026년 11월 30일, 3개월".unbroken.replacing("\u{2060}", with: "|") == "2026|년 11|월 30|일, 3|개월")
        #expect("USD 20.00 · 넷플릭스".unbroken == "USD 20.00 · 넷플릭스")
        let font = try #require(UIFont(name: Pretendard.regular.face, size: 17))
        /// "18,000"까지만 들어가는 폭에서 첫 줄에 남는 글자의 수.
        func firstLine(_ text: String) -> Int {
            let width = ("아니 18,000" as NSString).size(withAttributes: [.font: font]).width + 2
            let line = NSAttributedString(string: text, attributes: [.font: font]) as CFAttributedString
            return CTTypesetterSuggestLineBreak(CTTypesetterCreateWithAttributedString(line), 0, width)
        }
        #expect(firstLine("아니 18,000원") > 3)
        #expect(firstLine("아니 18,000원".unbroken) == 3)
    }

    /// 이름이 어긋나면 그 줄만 조용히 영수증 그림이 된다.
    @Test func everyKindPictureIsInTheApp() {
        #expect(Set(KindMark.allCases.map(\.rawValue)) == Set(Mark.kinds.keys))
        for name in Mark.kinds.values { #expect(UIImage(named: name) != nil, "\(name)") }
        #expect(Mark.asset("income") == "kind-salary" && Mark.asset("pay-ai") == "pay-ai" && Mark.asset("없는 이름") == "pay-other")
    }
}
