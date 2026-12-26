import Foundation

/// 기록 파일 하나를 읽고 쓴다. 내용의 뜻은 모른다.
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

    init(folder: URL = LedgerFile.standardFolder) {
        self.folder = folder
        file = folder.appending(path: Self.name, directoryHint: .notDirectory)
    }

    /// 저장한 적이 없으면 `nil`이다. 읽지 못한 것과 없는 것을 구분해야 기록을 빈 파일로 덮지 않는다.
    func read() throws -> Data? {
        do {
            return try Data(contentsOf: file)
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
        // 만들 때 등급을 주면 새로 생긴 상위 폴더에도 붙으므로 만든 뒤에 이 폴더에만 준다.
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: folder.path(percentEncoded: false))
        // 파일은 저장할 때마다 새로 바뀌어 표시가 지워지므로 폴더에 표시한다. 표시하지 못하면 쓰지 않는다.
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        var target = folder
        try target.setResourceValues(values)
        try next.write(to: file, options: [.atomic, .completeFileProtection])
    }
}
