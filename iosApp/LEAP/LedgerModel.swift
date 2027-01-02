import Foundation
import Observation
import Shared

/// 앱이 쥔 기록. 파일에 쓰는 데 성공한 뒤에만 화면을 바꾼다.
///
/// 공용 코어의 타입은 이 파일, 이름에 `Core`가 붙은 파일, `Conversation`, `PaymentReader`에서만 다룬다.
@MainActor
@Observable
final class LedgerModel {
    enum Phase: Sendable {
        case loading, ready
        /// 휴대폰이 잠겨 있어 파일을 아직 열 수 없다.
        case locked
        /// 파일이 있지만 읽지 못했다. 이 상태에서는 아무것도 쓰지 않는다.
        case unreadable
    }

    private(set) var phase = Phase.loading
    private(set) var book = RecordBook()
    private(set) var rules = RuleBoard()
    private(set) var localWork: [DeviceWork] = []

    func measure(_ task: String, since start: ContinuousClock.Instant, route: String = "기기 계산") {
        guard !isExample else { return }
        localWork.insert(DeviceWork(task: task, route: route, elapsed: ContinuousClock.now - start), at: 0)
        localWork = Array(localWork.prefix(12))
    }
    private(set) var today = LocalDay.today
    /// 넘겨 본 달의 달력. 기록이 바뀌면 버린다.
    @ObservationIgnored var months: [Int: CalendarMonth] = [:]
    private(set) var isSaving = false
    /// 둘러보는 예시의 이름(`Scenario`). 없으면 내 기록이다.
    private(set) var scenario: String?
    var isExample: Bool { scenario != nil }
    /// 기록을 통째로 바꾼 횟수. 예시를 시작하거나 끝낼 때, 백업을 되살리거나 모두 지울 때마다 커진다.
    private(set) var run = 0
    /// 앱을 켠 뒤에 바꾼 일. 최근 것부터 50건까지이고 파일에는 남기지 않는다.
    private(set) var events: [String] = []
    /// 내 기록이나 날짜가 바뀔 때마다 커진다. 알림을 다시 예약할 때 쓴다.
    private(set) var revision = 0
    /// 예시의 알림 전체 스위치. 예시를 시작할 때마다 켜진다.
    var exampleReminders = true
    /// 예시의 아침 살펴보기. 예시를 시작할 때마다 꺼진다.
    var exampleMorning = false
    /// 예시에서 준비한 혜택 서류와 신청 여부. 저장하지 않는다.
    var documents: Set<String> = []
    var hasApplied = false

    /// 마지막으로 기록을 바꾼 일. 번호는 바꿀 때마다 하나씩 커진다. 되돌리기가 제 일의 앞뒤를 아는 데 쓴다.
    struct Change {
        let number: Int
        let before: Ledger
        let after: Ledger
    }

    @ObservationIgnored private(set) var lastChange: Change?
    @ObservationIgnored private var ruleLoad = 0
    @ObservationIgnored private var ruleSnapshot: LedgerFile.RuleSnapshot?
    @ObservationIgnored private(set) var ledger = LedgerModel.empty
    @ObservationIgnored private var saved: Data?
    @ObservationIgnored private let file: LedgerFile

    static var empty: Ledger {
        Ledger(records: [], expenses: [], bankPlans: [], goals: [], tasks: [], spaces: [], ideaPauses: [:], holdings: [], savingsGuard: nil)
    }

    init(file: LedgerFile = LedgerFile()) {
        self.file = file
    }

    /// 앱을 열거나 다시 돌아올 때, 날짜가 바뀔 때 부른다. 예시를 보는 동안에는 내 기록을 읽지 않는다.
    func reload() async {
        guard !isExample else { return }
        let before = saved
        do {
            let data = try await file.read()
            // 읽는 사이에 저장했다면 방금 저장한 내용이 더 새것이다.
            guard !isSaving, !isExample, saved == before else { return }
            if phase != .ready || data != saved {
                ledger = try data.map(Self.decode) ?? Self.empty
                saved = data
            }
            phase = .ready
        } catch LedgerFile.Problem.locked {
            // 이미 읽은 기록은 그대로 둔다. 잠금 화면 위로는 앱이 보이지 않는다.
            if phase != .ready { phase = .locked }
        } catch {
            phase = .unreadable
        }
        refresh()
        if phase == .ready, !isSaving, !isExample { await refreshRules() }
    }

    /// 기록을 고쳐 저장한다. 하지 못하면 화면에 보여 줄 까닭을 돌려준다. `event`는 저장한 뒤에 활동 기록에 적는 말이다.
    func save(_ event: String, _ change: (Ledger) throws -> Ledger) async -> String? {
        guard phase == .ready, !isSaving else { return "아직 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요." }
        let next: Ledger
        do {
            next = try change(ledger)
        } catch {
            return Self.reason(error)
        }
        // 예시에서 바꾼 내용은 저장하지 않는다.
        guard !isExample else {
            if next != ledger { apply(next, event) }
            refresh()
            return nil
        }
        let data = Data(LedgerFormat.shared.encode(ledger: next).utf8)
        guard data != saved else { return nil }
        isSaving = true
        defer { isSaving = false }
        do {
            try await file.write(data, replacing: saved)
        } catch LedgerFile.Problem.changed {
            Task { await reload() }
            return "다른 곳에서 기록이 바뀌어 최신 내역을 불러왔어요. 확인하고 다시 시도해 주세요."
        } catch {
            return "변경 사항을 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
        }
        saved = data
        apply(next, event)
        refresh()
        await refreshRules()
        return nil
    }

    /// 앱을 열고 원장을 바꿀 때만 점검한다. 예시와 내 기록은 섞지 않는다.
    private func refreshRules() async {
        ruleLoad += 1
        let request = ruleLoad
        let generation = run
        do {
            var snapshot = try await file.ruleSnapshot(ledger: saved)
            guard request == ruleLoad, generation == run, phase == .ready else { return }
            let start = ContinuousClock.now
            let result = RuleBoard(raw: snapshot.raw, ledger: ledger, today: today)
            if result.error.isEmpty { measure("규칙과 급여일 점검", since: start) }
            if result.error.isEmpty, result.raw != snapshot.raw {
                snapshot = try await file.writeRules(result.raw, replacing: snapshot, ledger: saved)
            }
            guard request == ruleLoad, generation == run, phase == .ready else { return }
            ruleSnapshot = snapshot
            rules = result
        } catch {
            guard request == ruleLoad, generation == run, phase == .ready else { return }
            ruleSnapshot = nil
            rules = RuleBoard()
            rules.error = "규칙을 갱신하지 못했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 열어 주세요."
        }
    }

    func changeRule(_ change: RuleBoard.Change) async -> String? {
        guard phase == .ready, !isSaving, !isExample, let previous = ruleSnapshot,
              previous.raw == rules.raw, let next = rules.applying(change) else {
            return "지금은 적용할 수 없어요. 규칙을 다시 확인해 주세요."
        }
        let result = RuleBoard(raw: next, ledger: ledger, today: today)
        guard result.error.isEmpty else { return result.error }
        ruleLoad += 1
        isSaving = true
        defer { isSaving = false }
        do {
            ruleSnapshot = try await file.writeRules(result.raw, replacing: previous, ledger: saved)
        } catch LedgerFile.Problem.changed {
            Task { await reload() }
            return "다른 곳에서 기록이 바뀌었어요. 새로 불러온 규칙을 확인해 주세요."
        } catch {
            return "규칙을 저장하지 못했어요. 기기 잠금과 저장 공간을 확인해 주세요."
        }
        rules = result
        switch change {
        case .add: record("자동 점검 규칙 추가")
        case .remove: record("자동 점검 규칙 삭제")
        }
        return nil
    }

    /// 기록을 바꾸고 활동 기록에 남긴다. `save`에서만 부른다.
    private func apply(_ next: Ledger, _ event: String) {
        lastChange = Change(number: (lastChange?.number ?? 0) + 1, before: ledger, after: next)
        ledger = next
        record(event)
    }

    /// 직접 적은 기록을 통째로 바꾼다. 백업을 되살리거나 모두 지울 때만 쓰고, 읽지 못한 파일도 덮는다.
    /// 되돌릴 수 없으므로 사용자가 확인한 뒤에만 부른다.
    func replaceEverything(with next: Ledger) async -> Bool {
        guard !isExample, !isSaving else { return false }
        isSaving = true
        defer { isSaving = false }
        let data = Data(LedgerFormat.shared.encode(ledger: next).utf8)
        do {
            try await file.replaceAll(data)
        } catch {
            return false
        }
        ledger = next
        saved = data
        run += 1
        events = []
        localWork = []
        ruleSnapshot = nil
        rules = RuleBoard()
        phase = .ready
        refresh()
        await refreshRules()
        return true
    }

    // MARK: 예시

    /// 내 기록은 그대로 두고 지어낸 기록을 보여 준다.
    func startExample(_ name: String) {
        guard phase == .ready, !isSaving, let example = Self.example(name) else { return }
        scenario = name
        ledger = example
        clearExample()
        refresh()
    }

    /// 내 기록으로 돌아온다.
    func resumeLive() async {
        guard isExample else { return }
        scenario = nil
        clearExample()
        saved = nil
        phase = .loading
        await reload()
    }

    private func clearExample() {
        run += 1
        events = []
        rules = RuleBoard()
        ruleSnapshot = nil
        localWork = []
        exampleReminders = true
        exampleMorning = false
        documents = []
        hasApplied = false
    }

    /// 활동 기록에 남긴다. 저장에 성공한 뒤에만 부른다.
    func record(_ event: String) {
        events = Array(([event] + events).prefix(50))
    }

    private func refresh() {
        // 날짜가 그대로면 건드리지 않는다. 값을 넣기만 해도 열린 입력 화면이 다시 그려진다.
        let day = isExample ? Self.exampleDay : LocalDay.today
        if today != day { today = day }
        months = [:]
        book = RecordBook(ledger, today: today, isExample: isExample)
        if !isExample { revision += 1 }
    }

    private static func decode(_ data: Data) throws -> Ledger {
        guard let text = String(data: data, encoding: .utf8) else { throw CocoaError(.fileReadCorruptFile) }
        return try LedgerFormat.shared.decode(raw: text)
    }

    /// 공용 코어가 사용자에게 보여 주려고 만든 문구만 화면에 쓴다.
    private static func reason(_ error: any Error) -> String {
        let problem = (error as NSError).userInfo["KotlinException"] as? LedgerProblem
        return problem?.message ?? "기록을 고치지 못했어요. 적은 내용을 확인해 주세요."
    }
}
