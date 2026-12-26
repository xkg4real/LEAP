import SwiftUI

/// 앱에 넣은 글꼴, 아이콘, 라이브러리의 라이선스. 전문은 안드로이드와 같은 파일을 쓴다.
struct LicenseList: View {
    var body: some View {
        Page(isQuiet: true) {
            Text("LEAP에 포함한 서체, 아이콘과 라이브러리예요. 앱에 나오는 서비스 이름과 상표는 각 회사의 것이고, LEAP과 제휴했다는 뜻이 아니에요.")
                .textStyle(.note, Palette.muted)
            VStack(spacing: 0) {
                link("Pretendard", "서체 · SIL Open Font License 1.1")
                link("Lucide", "아이콘 · ISC License")
                link("Apache", "라이브러리 · Apache License 2.0")
            }
        }
        .barTitle("오픈소스 라이선스")
    }

    private func link(_ name: String, _ note: String) -> some View {
        NavigationLink(value: Screen.license(name)) { LineItem(title: name == "Apache" ? "Kotlin" : name, note: note) }
            .buttonStyle(.press)
    }
}

struct LicenseText: View {
    let name: String

    var body: some View {
        Page(isQuiet: true) {
            Text(text)
                .textStyle(.caption)
                .textSelection(.enabled)
        }
        .barTitle(name == "Apache" ? "Kotlin" : name)
    }

    private var text: String {
        Bundle.main.url(forResource: "\(name)-LICENSE", withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
    }
}
