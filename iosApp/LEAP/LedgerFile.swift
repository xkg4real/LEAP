import Foundation

/// 원장과 기기 전용 규칙 파일을 같은 보호 등급으로 관리한다.
///
/// 휴대폰이 잠기면 열 수 없는 등급으로 저장하고, 폴더째 iCloud와 컴퓨터 백업에서 뺀다.
actor LedgerFile {
    enum Problem: Error {
        /// 휴대폰이 잠겨 있어 아직 열 수 없다. 파일은 그대로 있다.
        case locked
        /// 화면이 읽은 뒤에 파일이 달라졌다.
        case changed
    }

    static let name = "ledger.json"
    static let standardFolder = URL.applicationSupportDirectory.appending(path: "Records", directoryHint: .isDirectory)
    // 같은 폴더를 여는 LedgerFile 인스턴스가 여러 개여도 대조와 쓰기는 하나씩 한다.
    private static let lock = NSLock()

    struct RuleSnapshot: Equatable, Sendable {
        let raw: String
        /// 복원하거나 같은 규칙을 지웠다 다시 만든 경우에도 예전 승인을 무효화한다.
        fileprivate let revision: UUID?
    }

    private let folder: URL
    private let file: URL
    private var rules: URL { folder.appending(path: "rules.txt", directoryHint: .notDirectory) }

    init(folder: URL = LedgerFile.standardFolder) {
        self.folder = folder
        file = folder.appending(path: Self.name, directoryHint: .notDirectory)
    }

    /// 저장한 적이 없으면 `nil`이다. 읽지 못한 것과 없는 것을 구분해야 기록을 빈 파일로 덮지 않는다.
    func read() throws -> Data? {
        try Self.lock.withLock { try read(file) }
    }

    private func read(_ url: URL) throws -> Data? {
        do {
            return try Data(contentsOf: url)
        } catch CocoaError.fileReadNoSuchFile {
            return nil
        } catch CocoaError.fileReadNoPermission {
            throw Problem.locked
        }
    }

    /// `expected`는 화면이 마지막으로 읽은 내용이다. 파일이 그와 다르면 쓰지 않는다.
    func write(_ next: Data, replacing expected: Data?) throws {
        try Self.lock.withLock {
            guard try read(file) == expected else { throw Problem.changed }
            try store(next, at: file)
        }
    }

    /// 지금 파일의 내용을 보지 않고 바꾼다. 사용자가 확인한 되살리기와 모두 지우기에만 쓴다.
    func overwrite(_ next: Data) throws {
        try Self.lock.withLock { try store(next, at: file) }
    }

    func readRules() throws -> String {
        try Self.lock.withLock { try snapshot().raw }
    }

    func ruleSnapshot(ledger: Data?) throws -> RuleSnapshot {
        try Self.lock.withLock {
            guard try read(file) == ledger else { throw Problem.changed }
            return try snapshot()
        }
    }

    private func snapshot() throws -> RuleSnapshot {
        guard let data = try read(rules) else { return RuleSnapshot(raw: "", revision: nil) }
        guard let text = String(data: data, encoding: .utf8) else { throw CocoaError(.fileReadCorruptFile) }
        // 이전 판은 공용 규칙 원문만 저장했다. 첫 변경 때 새 형식으로 바꾼다.
        guard text.hasPrefix("LEAP-RULES-1 ") else { return RuleSnapshot(raw: text, revision: nil) }
        let parts = text.dropFirst("LEAP-RULES-1 ".count).split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: false)
        guard parts.count == 2, let revision = UUID(uuidString: String(parts[0])) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return RuleSnapshot(raw: String(parts[1]), revision: revision)
    }

    private func storeRules(_ raw: String) throws -> RuleSnapshot {
        let revision = UUID()
        try store(Data("LEAP-RULES-1 \(revision.uuidString)\n\(raw)".utf8), at: rules)
        return RuleSnapshot(raw: raw, revision: revision)
    }

    /// 지난 원장이나 다른 화면이 본 규칙으로 새 결과를 덮지 않는다.
    func writeRules(_ next: String, replacing expected: RuleSnapshot, ledger: Data?) throws -> RuleSnapshot {
        try Self.lock.withLock {
            guard try read(file) == ledger, try snapshot() == expected else { throw Problem.changed }
            return try storeRules(next)
        }
    }

    /// 사용자가 전체 삭제 또는 복원을 확인했다. 새 원장에 이전 규칙이 적용되지 않게 먼저 비운다.
    func replaceAll(_ next: Data) throws {
        try Self.lock.withLock {
            let previous = try read(rules)
            _ = try storeRules("")
            do {
                try store(next, at: file)
            } catch {
                if let previous { try store(previous, at: rules) }
                else { try FileManager.default.removeItem(at: rules) }
                throw error
            }
        }
    }

    private func store(_ next: Data, at url: URL) throws {
        // 만들 때 등급을 주면 새로 생긴 상위 폴더에도 붙으므로 만든 뒤에 이 폴더에만 준다.
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: folder.path(percentEncoded: false))
        // 파일은 저장할 때마다 새로 바뀌어 표시가 지워지므로 폴더에 표시한다. 표시하지 못하면 쓰지 않는다.
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var target = folder
        try target.setResourceValues(values)
        try next.write(to: url, options: [.atomic, .completeFileProtection])
    }
}
