import Foundation
import SwiftUI
import Testing
@testable import LEAP

struct LaunchTests {
    /// 건너뛰더라도 그날 켠 것은 센다. 시계를 거꾸로 돌려도 날짜가 바뀌면 긴 장면이다.
    @MainActor @Test func remembersOnlyTheDay() {
        let file = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { LaunchDay.clear(at: file) }
        let first = LaunchDay.begin(today: 100, at: file)
        let again = LaunchDay.begin(today: 100, at: file)
        let earlier = LaunchDay.begin(today: 99, at: file)
        #expect(first == .full && again == .short && earlier == .full)
        LaunchDay.clear(at: file)
        #expect(LaunchDay.begin(today: 99, at: file) == .full)
    }

    @Test func waitsForTwoFramesThenFollowsTimeEvenIfDrawingIsLate() {
        var clock = LaunchClock()
        let times = [0.0, 16, 32, 48, 64, 80, 96, 496]
        let elapsed = times.map { clock.elapsed(at: $0, ready: $0 >= 48) }
        #expect(elapsed == [0, 0, 0, 0, 0, 0, 16, 416])

        var slow = LaunchClock()
        let waiting = [0.0, 380, 400, 416, 432, 448].map { slow.elapsed(at: $0, ready: false) }
        #expect(waiting == [0, 0, 0, 0, 0, 16])
    }

    @MainActor @Test(arguments: Opening.allCases) func startsOnlyOnceAndRespectsAccessibility(_ opening: Opening) {
        let launch = LaunchSession(opening: opening)
        #expect(launch.visible(reduceMotion: true, voiceOver: false) == nil)
        #expect(launch.visible(reduceMotion: false, voiceOver: true) == nil)
        #expect(launch.visible(reduceMotion: false, voiceOver: false) == opening)
        launch.advance(to: opening.reveal - 1)
        #expect(launch.phase == .waiting)
        launch.advance(to: opening.reveal)
        #expect(launch.phase == .revealed && launch.opening == opening)
        launch.finish(skipped: true)
        launch.advance(to: opening.duration)
        #expect(launch.phase == .skipped && launch.opening == nil)

        let fromReminder = LaunchSession(opening: opening)
        fromReminder.finish()
        #expect(fromReminder.phase == .revealed && fromReminder.opening == nil)
    }

    @Test func openingTimes() {
        #expect(Opening.full.parting == 900 && Opening.full.reveal == 1_170 && Opening.full.duration == 1_575)
        #expect(Opening.short.parting == 255 && Opening.short.reveal == 423 && Opening.short.duration == 675)
    }

    /// 시스템 화면의 로고와 첫 그림의 세 막대가 네 모서리까지 맞는다.
    @Test(arguments: Opening.allCases) func matchesLaunchMark(_ opening: Opening) {
        let size = CGSize(width: 390, height: 844)
        let bands = LaunchFrame(opening, milliseconds: 0, size: size).bands
        let logo = Array(bands.suffix(3))
        let corners = [[48, 36, 41, 72], [65, 36, 58, 72], [70, 61, 75, 72]]
        #expect(logo.count == 3)
        for (band, expected) in zip(logo, corners) {
            let x0 = band.left - LaunchBand.lean * band.top - band.tuck
            let x1 = band.right - LaunchBand.lean * band.bottom
            let actual = [x0, band.top, x1, band.bottom].map { Int(($0 * 108 / 288 + 54).rounded()) }
            #expect(actual == expected)
            #expect(abs(band.right - band.left - 10 * 288.0 / 108) < 0.001)
        }
    }

    /// 보이지 않는 단추에 누름이 가지 않고, 반쯤 열렸을 때는 가운데로 누름이 지나간다.
    @Test(arguments: Opening.allCases) func uncoveredButtonsReceiveTouches(_ opening: Opening) {
        for size in [CGSize(width: 390, height: 844), CGSize(width: 844, height: 390), CGSize(width: 320, height: 568)] {
            var points: [CGPoint] = []
            for column in 0...20 {
                let x = size.width * (CGFloat(column) / 20 - 0.5)
                for row in 0...40 {
                    let y = size.height * (CGFloat(row) / 40 - 0.5)
                    points.append(CGPoint(x: x, y: y))
                }
            }
            #expect(points.count == 861)
            func hidden(_ time: Double) -> Int {
                let bands = LaunchFrame(opening, milliseconds: time, size: size).bands
                return points.filter { point in bands.contains { $0.hides(point) } }.count
            }
            #expect(hidden(0) == points.count)
            #expect(hidden(opening.parting) == points.count)
            let percent = hidden(opening.reveal) * 100 / points.count
            #expect((35...65).contains(percent))
            #expect(hidden(opening.duration) == 0)
            for time in stride(from: 0.0, through: opening.duration, by: 16) {
                let bands = LaunchFrame(opening, milliseconds: time, size: size).bands
                #expect(bands.count <= 8)
                #expect(bands.allSatisfy { $0.left < $0.right && $0.top < $0.bottom })
            }
        }
    }
}
