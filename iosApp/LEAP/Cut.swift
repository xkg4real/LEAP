import SwiftUI

/// 잠깐 두는 실험. LEAP AI 화면에서 부분을 하나씩 빼 보며 `더 보기`가 짚이지 않게 하는 것을 찾는다. 답을 찾으면 지운다.
enum Cut {
    static let number = UserDefaults.standard.integer(forKey: "cut")
    static func has(_ number: Int) -> Bool { Self.number == number }
}

extension View {
    @ViewBuilder
    func unless(_ number: Int, @ViewBuilder _ change: (Self) -> some View) -> some View {
        if Cut.has(number) { self } else { change(self) }
    }
}
