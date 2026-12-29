import Foundation
import Testing
@testable import LEAP

/// 날짜마다의 일정과 문구는 `shared`의 시험이 확인한다. 여기서는 그 값이 화면의 달력으로 옮겨지는지와, 아이폰에만 있는 판단을 본다.
@MainActor
struct CalendarTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    /// 저마다 새 폴더에 적어 앞의 기록이 섞이지 않게 한다. `ledger`를 넘기면 그 기록 파일로 시작한다.
    private func open(_ ledger: String? = nil) async throws -> LedgerModel {
        let place = folder.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        if let ledger {
            try FileManager.default.createDirectory(at: place, withIntermediateDirectories: true)
            try Data(ledger.utf8).write(to: place.appending(path: LedgerFile.name))
        }
        let model = LedgerModel(file: LedgerFile(folder: place))
        await model.reload()
        return model
    }

    private func example(_ name: String) async throws -> [CalendarMonth] {
        let model = try await open()
        model.startExample(name)
        return months(of: model)
    }

    /// 볼 수 있는 달을 모두 넘겨 본다.
    private func months(of model: LedgerModel) -> [CalendarMonth] { (-1...13).compactMap(model.calendar(ahead:)) }

    // MARK: 달력

    @Test func appearsWithTheFirstSchedule() async throws {
        let blank = try await open()
        #expect(blank.book.board.calendar == nil && months(of: blank).isEmpty)
        // 합계에서 모두 뺐으면 달력 대신 안내가 나온다.
        let excluded = try await open("""
        {"version":2,"records":[],"expenses":[{"id":"netflix","name":"넷플릭스","amount":17000,"day":5,"fixed":false,"excludedFrom":"2020-01"}]}
        """)
        #expect(excluded.book.board.calendar == nil && excluded.book.board.guide == .noneThisMonth)
        let expense = try await open()
        #expect(await expense.save(ExpenseDraft(service: "netflix", amount: "17000", day: "5")) == nil)
        let salary = try await open()
        #expect(await salary.save(PlanDraft(kind: "SALARY", label: "월급", amount: "3000000", day: "25")) == nil)
        let asset = try await open()
        #expect(await asset.save(AssetDraft(kind: "SAVINGS", name: "적금", amount: "1000000", hasMaturity: true, maturity: asset.today)) == nil)
        for model in [expense, salary, asset] {
            let months = months(of: model)
            #expect(months.map(\.id) == Array(0...12) && months[0].opening == model.today)
            #expect(months[0].days.filter(\.isToday).map(\.id) == [model.today])
        }
    }

    @Test func readsAnExampleMonthByMonth() async throws {
        let months = try await example("NORMAL")
        let december = try #require(months.first)
        #expect(december.name == "12월" && december.heading == "이번 달 정기지출" && december.total == "96,000원" && december.foreign == nil)
        #expect(december.summary == ["결제 57,000원", "예정 39,000원"] && december.kinds.map(\.title) == ["결제"])
        // 2026년 12월 1일은 화요일이다.
        #expect(december.lead == 2 && december.weeks.count == 5 && december.opening == 20_807)
        let today = try #require(december.day(20_807))
        #expect(today.isToday && today.number == 20 && today.title == "오늘은 나갈 돈이 없어요" && today.spoken == "오늘 12월 20일, 일정 없음")
        #expect(today.next == CalendarMonth.Next(text: "12월 22일 전기요금 30,000원", day: 20_809))
        #expect(december.days.count { $0.next != nil } == 1)

        let january = months[1]
        #expect(january.name == "2027년 1월" && january.heading == "1월 정기지출" && january.summary == ["결제 5건 예정"])
        #expect(january.lead == 5 && january.weeks.count == 6 && january.opening == 20_823)
        #expect(january.day(january.opening)?.title == "1월 5일 결제가 1건 있어요")

        for month in months {
            #expect(month.weeks.allSatisfy { $0.count == 7 })
            #expect(month.weeks.joined().compactMap(\.self) == month.days)
        }
    }

    @Test func listsEveryKindOfScheduleInOrder() async throws {
        let months = try await example("TRIP")
        func day(_ month: Int, _ number: Int) throws -> CalendarMonth.Day { try #require(months[month].days.first { $0.number == number }) }

        let both = try day(0, 14)
        #expect(both.lines.map(\.title) == ["보험료", "여행 적금"] && both.lines.map(\.note) == ["고정비 · 결제", "적금 · 확인 완료"])
        #expect(both.lines.map(\.price) == ["15,000원", "500,000원"] && both.marks == [.payment, .saving] && both.isPast && both.sum == nil)
        // 예시의 정기지출은 상세를, 입출금과 자산은 고치는 화면을 연다.
        #expect(both.lines.map(\.target) == [.screen(.bill("insurance")), .sheet(.plan("savings"))])
        #expect(try day(0, 8).lines.map(\.target) == [.screen(.subscription("youtube"))])

        let salary = try day(0, 10)
        #expect(salary.lines.map(\.price) == ["+3,000,000원"] && salary.lines.map(\.note) == ["확인 완료"] && salary.marks == [.income])
        let end = try day(1, 15)
        #expect(end.lines == [TodayBook.Line(
            id: "asset:deposit", title: "정기예금", note: "예금 만기", price: "5,000,000원", mark: "deposit", target: .sheet(.asset("deposit"))
        )])
        #expect(months[0].kinds.map(\.title) == ["결제", "들어올 돈", "저축·이체·만기"])
    }

    /// 정기지출과 입출금, 자산의 식별자는 서로 겹칠 수 있다. 줄의 식별자까지 같으면 화면이 줄을 섞는다.
    @Test func keepsLinesApartEvenWithTheSameID() async throws {
        let blank = try await open()
        let (today, number) = (blank.today, blank.book.month.day)
        let model = try await open("""
        {"version":7,"records":[],"goals":[],"tasks":[],"spaces":[],"ideaPauses":{},
        "expenses":[{"id":"netflix","name":"넷플릭스","amount":17000,"day":\(number),"fixed":false},
        {"id":"claude","name":"Claude","amount":2000,"day":\(number),"fixed":false,"currency":"USD"}],
        "bankPlans":[{"id":"netflix","kind":"SALARY","label":"월급","amount":3000000,"day":\(number),"remind":false}],
        "assets":[{"id":"netflix","kind":"DEPOSIT","name":"여행 예금","history":{"2026-01":1000000},"checkedDay":20470,"maturity":\(today),"remind":false}]}
        """)
        let month = try #require(model.book.board.calendar)
        let day = try #require(month.day(today))
        #expect(day.lines.map(\.id) == ["pay:netflix", "pay:claude", "plan:netflix", "asset:netflix"])
        #expect(day.lines.map(\.target) == [
            .sheet(.expense("netflix")), .sheet(.expense("claude")), .sheet(.plan("netflix")), .sheet(.asset("netflix")),
        ])
        #expect(day.title == "오늘 결제가 2건 있어요" && day.sum == "합계 17,000원 + USD 20.00" && day.next == nil)
        #expect(day.marks == [.payment, .payment, .income, .saving] && day.more == 0 && !day.isPast)
        #expect(month.total == "17,000원" && month.foreign == "USD 20.00" && month.summary == ["지난 일정 0원", "오늘부터 17,000원"])
    }

    /// 열두 달보다 먼 결제는 달력을 넘겨도 볼 수 없으므로 글로만 알린다.
    @Test func namesAPaymentBeyondTheLastMonth() async throws {
        let model = try await open()
        #expect(await model.save(ExpenseDraft(service: "custom", name: "도메인", amount: "33000", cycle: 12, next: model.today + 400)) == nil)
        let next = try #require(model.book.board.calendar?.day(model.today)?.next)
        #expect(next.day == nil && next.text.hasSuffix(" 도메인 33,000원"))
    }

    /// 넘겨 본 달은 기록이나 날짜가 바뀌면 새로 만든다.
    @Test func makesTheMonthsAgainWhenTheRecordsChange() async throws {
        let model = try await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "5")) == nil)
        let before = try #require(model.calendar(ahead: 1))
        #expect(before.total == "17,000원" && model.calendar(on: before.opening) == before)
        #expect(await model.save(ExpenseDraft(service: "tving", amount: "9500", day: "6")) == nil)
        #expect(model.calendar(ahead: 1)?.total == "26,500원")
        // 볼 수 없는 날은 이번 달을 보여 주게 없다고 답한다.
        #expect(model.calendar(on: model.today - 40) == nil && model.calendar(on: model.today + 500) == nil)
    }

    // MARK: 고른 날

    @Test func forgetsThePickedDayWhenTodayOrTheBookChanges() {
        let picked = PickedDay(run: 1, today: 20_807, day: 20_823)
        #expect(PickedDay.day(nil, run: 1, today: 20_807) == 20_807)
        #expect(PickedDay.day(picked, run: 1, today: 20_807) == 20_823)
        #expect(PickedDay.day(picked, run: 1, today: 20_808) == 20_808)
        #expect(PickedDay.day(picked, run: 2, today: 20_807) == 20_807)
    }

    @Test func turnsWithAPushOrAFlick() {
        // 충분히 밀었을 때.
        #expect(CalendarMonth.turn(-57, speed: 0) == 1 && CalendarMonth.turn(57, speed: 0) == -1)
        #expect(CalendarMonth.turn(-56, speed: 0) == 0 && CalendarMonth.turn(56, speed: 336) == 0)
        // 짧게 튕겨도 넘어간다.
        #expect(CalendarMonth.turn(-12, speed: -337) == 1 && CalendarMonth.turn(12, speed: 337) == -1)
        // 밀다가 반대로 튕기면 넘기지 않고, 느리게 되돌아온 것은 튕긴 것이 아니다.
        #expect(CalendarMonth.turn(-90, speed: 337) == 0 && CalendarMonth.turn(90, speed: -337) == 0)
        #expect(CalendarMonth.turn(-90, speed: 200) == 1)
        // 손짓이 끊기거나 처음 자리로 돌아왔으면 넘기지 않는다.
        #expect(CalendarMonth.turn(0, speed: 0) == 0 && CalendarMonth.turn(0, speed: 337) == 0)
    }

    // MARK: 속도

    /// 저장할 때마다 열세 달을 미리 만든다. 얼마나 걸리는지 적어 두기만 하고 통과 기준으로 삼지 않는다.
    @Test func writesDownHowLongAFullBookTakes() async throws {
        let expenses = (0..<200).map {
            #"{"id":"item-\#($0)","service":"custom","name":"항목 \#($0)","amount":\#(1_000 + $0),"day":\#($0 % 28 + 1),"fixed":false}"#
        }
        let model = try await open("""
        {"version":6,"records":[],"expenses":[\(expenses.joined(separator: ","))],"bankPlans":[],"goals":[],"tasks":[],"spaces":[],"ideaPauses":{}}
        """)
        #expect(model.book.expenses.count == 200)
        // 1일에는 여덟 건이 있다. 점은 세 개만 찍고 나머지는 수로 적는다.
        let first = try #require(model.book.board.calendar?.days.first)
        #expect(first.lines.count == 8 && first.marks == [.payment, .payment, .payment] && first.more == 5)
        let time = ContinuousClock().measure { _ = RecordBook(model.ledger, today: model.today) }
        print("정기지출 200건으로 화면의 값을 만든 시간: \(time)")
    }
}
