/// 지어낸 알림. 실제 카드사, 가맹점, 금액이 아니다.
struct Example: Identifiable, Sendable {
    let id: Int
    /// 어떤 알림인지. 기록하지 않은 알림에는 그 이유로 보인다.
    let note: String
    let body: String

    static let app = "가상카드"

    static let all = [
        Example(id: 1, note: "카드 승인", body: "승인 6,500원 일시불\n12/26 09:12\n새봄카페"),
        Example(id: 2, note: "구독 결제", body: "넷플릭스 17,000원 결제 완료"),
        Example(id: 3, note: "해외 결제", body: "해외승인 USD 20.00\n12/26 08:40\nCLAUDE.AI SUBSCRIPTION"),
        Example(id: 4, note: "승인 취소", body: "승인취소 6,500원\n12/26 10:03\n새봄카페"),
        Example(id: 5, note: "부분 취소", body: "부분취소 5,000원\n12/26 11:20\n새봄마트"),
        Example(id: 6, note: "거절된 결제", body: "승인거절 52,000원\n한도초과\n새봄마트"),
        Example(id: 7, note: "할인 광고", body: "(광고) 새봄카페에서 5,000원 이상 결제하면 1,000원 할인"),
    ]
}
