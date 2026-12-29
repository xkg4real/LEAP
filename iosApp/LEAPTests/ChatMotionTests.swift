import Foundation
import Testing
@testable import LEAP

/// 말풍선의 움직임은 시계 하나로 셈한다. 차례와 끝이 안드로이드와 같은지 본다.
struct ChatMotionTests {
    private func pop(_ time: Double, _ order: Int) -> Double { ChatMotion.pop(time, order: order) }

    /// 답이 자리 잡은 뒤 40밀리초 간격으로 하나씩 나온다.
    @Test func whatFollowsAppearsOneByOne() {
        #expect(abs(pop(ChatMotion.answer, 0)) < 0.0001)
        for time in stride(from: 250.0, through: 400, by: 30) {
            for order in 0..<ChatMotion.last {
                #expect(abs(pop(time, order) - pop(time + ChatMotion.step, order + 1)) < 0.0001, "\(time) \(order)")
                #expect(pop(time, order) >= pop(time, order + 1))
            }
        }
    }

    /// 여덟 번째부터는 함께 나와 오래 기다리지 않는다.
    @Test func nothingWaitsForLong() {
        #expect(pop(600, ChatMotion.last) == pop(600, ChatMotion.last + 5) && pop(600, ChatMotion.last) < 1)
        for order in 0...20 { #expect(abs(pop(ChatMotion.answerEnd, order) - 1) < 0.0001) }
        #expect(ChatMotion.sentEnd == 250 && ChatMotion.answerEnd == 690)
    }

    @Test func everyPartStartsAtZeroAndStaysAtOne() {
        for curve in [ChatMotion.leap, ChatMotion.unfold] {
            #expect(abs(ChatMotion.part(-10, length: 100, curve)) < 0.0001 && abs(ChatMotion.part(0, length: 100, curve)) < 0.0001)
            #expect(abs(ChatMotion.part(100, length: 100, curve) - 1) < 0.0001 && abs(ChatMotion.part(900, length: 100, curve) - 1) < 0.0001)
            #expect(abs(ChatMotion.part(80, from: 80, length: 170, curve)) < 0.0001)
        }
        #expect(ChatMotion.mix(0.5, 1, 0) == 0.5 && ChatMotion.mix(0.5, 1, 1) == 1)
    }

    /// 첫 화면에서는 인사, 묻는 말, 처음 할 말의 차례로 나온다.
    @Test func theGreetingComesInOrder() {
        let starts = [0, ChatMotion.lag, ChatMotion.lag * 2]
        let early = starts.map { ChatMotion.coming(0.3, from: $0) }
        #expect(early[0] > early[1] && early[1] > 0 && early[2] == 0)
        #expect(starts.allSatisfy { ChatMotion.coming(0, from: $0) == 0 && ChatMotion.coming(1, from: $0) > 0.999 })
    }
}

/// 캐릭터의 모습은 시간의 함수다. 그림은 맥에서 찍은 화면으로 본다.
struct CharacterMotionTests {
    private let zero = Date(timeIntervalSinceReferenceDate: 800_000_000)

    private func at(_ time: Double) -> Date { zero + time / 1000 }

    /// `mood`가 된 지 0밀리초인 캐릭터. 이미 와 있다.
    private func character(_ mood: CharacterMood) -> CharacterMotion {
        var motion = CharacterMotion(at: zero)
        motion.arrival = .distantPast
        motion.turn(to: mood, at: zero)
        return motion
    }

    /// 눈으로 보아 같은 모습인지. 곡선의 끝값은 1에서 아주 조금 모자랄 수 있다.
    private func isSame(_ one: CharacterPose, _ other: CharacterPose) -> Bool {
        func values(_ pose: CharacterPose) -> [Double] { pose.arrived + pose.lifts + [pose.lids, pose.look.x, pose.look.y] }
        return one.isSmiling == other.isSmiling && zip(values(one), values(other)).allSatisfy { abs($0 - $1) < 0.001 }
    }

    /// 바로 다음 장면도 그린다.
    private func isDrawn(_ motion: CharacterMotion, at time: Double) -> Bool {
        motion.nextFrame(after: at(time)).map { $0 < at(time + 20) } == true
    }

    /// `end`까지 다시 그리는 횟수.
    private func frames(_ motion: CharacterMotion, until end: Double) -> Int {
        sequence(first: zero) { motion.nextFrame(after: $0) }.prefix { $0 < at(end) }.count
    }

    /// 막대가 왼쪽부터 조금 넘쳤다가 자리에 오고, 그 뒤에 눈을 뜬다.
    @Test func arrivesOneBarAfterAnother() {
        var motion = CharacterMotion(at: zero)
        #expect(motion.pose(at: at(900)).arrived == [0, 0, 0] && motion.nextFrame(after: zero) == nil)
        motion.arrival = zero
        let early = motion.pose(at: at(130))
        #expect(early.arrived[0] > early.arrived[1] && early.arrived[1] > 0 && early.arrived[2] == 0 && early.lids < 0.001)
        #expect(motion.pose(at: at(230)).arrived[0] > 1.1 && isDrawn(motion, at: 500))
        #expect(isSame(motion.pose(at: at(CharacterMotion.arriving)), CharacterPose()))
        // 다른 탭에 다녀오면 이미 와 있다.
        #expect(isSame(character(.rest).pose(at: zero), CharacterPose()))
    }

    /// 쉬는 동안에는 가끔 눈만 깜빡이고, 그 사이에는 다시 그리지 않는다.
    @Test func onlyBlinksWhenNothingHappens() {
        let motion = character(.rest)
        for time in [1_000.0, 2_810, 7_000] { #expect(isSame(motion.pose(at: at(time)), CharacterPose()), "\(time)") }
        // 가끔 두 번 이어서 깜빡이고, 다 하면 처음부터 되풀이한다. 적는 동안에도 같고, 생각할 때는 깜빡이지 않는다.
        for time in [2_600.0, 7_100, 10_400, 10_840, 16_240, 19_040] {
            #expect(motion.pose(at: at(time + 72)).lids < 0.1 && character(.listen).pose(at: at(time + 72)).lids < 0.1, "\(time)")
            #expect(character(.think).pose(at: at(time + 72)).lids > 0.999, "\(time)")
        }
        #expect(frames(motion, until: 2_500) < 20)
        #expect((100...400).contains(frames(motion, until: 60_000)))
        // 오래 두어도 깜빡임이 멈추지 않는다.
        for time in stride(from: 0.0, through: 200_000, by: 5_000) { #expect(motion.nextFrame(after: at(time)).map { $0 > at(time) } == true) }
    }

    @Test func hopsUntilTheAnswerComes() {
        let motion = character(.think)
        for round in 0..<3 {
            let start = 1_150 * Double(round)
            for order in 0..<3 {
                let peak = motion.pose(at: at(start + 90 * Double(order) + 189)).lifts[order]
                #expect(abs(peak - 12) < 0.1, "\(round) \(order)")
            }
            #expect(motion.pose(at: at(start + 1_100)).lifts.allSatisfy { $0 == 0 })
        }
        #expect(abs(motion.pose(at: at(300)).look.y + 6) < 0.001 && frames(motion, until: 1_000) > 55)
    }

    @Test func smilesAndHopsOnce() {
        let motion = character(.glad)
        #expect(motion.pose(at: zero).isSmiling && abs(motion.pose(at: at(189)).lifts[0] - 17) < 0.1)
        // 내려앉을 때 조금 눌렸다가 돌아온다.
        #expect((-2 ... -1).contains(motion.pose(at: at(386)).lifts[0]))
        #expect(motion.pose(at: at(CharacterMotion.hopping + 10)).lifts == [0, 0, 0])
        #expect(motion.nextFrame(after: at(CharacterMotion.hopping + 20)) == nil)
    }

    /// 뛰다가 답이 나와도 그 자리에서 내려앉고, 눈길도 이어서 옮긴다.
    @Test func turnsFromWhereItIs() {
        var motion = character(.think)
        let before = motion.pose(at: at(200))
        motion.turn(to: .listen, at: at(200))
        #expect(before.lifts[0] > 11 && isSame(motion.pose(at: at(200)), before) && isDrawn(motion, at: 600))
        #expect(isSame(motion.pose(at: at(900)), CharacterPose(look: CGPoint(x: -1, y: 6))))
        // 웃으며 뛰다가 다시 물어도 이어지고, 다음부터는 바닥에서 뛴다.
        motion = character(.glad)
        let high = motion.pose(at: at(190)).lifts[1]
        motion.turn(to: .think, at: at(190))
        #expect(high > 5 && abs(motion.pose(at: at(190)).lifts[1] - high) < 0.001 && motion.pose(at: at(190 + 1_160)).lifts[1] < 0.001)
    }

    /// 움직임 줄이기를 켜면 눈길과 표정만 바뀐다.
    @Test func keepsStillWhenAsked() {
        for mood in [CharacterMood.rest, .listen, .think, .glad] {
            let still = character(mood).still
            #expect(still.arrived == [1, 1, 1] && still.lifts == [0, 0, 0] && still.lids == 1 && still.isSmiling == (mood == .glad))
            #expect(isSame(still, character(mood).pose(at: at(1_050))))
        }
        #expect(character(.think).still.look == CGPoint(x: 3, y: -6))
    }
}
