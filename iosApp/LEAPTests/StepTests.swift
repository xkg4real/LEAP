import Foundation
import Testing
@testable import LEAP

/// 차례를 정하는 규칙과 묻는 말은 `shared`의 시험이 확인한다. 여기서는 초안과 공용 코어를 잇는 다리와, 아이폰에만 있는 계산을 본다.
@MainActor
struct StepTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)

    private func open() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        return model
    }

    // MARK: 차례

    @Test func asksForANewAssetInOrder() async {
        let model = await open()
        var draft = AssetDraft(kind: "SAVINGS")
        func items() -> [StepItem] { model.questions(draft, reminders: true) }
        #expect(items().filter(\.isAsked).map(\.key) == ["kind", "amount", "name", "maturity"])

        var trail = StepTrail().begun(items())
        #expect(trail.counts && trail.current(items()) == "kind" && !trail.canGoBack(items()))
        trail = trail.passing("kind", items())
        draft.amount = "1000000"
        trail = trail.passing("amount", items()).passing("name", items())
        #expect(trail.current(items()) == "maturity")
        draft.mature(on: model.today + 90)
        trail = trail.passing("maturity", items())
        #expect(trail.current(items()).isEmpty && trail.goingBack(items()).current(items()) == "maturity")

        // 답한 줄을 눌러 돌아가 종류를 바꾸면 만기는 묻지 않고, 지나온 자리에서도 빠진다.
        trail = trail.going(to: "kind")
        draft.choose("INVEST")
        #expect(draft.maturity == nil && !draft.hasMaturity && !items().contains { $0.key == "maturity" })
        #expect(trail.passing("kind", items()).current(items()).isEmpty)
    }

    @Test func showsWhatIsAlreadyWrittenFirst() async throws {
        let model = await open()
        #expect(await model.save(AssetDraft(kind: "DEPOSIT", name: "비상금", amount: "1000000")) == nil)
        let saved = try #require(model.assetDraft(model.book.assets.first?.id))
        var items = model.questions(saved, reminders: true)
        let review = StepTrail(isSaved: true).begun(items)
        #expect(!review.counts && review.current(items).isEmpty && !review.canGoBack(items))
        #expect(model.check(saved).header == "비상금" && model.check(saved).subtitle?.hasSuffix("에 확인한 금액 1,000,000원") == true)

        // 대화에서 온 초안은 빠진 금액만 묻는다.
        var spoken = AssetDraft(kind: "SAVINGS", name: "여행 적금")
        items = model.questions(spoken, reminders: true)
        let trail = StepTrail(isHanded: true).begun(items)
        #expect(!trail.counts && trail.current(items) == "amount")
        spoken.amount = "500000"
        items = model.questions(spoken, reminders: true)
        #expect(trail.passing("amount", items).current(items).isEmpty)
    }

    @Test func offersToSaveEarlyOnlyAfterTheAmount() async {
        let model = await open()
        let draft = AssetDraft(kind: "SAVINGS", amount: "1000000")
        let items = model.questions(draft, reminders: true)
        let trail = StepTrail().begun(items)
        #expect(items.filter { trail.savesEarly($0, items, canSave: model.check(draft).isReady) }.map(\.key) == ["amount"])
        #expect(!items.contains { trail.savesEarly($0, items, canSave: false) })
    }

    @Test func clearsOnlyTheSkippedAnswer() {
        var draft = AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "500000", hasMaturity: true, maturity: 20_500, reminds: true)
        draft.skip("maturity")
        #expect(draft == AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "500000"))
        draft.skip("name")
        #expect(draft == AssetDraft(kind: "SAVINGS", amount: "500000"))
    }

    // MARK: 두 번 누름

    @Test func countsAHurriedDoubleTapOnce() {
        let place = CGPoint(x: 200, y: 700), near = CGPoint(x: 206, y: 708), far = CGPoint(x: 260, y: 700)
        /// 10초에 `place`를 누르고 10.05초에 손을 떼어 질문이 바뀌었다. 그 뒤의 누름마다 버렸는지를 돌려준다.
        func dropped(_ taps: (point: CGPoint, time: Double)...) -> [Bool] {
            var memory = TapMemory()
            memory.move(to: "kind", at: 0)
            let first = memory.drops(at: place, time: 10)
            memory.move(to: "amount", at: 10.05)
            return [first] + taps.map { memory.drops(at: $0.point, time: $0.time) }
        }
        #expect(dropped((near, 10.15)) == [false, true] && dropped((near, 10.45)) == [false, false])
        #expect(dropped((far, 10.15)) == [false, false])
        // iOS가 같은 누름을 다시 물어도, 멈추지 않고 한 번 더 눌러도 버린다.
        #expect(dropped((near, 10.15), (near, 10.15), (near, 10.4), (near, 10.8)) == [false, true, true, true, false])
        // 질문이 그대로면 빨리 눌러도 모두 받는다. 더하기 단추는 이어서 누른다.
        #expect(dropped((far, 11), (far, 11.1), (far, 11.2)) == [false, false, false, false])
    }

    // MARK: 금액 칸

    @Test func keepsTheCaretAroundTheCommas() {
        func change(_ shown: String, _ at: Int, _ length: Int, _ typed: String) -> String {
            let (raw, caret) = AmountTyping.change(shown: shown, range: NSRange(location: at, length: length), with: typed, decimals: false)
            return "\(raw) \(caret)"
        }
        // 끝에 이어 적으면 "12,345"의 끝, "1,2|34"의 가운데에 넣으면 "12,9|34"에 선다.
        #expect(change("1,234", 5, 0, "5") == "12345 6" && change("1,234", 3, 0, "9") == "12934 4")
        // "1,|234"에서 지우면 쉼표 앞의 1이 지워지고, "12,3|45"에서 지우면 "1,2|45"가 된다.
        #expect(change("1,234", 1, 1, "") == "234 0" && change("12,345", 3, 1, "") == "1245 3")
        // 모두 고른 채 새로 적거나 문구에서 복사한 금액을 붙여 넣는다.
        #expect(change("17,000", 0, 6, "9") == "9 1" && change("", 0, 0, "₩1,200,000원") == "1200000 9")
    }

    @Test func readsTheDecimalPointOfTheRegion() {
        func type(_ typed: String, after shown: String, decimals: Bool = true, point: String) -> String {
            AmountTyping.change(shown: shown, range: NSRange(location: shown.utf16.count, length: 0), with: typed, decimals: decimals, point: point).raw
        }
        #expect(type(",", after: "1,234", point: ",") == "1234.")
        #expect(type(".", after: "20", point: ".") == "20.")
        // 붙여 넣은 쉼표와 원화의 쉼표는 자릿수를 나눈 것이다.
        #expect(type("1,234.50", after: "", point: ",") == "1234.50")
        #expect(type(",", after: "1,234", decimals: false, point: ",") == "1234")
    }

    // MARK: 달력

    @Test func laysOutTheMonth() {
        // 2027년 3월 3일
        let march = MonthPage.holding(20_880)
        #expect(march.year == 2027 && march.month == 3)
        let page = march.moved(by: -1)
        // 2027년 2월 1일은 월요일이다.
        #expect(page.year == 2027 && page.month == 2 && page.lead == 1 && page.count == 28)
        #expect(page.first + Int64(page.count) == march.first)
        let next = page.moved(by: 10).moved(by: 1)
        #expect(next.year == 2028 && next.month == 1 && next.moved(by: 1).count == 29)
        #expect(MonthPage.spoken(page.first) == "2027년 2월 1일")
    }
}
