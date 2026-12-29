import Foundation
import Testing
@testable import LEAP

/// 안내의 문구와 차례는 `shared`의 `GuideTest`가 확인한다. 여기서는 기기에 남긴 값으로 이어 가는지, 사용법의 줄이 맞는 화면을 여는지를 본다.
@MainActor
struct GuideTests {
    private let suite = UUID().uuidString

    private func settings() throws -> UserDefaults { try #require(UserDefaults(suiteName: suite)) }

    /// 앱을 켜고 기록을 읽은 모습.
    private func open(hasRecords: Bool) throws -> FirstGuide {
        let guide = FirstGuide(settings: try settings())
        #expect(guide.isUndecided && AppTab.allCases.allSatisfy { guide.step(on: $0) == nil })
        guide.decide(hasRecords: hasRecords)
        #expect(!guide.isUndecided)
        return guide
    }

    private func model() async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)))
        await model.reload()
        return model
    }

    @Test func keepsGoingAfterTheFirstExpenseAndARestart() throws {
        let guide = try open(hasRecords: false)
        #expect(guide.step(on: .today)?.count == 1)
        // 첫 카드를 보기 전에 지출을 적고 앱을 껐다 켜도 이어진다.
        #expect(try open(hasRecords: true).step(on: .today) != nil)
        guide.visit(.today)
        guide.visit(.goals)
        let later = try open(hasRecords: true)
        #expect(later.step(on: .goals)?.count == 2 && later.step(on: .spaces)?.count == 3)
        #expect(later.advance(from: .goals) == .spaces)
    }

    @Test func neverStartsForSomeoneWhoAlreadyHasRecords() throws {
        #expect(try open(hasRecords: true).step(on: .today) == nil)
        // 기록을 하나씩 모두 지운 뒤에 켜도 나오지 않는다.
        #expect(try open(hasRecords: false).step(on: .today) == nil)
    }

    @Test func nextVisitsEveryTabAndEndsOnToday() throws {
        let guide = try open(hasRecords: false)
        // 내 정보를 먼저 눌러도 나머지를 마저 보여 준다.
        var tab = AppTab.more, seen: [AppTab] = []
        while let step = guide.step(on: tab), seen.count < 6 {
            guide.visit(tab)
            seen.append(tab)
            #expect(step.tab == tab && step.count == seen.count && step.isLast == (seen.count == 5))
            tab = guide.advance(from: tab)
        }
        #expect(seen == [.more, .today, .spaces, .assistant, .goals] && tab == .today)
        #expect(guide.arrival == nil)
        #expect(try open(hasRecords: false).step(on: .today) == nil)
    }

    /// 대화를 시작한 LEAP AI에는 카드가 없다. 본 것으로 세어 `다음`이 그 탭에 갇히지 않는다.
    @Test func skipsATabThatNeedsNoCard() throws {
        let guide = try open(hasRecords: true)
        #expect(!guide.isWaiting(for: .assistant))
        guide.restart()
        #expect(guide.isWaiting(for: .assistant))
        guide.visit(.assistant)
        #expect(!guide.isWaiting(for: .assistant))
        var tab = AppTab.today, seen: [AppTab] = []
        while guide.step(on: tab) != nil, seen.count < 6 {
            guide.visit(tab)
            seen.append(tab)
            tab = guide.advance(from: tab)
        }
        #expect(seen == [.today, .spaces, .goals, .more])
    }

    /// 첫 기록을 적은 뒤의 오늘 화면에서는 이미 한 일을 다시 권하지 않는다. 차례는 그대로 이어진다.
    @Test func doesNotAskForWhatIsAlreadyDone() throws {
        let guide = try open(hasRecords: false)
        guide.visit(.today)
        let before = try #require(guide.step(on: .today)), after = try #require(guide.step(on: .today, isRecorded: true))
        #expect(before.title != after.title && !before.tips.isEmpty && after.tips.isEmpty && after.note != nil)
        #expect(after.count == before.count && !after.isLast && guide.advance(from: .today) == .spaces)
        #expect(guide.step(on: .spaces, isRecorded: true) == guide.step(on: .spaces))
    }

    /// 첫 단추는 탭마다 처음 볼 때 한 번만 보이게 밀고, 초점은 안내가 데려왔을 때만 옮긴다.
    @Test func movesTheScreenOnlyOnTheFirstLook() throws {
        let guide = try open(hasRecords: false)
        // 화면이 카드를 띄울 때마다 하는 일.
        func show(_ tab: AppTab) -> Bool {
            guide.visit(tab)
            return guide.land(on: tab)
        }
        #expect(!show(.today) && guide.landings == 1 && guide.focusMoves == 0)
        #expect(guide.advance(from: .today) == .spaces && guide.arrival == .spaces)
        #expect(show(.spaces) && guide.landings == 2 && guide.focusMoves == 1)
        // 저장하고 돌아왔을 때는 보던 자리를 바꾸지 않는다.
        #expect(!show(.spaces) && !show(.today) && guide.landings == 2 && guide.focusMoves == 1)
        // 가던 길에 다른 탭을 직접 눌렀으면 초점은 옮기지 않는다. 나중에 그 탭에 가도 마찬가지다.
        _ = guide.advance(from: .spaces)
        #expect(!show(.more) && guide.arrival == nil)
        #expect(!show(.assistant) && guide.landings == 4 && guide.focusMoves == 1)
        // 다시 보면 처음 보는 것처럼 한다.
        guide.restart()
        #expect(show(.today) && guide.landings == 5 && guide.focusMoves == 2)
    }

    @Test func canBeSeenAgainAndForgotten() throws {
        let guide = try open(hasRecords: true)
        guide.restart()
        #expect(guide.arrival == .today && guide.step(on: .today)?.count == 1 && guide.step(on: .more)?.isLast == false)
        #expect(try open(hasRecords: true).step(on: .today) != nil)
        guide.finish()
        #expect(guide.step(on: .today) == nil && guide.arrival == nil)
        // 모두 지우면 처음 설치한 것처럼 다시 정한다. 켜 둔 앱에서도 바로 그렇게 한다.
        guide.reset()
        #expect(guide.isUndecided)
        #expect(try settings().string(forKey: FirstGuide.key) == nil)
        guide.decide(hasRecords: false)
        #expect(guide.step(on: .today) != nil)
    }

    /// 기록을 열지 못한 화면에서 되살리면 시작할지 정하기 전이다. 그래도 끝낸 것으로 남겨 다음에 열었을 때 나오지 않는다.
    @Test func restoringEndsTheGuideBeforeItIsDecided() throws {
        let guide = FirstGuide(settings: try settings())
        guide.finish()
        #expect(!guide.isUndecided)
        guide.decide(hasRecords: false)
        #expect(guide.step(on: .today) == nil)
        #expect(try open(hasRecords: false).step(on: .today) == nil)
    }

    /// 지울 때 설정을 모두 비우므로 안내를 본 기록도 남지 않는다.
    @Test func erasingEverythingForgetsTheGuide() async throws {
        try open(hasRecords: true).finish()
        #expect(await model().eraseEverything(settings: try settings()))
        #expect(try settings().string(forKey: FirstGuide.key) == nil)
    }

    @Test func eachCardNamesTwoThingsToPress() async throws {
        let guide = try open(hasRecords: false)
        for tab in AppTab.allCases {
            let step = try #require(guide.step(on: tab))
            #expect(step.tips.count == 2, "\(tab)")
            // 낮은 화면에서는 제목만 보이므로 소리로는 모두 들려준다.
            #expect(step.spoken.hasPrefix(step.title) && step.spoken.hasSuffix("탭 5개 가운데 1개를 봤어요."))
            #expect(step.tips.allSatisfy { step.spoken.contains($0.press + $0.result) } && step.note.map(step.spoken.contains) != false)
        }
        // 대화의 첫 화면에서 처음 할 말의 맨 앞에 놓이는 예문과 입력란을 가리킨다.
        let conversation = Conversation(pause: .zero)
        conversation.refresh(await model())
        let step = try #require(guide.step(on: .assistant))
        #expect(conversation.welcome?.guidedOpener == step.tips[0].press)
        #expect(step.tips[1].press == FirstGuide.askField)
    }

    /// 묻자마자 카드를 치운다. 답이 나올 때까지 남아 있으면 새 말풍선을 가린다.
    @Test func aQuestionPutsTheCardAwayAtOnce() async {
        let model = await model()
        let conversation = Conversation(pause: .milliseconds(200))
        conversation.refresh(model)
        #expect(!conversation.hasStarted)
        let answer = Task { await conversation.ask("이번 달 정기지출 얼마야?", model) }
        while conversation.asking == nil { await Task.yield() }
        #expect(conversation.hasStarted && conversation.turns.isEmpty)
        await answer.value
        #expect(conversation.hasStarted && conversation.turns.count == 1)
    }

    /// 숨긴 공간은 화면에 없으므로 누르라고 하지 않는다.
    @Test func aHiddenSpaceIsNotNamed() throws {
        let guide = try open(hasRecords: false)
        let hidden = SpaceOrder(SpaceOrder("").toggling("asset").text).items.filter { !$0.isShown }.map(\.title)
        #expect(hidden == ["자산"])
        #expect(guide.step(on: .spaces, without: hidden)?.tips.map(\.press) == ["정기지출"])
    }

    /// 고른 목표를 보러 갔을 때는 그 목표를 가리지 않는다. 탭을 다시 고르면 안내가 이어진다.
    @Test func aChosenGoalIsNotCovered() {
        let router = Router()
        router.showGoal("goal")
        #expect(router.tab == .goals && router.isShowingGoal)
        router.tab = .goals
        #expect(!router.isShowingGoal)
        router.showGoal("goal")
        router.select(.today)
        #expect(!router.isShowingGoal)
    }

    // MARK: 사용법

    @Test func everyManualRowOpensItsScreen() {
        let sections = ManualSection.all
        #expect(sections.map(\.title) == ["기록하기", "확인하기", "해지하기", "계획하고 보관하기"])
        let rows = sections.flatMap(\.rows)
        #expect(rows.map(\.target) == [
            .open(.sheet(.expense(nil))), .open(.sheet(.paste)), .open(.screen(.bank)), .open(.screen(.space("asset"))),
            .open(.screen(.month)), .tab(.assistant), .open(.screen(.month)),
            .open(.sheet(.cancel(nil))), .records,
            .open(.sheet(.goal(nil))), .open(.screen(.data)),
        ])
        // 아이폰은 결제 알림을 읽지 않으므로 그 줄이 없어야 한다.
        #expect(rows.allSatisfy { !$0.title.contains("자동으로") && !$0.path.isEmpty && Mark.kinds[$0.mark] != nil })
    }

    @Test func theManualGoesToTabsAndScreens() {
        let router = Router()
        router.tab = .more
        router.open(.manual)
        router.open(ManualRow.Target.open(.screen(.bank)))
        #expect(router.tab == .more && router[path: .more] == [.manual, .bank])
        router.open(ManualRow.Target.open(.sheet(.paste)))
        #expect(router.sheet == .paste)
        router.open(ManualRow.Target.records)
        #expect(router.tab == .spaces && router[path: .spaces] == [.subscriptions(records: true)] && router.sheet == nil)
        router.open(ManualRow.Target.tab(.assistant))
        #expect(router.tab == .assistant && router[path: .assistant].isEmpty)
    }
}
