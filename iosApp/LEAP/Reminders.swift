import SwiftUI

/// 휴대폰에 맡기는 알림 하나. 하루에 하나만 내고, 값이 같으면 적힌 글도 같다.
enum ReminderSlot: Hashable, Sendable {
    /// 그날의 일정을 알리는 결제일 알림.
    case schedule(Int64)
    /// 아침 살펴보기. 몇 가지인지가 달라지면 다른 알림이다.
    case morning(Int64, count: Int)

    var day: Int64 {
        switch self {
        case .schedule(let day), .morning(let day, _): day
        }
    }
}

/// 알림을 켠 기록에서 뽑은 알릴 날. 무엇을 알리는지는 알아볼 수 없게 바꾼 열쇠로만 구별한다.
struct ReminderBook: Equatable, Sendable {
    struct Day: Equatable, Sendable {
        let slot: ReminderSlot
        /// 아침 살펴보기는 몇 가지인지만 알리므로 비워 둔다.
        var keys: Set<String> = []
    }

    /// 아이폰은 앱마다 64건까지만 맡아 준다. 넘쳤을 때 먼 날이 남지 않게 가까운 날부터 직접 자른다.
    static let limit = 60

    /// 알릴 시각이 이미 지난 가장 가까운 날. 지금 알리는 것은 이날의 몫이라 오늘 예약해 둔 알림을 밀어내지 않는다.
    var last: Int64 = 0
    /// 이미 알렸어야 하고 아직 끝나지 않은 일.
    var due: Set<String> = []
    /// 앞으로 알릴 날. 가까운 날부터다.
    var days: [Day] = []
    /// 확인할 때까지 남겨 둘 일이 있다. 매월 일정만 있으면 그날이 지나 거둔다.
    var lasts = false

    /// 아침 알림도 함께 예약한다. 결제일 알림이 나가는 날에는 아침 알림이 없으므로 날짜로만 줄을 세운다.
    mutating func add(_ mornings: [Day]) {
        days = Array((days + mornings).sorted { $0.slot.day < $1.slot.day }.prefix(Self.limit))
    }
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
    let cancels: Set<ReminderSlot>
    let adds: [ReminderBook.Day]
    /// 거둘 알림.
    let clears: Set<ReminderSlot>
    /// 예약하기 전에 이미 때가 되어 지금 한 번 알릴 일.
    let rings: Set<String>
    /// 모두 해낸 뒤에 남길 것.
    let memory: ReminderMemory

    init(
        _ book: ReminderBook, isAllowed: Bool, pending: Set<ReminderSlot>, shown: Set<ReminderSlot>, memory: ReminderMemory, zone: String
    ) {
        guard isAllowed else {
            // 막혀 있는 동안 때가 된 일은 다시 허용했을 때 한 번 알린다.
            (cancels, adds, clears, rings) = (pending, [], shown, [])
            self.memory = ReminderMemory(told: memory.told.intersection(book.due), zone: zone)
            return
        }
        rings = book.due.subtracting(memory.told).subtracting(memory.planned)
        cancels = pending.subtracting(book.days.map(\.slot))
        // 값이 같으면 내용도 같아 그대로 둔다. 시간대가 바뀌었으면 9시가 달라졌을 수 있어 다시 넣는다.
        adds = book.days.filter { zone != memory.zone || !pending.contains($0.slot) }
        // 떠 있는 결제일 알림은 가장 새것 하나만 둔다. 지금 알리는 것은 같은 날의 것을 대신한다.
        let newest = rings.isEmpty ? shown.compactMap { if case .schedule(let day) = $0 { day } else { nil } }.max() : book.last
        clears = shown.filter { slot in
            // 앱을 열었으면 할 일이 화면에 있다. 떠 있는 아침 알림은 더 볼 것이 없다.
            guard case .schedule(let day) = slot else { return true }
            return book.due.isEmpty || day != newest || !book.lasts && day < book.last
        }
        self.memory = ReminderMemory(told: book.due, planned: Set(book.days.flatMap(\.keys)), zone: zone)
    }
}

/// 알림을 맡기는 곳. 시험에서는 가짜로 바꾼다.
protocol ReminderCenter: Sendable {
    func access() async -> Reminders.Access
    /// 권한을 묻는다. 이미 답했으면 묻지 않고 지나간다.
    func ask() async
    /// 예약한 알림과, 울려서 떠 있는 알림.
    func pending() async -> Set<ReminderSlot>
    func shown() async -> Set<ReminderSlot>
    func cancel(_ slots: Set<ReminderSlot>) async
    func clear(_ slots: Set<ReminderSlot>) async
    /// 그날 오전 9시에 알린다. `now`면 바로 알린다. 맡기지 못하면 `false`다.
    func add(_ slot: ReminderSlot, now: Bool) async -> Bool
}

/// 결제일 알림과 아침 살펴보기의 스위치, 휴대폰의 알림 권한.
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
    /// 내 기록의 아침 살펴보기. 결제일 알림과 따로 켜며, 켜기 전에는 꺼져 있다.
    private(set) var isMorning: Bool
    /// 허용했는데도 결제일 알림을 예약하지 못했다. 기록마다 보이는 알림 상태도 이 값을 따른다.
    private(set) var hasFailed = false
    /// 허용했는데도 아침 알림을 예약하지 못했다. 멀쩡히 예약된 기록이 잘못된 것처럼 보이지 않게 따로 둔다.
    private(set) var hasMorningFailed = false
    /// 휴대폰이 알림을 허용할지 묻고 있다.
    private(set) var isAsking = false
    /// 마지막으로 시작한 예약. 다음 예약은 이 일이 끝난 뒤에 한다.
    @ObservationIgnored private(set) var work: Task<Void, Never>?
    @ObservationIgnored private var isQueued = false
    @ObservationIgnored private let center: any ReminderCenter
    @ObservationIgnored private let defaults: UserDefaults

    private static let switchKey = "reminders", morningKey = "reminders/morning", memoryKey = "reminders/told"

    init(center: any ReminderCenter = SystemReminderCenter(), defaults: UserDefaults = .standard) {
        self.center = center
        self.defaults = defaults
        isEnabled = defaults.object(forKey: Self.switchKey) as? Bool ?? true
        isMorning = defaults.bool(forKey: Self.morningKey)
    }

    private var memory: ReminderMemory {
        get { defaults.data(forKey: Self.memoryKey).flatMap { try? JSONDecoder().decode(ReminderMemory.self, from: $0) } ?? ReminderMemory() }
        set { defaults.set(try? JSONEncoder().encode(newValue), forKey: Self.memoryKey) }
    }

    /// 지금 보고 있는 기록의 전체 스위치. 예시에서 바꾼 값은 내 기록에 영향을 주지 않는다.
    func isOn(_ model: LedgerModel) -> Bool { model.isExample ? model.exampleReminders : isEnabled }
    /// 지금 보고 있는 기록의 아침 살펴보기.
    func isMorningOn(_ model: LedgerModel) -> Bool { model.isExample ? model.exampleMorning : isMorning }

    /// 내 정보의 ‘결제 알림’ 아래에 적는 말. 켠 알림이 없으면 막혀 있어도 알리지 않는다.
    func summary(_ model: LedgerModel) -> String? {
        let isMorning = isMorningOn(model)
        guard isMorning || isOn(model) else { return nil }
        return switch access {
        // 한 번도 묻지 않았으면 휴대폰에서 끈 것이 아니다.
        case .unknown where !model.isExample: "LEAP 알림을 아직 허용하지 않았어요"
        case .blocked where !model.isExample: "휴대폰에서 LEAP 알림이 꺼져 있어요"
        default: isMorning ? "아침 살펴보기를 켰어요" : nil
        }
    }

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

    /// 아침 살펴보기를 바꾼다. 끄면 예약한 것과 떠 있는 것도 거둔다.
    func turnMorning(_ on: Bool, _ model: LedgerModel) {
        guard on != isMorningOn(model) else { return }
        model.record(on ? "아침 살펴보기 켜기" : "아침 살펴보기 끄기")
        if model.isExample {
            model.exampleMorning = on
            return
        }
        isMorning = on
        defaults.set(on, forKey: Self.morningKey)
        if on { ask(model) } else { sync(model) }
    }

    /// 모든 기록을 지운 뒤에 두 스위치도 처음으로 돌린다. 예약과 떠 있는 알림은 기록이 바뀔 때 함께 지워진다.
    func reset() {
        isEnabled = true
        isMorning = false
        for key in [Self.switchKey, Self.morningKey] { defaults.removeObject(forKey: key) }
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
        let mornings = await mornings(model)
        // 읽지 못한 기록은 빈 기록이 아니다. 예시를 보는 동안에도 내 알림은 그대로 둔다.
        guard model.phase == .ready, !model.isExample else { return }
        var book = isEnabled ? model.reminderBook() : ReminderBook()
        book.add(mornings)
        let change = ReminderChange(
            book, isAllowed: access == .allowed,
            pending: pending, shown: shown, memory: memory, zone: TimeZone.current.identifier
        )
        var next = change.memory
        var hasFailed = false, hasMorningFailed = false
        await center.cancel(change.cancels)
        await center.clear(change.clears)
        if !change.rings.isEmpty, !(await center.add(.schedule(book.last), now: true)) {
            next.told.subtract(change.rings)
            hasFailed = true
        }
        for day in change.adds where !(await center.add(day.slot, now: false)) {
            next.planned.subtract(day.keys)
            if case .morning = day.slot { hasMorningFailed = true } else { hasFailed = true }
        }
        memory = next
        self.hasFailed = hasFailed
        self.hasMorningFailed = hasMorningFailed
    }

    /// 앞으로 낼 아침 알림. 세는 동안 기록이나 스위치가 바뀌었으면 지금 것으로 다시 센다.
    private func mornings(_ model: LedgerModel) async -> [ReminderBook.Day] {
        while isMorning, access == .allowed, model.phase == .ready, !model.isExample {
            let basis = (model.revision, isEnabled)
            let days = await model.mornings(reminders: isEnabled)
            if isMorning, basis == (model.revision, isEnabled) { return days }
        }
        return []
    }
}

/// 알림을 눌렀을 때 갈 곳.
enum ReminderTarget: Equatable, Sendable {
    case today, list, records, record(String)
}

extension Router {
    /// 뒤로 가면 그 기록이 있던 목록이 보이게 한다.
    func follow(_ target: ReminderTarget) {
        switch target {
        case .today: select(.today)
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
        guard ReminderTap.shared.slot != nil, model.phase == .ready, !model.isSaving, router.sheet == nil else { return .none }
        return model.isExample ? .leaveExample : .follow
    }

    private func take(_ step: Step) {
        switch step {
        case .none: break
        case .leaveExample:
            router.reset()
            Task { await model.resumeLive() }
        case .follow:
            guard let slot = ReminderTap.shared.slot else { return }
            ReminderTap.shared.slot = nil
            // 어제 열어 둔 화면이면 오늘 볼 것을 모른다. 날짜를 먼저 맞춘다.
            Task {
                await model.reload()
                // 입력 화면을 닫으며 띄운 말과 되돌리기는 화면을 옮겨도 남긴다.
                let said = router.snack
                router.follow(model.reminderTarget(slot))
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
    /// 아침 살펴보기를 켜고 끄는 화면에서만 켠다. 다른 화면의 알림은 아침 알림의 실패와 상관없다.
    var coversMorning = false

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
        case .allowed where reminders.hasFailed: "알림을 예약하지 못했어요. 기록은 그대로 남아 있어요."
        case .allowed where coversMorning && reminders.hasMorningFailed: "아침 살펴보기 알림을 예약하지 못했어요. 기록은 그대로 남아 있어요."
        case .allowed: nil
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
            PageTitle("언제 알려드릴까요?")
            VStack(alignment: .leading, spacing: 0) {
                SwitchRow(
                    title: "결제일 알림",
                    note: model.isExample ? "확인할 결제 내역을 알림 목록에 표시해요."
                        : "알림을 켠 점검 일정과 정기지출, 입출금, 해지 확인일에 알려드려요.",
                    isOn: Binding { reminders.isOn(model) } set: { reminders.turn($0, model) }
                )
                SwitchRow(
                    title: "아침 살펴보기",
                    note: "오전 9시 무렵, 새로 챙길 일이 생겼을 때만 몇 가지인지 알려드려요. AI와 인터넷은 쓰지 않아요.",
                    isOn: Binding { reminders.isMorningOn(model) } set: { reminders.turnMorning($0, model) }
                )
                if isOn || reminders.isMorningOn(model) { ReminderNotice(coversMorning: true) }
            }
            Rule().padding(.vertical, 8)
            if isOn {
                Button { router.open(.notices) } label: { LineItem(title: "알림 목록 보기", mark: KindMark.bell.rawValue) }
                    .buttonStyle(.press)
            } else {
                Note("결제일 알림을 꺼도 해지 기록은 그대로 남아요.")
            }
            Note(model.isExample ? "체험 앱 안에서만 바뀌는 설정이에요. 휴대폰 알림은 보내지 않아요."
                : "알림은 오전 9시 무렵에 와요. 이미 확인일이 된 해지 기록과 오늘의 정기지출은 결제일 알림을 켜면 바로 알려드릴 수 있어요.")
        }
        .barTitle("결제 알림")
    }
}
