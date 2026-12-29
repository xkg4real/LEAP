import Foundation
import Observation
import Shared

/// 처음 안내의 카드 한 장. 글은 공용 코어의 `Guide`에서 온다.
struct GuideCardStep: Equatable, Sendable {
    /// 누를 곳의 이름과 누르면 생기는 일. 이어 읽으면 한 문장이 된다.
    struct Tip: Equatable, Sendable {
        let press: String
        let result: String
    }

    let tab: AppTab
    let title: String
    let tips: [Tip]
    let note: String?
    /// 지금 보는 탭을 넣어 몇 곳을 봤는지.
    let count: Int
    /// 다섯 곳을 모두 봤다. 단추가 `시작하기`로 바뀐다.
    let isLast: Bool

    static let total = AppTab.allCases.count
    /// "1/5"를 소리로 읽는 말.
    var progress: String { "탭 \(Self.total)개 가운데 \(count)개를 봤어요" }
    /// 제목만 보이는 낮은 화면에서 소리로 들려줄 전체 내용.
    var spoken: String {
        (["\(title)."] + tips.map { $0.press + $0.result } + [note, "\(progress)."].compactMap(\.self)).joined(separator: " ")
    }
}

/// 앱을 처음 연 사람에게 보여 주는 안내의 상태. 기기에는 어디까지 봤는지 한 줄만 남긴다.
///
/// 기록이 아니므로 기록 파일과 백업에 넣지 않는다.
@MainActor
@Observable
final class FirstGuide {
    static let key = "guide.seen"

    /// 아직 정하지 않았으면 `nil`이다. 기록을 읽기 전에는 처음 쓰는 사람인지 알 수 없다.
    private var progress: GuideProgress?
    /// `다음`이나 `처음 안내 다시 보기`로 가는 중인 탭.
    private(set) var arrival: AppTab?
    /// 방금 처음 본 탭.
    private var fresh: AppTab?
    /// 첫 단추를 보이게 밀 때마다 늘린다. 저장하고 돌아왔을 때는 보던 자리를 바꾸지 않게 그대로 둔다.
    private(set) var landings = 0
    /// 화면 읽기의 초점을 카드의 제목으로 옮길 때마다 늘린다. 안내가 데려온 탭에서만 옮긴다.
    private(set) var focusMoves = 0
    @ObservationIgnored private let settings: UserDefaults?

    init(settings: UserDefaults? = UserDefaults.standard) { self.settings = settings }

    #if DEBUG
    /// 화면을 찍거나 시험할 때 쓴다. 메모리에만 두어 실제로 쓰는 설정을 바꾸지 않는다.
    init(shows: Bool) {
        settings = nil
        progress = shows ? GuideProgress.companion.started : GuideProgress.companion.done
    }
    #endif

    // MARK: 시작과 끝

    var isUndecided: Bool { progress == nil }

    /// 기록을 처음 읽었을 때 한 번만 정하고 바로 남긴다. 그래야 나중에 첫 지출을 적어도 안내가 이어지고, 기록을 모두 지워도 다시 나오지 않는다.
    func decide(hasRecords: Bool) {
        guard isUndecided else { return }
        keep(GuideProgress.companion.opened(saved: settings?.string(forKey: Self.key), hasRecords: hasRecords))
    }

    /// 끝까지 봤거나 건너뛰었거나, 쓰던 기록을 되살렸다.
    func finish() {
        arrival = nil
        keep(GuideProgress.companion.done)
    }

    /// 기록이 있어도 오늘 탭부터 다시 보여 준다.
    func restart() {
        keep(GuideProgress.companion.started)
        arrival = .today
    }

    /// 모든 기록과 설정을 지웠다. 처음 설치한 것처럼 다시 정하게 한다.
    func reset() {
        settings?.removeObject(forKey: Self.key)
        progress = nil
        arrival = nil
        fresh = nil
    }

    private func keep(_ next: GuideProgress) {
        settings?.set(next.saved, forKey: Self.key)
        progress = next
    }

    // MARK: 카드

    /// `tab`에서 보여 줄 카드. 안내가 끝났거나 아직 정하지 않았으면 없다. `hidden`은 화면에 없어 누르라고 하지 않을 이름이다.
    /// `isRecorded`는 적은 내용이 오늘 화면의 첫 단추보다 먼저 나오는지다.
    func step(on tab: AppTab, without hidden: [String] = [], isRecorded: Bool = false) -> GuideCardStep? {
        guard let progress, progress.showing else { return nil }
        let place = Self.place(tab)
        let step = Guide.shared.step(tab: place, recorded: isRecorded)
        return GuideCardStep(
            tab: tab, title: step.title, tips: step.tips.map { GuideCardStep.Tip(press: $0.press, result: $0.result) }.filter { !hidden.contains($0.press) }, note: step.note,
            count: Int(progress.count(tab: place)), isLast: progress.next(tab: place) == nil
        )
    }

    /// 안내를 보여 주는 중이고 `tab`은 아직 보지 않았다.
    func isWaiting(for tab: AppTab) -> Bool {
        guard let progress, progress.showing else { return false }
        return progress.visited(tab: Self.place(tab)).saved != progress.saved
    }

    /// 카드를 봤거나, 이미 쓰고 있어서 카드를 보여 줄 필요가 없다.
    func visit(_ tab: AppTab) {
        guard let progress, isWaiting(for: tab) else { return }
        fresh = tab
        keep(progress.visited(tab: Self.place(tab)))
    }

    /// 아직 보지 않은 다음 탭으로 간다. 다 봤으면 안내를 끝내고 오늘 탭을 돌려준다.
    func advance(from tab: AppTab) -> AppTab {
        guard let next = progress?.next(tab: Self.place(tab)) else {
            finish()
            return .today
        }
        let target = AppTab.allCases[Int(next.ordinal)]
        arrival = target
        return target
    }

    /// `tab`의 카드가 놓였다. 탭마다 처음 볼 때 한 번만 첫 단추를 보이게 민다. 초점을 옮겼으면 참이다.
    func land(on tab: AppTab) -> Bool {
        let isExpected = arrival == tab
        if fresh == tab { landings += 1 }
        if isExpected { focusMoves += 1 }
        arrival = nil
        fresh = nil
        return isExpected
    }

    private static func place(_ tab: AppTab) -> GuideTab {
        switch tab {
        case .today: .today
        case .spaces: .spaces
        case .assistant: .assistant
        case .goals: .goals
        case .more: .more
        }
    }

    /// LEAP AI의 입력란. 화면에는 이름이 적혀 있지 않아 안내와 화면 읽기가 이 말로 부른다.
    static var askField: String { Guide.shared.ASK_FIELD }
}

// MARK: 사용법

/// 사용법의 한 줄. 누르면 그 일을 하는 화면을 바로 연다.
struct ManualRow: Identifiable, Equatable, Sendable {
    enum Target: Equatable, Sendable {
        case open(Destination)
        case tab(AppTab)
        /// 공간 탭의 해지 기록.
        case records
    }

    let title: String
    /// 그 화면까지 누를 곳을 차례로 적은 말.
    let path: String
    let icon: Icon
    let target: Target
    var id: String { title }
}

struct ManualSection: Identifiable, Equatable, Sendable {
    let title: String
    let rows: [ManualRow]
    var id: String { title }
}

extension ManualSection {
    /// 아이폰에서 할 수 있는 일만 담는다. 결제 알림을 읽는 줄은 공용 코어가 뺀다.
    static var all: [ManualSection] {
        Guide.shared.manual(automatic: false).map { group in
            ManualSection(title: group.title, rows: group.items.compactMap { item in
                goal(of: item.place).map { ManualRow(title: item.title, path: item.path, icon: $0.0, target: $0.1) }
            })
        }
    }

    private static func goal(of place: ManualPlace) -> (Icon, ManualRow.Target)? {
        switch place {
        case .expense: (.receipt, .open(.sheet(.expense(nil))))
        case .paste: (.chat, .open(.sheet(.paste)))
        case .bank: (.salary, .open(.screen(.bank)))
        case .asset: (.bank, .open(.screen(.space("asset"))))
        case .month: (.calendar, .open(.screen(.month)))
        case .assistant: (.chat, .tab(.assistant))
        // 알림은 항목마다 켜므로 설정이 아니라 항목을 고르는 목록으로 간다.
        case .reminders: (.bell, .open(.screen(.month)))
        case .cancel: (.help, .open(.sheet(.cancel(nil))))
        case .records: (.check, .records)
        case .goal: (.goal, .open(.sheet(.goal(nil))))
        case .data: (.folder, .open(.screen(.data)))
        default: nil
        }
    }
}
