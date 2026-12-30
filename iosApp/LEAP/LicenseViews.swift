import SwiftUI

/// 앱에 넣은 라이브러리, 글꼴, 아이콘의 라이선스. 전문은 안드로이드와 같은 파일을 쓴다.
enum License: String, CaseIterable, Identifiable {
    case apache = "Apache", pretendard = "Pretendard", lucide = "Lucide"

    var id: String { rawValue }
    var title: String { self == .apache ? "Kotlin" : rawValue }

    var note: String {
        switch self {
        case .apache: "라이브러리 · Apache License 2.0"
        case .pretendard: "서체 · SIL Open Font License 1.1"
        case .lucide: "아이콘 · ISC License"
        }
    }

    var text: String {
        Bundle.main.url(forResource: "\(rawValue)-LICENSE", withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
    }

    /// 80자에 맞춰 끊은 줄을 문단으로 다시 잇는다.
    static func paragraphs(_ text: String) -> [String] {
        text.split(separator: /\n\s*\n/).map { $0.split(whereSeparator: \.isWhitespace).joined(separator: " ") }.filter { !$0.isEmpty }
    }
}

struct LicenseList: View {
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            PageTitle("LEAP에 쓰인 오픈소스예요")
            Note("LEAP에 포함한 서체, 아이콘과 라이브러리예요. 앱에 나오는 서비스 이름과 상표는 각 회사의 것이고, LEAP과 제휴했다는 뜻이 아니에요.")
            VStack(spacing: 0) {
                ForEach(License.allCases) { license in
                    Button { router.open(.license(license.id)) } label: { LineItem(title: license.title, note: license.note) }
                        .buttonStyle(.press)
                }
            }
        }
        .barTitle("오픈소스 라이선스")
    }
}

struct LicenseText: View {
    let name: String

    var body: some View {
        let license = License(rawValue: name)
        Page(isQuiet: true) {
            PageTitle(license?.title ?? "")
            VStack(alignment: .leading, spacing: 12) {
                ForEach(Array(License.paragraphs(license?.text ?? "").enumerated()), id: \.offset) { Text($1).textStyle(.caption) }
            }
            .textSelection(.enabled)
        }
        .barTitle(license?.title ?? "")
    }
}
