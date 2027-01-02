import Testing
@testable import LEAP

struct ValueMotionTests {
    @MainActor @Test func pricesBelongToOneBookDayAndPosition() {
        let prices = ValueHistory<String>()
        let live = ValueBook(run: 1, day: 20)
        let example = ValueBook(run: 2, day: 20)
        let tomorrow = ValueBook(run: 1, day: 21)
        #expect(prices.last(at: .calendar, in: live) == nil)
        prices.keep("1,234원", at: .calendar, in: live)
        prices.keep("5,678원", at: .expenses, in: live)
        #expect(prices.last(at: .calendar, in: live) == "1,234원")
        #expect(prices.last(at: .expenses, in: live) == "5,678원")
        #expect(prices.last(at: .calendar, in: tomorrow) == nil)
        #expect(prices.last(at: .calendar, in: example) == nil)
        prices.keep("9,000원", at: .calendar, in: example)
        #expect(prices.last(at: .expenses, in: live) == nil)
        #expect(ValueHistory<String>().last(at: .calendar, in: example) == nil)
        prices.switchTo(tomorrow)
        #expect(prices.last(at: .calendar, in: example) == nil)
    }

    @MainActor @Test func progressInAnotherGoalOrAnotherTabIsIndependent() {
        let lengths = ValueHistory<Double>()
        let book = ValueBook(run: 3, day: 100)
        lengths.keep(0.5, at: .goal("a", .today), in: book)
        #expect(lengths.last(at: .goal("b", .today), in: book) == nil)
        #expect(lengths.last(at: .goal("a", .goals), in: book) == nil)
        #expect(lengths.last(at: .goal("a", .today), in: book) == 0.5)
    }

    @Test func onlyAChangedValueOnReturnWaits() {
        #expect(ValueArrival(visible: false, alreadyHere: true, changes: true, still: false) == .hidden)
        #expect(ValueArrival(visible: true, alreadyHere: false, changes: true, still: false) == .afterReturn)
        #expect(ValueArrival(visible: true, alreadyHere: false, changes: true, still: true) == .immediate)
        #expect(ValueArrival(visible: true, alreadyHere: true, changes: true, still: false) == .immediate)
        #expect(ValueArrival(visible: true, alreadyHere: false, changes: false, still: false) == .immediate)
    }

    @Test func onlyChangedPositionsWaitAndFallingReversesTheOrder() {
        let up = AmountRoll(from: "11,111원", to: "71,777원")
        let down = AmountRoll(from: "71,777원", to: "11,111원")
        #expect(up.rises && !down.rises)
        #expect(up.letters.map(\.delay) == [0, 0, 0, 28, 56, 84, 0])
        #expect(down.letters.map(\.delay) == [84, 0, 0, 56, 28, 0, 0])
        let long = AmountRoll(from: "0원", to: "123,456,789,123원")
        #expect(long.letters.allSatisfy { $0.delay <= 180 })
    }

    @Test func rightmostDigitsStayAlignedWhenTheNumberGrows() {
        let first = AmountRoll(from: "", to: "999원")
        let second = AmountRoll(from: "999원", to: "1,099원")
        #expect(first.letters.map(\.id) == second.letters.suffix(4).map(\.id))
        #expect(second.letters.map(\.delay) == [0, 28, 56, 0, 0, 0])
    }

    @Test func usesTheFirstDifferentSignedAmount() {
        #expect(AmountRoll(from: "-5,000원", to: "-4,000원").rises)
        #expect(!AmountRoll(from: "1,000원", to: "-1,000원").rises)
        let before = "+ USD 15.30 + EUR 10.50"
        let after = "+ USD 15.30 + EUR 9.50"
        let roll = AmountRoll(from: before, to: after)
        #expect(!roll.rises)
        #expect(roll.letters.map(\.text).joined() == after)
        #expect(Set(roll.letters.map(\.id)).count == after.count)
    }

    @Test func aRowOfBarsFinishesInTheSameTimeAsOneBar() {
        let single = GrowthTiming()
        let first = GrowthTiming(index: 0, count: 6)
        let last = GrowthTiming(index: 5, count: 6)
        #expect(single.duration == 0.52 && single.delay == 0)
        #expect(first.delay == 0 && first.duration == last.duration)
        #expect(abs(last.delay - 0.182) < 0.0001)
        #expect(abs(last.delay + last.duration - single.duration) < 0.0001)
    }
}
