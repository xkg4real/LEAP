import Foundation
import Testing
@testable import LEAP

/// 어떤 글을 읽고 읽지 않는지는 `shared`의 `PastedPaymentTest`가 확인한다. 여기서는 읽은 값이 입력 화면에 맞게 채워지는지를 본다.
/// 결제 문구는 모두 지어냈다.
@MainActor
struct PasteTests {
    /// 붙여 넣은 글이 남아 있게, 시트에서 이어 연 화면은 한 단계씩 돌아온다.
    @Test func screensInsideTheSheetGoBackOneStep() {
        let router = Router()
        router.open(.notices)
        router.sheet = .paste
        router.steps = [.record("a"), .followUp("a")]
        router.back()
        router.say("고쳤어요")
        #expect(router.steps == [.record("a")] && router[path: .today] == [.notices] && router.snack != nil)
        router.close(.record("a"))
        #expect(router.steps.isEmpty && router.sheet == .paste && router.snack == nil)
        // 닫았다가 새로 열면 처음 화면부터 보인다.
        router.steps = [.paste]
        router.sheet = nil
        router.sheet = .expense(nil)
        #expect(router.steps.isEmpty)
    }

    private func open(_ expenses: ExpenseDraft...) async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        for expense in expenses { #expect(await model.save(expense) == nil) }
        return model
    }

    private func date(_ day: Int64) -> DateComponents {
        Calendar(identifier: .gregorian).dateComponents([.year, .month, .day], from: LocalDay.date(of: day))
    }

    /// 카드 문자에 적히는 "12/05 09:12".
    private func stamp(_ day: Int64) -> String { String(format: "%02d/%02d 09:12", date(day).month ?? 0, date(day).day ?? 0) }

    private func read(_ text: String, _ model: LedgerModel) throws -> PastedCharge {
        guard case .payment(let charge) = try #require(model.read(pasted: text)) else { throw CocoaError(.formatting) }
        return charge
    }

    private func form(_ step: ExpenseStep) throws -> ExpenseDraft {
        guard case .form(let draft) = step else { throw CocoaError(.formatting) }
        return draft
    }

    @Test func aMessageFillsTheFormAndNothingIsSavedYet() async throws {
        let model = await open()
        #expect(model.read(pasted: " \n ") == nil)
        let paid = model.today - 3
        let charge = try read("[Web발신]\n넷플릭스 17,000원 승인 \(stamp(paid))", model)
        #expect(charge.title == "넷플릭스" && charge.price == "17,000원" && charge.detail.hasSuffix("일 결제"))
        #expect(charge.matches.isEmpty && charge.review == nil && charge.notes.isEmpty)
        #expect(charge.action == "이 내용으로 적기" && charge.actionNote == nil)
        #expect(model.book.isEmpty && model.events.isEmpty)

        let draft = try form(charge.next)
        #expect(draft.id == nil && draft.service == "netflix" && draft.amount == "17000" && draft.currency == "KRW")
        #expect(draft.day == "\(date(paid).day ?? 0)" && draft.cycle == 1 && draft.isPasted && model.check(draft).isReady)
        #expect(await model.save(draft) == nil)
        #expect(model.book.expenses.map(\.title) == ["넷플릭스"])
    }

    /// 목록에 없는 가게는 이름 칸에만 채운다. 이름을 바꿔 저장하면 원래 가게 이름은 어디에도 남지 않는다.
    @Test func aRenamedShopLeavesNoTrace() async throws {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        let text = "새봄헬스 60,000원 승인 \(stamp(model.today - 3))"
        var draft = try form(read(text, model).next)
        #expect(draft.service == "custom" && draft.name == "새봄헬스")
        #expect(await model.save(draft) == nil)
        // 이름을 그대로 두면 다음 결제에서 같은 항목을 찾는다. 금액이 같으면 적어 둔 그대로 연다.
        let again = try read(text, model)
        let match = try #require(again.matches.first)
        #expect(match.title == "새봄헬스" && match.action == "열기" && !match.draft.isPasted)
        #expect(match.draft.id.flatMap(model.expenseDraft) == match.draft)

        draft = match.draft
        draft.name = "운동"
        #expect(await model.save(draft) == nil)
        #expect(try !String(contentsOf: folder.appending(path: LedgerFile.name), encoding: .utf8).contains("새봄헬스"))
    }

    /// 이미 적어 둔 항목이 있으면 새로 적기 전에 까닭을 묻는다.
    @Test func aNewPriceKeepsTheDayAndCycleAlreadyWritten() async throws {
        let model = await open(ExpenseDraft(service: "netflix", amount: "13500", day: "5"))
        let charge = try read("넷플릭스 17,000원 승인 \(stamp(model.today - 3))", model)
        let match = try #require(charge.matches.first)
        #expect(charge.action == "따로 추가하기" && charge.actionNote != nil)
        #expect(match.action == "금액 고치기" && match.draft.id != nil)
        #expect(match.draft.amount == "17000" && match.draft.day == "5" && match.draft.cycle == 1)
        #expect(await model.save(match.draft) == nil)
        #expect(model.book.expenses.count == 1 && model.book.expenses.first?.price == "17,000원")
        // 문구에 주기가 적혀 있을 때만 주기를 바꾼다.
        let yearly = try #require(read("넷플릭스 1년 이용권 170,000원 결제완료", model).matches.first)
        #expect(yearly.draft.cycle == 12)
    }

    /// 주기가 바뀌면 옛 주기의 다음 결제일을 새 주기의 결제일로 저장하지 않는다.
    @Test func aNewCycleTakesItsDateFromTheMessage() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "150000", cycle: 12, next: model.today + 40)) == nil)
        let paid = model.today - 3
        let match = try #require(read("넷플릭스 6개월 이용권 90,000원 승인 \(stamp(paid))", model).matches.first)
        #expect(match.draft.cycle == 6 && match.draft.next == paid && model.check(match.draft).isReady)
        // 글에 날짜가 없으면 옛 날짜를 남기지 않고 적게 한다.
        let undated = try #require(read("넷플릭스 6개월 이용권 90,000원 결제완료", model).matches.first)
        #expect(undated.draft.next == nil && undated.draft.day.isEmpty && !model.check(undated.draft).isReady)
        // 주기가 그대로면 적어 둔 날짜를 지킨다.
        let same = try #require(read("넷플릭스 연간 이용권 170,000원 승인 \(stamp(paid))", model).matches.first)
        #expect(same.draft.cycle == 12 && same.draft.next == model.today + 40)
    }

    /// 광고 문구 때문에 주기를 잘못 읽었으면, 주기만 되돌려도 적어 둔 결제일이 돌아온다.
    @Test func goingBackToTheOldCycleBringsBackItsDay() async throws {
        let model = await open(ExpenseDraft(service: "netflix", amount: "13500", day: "5"))
        let paid = model.today - 3
        for text in ["넷플릭스 17,000원 승인 \(stamp(paid))\n연간 이용권 출시", "넷플릭스 연간 구독 17,000원 결제완료"] {
            var draft = try #require(read(text, model).matches.first).draft
            #expect(draft.cycle == 12 && draft.kept != nil)
            draft.pay(every: 1)
            #expect(draft.day == "5" && draft.next == nil && draft.amount == "17000" && model.check(draft).isReady)
        }
        // 다시 매년을 고르면 글의 날짜이고, 직접 고친 날짜는 바꾸지 않는다.
        var draft = try #require(read("넷플릭스 연간 이용권 170,000원 승인 \(stamp(paid))", model).matches.first).draft
        draft.pay(every: 1)
        draft.pay(every: 12)
        #expect(draft.next == paid)
        draft.next = paid - 1
        draft.pay(every: 6)
        #expect(draft.next == paid - 1)
        draft.pay(every: 1)
        #expect(draft.day == "\(date(paid - 1).day ?? 0)")
        // 글의 날짜를 다시 골라도 직접 고른 것이라, 이미 고른 주기를 눌러 덮지 않는다.
        draft.pay(every: 12)
        draft.next = paid
        draft.pay(every: 12)
        #expect(draft.next == paid)
        draft.pay(every: 1)
        #expect(draft.day == "\(date(paid).day ?? 0)")
        draft.day = "26"
        draft.pay(every: 1)
        #expect(draft.day == "26")
        // 새로 적는 항목은 되돌릴 결제일이 없어 글의 날짜를 쓴다.
        var fresh = try form(read("티빙 연간 이용권 119,000원 승인 \(stamp(paid))", model).next)
        fresh.pay(every: 1)
        #expect(fresh.day == "\(date(paid).day ?? 0)")
        // 새로 적을 때도 직접 고친 날이 남는다.
        fresh.pay(every: 12)
        fresh.next = paid - 1
        fresh.pay(every: 1)
        #expect(fresh.day == "\(date(paid - 1).day ?? 0)")
        // 체험을 켜서 고른 첫 결제일은 체험을 끄면 결제일에 남지 않는다.
        var tried = try form(read("티빙 13,900원 승인 \(stamp(paid))", model).next)
        tried.isTrial = true
        tried.trialDate = model.today + 14
        #expect(model.check(tried).date == model.today + 14 && model.check(tried).isReady)
        tried.isTrial = false
        tried.pay(every: 12)
        #expect(model.check(tried).date == paid)
        tried.pay(every: 1)
        #expect(tried.day == "\(date(paid).day ?? 0)")
        // 따로 내지 않음을 거쳐 매월로 돌아와도 적어 둔 날이다.
        var back = try #require(read("넷플릭스 연간 이용권 170,000원 승인 \(stamp(paid))", model).matches.first).draft
        back.pay(every: 0)
        back.pay(every: 1)
        #expect(back.day == "5")
    }

    /// 다른 요금에 포함됐다고 적어 둔 구독이 따로 결제됐으면 이제 따로 내는 것이다. 형식만 맞춘 결제일은 쓰지 않는다.
    @Test func anIncludedSubscriptionIsNowPaidSeparately() async throws {
        let model = await open(ExpenseDraft(service: "netflix", cycle: 0))
        let paid = model.today - 3
        let match = try #require(read("넷플릭스 17,000원 승인 \(stamp(paid))", model).matches.first)
        #expect(match.draft.cycle == 1 && match.draft.amount == "17000" && match.draft.day == "\(date(paid).day ?? 0)")
        #expect(await model.save(match.draft) == nil)
        #expect(model.book.expenses.count == 1 && model.book.expenses.first?.price == "17,000원")
    }

    @Test func aYearlyPassKeepsItsDate() async throws {
        let model = await open()
        let paid = model.today - 3
        let day = date(paid)
        let text = String(format: "티빙 1년 이용권 119,000원 결제완료 %d-%02d-%02d", day.year ?? 0, day.month ?? 0, day.day ?? 0)
        let draft = try form(read(text, model).next)
        #expect(draft.service == "tving" && draft.cycle == 12 && draft.next == paid && model.check(draft).isReady)
    }

    @Test func anUnknownDayStaysEmpty() async throws {
        let model = await open()
        let charge = try read("넷플릭스 13,500원 결제완료", model)
        #expect(charge.detail.isEmpty && charge.notes.contains { $0.hasPrefix("결제일은 다음 화면에서") })
        let draft = try form(charge.next)
        #expect(draft.day.isEmpty && draft.next == nil && !model.check(draft).isReady)
        let items = model.questions(draft, reminders: true)
        #expect(StepTrail(isHanded: true).begun(items).current(items) == "day")
    }

    @Test func foreignMoneyKeepsItsCurrency() async throws {
        let model = await open()
        let draft = try form(read("CHATGPT USD 20.00 해외승인 \(stamp(model.today - 3))", model).next)
        #expect(draft.service == "chatgpt" && draft.currency == "USD" && draft.amount == "20.00")
    }

    /// 결제 대행의 이름만 적혀 있으면 짐작하지 않고 서비스를 고르게 한다. 고른 항목에는 읽은 값을 채운다.
    @Test func onlyAProcessorNameAsksForTheService() async throws {
        let model = await open()
        let paid = model.today - 3
        var draft = try form(read("APPLE.COM/BILL 14,900원 승인 \(stamp(paid))", model).next)
        #expect(draft.service.isEmpty && draft.isPasted && draft.amount == "14900" && draft.day == "\(date(paid).day ?? 0)")
        // 넘어온 값은 다시 묻지 않는다.
        let trail = StepTrail(isHanded: true).begun(model.questions(draft, reminders: true))
        #expect(!trail.counts && trail.current(model.questions(draft, reminders: true)) == "service")
        draft.choose(.listed("tving"))
        #expect(trail.passing("service", model.questions(draft, reminders: true)).path.last == "")
        #expect(await model.save(draft) == nil)
        #expect(model.book.expenses.map(\.title) == ["티빙"])
    }

    @Test func aChargeAfterCancellingPointsAtItsRecord() async throws {
        let model = await open()
        #expect(await model.save(FollowUpDraft(service: "wavve", channel: "WEB", requested: model.today - 10, due: model.today + 5)) == nil)
        let review = try #require(read("웨이브 13,900원 승인 \(stamp(model.today - 3))", model).review)
        #expect(review.id == model.book.records.first?.id && review.note.contains("해지를 신청한 뒤에 결제됐어요"))
    }

    @Test func whatCannotBeReadSaysWhy() async throws {
        let model = await open()
        #expect(model.read(pasted: "넷플릭스 17,000원 승인취소 \(stamp(model.today - 3))") == .problem("취소된 결제예요. 정기지출로 적지 않아도 돼요."))
        guard case .problem = try #require(model.read(pasted: "내일 저녁에 만나요")) else {
            Issue.record("결제가 아닌 글을 읽었다")
            return
        }
    }
}
