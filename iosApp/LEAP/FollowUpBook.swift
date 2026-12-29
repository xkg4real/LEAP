struct FollowUpDraft: Hashable, Sendable {
    var id: String?
    let service: String
    let channel: String
    var requested: Int64
    var due: Int64?
    var reminds = false
}

extension FollowUpDraft: StepDraft {
    mutating func skip(_ key: String) { if key == StepItem.alarm { reminds = false } }
    mutating func acceptAlarm() { reminds = true }
}
