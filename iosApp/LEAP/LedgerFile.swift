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

    private let folder: URL
    private let file: URL
    private var rules: URL { folder.appending(path: "rules.txt", directoryHint: .notDirectory) }

    init(folder: URL = LedgerFile.standardFolder) {
        self.folder = folder
        file = folder.appending(path: Self.name, directoryHint: .notDirectory)
    }

    /// 저장한 적이 없으면 `nil`이다. 읽지 못한 것과 없는 것을 구분해야 기록을 빈 파일로 덮지 않는다.
    func read() throws -> Data? {
        try read(file)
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
        guard try read() == expected else { throw Problem.changed }
        try overwrite(next)
    }

    /// 지금 파일의 내용을 보지 않고 바꾼다. 사용자가 확인한 되살리기와 모두 지우기에만 쓴다.
    func overwrite(_ next: Data) throws {
        try store(next, at: file)
    }

    func readRules() throws -> String {
        guard let data = try read(rules) else { return "" }
        guard let text = String(data: data, encoding: .utf8) else { throw CocoaError(.fileReadCorruptFile) }
        return text
    }

    /// 지난 원장이나 다른 화면이 본 규칙으로 새 결과를 덮지 않는다.
    func writeRules(_ next: String, replacing expected: String, ledger: Data?) throws {
        guard try read() == ledger, try readRules() == expected else { throw Problem.changed }
        try store(Data(next.utf8), at: rules)
    }

    /// 사용자가 전체 삭제 또는 복원을 확인했다. 새 원장에 이전 규칙이 적용되지 않게 먼저 비운다.
    func replaceAll(_ next: Data) throws {
        let previous = try read(rules)
        if previous != nil { try FileManager.default.removeItem(at: rules) }
        do {
            try overwrite(next)
        } catch {
            if let previous { try store(previous, at: rules) }
            throw error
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
