import Foundation
import Observation
import Testing
import UserNotifications
@testable import LEAP

/// 언제 알릴지와 아침마다 몇 가지를 세는지의 규칙은 `shared`의 시험이 확인한다. 여기서는 예약과 떠 있는 알림이 기록을 따라가는지, 같은 일을 두 번 울리지 않는지를 본다.
@MainActor
struct ReminderTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private let suite = UUID().uuidString
    private let center = FakeCenter()

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    private func reminders() throws -> Reminders { Reminders(center: center, defaults: try #require(UserDefaults(suiteName: suite))) }

    private func sync(_ reminders: Reminders, _ model: LedgerModel) async {
        reminders.sync(model)
        await reminders.work?.value
    }

    /// 어제가 확인일이라 하루 중 언제 시험해도 이미 때가 된 해지 기록.
    private func overdue(_ model: LedgerModel, service: String = "netflix") -> FollowUpDraft {
        FollowUpDraft(service: service, channel: "APPLE", requested: model.today - 3, due: model.today - 1, reminds: true)
    }

    /// 사흘 뒤와 열흘 뒤에 알리는 만기.
    private func maturing(_ model: LedgerModel, name: String = "비상금") -> AssetDraft {
        AssetDraft(kind: "SAVINGS", name: name, amount: "1000000", hasMaturity: true, maturity: model.today + 10, reminds: true)
    }

    /// 알림을 켜지 않은 점검. 그날 아침에 새로 생긴 할 일로 센다.
    private func check(_ model: LedgerModel, in days: Int64) -> TaskDraft { TaskDraft(title: "시험 점검", due: model.today + days) }

    // MARK: 무엇을 예약할지

    @Test func gathersEachDayIntoOneReminder() async throws {
        let model = await open()
        let noon = LocalDay.date(of: model.today), dawn = noon.addingTimeInterval(-5 * 3_600)
        #expect(await model.save(maturing(model)) == nil)
        #expect(await model.save(maturing(model, name: "여행 적금")) == nil)
        #expect(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: model.today, due: model.today, reminds: true)) == nil)
        #expect(await model.save(FollowUpDraft(service: "youtube", channel: "WEB", requested: model.today, due: model.today + 1)) == nil)

        let before = model.reminderBook(at: dawn)
        #expect(before.days.map(\.slot.day) == [model.today, model.today + 3, model.today + 10] && before.days.map(\.keys.count) == [1, 2, 2])
        #expect(before.due.isEmpty && !before.lasts && before.last == model.today - 1)

        let after = model.reminderBook(at: noon)
        #expect(after.days.map(\.slot) == [.schedule(model.today + 3), .schedule(model.today + 10)] && after.due == before.days.first?.keys)
        #expect(after.lasts && after.last == model.today)
        // 이름이나 날짜를 알아볼 수 있는 채로 남기지 않는다.
        #expect(after.due.allSatisfy { !$0.contains("netflix") && !$0.contains(":") && $0.count == 44 })
    }

    @Test func keepsOnlyTheNearestSixtyDays() async throws {
        let model = await open()
        for day in [1, 5, 9, 13, 17, 21, 25, 28] {
            #expect(await model.save(PlanDraft(kind: "SAVINGS", amount: "10000", day: "\(day)", reminds: true)) == nil)
        }
        let days = model.reminderBook(at: LocalDay.date(of: model.today)).days.map(\.slot.day)
        #expect(days.count == 60 && days == days.sorted() && Set(days).count == 60)
        #expect((days.first ?? 0) > model.today && (days.first ?? 0) <= model.today + 5)
    }

    /// 앱을 열지 않는 동안의 아침을 미리 센다. 결제일 알림이 나가는 날에는 두 번 알리지 않는다.
    @Test func countsTheMorningsAhead() async {
        let model = await open()
        #expect(await model.mornings(reminders: true).isEmpty)
        #expect(await model.save(check(model, in: 0)) == nil)
        #expect(await model.save(check(model, in: 3)) == nil)
        #expect(await model.save(check(model, in: 3)) == nil)
        let days = await model.mornings(reminders: true)
        #expect(days == [.init(slot: .morning(model.today + 3, count: 2))])

        var reminded = check(model, in: 3)
        reminded.reminds = true
        #expect(await model.save(reminded) == nil)
        let later = await model.mornings(reminders: true), alone = await model.mornings(reminders: false)
        #expect(later.map(\.slot) == [.morning(model.today + 4, count: 2)] && alone.map(\.slot) == [.morning(model.today + 3, count: 3)])
    }

    @Test func fitsBothKindsIntoSixty() {
        var book = ReminderBook(days: (1...58).map { .init(slot: .schedule($0 * 2), keys: ["\($0)"]) })
        book.add([1, 5, 9, 201].map { .init(slot: .morning($0, count: 1)) })
        let days = book.days.map(\.slot.day)
        #expect(days.count == 60 && days == days.sorted() && days.prefix(4) == [1, 2, 4, 5] && days.last == 114)
    }

    private func change(
        _ book: ReminderBook, allowed: Bool = true, pending: Set<ReminderSlot> = [], shown: Set<ReminderSlot> = [],
        told: Set<String> = [], planned: Set<String> = [], from zone: String = "Asia/Seoul"
    ) -> ReminderChange {
        ReminderChange(
            book, isAllowed: allowed, pending: pending, shown: shown,
            memory: ReminderMemory(told: told, planned: planned, zone: zone), zone: "Asia/Seoul"
        )
    }

    @Test func changesOnlyWhatIsDifferent() {
        let days = [ReminderBook.Day(slot: .schedule(21), keys: ["b"]), ReminderBook.Day(slot: .schedule(25), keys: ["c", "d"])]
        let book = ReminderBook(last: 20, due: ["a"], days: days, lasts: true)

        let first = change(book, pending: [.schedule(21), .schedule(30)])
        #expect(first.cancels == [.schedule(30)] && first.adds == [days[1]] && first.rings == ["a"] && first.clears.isEmpty)
        #expect(first.memory == ReminderMemory(told: ["a"], planned: ["b", "c", "d"], zone: "Asia/Seoul"))

        let second = change(book, pending: [.schedule(21), .schedule(25)], shown: [.schedule(20)], told: ["a"], planned: ["b", "c", "d"])
        #expect(second.cancels.isEmpty && second.adds.isEmpty && second.rings.isEmpty && second.clears.isEmpty)
        // 시간대가 바뀌면 9시가 달라진다.
        #expect(change(book, pending: [.schedule(21), .schedule(25)], told: ["a"], from: "America/New_York").adds == days)
    }

    /// 앱을 열지 않은 사이에 울린 예약은 휴대폰이 알린 것이다.
    @Test func doesNotRepeatWhatThePhoneAlreadyRang() {
        let book = ReminderBook(last: 21, due: ["a", "b"], lasts: true)
        let quiet = change(book, shown: [.schedule(20), .schedule(21)], told: ["a"], planned: ["b"])
        #expect(quiet.rings.isEmpty && quiet.clears == [.schedule(20)] && quiet.memory.told == ["a", "b"] && quiet.memory.planned.isEmpty)
        // 새로 때가 된 일이 있으면 한 번 울리고, 전에 떠 있던 것은 거둔다.
        let loud = change(book, shown: [.schedule(20)], told: ["a"])
        #expect(loud.rings == ["b"] && loud.clears == [.schedule(20)])
    }

    @Test func takesDownWhatIsOver() {
        #expect(change(ReminderBook(last: 21), shown: [.schedule(20), .schedule(21)]).clears == [.schedule(20), .schedule(21)])
        // 매월 일정은 그날이 지나면 거두고, 확인할 때까지 남는 일은 둔다.
        #expect(change(ReminderBook(last: 21, due: ["a"]), shown: [.schedule(20)], told: ["a"]).clears == [.schedule(20)])
        #expect(change(ReminderBook(last: 21, due: ["a"], lasts: true), shown: [.schedule(20)], told: ["a"]).clears.isEmpty)
    }

    /// 막혀 있는 동안 때가 된 일은 알린 것으로 치지 않는다.
    @Test func forgetsPlansWhileBlocked() {
        let book = ReminderBook(last: 21, due: ["a", "b"], days: [.init(slot: .schedule(25), keys: ["c"])], lasts: true)
        let blocked = change(book, allowed: false, pending: [.schedule(25)], shown: [.schedule(20)], told: ["a", "old"], planned: ["b", "c"])
        #expect(blocked.cancels == [.schedule(25)] && blocked.clears == [.schedule(20)] && blocked.adds.isEmpty && blocked.rings.isEmpty)
        #expect(blocked.memory.told == ["a"] && blocked.memory.planned.isEmpty)
    }

    /// 앱을 열면 떠 있던 아침 알림을 거두고, 그날의 수가 달라졌으면 새로 예약한다.
    @Test func followsTheCountOfEachMorning() {
        let days = [ReminderBook.Day(slot: .schedule(21), keys: ["b"]), .init(slot: .morning(22, count: 2)), .init(slot: .morning(23, count: 1))]
        let book = ReminderBook(last: 20, due: ["a"], days: days, lasts: true)
        let next = change(
            book, pending: [.schedule(21), .morning(22, count: 1), .morning(23, count: 1)],
            shown: [.schedule(19), .morning(20, count: 3)], told: ["a"], planned: ["b"]
        )
        #expect(next.cancels == [.morning(22, count: 1)] && next.adds == [days[1]])
        // 더 새로운 아침 알림이 떠 있어도 끝나지 않은 결제일 알림은 남긴다.
        #expect(next.clears == [.morning(20, count: 3)] && next.rings.isEmpty)
        #expect(next.memory == ReminderMemory(told: ["a"], planned: ["b"], zone: "Asia/Seoul"))

        let blocked = change(book, allowed: false, pending: [.morning(22, count: 1)], shown: [.morning(20, count: 3)])
        #expect(blocked.cancels == [.morning(22, count: 1)] && blocked.clears == [.morning(20, count: 3)] && blocked.adds.isEmpty)
    }

    /// 잠금 화면과 알림 센터의 저장소에 이름, 금액, 기록의 식별자를 남기지 않는다.
    @Test func saysNothingAboutTheRecord() throws {
        let request = SystemReminderCenter.request(.schedule(20_813), now: false)
        #expect(request.identifier == "reminder-20813" && request.content.userInfo.isEmpty)
        #expect(request.content.title == "확인할 기록이 있어요" && request.content.body == "LEAP에서 오늘의 일정을 확인해 주세요.")
        let nine = try #require(request.trigger as? UNCalendarNotificationTrigger).dateComponents
        #expect(nine.year == 2026 && nine.month == 12 && nine.day == 26 && nine.hour == 9 && nine.minute == 0)
        #expect(SystemReminderCenter.request(.schedule(20_813), now: true).trigger == nil)

        let morning = SystemReminderCenter.request(.morning(20_813, count: 2), now: false)
        #expect(morning.identifier == "morning-20813-2" && morning.content.userInfo.isEmpty)
        #expect(morning.content.title == "LEAP이 살펴본 할 일이 2가지 있어요" && morning.content.body == "오늘 화면에서 확인해 주세요.")
        #expect((morning.trigger as? UNCalendarNotificationTrigger)?.dateComponents == nine)
    }

    /// 휴대폰은 알림의 이름만 돌려준다.
    @Test func knowsAReminderByItsName() {
        for slot in [ReminderSlot.schedule(20_813), .morning(20_813, count: 12)] {
            #expect(SystemReminderCenter.slot(SystemReminderCenter.request(slot, now: false).identifier) == slot)
        }
        for name in ["", "reminder-", "morning-20813", "reminder-20813-2", "other-20813"] { #expect(SystemReminderCenter.slot(name) == nil, "\(name)") }
    }

    // MARK: 예약하기

    @Test func followsTheRecords() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(overdue(model)) == nil)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)
        #expect(reminders.access == .allowed && !reminders.hasFailed)
        #expect(await center.waiting == [.schedule(model.today + 3), .schedule(model.today + 10)])
        #expect(await center.rung == 1)

        // 다시 맞추거나 앱을 새로 켜도 같은 일은 다시 울리지 않는다.
        await sync(reminders, model)
        await sync(try self.reminders(), model)
        #expect(await center.rung == 1)
        #expect(await center.visible.count == 1)

        let record = try #require(model.book.records.first?.id)
        #expect(await model.review(record, .noCharge) == nil)
        let asset = try #require(model.book.assets.first?.id)
        #expect(await model.deleteAsset(asset) == nil)
        await sync(reminders, model)
        #expect(await center.waiting.isEmpty)
        #expect(await center.visible.isEmpty)
    }

    @Test func ringsOnceAfterThePhoneAllowsIt() async throws {
        let model = await open(), reminders = try reminders()
        #expect(await model.save(overdue(model)) == nil)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)
        #expect(reminders.access == .unknown)
        await center.allow(.blocked)
        await sync(reminders, model)
        #expect(reminders.access == .blocked && !reminders.hasFailed)
        #expect(await center.waiting.isEmpty)
        #expect(await center.rung == 0)

        await center.allow(.allowed)
        reminders.ask(model)
        await reminders.work?.value
        #expect(await center.rung == 1)
        #expect(await center.waiting.count == 2)
    }

    @Test func turnsEverythingOffAndOn() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(overdue(model)) == nil)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)

        reminders.turn(false, model)
        await reminders.work?.value
        #expect(!reminders.isOn(model) && model.events.first == "결제 알림 끄기")
        #expect(await center.waiting.isEmpty)
        #expect(await center.visible.isEmpty)
        #expect(try self.reminders().isEnabled == false)
        // 기록마다 고른 알림은 그대로다.
        #expect(model.assetDraft(model.book.assets.first?.id)?.reminds == true)

        reminders.turn(true, model)
        await reminders.work?.value
        #expect(model.events.first == "결제 알림 켜기")
        #expect(await center.asked == 1)
        #expect(await center.rung == 2)
        #expect(await center.waiting.count == 2)

        reminders.turn(false, model)
        reminders.reset()
        await reminders.work?.value
        #expect(reminders.isEnabled)
        #expect(try self.reminders().isEnabled)
    }

    /// 예시에서는 묻지도 울리지도 않고, 내 알림의 예약과 설정도 그대로 둔다.
    @Test func leavesMyRemindersAloneWhileShowingAnExample() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)
        let waiting = await center.waiting

        model.startExample("TRIP")
        await sync(reminders, model)
        reminders.ask(model)
        reminders.turn(false, model)
        await reminders.work?.value
        #expect(!reminders.isOn(model) && reminders.isEnabled && model.events.first == "결제 알림 끄기")
        #expect(await center.waiting == waiting)
        #expect(await center.asked == 0)
        #expect(await center.rung == 0)
        await model.resumeLive()
        #expect(reminders.isOn(model))
    }

    /// 읽지 못한 기록은 빈 기록이 아니다.
    @Test func keepsRemindersWhenTheRecordsCannotBeRead() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)
        try Data("{".utf8).write(to: folder.appending(path: "ledger.json"))
        let broken = await open()
        #expect(broken.phase == .unreadable)
        await sync(reminders, broken)
        #expect(await center.waiting.count == 2)
    }

    @Test func triesAgainAfterAFailure() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        await center.fail(true)
        #expect(await model.save(overdue(model)) == nil)
        #expect(await model.save(maturing(model)) == nil)
        await sync(reminders, model)
        #expect(reminders.hasFailed)
        await center.fail(false)
        await sync(reminders, model)
        #expect(!reminders.hasFailed)
        #expect(await center.rung == 1)
        #expect(await center.waiting.count == 2)
    }

    // MARK: 아침 살펴보기

    @Test func looksOnlyWhenAsked() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(check(model, in: 3)) == nil)
        await sync(reminders, model)
        #expect(!reminders.isMorningOn(model) && reminders.summary(model) == nil)
        #expect(await center.waiting.isEmpty)

        reminders.turnMorning(true, model)
        await reminders.work?.value
        #expect(model.events.first == "아침 살펴보기 켜기" && reminders.summary(model) == "아침 살펴보기를 켰어요")
        let kept = try self.reminders()
        #expect(kept.isMorning)
        #expect(await center.asked == 1)
        #expect(await center.rung == 0)
        #expect(await center.waiting == [.morning(model.today + 3, count: 1)])

        // 기록이 바뀌면 다시 센다. 결제일 알림을 꺼도 아침 알림은 남는다.
        #expect(await model.save(check(model, in: 3)) == nil)
        reminders.turn(false, model)
        await reminders.work?.value
        #expect(await center.waiting == [.morning(model.today + 3, count: 2)])

        // 울린 뒤에 앱을 열면 거둔다.
        await center.ring(.morning(model.today, count: 1))
        await sync(reminders, model)
        #expect(await center.visible.isEmpty)

        reminders.turnMorning(false, model)
        await reminders.work?.value
        #expect(model.events.first == "아침 살펴보기 끄기")
        #expect(await center.waiting.isEmpty)

        // 모두 지우면 처음처럼 꺼진다.
        reminders.turnMorning(true, model)
        reminders.reset()
        let fresh = try self.reminders()
        #expect(!reminders.isMorning && !fresh.isMorning)
    }

    @Test func tellsWhyNothingRings() async throws {
        let model = await open(), reminders = try reminders()
        #expect(await model.save(check(model, in: 3)) == nil)
        reminders.turn(false, model)
        await reminders.work?.value
        #expect(reminders.summary(model) == nil)
        reminders.turnMorning(true, model)
        await reminders.work?.value
        #expect(reminders.summary(model) == "LEAP 알림을 아직 허용하지 않았어요")
        await center.allow(.blocked)
        await sync(reminders, model)
        #expect(reminders.summary(model) == "휴대폰에서 LEAP 알림이 꺼져 있어요" && !reminders.hasMorningFailed)
        #expect(await center.waiting.isEmpty)
    }

    /// 아침 알림만 예약하지 못했을 때 기록마다 보이는 알림 상태까지 잘못됐다고 하지 않는다.
    @Test func keepsTheTwoFailuresApart() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        await center.fail(true)
        #expect(await model.save(check(model, in: 3)) == nil)
        reminders.turnMorning(true, model)
        await reminders.work?.value
        #expect(reminders.hasMorningFailed && !reminders.hasFailed)

        #expect(await model.save(overdue(model)) == nil)
        reminders.turnMorning(false, model)
        await reminders.work?.value
        #expect(!reminders.hasMorningFailed && reminders.hasFailed)

        await center.fail(false)
        reminders.turnMorning(true, model)
        await reminders.work?.value
        #expect(!reminders.hasMorningFailed && !reminders.hasFailed)
        #expect(await center.waiting == [.morning(model.today + 3, count: 1)])
    }

    @Test func leavesMyMorningsAloneWhileShowingAnExample() async throws {
        let model = await open(), reminders = try reminders()
        await center.allow(.allowed)
        #expect(await model.save(check(model, in: 3)) == nil)
        reminders.turnMorning(true, model)
        await reminders.work?.value
        let waiting = await center.waiting

        model.startExample("TRIP")
        #expect(!reminders.isMorningOn(model))
        reminders.turnMorning(true, model)
        #expect(reminders.isMorningOn(model) && model.events.first == "아침 살펴보기 켜기" && reminders.summary(model) == "아침 살펴보기를 켰어요")
        reminders.turnMorning(false, model)
        await sync(reminders, model)
        #expect(!reminders.isMorningOn(model) && reminders.isMorning)
        #expect(await center.waiting == waiting)
        #expect(await center.asked == 1)
    }

    // MARK: 눌렀을 때

    @Test func opensWhatIsLeftToCheck() async throws {
        let model = await open()
        let noon = LocalDay.date(of: model.today)
        #expect(model.reminderTarget(.schedule(model.today), at: noon) == .list)
        #expect(await model.save(overdue(model)) == nil)
        let record = try #require(model.book.records.first?.id)
        #expect(model.reminderTarget(.schedule(model.today), at: noon) == .record(record))
        #expect(model.reminderTarget(.morning(model.today, count: 1), at: noon) == .today)
        #expect(await model.save(overdue(model, service: "youtube")) == nil)
        #expect(model.reminderTarget(.schedule(model.today), at: noon) == .records)
        #expect(await model.save(AssetDraft(kind: "SAVINGS", amount: "1000", hasMaturity: true, maturity: model.today + 2, reminds: true)) == nil)
        #expect(model.reminderTarget(.schedule(model.today), at: noon) == .list)
    }

    @Test func goesBackToTheListOfTheRecord() {
        let router = Router()
        router.select(.goals)
        router.follow(.list)
        router.follow(.list)
        #expect(router.tab == .goals && router[path: .goals] == [.notices])
        router.follow(.record("a"))
        #expect(router.tab == .spaces && router[path: .spaces] == [.subscriptions(records: true), .record("a")])
        router.follow(.records)
        #expect(router[path: .spaces] == [.subscriptions(records: true)])
        // 아침 알림은 오늘 탭의 첫 화면을 연다.
        router.tab = .today
        router.open(.notices)
        router.select(.goals)
        router.follow(.today)
        #expect(router.tab == .today && router[path: .today].isEmpty)
    }

    // MARK: 입력 화면

    @Test func explainsWhenEachExpenseRings() async throws {
        let model = await open()
        func reminder(_ draft: ExpenseDraft, _ isOn: Bool = true) -> StepItem.Switch? {
            model.questions(draft, reminders: isOn).first { $0.key == "alarm" }?.row
        }
        #expect(reminder(ExpenseDraft(service: "netflix")) == .init(title: "매월 결제일 알림", note: "결제 예정일 오전 9시 무렵에 알려드려요."))
        #expect(reminder(ExpenseDraft(service: "netflix", cycle: 3))?.title == "결제 전 알림")
        #expect(reminder(ExpenseDraft(service: "netflix", cycle: 12))?.note == "결제 일주일 전과 결제일 오전 9시 무렵에 알려드려요.")
        #expect(reminder(ExpenseDraft(service: "netflix", isTrial: true)) == .init(title: "결제 전 알림", note: "첫 결제 이틀 전과 결제일 오전 9시 무렵에 알려드려요."))
        #expect(reminder(ExpenseDraft(service: "netflix", cycle: 6, isTrial: true))?.note.hasSuffix("다음 갱신부터는 일주일 전에 알려드려요.") == true)
        #expect(reminder(ExpenseDraft(service: "netflix", cycle: 0)) == nil)
        #expect(reminder(ExpenseDraft(service: "netflix", reminds: true), false)?.note == "전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요.")
    }

    @Test func remembersTheSwitchOnlyWhenThereIsADay() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "5", reminds: true)) == nil)
        #expect(await model.save(ExpenseDraft(service: "youtube", cycle: 0, reminds: true)) == nil)
        #expect(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25", reminds: true)) == nil)
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", amount: "1000", reminds: true)) == nil)
        #expect(model.expenseDraft("netflix")?.reminds == true && model.expenseDraft("youtube")?.reminds == false)
        #expect(model.planDraft(model.book.plans.first?.id)?.reminds == true)
        #expect(model.assetDraft(model.book.assets.first?.id)?.reminds == false)
    }

    @Test func keepsTheDayWhenTheCycleBecomesMonthly() {
        var draft = ExpenseDraft(service: "netflix", cycle: 12, next: 20_813)
        draft.pay(every: 1)
        #expect(draft.cycle == 1 && draft.day == "26")
        draft.day = "3"
        draft.pay(every: 6)
        draft.pay(every: 1)
        #expect(draft.day == "3")
    }

    private func write(_ expense: String) throws {
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let text = #"{"version":7,"records":[],"expenses":[\#(expense)],"bankPlans":[],"goals":[],"tasks":[],"spaces":[],"ideaPauses":{}}"#
        try Data(text.utf8).write(to: folder.appending(path: "ledger.json"))
    }

    /// 열어 둔 고르기 화면이 지운 일정을 알아차린다. 알아차리지 못하면 지운 일정을 다시 저장할 수 있다.
    @Test func theListNoticesADeletedExpense() async throws {
        try write(#"{"id":"netflix","name":"넷플릭스","amount":17000,"day":5,"fixed":false,"remind":true,"excludedFrom":"2020-01"}"#)
        let model = await open()
        await confirmation { changed in
            withObservationTracking { _ = model.services(matching: "넷플") } onChange: { changed() }
            _ = await model.deleteExpense("netflix")
        }
        let left = model.services(matching: "넷플").sections
        #expect(left.flatMap(\.excluded).isEmpty && left.flatMap(\.tiles).map(\.note) == [nil])
    }

    /// 합계에서 빼 둔 일정은 새로 만들지 않고 되살린다.
    @Test func restoresAnExcludedExpense() async throws {
        try write(#"{"id":"netflix","name":"넷플릭스","amount":17000,"day":5,"fixed":false,"remind":true,"excludedFrom":"2020-01"}"#)
        let model = await open()
        let found = model.services(matching: "넷플").sections
        #expect(found.map(\.title) == ["구독"] && found.flatMap(\.excluded).map(\.title) == ["넷플릭스"] && found.flatMap(\.tiles).isEmpty)
        var draft = try #require(found.first?.excluded.first.flatMap { model.expenseDraft($0.id) })
        #expect(draft.exclusion == "2020년 1월부터 제외돼요.")
        func asksToRemind() -> Bool { model.questions(draft, reminders: true).contains { $0.key == "alarm" } }
        #expect(!model.check(draft).isReady && !asksToRemind())
        draft.resumes = true
        #expect(model.check(draft).isReady && asksToRemind() && model.check(draft).message == "넷플릭스 일정을 다시 포함했어요.")
        #expect(await model.save(draft) == nil)

        let added = model.services(matching: " 넷플 ").sections
        #expect(added.flatMap(\.excluded).isEmpty && added.flatMap(\.tiles).map(\.note) == ["1개 등록됨"])
        #expect(added.flatMap(\.tiles).map(\.value) == [.listed("netflix")])
        let nothing = model.services(matching: "없는 서비스")
        #expect(nothing.isMissing && nothing.sections.isEmpty && nothing.custom == "‘없는 서비스’ 직접 입력")
        let all = model.services(matching: "")
        #expect(all.typed.isEmpty && all.custom == "직접 입력" && all.sections.map(\.title) == ["구독", "고정비"])
        #expect(all.sections.last?.tiles.map(\.title) == ["통신비", "전기요금", "보험료", "월세", "관리비"])
        #expect(all.sections.last?.tiles.last?.value == .housing("관리비"))
    }

    /// 다음 달부터 빠질 일정은 아직 합계에 들어 있다. 다시 포함하지 않아도 고칠 수 있고, 고쳐도 빠질 달은 그대로다.
    @Test func editsAnExpenseThatLeavesNextMonth() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "5")) == nil)
        #expect(await model.exclude("netflix", true) == nil)
        var draft = try #require(model.expenseDraft("netflix"))
        let exclusion = try #require(draft.exclusion)
        #expect(model.check(draft).isReady && model.questions(draft, reminders: true).contains { $0.key == "alarm" })
        draft.amount = "18900"
        #expect(await model.save(draft) == nil)
        #expect(model.expenseDraft("netflix")?.exclusion == exclusion && model.book.month.total.text == "18,900원")
        draft.resumes = true
        #expect(await model.save(draft) == nil)
        #expect(model.expenseDraft("netflix")?.exclusion == nil)
    }

    @Test func keepsTheLinkedMerchantsUntilRemoved() async throws {
        try write(#"{"id":"netflix","name":"넷플릭스","amount":17000,"day":5,"fixed":false,"remind":false,"aliases":["새봄영상","새봄TV"]}"#)
        let model = await open()
        let original = try #require(model.expenseDraft("netflix"))
        #expect(original.aliases == ["새봄영상", "새봄TV"])
        var draft = original
        draft.amount = "18000"
        #expect(await model.save(draft) == nil)
        #expect(model.expenseDraft("netflix")?.aliases == original.aliases)
        draft.aliases.remove("새봄TV")
        #expect(await model.save(draft) == nil)
        #expect(await open().expenseDraft("netflix")?.aliases == ["새봄영상"])
    }

    @Test func explainsWhatChangesWithTheAmount() async throws {
        let model = await open()
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "비상금", amount: "1000000")) == nil)
        var draft = try #require(model.assetDraft(model.book.assets.first?.id))
        func amount() -> StepItem? { model.questions(draft, reminders: true).first { $0.key == "amount" } }
        #expect(amount()?.reading == "100만 원")
        draft.amount = "1500000"
        #expect(amount()?.reading == "150만 원 · 적어 둔 금액보다 +500,000원")
        draft.amount = "400000"
        #expect(amount()?.reading == "40만 원 · 적어 둔 금액보다 −600,000원")
        draft.amount = "0"
        #expect(amount()?.reading == nil && amount()?.hint == "정리한 항목으로 옮기고 지난 기록은 남겨요.")
        draft.amount = ""
        #expect(amount()?.hint == "금융사 앱에서 본 금액을 원화로 적어 주세요.")

        #expect(await model.save(PlanDraft(kind: "SAVINGS", amount: "10000", day: "1")) == nil)
        let single = try #require(model.planDraft(model.book.plans.first?.id))
        #expect(!model.check(single).isLinked)
        model.startExample("TRIP")
        let linked = try #require(model.planDraft("savings"))
        #expect(model.check(linked).isLinked)
    }
}

/// 휴대폰의 알림 센터를 대신한다.
private actor FakeCenter: ReminderCenter {
    private var permission = Reminders.Access.unknown
    private var fails = false
    private(set) var waiting: Set<ReminderSlot> = []
    private(set) var visible: Set<ReminderSlot> = []
    private(set) var asked = 0
    private(set) var rung = 0

    func allow(_ access: Reminders.Access) { permission = access }
    func fail(_ fails: Bool) { self.fails = fails }
    /// 예약한 때가 되어 휴대폰이 스스로 알렸다.
    func ring(_ slot: ReminderSlot) { visible.insert(slot) }

    func access() -> Reminders.Access { permission }
    func ask() { asked += 1 }
    func pending() -> Set<ReminderSlot> { waiting }
    func shown() -> Set<ReminderSlot> { visible }
    func cancel(_ slots: Set<ReminderSlot>) { waiting.subtract(slots) }
    func clear(_ slots: Set<ReminderSlot>) { visible.subtract(slots) }

    func add(_ slot: ReminderSlot, now: Bool) -> Bool {
        guard !fails else { return false }
        if now {
            visible.insert(slot)
            rung += 1
        } else {
            waiting.insert(slot)
        }
        return true
    }
}
