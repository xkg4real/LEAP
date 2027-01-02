import Foundation
#if canImport(FoundationModels)
import FoundationModels
#endif

/// 숫자 하나만 답으로 인정한다. 원장·이력은 프롬프트에 포함하지 않고, 모델 출력은 실행하지 않는다.
enum LocalRuleHelp {
    static var available: Bool {
        #if canImport(FoundationModels)
        if #available(iOS 26.0, *), case .available = SystemLanguageModel.default.availability {
            return SystemLanguageModel.default.supportsLocale(Locale(identifier: "ko_KR"))
        }
        #endif
        return false
    }

    static func example(for output: String, in choices: [String]) -> String? {
        let number = output.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let index = Int(number), index > 0, index <= choices.count, String(index) == number else { return nil }
        return choices[index - 1]
    }

    static func suggest(_ text: String, choices: [String]) async -> String? {
        #if canImport(FoundationModels)
        if #available(iOS 26.0, *), available, !Task.isCancelled {
            let list = choices.enumerated().map { "\($0.offset + 1) \($0.element)" }.joined(separator: "\n")
            let session = LanguageModelSession(instructions: """
                사용자의 요청과 주제가 가장 가까운 예시 번호 하나만 답하세요. 금액이나 날짜를 직접 계산하지 마세요.
                관련이 없거나 송금·구매·해지 실행을 요청하면 0으로 답하세요.
                \(list)
                """)
            guard let output = try? await session.respond(to: text), !Task.isCancelled else { return nil }
            return example(for: output.content, in: choices)
        }
        #endif
        return nil
    }
}

/// 기기 전용 경로에서만 기록한다. 요청 문구·금액·답변은 없고 외부 API 호출이 없다.
struct DeviceWork: Identifiable {
    let id = UUID()
    let task: String
    let route: String
    let elapsed: Duration

    var summary: String {
        let ms = elapsed.components.seconds * 1_000 + elapsed.components.attoseconds / 1_000_000_000_000_000
        let time = ms < 1 ? "1ms 미만" : "\(ms)ms"
        return "\(task) · \(route) · \(time) · 외부 호출 0건 · API 비용 0원"
    }
}
