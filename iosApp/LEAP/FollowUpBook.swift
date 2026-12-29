struct FollowUpDraft: Hashable, Sendable {
    var id: String?
    let service: String
    let channel: String
    var requested: Int64
    var due: Int64?
    var reminds = false
}

struct FollowUpCheck: Equatable, Sendable {
    let problem: String?
    let isReady: Bool
}
