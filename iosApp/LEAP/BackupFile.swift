import CommonCrypto
import CryptoKit
import Foundation

/// 비밀번호로 잠근 백업 파일. 안드로이드의 `BackupFile.kt`와 같은 바이트를 만들므로 한쪽을 바꾸면 다른 쪽도 바꾼다.
///
/// 표시 8바이트, 반복 횟수 4(빅 엔디언), 솔트 16, 논스 12, AES-256-GCM 암호문, 태그 16. 앞의 40바이트도 함께 인증한다.
/// 키를 만드는 계산과 파일 읽기가 화면을 멈추지 않게 모두 메인 밖에서 한다.
enum BackupFile {
    enum Problem: Error {
        case notBackup
        /// 비밀번호가 다르거나 파일이 바뀌었다. 둘은 구별할 수 없다.
        case locked
        /// 이 버전이 모르는 형식이다.
        case newer
    }

    static let minPassword = 8
    static let maxPassword = 100
    private static let maxBytes = 5 * 1024 * 1024
    private static let mark = Data("LEAPBK01".utf8)
    private static let rounds: UInt32 = 600_000

    // MARK: 잠그고 열기

    /// `salt`와 `nonce`는 시험에서만 넘긴다.
    @concurrent
    static func seal(_ content: String, password: String, salt: Data = random(16), nonce: Data = random(12)) async throws -> Data {
        // 화면이 먼저 막지만, 짧은 비밀번호로 잠근 파일이 만들어지지 않게 여기서도 거절한다. 안드로이드와 같이 UTF-16으로 센다.
        guard password.utf16.count >= minPassword else { throw CocoaError(.coderInvalidValue) }
        var head = mark
        withUnsafeBytes(of: rounds.bigEndian) { head.append(contentsOf: $0) }
        head.append(salt)
        head.append(nonce)
        let box = try AES.GCM.seal(
            Data(content.utf8), using: key(password, salt, rounds), nonce: AES.GCM.Nonce(data: nonce), authenticating: head
        )
        return head + box.ciphertext + box.tag
    }

    @concurrent
    static func open(_ data: Data, password: String) async throws -> String {
        guard isBackup(data) else { throw Problem.notBackup }
        // 잘라 낸 Data는 첫 번호가 0이 아닐 수 있다.
        let bytes = [UInt8](data)
        let rounds = bytes[8..<12].reduce(UInt32(0)) { $0 << 8 | UInt32($1) }
        // 꾸며 낸 파일이 휴대폰을 오래 붙잡지 못하게 한다.
        guard (100_000...2_000_000).contains(rounds) else { throw Problem.notBackup }
        let key = try key(password, Data(bytes[12..<28]), rounds)
        do {
            // 논스, 암호문, 태그가 이어져 있어 28번째부터가 CryptoKit의 combined 형식과 같다.
            let plain = try AES.GCM.open(AES.GCM.SealedBox(combined: bytes[28...]), using: key, authenticating: bytes[..<40])
            guard let text = String(data: plain, encoding: .utf8) else { throw Problem.newer }
            return text
        } catch CryptoKitError.authenticationFailure {
            throw Problem.locked
        }
    }

    private static func isBackup(_ data: Data) -> Bool {
        (56...maxBytes).contains(data.count) && data.starts(with: mark)
    }

    private static func random(_ count: Int) -> Data {
        Data((0..<count).map { _ in UInt8.random(in: .min ... .max) })
    }

    private static func key(_ password: String, _ salt: Data, _ rounds: UInt32) throws -> SymmetricKey {
        // 자판에 따라 한글이 다르게 조합되므로 NFC로 맞추고, 안드로이드와 같이 Base64 글자로 바꿔 쓴다.
        let plain = Data(password.precomposedStringWithCanonicalMapping.utf8).base64EncodedString()
        var key = [UInt8](repeating: 0, count: 32)
        let status = CCKeyDerivationPBKDF(
            CCPBKDFAlgorithm(kCCPBKDF2), plain, plain.utf8.count, [UInt8](salt), salt.count,
            CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), rounds, &key, 32
        )
        guard status == kCCSuccess else { throw CocoaError(.coderInvalidValue) }
        return SymmetricKey(data: key)
    }

    // MARK: 파일 앱과 주고받기

    /// 저장할 위치를 고르는 동안만 두는 폴더.
    private static let folder = URL.temporaryDirectory.appending(path: "Backup", directoryHint: .isDirectory)

    /// 잠근 내용을 임시 파일로 적는다. 시스템이 고른 위치로 옮긴 뒤나 그만둔 뒤에 `discard`로 지운다.
    @concurrent
    static func export(_ content: String, password: String, name: String) async throws -> URL {
        let data = try await seal(content, password: password)
        discard()
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let file = folder.appending(path: name, directoryHint: .notDirectory)
        try data.write(to: file, options: [.atomic, .completeFileProtection])
        return file
    }

    static func discard() {
        try? FileManager.default.removeItem(at: folder)
    }

    /// 파일 앱에서 고른 파일을 읽는다. 백업이 아니면 거절한다.
    @concurrent
    static func read(_ url: URL) async throws -> Data {
        // 고른 파일은 이 사이에만 열 수 있다.
        let isScoped = url.startAccessingSecurityScopedResource()
        defer { if isScoped { url.stopAccessingSecurityScopedResource() } }
        var result = Result<Data, any Error>.failure(CocoaError(.fileReadUnknown))
        // 클라우드에만 있는 파일은 내려받은 뒤에 읽는다.
        NSFileCoordinator().coordinate(readingItemAt: url, error: nil) { url in
            result = Result {
                let file = try FileHandle(forReadingFrom: url)
                defer { try? file.close() }
                // 엉뚱하게 큰 파일을 골라도 메모리를 다 쓰지 않는다.
                return try file.read(upToCount: maxBytes + 1) ?? Data()
            }
        }
        let data = try result.get()
        guard isBackup(data) else { throw Problem.notBackup }
        return data
    }
}
