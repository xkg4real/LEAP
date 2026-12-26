import Foundation
import Shared

/// 저장한 기록의 종류와 건수.
struct SavedCount: Identifiable, Equatable, Sendable {
    let name: String
    let count: Int
    var id: String { name }
}

/// 비밀번호로 연 백업. 사용자가 확인하기 전에는 아무것도 바꾸지 않는다.
struct OpenedBackup {
    /// 만든 날. "2026년 12월 11일"
    let made: String
    /// 담긴 기록. "구독과 고정비 1건 · 자산 1건"
    let summary: String
    /// 안드로이드가 감지한 결제와 입출금이 들어 있다. 아이폰은 되살리지 않는다.
    let hasDetected: Bool
    fileprivate let ledger: Ledger
}

/// 안드로이드가 감지한 내역. 아이폰은 쓰지 않고 몇 건인지만 알린다.
private struct Detected: Decodable {
    struct Item: Decodable {}
    let payments: [Item]
    let bankEvents: [Item]
}

extension BackupFile.Problem {
    var text: String {
        switch self {
        case .notBackup: BackupProblem.notBackup.text
        case .locked: BackupProblem.locked.text
        case .newer: BackupProblem.newer.text
        }
    }
}

extension LedgerModel {
    /// 직접 적은 기록의 종류와 건수. 한 건도 없는 종류는 뺀다.
    var counts: [SavedCount] {
        // 원장은 화면이 관찰하지 못하므로 함께 바뀌는 값을 읽어 둔다.
        _ = book
        return Self.counts(ledger)
    }

    private static func counts(_ ledger: Ledger, detected: RecordCount? = nil) -> [SavedCount] {
        BackupContentKt.counts(ledger, detected: detected).map { SavedCount(name: $0.name, count: Int($0.count)) }
    }

    /// 내 기록을 비밀번호로 잠근 임시 파일. 화면에 보이는 값이 아니라 저장된 파일을 다시 읽어 담는다.
    func exportBackup(password: String) async throws -> URL {
        await reload()
        guard phase == .ready, !isExample else { throw CocoaError(.fileReadUnknown) }
        let content = BackupContent(madeAt: Int64(Date.now.timeIntervalSince1970 * 1000), ledger: ledger, detected: nil)
        let day = String(describing: LocalDate.companion.ofEpochDay(epochDay: today))
        return try await BackupFile.export(content.encode(), password: password, name: "LEAP-\(day).leapbackup")
    }

    static func openBackup(_ data: Data, password: String) async throws -> OpenedBackup {
        let text = try await BackupFile.open(data, password: password)
        // 여기까지 왔다면 비밀번호는 맞다. 읽지 못하는 까닭은 이 버전이 모르는 형식뿐이다.
        guard let content = try? BackupContent.companion.decode(raw: text) else { throw BackupFile.Problem.newer }
        let detected = content.detected.flatMap { try? JSONDecoder().decode(Detected.self, from: Data($0.utf8)) }
        let found = detected.map { RecordCount(name: "감지한 내역", count: Int32($0.payments.count + $0.bankEvents.count)) }
        return OpenedBackup(
            made: LocalDay.text(LocalDay.day(of: Date(timeIntervalSince1970: Double(content.madeAt) / 1000))),
            summary: counts(content.ledger, detected: found).map { "\($0.name) \($0.count)건" }.joined(separator: " · "),
            hasDetected: content.detected != nil, ledger: content.ledger
        )
    }

    /// 직접 적은 기록을 백업의 내용으로 바꾼다. 읽지 못한 지금 파일도 바꾼다.
    func restore(_ backup: OpenedBackup) async -> Bool {
        await replaceEverything(with: backup.ledger)
    }

    /// 기록과 설정을 모두 지운다. 다른 곳에 저장한 백업 파일은 남는다. `settings`는 시험에서만 넘긴다.
    func eraseEverything(settings: UserDefaults = .standard) async -> Bool {
        let empty = Ledger(records: [], expenses: [], bankPlans: [], goals: [], tasks: [], spaces: [], ideaPauses: [:], holdings: [])
        guard await replaceEverything(with: empty) else { return false }
        BackupFile.discard()
        for key in settings.dictionaryRepresentation().keys { settings.removeObject(forKey: key) }
        return true
    }
}
