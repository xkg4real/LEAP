import Testing
@testable import LEAP

struct PageMotionTests {
    @Test func theFirstFourCardsStartInOrder() {
        let visit = TabVisit()
        #expect(visit.duration == 555)
        #expect((0...5).map(visit.start) == [0, 45, 90, 135, 135, 135])
        for index in 0...6 {
            let start = visit.start(index)
            #expect(visit.opacity(at: start, order: index) == 0)
            #expect(visit.lift(at: start, order: index) == 24)
            #expect(visit.opacity(at: start + 50, order: index) == 0.5)
            #expect(visit.opacity(at: start + 100, order: index) == 1)
            #expect(visit.lift(at: start + 100, order: index) > 8)
            #expect(visit.lift(at: start + 420, order: index) == 0)
        }
    }

    @Test func aReturnStartsOpaqueAndFinishesSooner() {
        let visit = TabVisit(from: .more, to: .today, previous: TabVisit())
        #expect(visit.duration == 295)
        #expect((0...5).map(visit.start) == [0, 25, 50, 75, 75, 75])
        #expect(visit.opacity(at: 0, order: 3) == 1)
        #expect(visit.lift(at: 75, order: 3) == 12)
        #expect(visit.lift(at: 295, order: 5) == 0)
        #expect(visit.slide(at: 0) == -28)
        #expect(visit.slide(at: 100) < 0 && visit.slide(at: 280) == 0)
    }

    @MainActor @Test func theLastTabWinsAndBackingOutDoesNotReplayIt() throws {
        let router = Router()
        #expect(router.visits[.today]?.slide(at: 0) == 0)
        router.select(.more)
        router.tab = .spaces
        router.tab = .goals
        let first = try #require(router.visits[.goals])
        #expect(!first.again && first.slide(at: 0) == 28)
        router.open(.notices)
        router.back()
        router.select(.goals)
        #expect(router.visits[.goals]?.number == first.number)
        router.tab = .more
        router.tab = .goals
        let back = try #require(router.visits[.goals])
        #expect(back.again && back.number == first.number + 1 && back.slide(at: 0) == -28)
    }

    @MainActor @Test func aDetailCoversItsRootUntilTheNextTabVisit() {
        let router = Router()
        router.showSubscriptions(records: true)
        #expect(router.visits[.spaces]?.coveredByDetail == true)
        router.tab = .today
        router.tab = .spaces
        router.back()
        #expect(router.visits[.spaces]?.coveredByDetail == true)
        router.tab = .today
        router.select(.spaces)
        #expect(router.visits[.spaces]?.coveredByDetail == false)
    }

    @Test func reducedMotionKeepsAllButtonsAtTheirOriginalSize() {
        let kinds: [PressKind] = [.card, .button, .row, .text, .icon]
        #expect(kinds.map { $0.scale(pressed: true, still: false) } == [0.98, 0.97, 0.96, 0.94, 0.9])
        for kind in kinds {
            #expect(kind.scale(pressed: false, still: false) == 1)
            #expect(kind.scale(pressed: true, still: true) == 1)
        }
    }
}
