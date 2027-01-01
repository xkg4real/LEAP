import Foundation
import Shared

/// 이번 질문의 원화 입력값만 복사한다. 다시 열 때에는 질문에서 읽은 금액으로 시작한다.
struct ChatBudget: Equatable, Sendable {
    enum Field: String, Sendable {
        case income, living, price, extra, cash, reserve, limit

        var title: String {
            switch self {
            case .income: "월 입금"
            case .living: "월 생활비"
            case .price: "일회성 구매"
            case .extra: "매월 추가 지출"
            case .cash: "현재 잔액"
            case .reserve: "남길 돈"
            case .limit: "월 저축 상한"
            }
        }
    }

    enum Page: String, Identifiable, Sendable {
        case forecast = "FORECAST", purchase = "PURCHASE", watch = "WATCH"
        var id: String { rawValue }
        var title: String { shared.label }
        fileprivate var shared: BudgetView {
            switch self {
            case .forecast: .forecast
            case .purchase: .purchase
            case .watch: .watch
            }
        }
        var fields: [Field] {
            switch self {
            case .forecast: [.income, .living, .price, .extra]
            case .purchase: [.cash, .living, .price, .extra, .reserve]
            case .watch: [.limit, .living, .reserve]
            }
        }
    }

    let pages: [Page]
    var months: Int
    var amounts: [Field: String]

    /// 대화를 거치지 않고 열 때에는 원장이나 이전 검토에서 금액을 가져오지 않는다.
    init(blank page: Page) {
        pages = [page]
        months = 0
        amounts = [:]
    }

    init(_ draft: BudgetDraft) {
        pages = draft.views.compactMap { Page(rawValue: $0.name) }
        months = Int(draft.months?.int32Value ?? 0)
        let input: [Field: Int64?] = [
            .income: draft.income?.int64Value, .living: draft.living?.int64Value, .price: draft.price?.int64Value,
            .extra: draft.extra?.int64Value, .cash: draft.cash?.int64Value, .reserve: draft.reserve?.int64Value,
            .limit: draft.limit?.int64Value
        ]
        amounts = input.compactMapValues { $0.map { String($0) } }
    }

    @MainActor
    func preview(_ page: Page, in model: LedgerModel) -> String {
        var values: [Field: Int64] = [:]
        for field in page.fields {
            let text = amounts[field] ?? ""
            // 생략 가능한 값은 입력란에 ‘0’을 표시한다. 생활비와 수입은 임의로 추정하지 않는다.
            if text.isEmpty && field != .extra && field != .reserve && !(field == .price && page == .forecast) {
                return "‘\(field.title)’에 금액을 적어 주세요."
            }
            if text.isEmpty { continue }
            guard let amount = Int64(text), amount >= 0, text.allSatisfy({ $0.isNumber }) else {
                return "‘\(field.title)’에 원 단위 숫자만 적어 주세요."
            }
            values[field] = amount
        }
        return model.ledger.previewBudget(
            view: page.shared, today: model.today, months: Int32(months), income: values[.income] ?? 0,
            living: values[.living] ?? 0, price: values[.price] ?? 0, extra: values[.extra] ?? 0,
            cash: values[.cash] ?? 0, reserve: values[.reserve] ?? 0, limit: values[.limit] ?? 0
        )
    }
}
