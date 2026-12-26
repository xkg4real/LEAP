import Foundation
import Testing
@testable import LEAP

struct LedgerFileTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private let first = Data("처음".utf8)
    private let second = Data("다음".utf8)

    @Test func missingFileIsNotAnError() async throws {
        #expect(try await LedgerFile(folder: folder).read() == nil)
    }

    @Test func readsWhatItWrote() async throws {
        let file = LedgerFile(folder: folder)
        try await file.write(first, replacing: nil)
        try await file.write(second, replacing: first)
        #expect(try await LedgerFile(folder: folder).read() == second)
    }

    /// 화면이 본 적 없는 내용을 덮으면 기록이 사라진다.
    @Test func refusesToReplaceUnseenContent() async throws {
        let file = LedgerFile(folder: folder)
        try await file.write(first, replacing: nil)
        for expected in [nil, second] {
            await #expect(throws: LedgerFile.Problem.changed) { try await file.write(second, replacing: expected) }
        }
        #expect(try await file.read() == first)
    }

    /// 저장할 때마다 파일이 새로 바뀌어도 백업에서 빠져 있어야 한다.
    @Test func staysOutOfBackups() async throws {
        let file = LedgerFile(folder: folder)
        try await file.write(first, replacing: nil)
        try await file.write(second, replacing: first)
        let fresh = URL(filePath: folder.path(percentEncoded: false), directoryHint: .isDirectory)
        #expect(try fresh.resourceValues(forKeys: [.isExcludedFromBackupKey]).isExcludedFromBackup == true)
    }
}
