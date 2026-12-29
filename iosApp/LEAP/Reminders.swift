import SwiftUI

/// 알림을 켠 기록에서 뽑은 알릴 날. 무엇을 알리는지는 알아볼 수 없게 바꾼 열쇠로만 구별한다.
struct ReminderBook: Equatable, Sendable {
    struct Day: Equatable, Sendable {
        let day: Int64
        let keys: Set<String>
    }

    /// 알릴 시각이 이미 지난 가장 가까운 날. 지금 알리는 것은 이날의 몫이라 오늘 예약해 둔 알림을 밀어내지 않는다.
    var last: Int64 = 0
    /// 이미 알렸어야 하고 아직 끝나지 않은 일.
    var due: Set<String> = []
    /// 앞으로 알릴 날. 가까운 날부터다.
    var days: [Day] = []
    /// 확인할 때까지 남겨 둘 일이 있다. 매월 일정만 있으면 그날이 지나 거둔다.
    var lasts = false
}

/// 같은 일을 두 번 울리지 않으려고 기기에 남기는 것.
struct ReminderMemory: Equatable, Codable, Sendable {
    /// 이미 알린 일.
    var told: Set<String> = []
    /// 예약해 둔 일. 그 시각이 지났으면 휴대폰이 알린 것이다.
    var planned: Set<String> = []
    /// 예약할 때의 시간대.
    var zone = ""
}

/// 예약과 떠 있는 알림을 지금 기록에 맞추려면 할 일.
struct ReminderChange: Equatable, Sendable {
    /// 지울 예약과 새로 넣을 예약.
    let cancels: Set<Int64>
    let adds: [ReminderBook.Day]
    /// 거둘 알림.
    let clears: Set<Int64>
    /// 예약하기 전에 이미 때가 되어 지금 한 번 알릴 일.
    let rings: Set<String>
    /// 모두 해낸 뒤에 남길 것.
    let memory: ReminderMemory

    init(_ book: ReminderBook, isAllowed: Bool, pending: Set<Int64>, shown: Set<Int64>, memory: ReminderMemory, zone: String) {
        guard isAllowed else {
            // 막혀 있는 동안 때가 된 일은 다시 허용했을 때 한 번 알린다.
            (cancels, adds, clears, rings) = (pending, [], shown, [])
            self.memory = ReminderMemory(told: memory.told.intersection(book.due), zone: zone)
            return
        }
        rings = book.due.subtracting(memory.told).subtracting(memory.planned)
        cancels = pending.subtracting(book.days.map(\.day))
        // 날짜가 같으면 내용도 같아 그대로 둔다. 시간대가 바뀌었으면 9시가 달라졌을 수 있어 다시 넣는다.
        adds = book.days.filter { zone != memory.zone || !pending.contains($0.day) }
        // 떠 있는 알림은 가장 새것 하나만 둔다. 지금 알리는 것은 같은 날의 것을 대신한다.
        let newest = rings.isEmpty ? shown.max() : book.last
        clears = shown.filter { book.due.isEmpty || $0 != newest || !book.lasts && $0 < book.last }
        self.memory = ReminderMemory(told: book.due, planned: Set(book.days.flatMap(\.keys)), zone: zone)
    }
}

/// 알림을 맡기는 곳. 하루에 하나씩 날짜로만 구별한다. 시험에서는 가짜로 바꾼다.
protocol ReminderCenter: Sendable {
    func access() async -> Reminders.Access
    /// 권한을 묻는다. 이미 답했으면 묻지 않고 지나간다.
    func ask() async
    /// 예약한 날과, 울려서 떠 있는 날.
    func pending() async -> Set<Int64>
    func shown() async -> Set<Int64>
    func cancel(_ days: Set<Int64>) async
    func clear(_ days: Set<Int64>) async
    /// 그날 오전 9시에 알린다. `now`면 바로 알린다. 맡기지 못하면 `false`다.
    func add(_ day: Int64, now: Bool) async -> Bool
}

/// 결제 알림의 전체 스위치와 휴대폰의 알림 권한.
@MainActor
@Observable
final class Reminders {
    enum Access: Sendable {
        /// 아직 묻지 않았다. 사용자가 알림을 켤 때 묻는다.
        case unknown
        case allowed
        /// 휴대폰 설정에서 껐다.
        case blocked
    }

    private(set) var access = Access.unknown
    /// 내 기록의 전체 스위치. 원장이 아니라 기기에 남기고 백업에도 넣지 않는다.
    private(set) var isEnabled: Bool
    /// 허용했는데도 예약하지 못했다.
    private(set) var hasFailed = false
    /// 휴대폰이 알림을 허용할지 묻고 있다.
    private(set) var isAsking = false
    /// 마지막으로 시작한 예약. 다음 예약은 이 일이 끝난 뒤에 한다.
    @ObservationIgnored private(set) var work: Task<Void, Never>?
    @ObservationIgnored private var isQueued = false
    @ObservationIgnored private let center: any ReminderCenter
    @ObservationIgnored private let defaults: UserDefaults

    private static let switchKey = "reminders", memoryKey = "reminders/told"

    init(center: any ReminderCenter = SystemReminderCenter(), defaults: UserDefaults = .standard) {
        self.center = center
        self.defaults = defaults
        isEnabled = defaults.object(forKey: Self.switchKey) as? Bool ?? true
    }

    private var memory: ReminderMemory {
        get { defaults.data(forKey: Self.memoryKey).flatMap { try? JSONDecoder().decode(ReminderMemory.self, from: $0) } ?? ReminderMemory() }
        set { defaults.set(try? JSONEncoder().encode(newValue), forKey: Self.memoryKey) }
    }

    /// 지금 보고 있는 기록의 전체 스위치. 예시에서 바꾼 값은 내 기록에 영향을 주지 않는다.
    func isOn(_ model: LedgerModel) -> Bool { model.isExample ? model.exampleReminders : isEnabled }

    /// 전체 스위치를 바꾼다. 기록마다 고른 알림은 그대로 둔다.
    func turn(_ on: Bool, _ model: LedgerModel) {
        guard on != isOn(model) else { return }
        model.record(on ? "결제 알림 켜기" : "결제 알림 끄기")
        if model.isExample {
            model.exampleReminders = on
            return
        }
        isEnabled = on
        defaults.set(on, forKey: Self.switchKey)
        if on { ask(model) } else { sync(model) }
    }

    /// 모든 기록을 지운 뒤에 전체 스위치도 처음처럼 켠다. 예약과 떠 있는 알림은 기록이 바뀔 때 함께 지워진다.
    func reset() {
        isEnabled = true
        defaults.removeObject(forKey: Self.switchKey)
    }

    /// 사용자가 알림을 켠 순간에만 권한을 묻는다. 거절해도 스위치와 기록은 그대로 둔다.
    func ask(_ model: LedgerModel) {
        guard !model.isExample else { return }
        enqueue { [self] in
            isAsking = true
            await center.ask()
            isAsking = false
            await update(model)
        }
    }

    /// 지금 기록에 맞춰 다시 예약한다. 늦게 끝난 옛 계산이 새 예약을 덮지 않게 한 번에 하나씩 한다.
    func sync(_ model: LedgerModel) {
        // 차례를 기다리는 일은 시작할 때의 기록을 읽으므로 하나면 된다.
        guard !isQueued else { return }
        isQueued = true
        enqueue { [self] in
            isQueued = false
            await update(model)
        }
    }

    private func enqueue(_ job: @escaping @MainActor () async -> Void) {
        let before = work
        work = Task {
            await before?.value
            await job()
        }
    }

    private func update(_ model: LedgerModel) async {
        access = await center.access()
        let pending = await center.pending()
        let shown = await center.shown()
        // 읽지 못한 기록은 빈 기록이 아니다. 예시를 보는 동안에도 내 알림은 그대로 둔다.
        guard model.phase == .ready, !model.isExample else { return }
        let book = isEnabled ? model.reminderBook() : ReminderBook()
        let change = ReminderChange(
            book, isAllowed: access == .allowed,
            pending: pending, shown: shown, memory: memory, zone: TimeZone.current.identifier
        )
        var next = change.memory
        var hasFailed = false
        await center.cancel(change.cancels)
        await center.clear(change.clears)
        if !change.rings.isEmpty, !(await center.add(book.last, now: true)) {
            next.told.subtract(change.rings)
            hasFailed = true
        }
        for day in change.adds where !(await center.add(day.day, now: false)) {
            next.planned.subtract(day.keys)
            hasFailed = true
        }
        memory = next
        self.hasFailed = hasFailed
    }
}

/// 알림을 눌렀을 때 갈 곳.
enum ReminderTarget: Equatable, Sendable {
    case list, records, record(String)
}

extension Router {
    /// 뒤로 가면 그 기록이 있던 목록이 보이게 한다.
    func follow(_ target: ReminderTarget) {
        switch target {
        case .list: if self[path: tab].last != .notices { open(.notices) }
        case .records: showSubscriptions(records: true)
        case .record(let id):
            showSubscriptions(records: true)
            open(.record(id))
        }
    }
}

/// 기록이나 날짜가 바뀌면 알림을 다시 예약하고, 알림을 누르면 볼 화면을 연다.
struct ReminderHost: ViewModifier {
    /// 알림을 눌렀을 때 지금 할 일.
    private enum Step { case none, leaveExample, follow }

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders

    func body(content: Content) -> some View {
        content
            .onChange(of: model.revision) { reminders.sync(model) }
            .onChange(of: step) { take(step) }
    }

    /// 기록을 읽기 전이거나 입력 화면이 떠 있으면 기다린다. 쓰던 내용을 버리지 않는다.
    private var step: Step {
        guard ReminderTap.shared.isWaiting, model.phase == .ready, !model.isSaving, router.sheet == nil else { return .none }
        return model.isExample ? .leaveExample : .follow
    }

    private func take(_ step: Step) {
        switch step {
        case .none: break
        case .leaveExample:
            router.reset()
            Task { await model.resumeLive() }
        case .follow:
            ReminderTap.shared.isWaiting = false
            // 어제 열어 둔 화면이면 오늘 볼 것을 모른다. 날짜를 먼저 맞춘다.
            Task {
                await model.reload()
                // 입력 화면을 닫으며 띄운 말과 되돌리기는 화면을 옮겨도 남긴다.
                let said = router.snack
                router.follow(model.reminderTarget())
                if let said, router.snack == nil { router.say(said.text, isDone: said.isDone, undo: said.undo) }
            }
        }
    }
}

/// 입력 화면의 알림 스위치. 켤 때 권한을 묻고, 권한이 없으면 까닭과 설정으로 가는 길을 보여 준다.
struct ReminderSwitch: View {
    let title: String
    let note: String
    /// 전체 스위치가 꺼져 있을 때 대신 보여 줄 말.
    var offNote = "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요."
    /// 권한이 없다는 안내를 화면의 다른 곳에 따로 두면 끈다.
    var showsNotice = true
    @Binding var isOn: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Reminders.self) private var reminders

    var body: some View {
        let works = reminders.isOn(model)
        VStack(alignment: .leading, spacing: 0) {
            SwitchRow(title: title, note: isOn && !works ? offNote : note, isOn: $isOn)
            if isOn, works, showsNotice { ReminderNotice() }
        }
        .onChange(of: isOn) { if isOn, reminders.isOn(model) { reminders.ask(model) } }
    }
}

/// 알림을 켰지만 울리지 않을 때의 까닭과 할 일. 문제가 없으면 보이지 않는다.
struct ReminderNotice: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Reminders.self) private var reminders
    /// 설정 앱을 열지 못했다.
    @State private var isLost = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let problem {
                Note(problem).padding(.top, 12)
                action.buttonStyle(.textAction)
            }
        }
        .onChange(of: problem) { if let problem { AccessibilityNotification.Announcement(problem).post() } }
    }

    private var problem: String? {
        guard !model.isExample else { return nil }
        return switch reminders.access {
        case .unknown: "LEAP 알림을 아직 허용하지 않았어요. 알림을 받으려면 허용해 주세요."
        case .blocked where isLost: "휴대폰 설정에서 LEAP을 찾아 알림을 허용해 주세요."
        case .blocked: "휴대폰에서 LEAP 알림이 꺼져 있어요. 알림을 받으려면 기기 설정에서 허용해 주세요."
        case .allowed: reminders.hasFailed ? "알림을 예약하지 못했어요. 기록은 그대로 남아 있어요." : nil
        }
    }

    @ViewBuilder
    private var action: some View {
        switch reminders.access {
        // 한 번도 묻지 않았으면 설정 앱에 LEAP의 알림 항목이 없다.
        case .unknown: Button("알림 허용하기") { reminders.ask(model) }
        case .blocked: Button("알림 설정 열기") { Task { await openSettings() } }
        case .allowed: Button("알림 예약 다시 시도") { reminders.sync(model) }
        }
    }

    private func openSettings() async {
        let url = URL(string: UIApplication.openNotificationSettingsURLString)
        let isOpen = if let url { await UIApplication.shared.open(url) } else { false }
        isLost = !isOpen
    }
}

/// 내 정보 → 결제 알림.
struct ReminderSettings: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders

    var body: some View {
        let isOn = reminders.isOn(model)
        Page(isQuiet: true) {
            PageTitle("결제일에 알려드릴까요?")
            VStack(alignment: .leading, spacing: 0) {
                SwitchRow(
                    title: "결제일 알림",
                    note: model.isExample ? "확인할 결제 내역을 알림 목록에 표시해요."
                        : "알림을 켠 점검 일정과 정기지출, 입출금, 해지 확인일에 알려드려요.",
                    isOn: Binding { reminders.isOn(model) } set: { reminders.turn($0, model) }
                )
                if isOn { ReminderNotice() }
            }
            Rule().padding(.vertical, 8)
            if isOn {
                Button { router.open(.notices) } label: { LineItem(title: "알림 목록 보기", mark: KindMark.bell.rawValue) }
                    .buttonStyle(.press)
            } else {
                Note("결제일 알림을 꺼도 해지 기록은 그대로 남아요.")
            }
            Note(model.isExample ? "체험 앱 안에서만 바뀌는 설정이에요. 휴대폰 알림은 보내지 않아요."
                : "알림은 오전 9시 무렵에 와요. 이미 확인일이 된 해지 기록과 오늘의 정기지출은 알림을 켜면 바로 알려드릴 수 있어요.")
        }
        .barTitle("결제 알림")
    }
}
