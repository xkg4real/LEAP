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
        #expect(Icon(core: "income") == .salary && Icon(core: "bank") == .bank && Icon(core: "netflix") == nil)
    }
}
