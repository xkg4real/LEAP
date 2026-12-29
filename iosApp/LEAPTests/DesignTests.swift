import CoreText
import SwiftUI
import Testing
import UIKit
@testable import LEAP

/// 글꼴이나 그림이 빠져도 앱은 시스템 글꼴과 빈자리로 조용히 돌아가므로 여기서 확인한다.
@MainActor
struct DesignTests {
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
