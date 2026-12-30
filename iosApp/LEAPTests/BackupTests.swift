import Foundation
import Testing
@testable import LEAP

/// 안드로이드와 함께 쓰는 파일 형식과, 되살리고 지운 뒤의 기록을 본다. 임시 폴더를 함께 쓰므로 차례로 돌린다.
@MainActor
@Suite(.serialized)
struct BackupTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private var path: URL { folder.appending(path: "ledger.json") }
    private let password = "우리집 비상금 2026"

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    /// 백업에서 꺼낸 기록이 화면의 값까지 그대로 오는지 본다.
    private func expectFixedRecords(_ model: LedgerModel) {
        #expect(model.counts.map(\.name) == ["구독과 고정비", "자산"])
        #expect(model.book.expenses.map(\.title) == ["넷플릭스"] && model.book.expenses.first?.price == "13,500원")
        #expect(model.expenseDraft("netflix")?.day == "12")
        #expect(model.book.assets.map(\.name) == ["비상금"] && model.book.assets.first?.price == "3,000,000원")
    }

    // MARK: 파일 형식

    /// 같은 솔트와 논스로 같은 바이트를 만들면 서로 만든 파일을 열 수 있다.
    @Test func writesTheSameBytesAsAndroid() async throws {
        #expect(try await BackupFile.open(Fixed.file, password: password) == Fixed.content)
        let sealed = try await BackupFile.seal(Fixed.content, password: password, salt: Data(0..<16), nonce: Data(0x20...0x2B))
        #expect(sealed == Fixed.file)
    }

    @Test func opensWithTheSameHangulHoweverItWasTyped() async throws {
        let apart = password.decomposedStringWithCanonicalMapping
        #expect(Array(apart.utf8) != Array(password.utf8))
        #expect(try await BackupFile.open(Fixed.file, password: apart) == Fixed.content)
    }

    @Test func neverRepeatsAFileAndRefusesAShortPassword() async throws {
        let first = try await BackupFile.seal("내용", password: password)
        #expect(try await BackupFile.open(first, password: password) == "내용")
        #expect(try await BackupFile.seal("내용", password: password) != first)
        await #expect(throws: CocoaError.self) { try await BackupFile.seal("내용", password: "1234567") }
    }

    @Test func tellsAWrongPasswordFromAnotherFile() async throws {
        await #expect(throws: BackupFile.Problem.locked) { try await BackupFile.open(Fixed.empty, password: "우리집 비상금 2027") }
        // 솔트, 논스, 암호문, 태그 가운데 하나만 바뀌거나 끝이 잘려도 열지 않는다.
        for index in [13, 30, 45, Fixed.empty.count - 1] {
            var damaged = Fixed.empty
            damaged[index] ^= 1
            await #expect(throws: BackupFile.Problem.locked, "\(index)") { try await BackupFile.open(damaged, password: password) }
        }
        await #expect(throws: BackupFile.Problem.locked) { try await BackupFile.open(Fixed.empty.dropLast(), password: password) }

        // 반복 횟수를 꾸며 휴대폰을 멈추게 할 수 없다.
        var slow = Fixed.empty
        slow[8] = 0x7F
        for other in [slow, Data(), Data("LEAPBK01".utf8), Data(count: 4_000), Fixed.empty.dropFirst(), Fixed.empty.prefix(55)] {
            await #expect(throws: BackupFile.Problem.notBackup) { try await BackupFile.open(other, password: password) }
        }
    }

    @Test func refusesANewerFormat() async {
        await #expect(throws: BackupFile.Problem.newer) { _ = try await LedgerModel.openBackup(Fixed.newer, password: password) }
        #expect(BackupFile.Problem.newer.text == "이 버전에서 읽을 수 없는 백업이에요. LEAP을 업데이트한 뒤 다시 시도해 주세요.")
    }

    // MARK: 비밀번호 정하기

    @Test func asksForThePasswordTwiceWithoutPassingItOn() {
        var draft = BackupDraft(password: "1234567")
        #expect(draft.questions.map(\.key) == ["password", "again"] && !draft.questions[0].isReady && draft.questions[0].answer == nil)
        draft.password = password
        #expect(draft.questions[0].isReady && draft.questions[0].answer == "정했어요")
        var trail = StepTrail().begun(draft.questions).passing("password", draft.questions)
        #expect(trail.current(draft.questions) == "again")

        // 앞부분이 맞는 동안에는 틀렸다고 하지 않는다.
        draft.again = "우리집"
        #expect(draft.questions[1].problem == nil && draft.questions[1].isMissing && !draft.isSame)
        draft.again = "우리 집"
        #expect(draft.questions[1].problem == "앞에 적은 비밀번호와 달라요." && !draft.isSame)
        draft.again = password
        #expect(draft.isSame && draft.questions.allSatisfy(\.isReady) && !"\(draft.questions)".contains(password))
        trail = trail.passing("again", draft.questions)
        #expect(trail.current(draft.questions).isEmpty)

        // 비밀번호를 고치면 한 번 더 적기 전에는 잠글 수 없다. 확인 화면에서 그 질문을 다시 열 수 있다.
        draft.password = "내년 여름 휴가 2027"
        #expect(!draft.isSame && draft.questions.first(where: \.isMissing)?.key == "again")
        trail = trail.going(to: "again")
        #expect(trail.current(draft.questions) == "again")
        draft.again = draft.password
        #expect(trail.passing("again", draft.questions).current(draft.questions).isEmpty)
    }

    // MARK: 되살리기와 지우기

    @Test func showsWhatIsInsideBeforeReplacing() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "melon", amount: "7900", day: "1")) == nil)
        let day = LocalDay.text(LocalDay.day(of: Date(timeIntervalSince1970: 1_797_000_000)))

        let fixed = try await LedgerModel.openBackup(Fixed.file, password: password)
        #expect(fixed.made == day && fixed.summary == "구독과 고정비 1건 · 자산 1건" && !fixed.hasDetected)
        let empty = try await LedgerModel.openBackup(Fixed.empty, password: password)
        #expect(empty.made == day && empty.summary.isEmpty && !empty.hasDetected)
        #expect(model.book.expenses.map(\.id) == ["melon"])

        let before = model.revision
        #expect(await model.restore(fixed))
        expectFixedRecords(model)
        #expect(model.revision > before && model.events.isEmpty)
        #expect(await open().book == model.book)
    }

    /// 안드로이드가 감지한 내역은 옮기지 않지만, 있다는 것은 알리고 나머지는 모두 되살린다.
    @Test func restoresAnAndroidBackupWithDetectedPayments() async throws {
        let model = await open()
        let backup = try await LedgerModel.openBackup(Fixed.detected, password: password)
        #expect(backup.summary == "구독과 고정비 1건 · 입출금 일정 1건 · 목표 1건 · 감지한 내역 4건" && backup.hasDetected)
        #expect(await model.restore(backup))
        #expect(model.counts.map { "\($0.name) \($0.count)" } == ["구독과 고정비 1", "입출금 일정 1", "목표 1"])
        #expect(model.expenseDraft("netflix")?.reminds == true)
        #expect(model.book.plans.map(\.title) == ["여행 적금"])
        #expect(await open().counts == model.counts)
    }

    @Test func aBackupMadeHereOpensOnAnotherPhone() async throws {
        let model = await open()
        #expect(try await model.restore(LedgerModel.openBackup(Fixed.detected, password: password)))
        let file = try await model.exportBackup(password: password)
        #expect(file.lastPathComponent.wholeMatch(of: /LEAP-\d{4}-\d{2}-\d{2}\.leapbackup/) != nil)

        let data = try await BackupFile.read(file)
        BackupFile.discard()
        #expect(!FileManager.default.fileExists(atPath: file.path(percentEncoded: false)))
        let opened = try await LedgerModel.openBackup(data, password: password)
        #expect(!opened.hasDetected && opened.made == LocalDay.text(model.today))

        let other = LedgerModel(file: LedgerFile(folder: folder.appending(path: "other", directoryHint: .isDirectory)))
        await other.reload()
        #expect(await other.restore(opened))
        #expect(other.book == model.book && other.counts == model.counts)
    }

    @Test func readsOnlyBackupFiles() async throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let photo = folder.appending(path: "사진.leapbackup")
        await #expect(throws: CocoaError.self) { try await BackupFile.read(photo) }
        try Data("사진 파일".utf8).write(to: photo)
        await #expect(throws: BackupFile.Problem.notBackup) { try await BackupFile.read(photo) }
        try Fixed.file.write(to: photo)
        #expect(try await BackupFile.read(photo) == Fixed.file)
    }

    @Test func anUnreadableLedgerCanBeRestoredOrErased() async throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data("{".utf8).write(to: path)
        let model = await open()
        #expect(model.phase == .unreadable)
        await #expect(throws: CocoaError.self) { try await model.exportBackup(password: password) }
        #expect(try Data(contentsOf: path) == Data("{".utf8))
        #expect(try await model.restore(LedgerModel.openBackup(Fixed.file, password: password)))
        #expect(model.phase == .ready)
        expectFixedRecords(model)

        try Data("{".utf8).write(to: path)
        let broken = await open()
        let settings = try #require(UserDefaults(suiteName: UUID().uuidString))
        settings.set("DARK", forKey: "mode")
        #expect(broken.phase == .unreadable)
        #expect(await broken.eraseEverything(settings: settings))
        #expect(broken.phase == .ready && broken.counts.isEmpty && settings.string(forKey: "mode") == nil)
        #expect(await open().counts.isEmpty)
    }

    /// 예시를 보는 동안에는 지어낸 기록을 담거나 내 기록을 바꾸지 않는다.
    @Test func leavesMyRecordsAloneWhileShowingAnExample() async throws {
        let model = await open()
        let backup = try await LedgerModel.openBackup(Fixed.file, password: password)
        #expect(await model.restore(backup))
        let before = try Data(contentsOf: path)
        model.startExample(try #require(LedgerModel.examples.first?.id))
        await #expect(throws: CocoaError.self) { try await model.exportBackup(password: password) }
        #expect(await model.restore(backup) == false)
        let settings = try #require(UserDefaults(suiteName: UUID().uuidString))
        #expect(await model.eraseEverything(settings: settings) == false)
        #expect(try Data(contentsOf: path) == before)
        await model.resumeLive()
        expectFixedRecords(model)
    }
}

/// 두 앱이 함께 열어야 하는 파일. 이름과 금액은 지어낸 값이고 비밀번호는 모두 같다.
private enum Fixed {
    static let content = #"""
        {"version":1,"made":1797000000000,"ledger":"{\"version\":7,\"records\":[],\"expenses\":[{\"id\":\"netflix\",\"name\":\"넷플릭스\",\"amount\":13500,\"day\":12,\"fixed\":false,\"remind\":false}],\"bankPlans\":[],\"goals\":[],\"tasks\":[],\"spaces\":[],\"ideaPauses\":{},\"assets\":[{\"id\":\"safe\",\"kind\":\"SAVINGS\",\"name\":\"비상금\",\"history\":{\"2026-12\":3000000},\"checkedDay\":20813,\"remind\":false}]}"}
        """#

    /// 솔트와 논스를 차례로 이어지는 수로 정해 `content`를 잠근 파일.
    static let file = decode("""
        TEVBUEJLMDEACSfAAAECAwQFBgcICQoLDA0ODyAhIiMkJSYnKCkqK1lTp5CtLdoZ84sesyhUAYJdjZO+8sqBwFyUAVA3HfNk+8LE3xr7nmHlDXiiNnbIAFSa
        ZoMF0LXqpXZeWDcSPNmdwRuC1ILHXZAqG7gkjbVADeJEr1QH0Yht5hAu0puJEflG2Sx4Ea7XM38SS5/Sk+jUgQl6jnXAMy61WtRiLl1Fdtep5cV5dqQArpHp
        oUpCGp28WhRoe3JZh7snSKdS4q0dQkHssTc66SgpaqJsGexf+Xf937YKFwbr/Et98/NU41ivmErVDzNZwxM0KnRjQ+EQNqgyc3wpBG5/OP83Cji0CjQAGvln
        Gp7Fag4LjVz+dFY2KCA56V97bMGEv2CmvkF4YtKb82A8kzauzQgf5H7U6P3tN8IzR9MYGV0uimZk9Ix59WWEWHWG217BFZJLArkvKw/DolPArE0nYRpa+aIk
        29jnx8Jzdg0qExkR2cYjzNr+L6mM8FaYYXAteIkHuZpY6JaZlK7claPhpxrWLWd4rHBD+aE95BsOTt9O/XG8pSsxo/ZtALCoTa3moUMufWi9tyW7d/Gjhi5X
        b7BauJOKPYbKLX9e1d+0DDIa6lWeRv8IPdhi
        """)

    /// 안드로이드 앱이 만든 파일. 감지한 결제 세 건과 입출금 한 건이 들어 있다.
    static let detected = decode("""
        TEVBUEJLMDEACSfADiBJhPFRKzsOvyR7AqvV70YEZS1frpV1jI9KbJVRcTVmWRuaO6x0iy0TmEf6Hdv4jTI7EQbpm36ow8003tWnztsjLd9YaWCQLecwgH+x
        Q+4SdHXrp38p8ffhNmgX5rHkIOLlFFXRX2QARRNaLgT0FJ5eSPGnlv+5YQ82/TYAdoDw0jVGw26fW+eiLrsh07Xq4jW2EI0Qna1uAwhkfSqcv+CA/7s5az8h
        TCUA8PhXaZbaTMRtpfphiGmqKNjmPswSA6EbHiR06vzLrUnDLd+ctF6RPpuT3fR46eZPDtif008NcWPf4LlMhXPJXkxMkKeZN1LmPnB7yUB4Gvhb4T4ovEU9
        fNxtPsKu595brIzDlACG2sL2o/9l9KV/i0gCxdRV67vvFNNPJLC5oVPlQTlJOZLqXOdsh7Z6w2jRSm92QpkXeO8F6457pBF74CuBMBbL+jcP5YozX3hH17nh
        kArdLkeNiaoTEikYTa4jqh/x9cQWjoKKlpFBFVJqFGi+COfKx1DCJURfNPumNFOAEOKqPuqWVJtjmNWvt8VV+F16DPLuAv9rAsNYRZS+NCa0NcE2xmYxDyO1
        ANU6lxzLCEZbWh560rcRouQKpIuvViqyb7GAnn6bz1usiLOx0J9ocb0s4vfgGhlU4mBFWHcrDqRlNMIzbsDB56t5nCd6roZRn0yPRKurEabTSg/1fz1mU9Nz
        ps+918usmwTGStXbF0bhz02t+Rl0fzJg+XYw4QCv7Cc5xuG6bMWMiwLjBuLwq99FF390OUQGt0ry03tfHk4FwzoA1Qzz2MMafN3VgM3DUX5AYv2V4cRtVAGP
        bZ1kDzMeOIbswb0I37julusuNeSYDUIMjs+J06cU1q/LrOkiY0T6/cUAiEThYqo0MlAw2Oo1sY801xubgF8WOdbfG+x80x35dK5NOngmFpD8/QXKSVEaN+Ye
        VKiTseaKDvmlQN0oAwt235F3o2yrQkIV/A/O1g+VWzMT3g7Zn+5xdrofQMMT5l5qCNtHOEdSIXpBW9RJZZB2exQAEbHADoVXlqWcCDRwTlxPRDQJM3HiRkGp
        SwIr4VLoOlG4hyXL3l8jqlw3nebQSiH0qQxqvVEwpkr0Dgj21SXxOU0Aj9nEbZNEuwGIvK4ezmuMElDGrCubUKRmrPy9KJ0nWRLnhGRDEufVOl4t3SgXlpp6
        11KH0cown90Eh4p7AoeTWG3XbYuMNB0eNW2r5ydM6UZRVO77Iv9RWnCT1YVX5meadYMTj9sOfNfGH9qn1RKWjNJ96vUyo5Bh0K1f3HyF4P+q0Rhnj4isu69E
        P7ZyiPLYKhVP5hO43B8nd1VIDQrKBaE3ffInAQpBeOtGd1g90Tkg+icOxUZ6dLuux08fXGdtrOhmR4VimWGr95e0nM052Q3xU7H8a48k3GP3JUnCf9Ii7qnh
        uEEgYaFfSXVVln5b9wuHCTPBLpMkQpqwQ/a+sPAMYboRh6OpYc4ifYKYwNoyVFqrjrNIMMWTF0nbqzPYpXw7JBnQDgT7Y1/f9xJAEfN9INbSwrYBFZZhlnUO
        vqueBwBee37gW3LCY1U4bgoAYB5rVsJlnWgfOFWQQWUxJSwT9mGBRB+a8wAgjiDf7TthGghoRHK7ljJwHQ/Emc1kANyZnMVf
        """)

    /// 다음 버전의 형식.
    static let newer = decode("TEVBUEJLMDEAAYagAAECAwQFBgcICQoLDA0ODyAhIiMkJSYnKCkqK0rpXiQQOzd6iwKRddmzHJ35W7cNNYw/GhWtN6Ylqjd6pWRHJV0Xkk5Lm3Ppx3O5qZUJAJIxrVbmSIl7dquY/YA=")
    /// 기록이 없고 반복 횟수가 다른 파일.
    static let empty = decode("TEVBUEJLMDEAAYagAAECAwQFBgcICQoLDA0ODyAhIiMkJSYnKCkqK0rpXiQQOzd6iwKRdtmzHJ35W7cNNYw/GhWtN6Ylqjd6pWRHJV0Xkk5Lm3Ppx3O5qdLATCMwDHkZOync0IShT4U=")

    private static func decode(_ text: String) -> Data {
        Data(base64Encoded: text, options: .ignoreUnknownCharacters) ?? Data()
    }
}
