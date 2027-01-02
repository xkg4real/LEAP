import Foundation
import Shared

extension LedgerModel {
    func followUpDraft(_ id: String) -> FollowUpDraft? {
        guard let record = ledger.records.first(where: { $0.id == id }) else { return nil }
        return FollowUpDraft(
            id: record.id, service: record.serviceId, channel: record.channel.name,
            requested: record.requestedDay, due: record.dueDay, reminds: record.remind
        )
    }

    private func input(_ draft: FollowUpDraft) -> FollowUpInput {
        FollowUpInput(
            serviceId: draft.service, channel: BillingChannel.entries.first { $0.name == draft.channel } ?? .unknown,
            requested: draft.requested, due: boxed(draft.due), today: today
        )
    }

    /// 해지 신청 하나를 적으며 차례로 물을 것. `reminders`는 전체 알림을 켰는지다.
    func questions(_ draft: FollowUpDraft, reminders: Bool) -> [StepItem] {
        _ = book
        return input(draft).questions(demo: isExample, remind: draft.reminds, reminders: reminders).map { StepItem($0) }
    }

    /// 저장할 수 있는지.
    func isReady(_ draft: FollowUpDraft) -> Bool {
        _ = book
        return input(draft).ready
    }

    func save(_ draft: FollowUpDraft) async -> String? {
        let existing = ledger.records.first { $0.id == draft.id }
        // 이전 입력 화면에서 저장하더라도 백업으로 들어온 환불 내역을 덮어쓰지 않는다.
        guard existing?.refund == nil else { return FollowUpText.refundProtected }
        let record = input(draft).record(id: existing?.id ?? UUID().uuidString.lowercased(), remind: draft.reminds)
        guard let record else { return Self.incomplete }
        return await save(RecordTextKt.recordEvent(before: existing, after: record)) { try $0.withRecord(record: record) }
    }

    /// 사용자가 명세서를 보고 고른 결과를 적는다. 날짜가 맞지 않으면 바꿀 기록이 없다.
    private func reviewed(_ old: FollowUp, _ result: ReviewResult) -> FollowUp? {
        let outcome: Outcome = switch result {
        case .noCharge: .noCharge
        case .charged: .charged
        case .resolved: .resolved
        case .undo: .waiting
        }
        // 예시의 시각은 그날 정오로 고정한다.
        let now = isExample ? LocalDay.date(of: today) : LocalDay.now
        return old.reviewed(result: outcome, today: isExample ? today : LocalDay.today, atMillis: Int64(now.timeIntervalSince1970 * 1000))
    }

    /// 되돌리면 이전에 확인한 날과 시각도 함께 돌아온다. 그 뒤에 다른 기록을 고쳤어도 이 기록은 되돌린다.
    func recordResult(_ id: String, _ result: ReviewResult) async -> Undoable {
        let record = ledger.records.first { $0.id == id }
        guard record?.refund == nil else { return Undoable(problem: FollowUpText.refundProtected) }
        guard let old = record, let changed = reviewed(old, result) else {
            return Undoable(problem: "휴대폰 날짜와 해지 신청일, 결제 예정일을 확인해 주세요.")
        }
        return await undoing(
            RecordTextKt.recordEvent(before: changed, after: old),
            past: { now, _ in now.records.contains(changed) ? try? now.withRecord(record: old) : nil }
        ) { await save(RecordTextKt.recordEvent(before: old, after: changed)) { try $0.withRecord(record: changed) } }
    }

    func review(_ id: String, _ result: ReviewResult) async -> String? { await recordResult(id, result).problem }

    func deleteRecord(_ id: String) async -> String? {
        await save("\(ledger.records.first { $0.id == id }?.service.name ?? "") 기록 삭제") { $0.withoutRecord(id: id) }
    }
}

/// 해지 신청 기록을 저장하거나 지운 뒤의 말.
enum FollowUpText {
    static let removed = FollowUpQuestions.shared.REMOVED
    static let refundProtected = "환불 내역이 있는 기록은 아이폰에서 수정할 수 없어요. 환불을 기록한 기기에서 확인해 주세요."
    static func saved(isNew: Bool) -> String { FollowUpQuestions.shared.saved(fresh: isNew) }
}
