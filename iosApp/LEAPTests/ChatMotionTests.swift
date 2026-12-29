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
}
