import Foundation
import Observation
import Shared

/// 앱이 쥔 기록. 파일에 쓰는 데 성공한 뒤에만 화면을 바꾼다.
///
/// 공용 코어의 타입은 이 파일과 이름에 `Core`가 붙은 파일에서만 다룬다.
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
    private(set) var today = LocalDay.today
    private(set) var isSaving = false

    @ObservationIgnored private(set) var ledger = LedgerModel.empty
    @ObservationIgnored private var saved: Data?
    @ObservationIgnored private let file: LedgerFile

    private static var empty: Ledger {
        Ledger(records: [], expenses: [], bankPlans: [], goals: [], tasks: [], spaces: [], ideaPauses: [:], holdings: [])
    }

    init(file: LedgerFile = LedgerFile()) {
        self.file = file
    }

    /// 앱을 열거나 다시 돌아올 때, 날짜가 바뀔 때 부른다.
    func reload() async {
        let before = saved
        do {
            let data = try await file.read()
            // 읽는 사이에 저장했다면 방금 저장한 내용이 더 새것이다.
            guard !isSaving, saved == before else { return }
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
    }

    /// 기록을 고쳐 저장한다. 하지 못하면 화면에 보여 줄 까닭을 돌려준다.
    func save(_ change: (Ledger) throws -> Ledger) async -> String? {
        guard phase == .ready, !isSaving else { return "아직 저장할 수 없어요. 잠시 뒤에 다시 시도해 주세요." }
        let next: Ledger
        do {
            next = try change(ledger)
        } catch {
            return Self.reason(error)
        }
        let data = Data(LedgerFormat.shared.encode(ledger: next).utf8)
        guard data != saved else { return nil }
        isSaving = true
        defer { isSaving = false }
        do {
            try await file.write(data, replacing: saved)
        } catch LedgerFile.Problem.changed {
            return "기록이 다른 곳에서 바뀌었어요. 앱을 닫았다 열고 다시 시도해 주세요."
        } catch {
            return "저장하지 못했어요. 저장 공간을 확인하고 다시 시도해 주세요."
        }
        ledger = next
        saved = data
        refresh()
        return nil
    }

    private func refresh() {
        // 날짜가 그대로면 건드리지 않는다. 값을 넣기만 해도 열린 입력 화면이 다시 그려진다.
        if today != LocalDay.today { today = LocalDay.today }
        book = RecordBook(ledger, today: today)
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
