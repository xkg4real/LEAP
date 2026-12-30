import SwiftUI

/// 시간표의 숫자와 곡선은 안드로이드 LaunchScene.kt와 함께 바꾼다. 실제 시간은 모두 1.5배다.
enum Opening: String, CaseIterable, Sendable {
    case full, short

    static let pace = 1.5
    fileprivate var opens: Double { self == .full ? 600 : 170 }
    fileprivate var end: Double { self == .full ? 1_050 : 450 }
    var parting: Double { opens * Self.pace }
    var duration: Double { end * Self.pace }
    /// 반쯤 보일 때 뒤의 카드와 그래프가 움직이기 시작한다.
    var reveal: Double { parting + (duration - parting) * 2 / 5 }
}

/// 기록을 읽고 첫 화면을 그릴 동안 로고에서 잠깐 멈춘다. 늦게 그린 장면은 건너뛴다.
struct LaunchClock {
    private var first: Double?
    private var start: Double?
    private var frames = 2

    mutating func elapsed(at now: Double, ready: Bool) -> Double {
        if let start { return now - start }
        if first == nil { first = now }
        guard let first, ready || now - first >= 400 else { return 0 }
        if frames == 0 { start = now } else { frames -= 1 }
        return 0
    }
}

/// 가운데를 원점으로 두고 로고의 기울기를 따라 가로를 재면 띠가 네모가 된다.
struct LaunchBand {
    static let lean = 17.0 / 36
    let color: Color
    var left, right, top, bottom: Double
    /// 짧은 셋째 막대의 윗변만 왼쪽으로 조금 더 기울어져 있다.
    var tuck = 0.0

    var path: Path {
        var path = Path()
        path.move(to: CGPoint(x: left - Self.lean * top - tuck, y: top))
        path.addLine(to: CGPoint(x: right - Self.lean * top - tuck, y: top))
        path.addLine(to: CGPoint(x: right - Self.lean * bottom, y: bottom))
        path.addLine(to: CGPoint(x: left - Self.lean * bottom, y: bottom))
        path.closeSubpath()
        return path
    }

    func hides(_ point: CGPoint) -> Bool {
        guard point.y >= top, point.y <= bottom else { return false }
        let at = point.x + Self.lean * point.y + tuck * (bottom - point.y) / (bottom - top)
        return left <= at && at <= right
    }
}

/// 여덟 도형 안에서 로고가 띠가 되고 갈라진다. 그린 띠로 가려진 곳의 누름도 판정한다.
struct LaunchFrame {
    private let reach, far, now: Double
    private let unit = 288.0 / 108
    private let green = Color(argb: 0xFF176B59)
    private let mint = Color(argb: 0xFFC7EADB)
    private(set) var bands: [LaunchBand] = []

    init(_ opening: Opening, milliseconds: Double, size: CGSize) {
        reach = (size.width + LaunchBand.lean * size.height) / 2
        far = size.height / 2 + 40
        now = milliseconds / Opening.pace
        guard milliseconds < opening.duration else { return }
        bands = (opening == .full ? full() : short()).filter { $0.bottom > $0.top && $0.right > $0.left }
    }

    private enum Curve {
        static func bezier(_ a: Double, _ b: Double) -> UnitCurve {
            .bezier(startControlPoint: UnitPoint(x: a, y: 0), endControlPoint: UnitPoint(x: b, y: 1))
        }
        static let turn = bezier(0.45, 0.55), jump = bezier(0.5, 0.1), fling = bezier(0.5, 0.3)
        static let dash = bezier(0.4, 0.3), fill = bezier(0.55, 0.15), part = bezier(0.45, 0.45)
    }

    private func progress(_ from: Double, _ to: Double, _ curve: UnitCurve) -> Double {
        if now <= from { return 0 }
        if now >= to { return 1 }
        return curve.value(at: (now - from) / (to - from))
    }

    private func mix(_ a: Double, _ b: Double, _ portion: Double) -> Double { a + (b - a) * portion }

    /// 위가 먼저 뛰고 아래쪽 끝이 뒤따른다.
    private func leap(_ color: Color, at x: Double, width: Double, from: Double, crouch: Double,
                      up: ClosedRange<Double>, down: ClosedRange<Double>) -> LaunchBand {
        let low = progress(from, up.lowerBound, Curve.turn)
        return LaunchBand(color: color, left: x - width / 2, right: x + width / 2,
                          top: mix(-48 + crouch * low, -far, progress(up.lowerBound, up.upperBound, Curve.jump)),
                          bottom: mix(48 + 3 * low, far, progress(down.lowerBound, down.upperBound, Curve.jump)))
    }

    private func small(_ low: Double, _ gone: Double) -> LaunchBand {
        LaunchBand(color: .white, left: 19.5 * unit, right: 29.5 * unit,
                   top: mix(7 * unit + 8 * low, -far - 160, gone), bottom: mix(48 + 3 * low, -far - 90, gone),
                   tuck: (LaunchBand.lean - 5.0 / 11) * 11 * unit * (1 - low))
    }

    private func cover(_ order: Double) -> Double { progress(370 + order * 22, 560 + order * 14, Curve.fill) }

    private func full() -> [LaunchBand] {
        let pale = Color.white.mix(with: mint, by: progress(400, 540, Curve.turn), in: .perceptual)
        func white(_ at: Double, _ from: Double, _ middle: Double, _ left: Double, _ right: Double) -> LaunchBand {
            let widen = progress(230, 470, Curve.turn)
            let center = mix(at * unit, middle * reach, widen)
            let width = mix(10 * unit + 2 * progress(from, 110 + from, Curve.turn), 0.17 * reach, widen)
            return leap(pale, at: mix(center, (left + right) / 2, cover(2)), width: mix(width, right - left, cover(2)),
                        from: from, crouch: 22, up: (105 + from)...(330 + from), down: (150 + floor(from * 7 / 5))...(360 + from))
        }
        func streak(_ color: UInt32, _ x: Double, _ width: Double, _ run: ClosedRange<Double>,
                    _ left: Double, _ right: Double, _ order: Double) -> LaunchBand {
            let half = width / 2 * (1 + 1.2 * progress(run.upperBound - 60, 470, Curve.turn))
            return LaunchBand(color: Color(argb: color), left: mix(x * reach - half, left, cover(order)),
                              right: mix(x * reach + half, right, cover(order)),
                              top: mix(far, -far, progress(run.lowerBound, run.upperBound, Curve.dash)), bottom: far)
        }

        // 띠끼리 맞닿는 곳은 1pt 겹쳐서 뒤가 비치지 않게 한다.
        let outer = 0.62 * reach, edge = 0.31 * reach, center = 0.235 * reach
        let a = white(-9.5, 0, -0.27, -edge, -center), b = white(7.5, 26, 0.13, center, edge)
        let blue = streak(0xFF267EE0, -0.47, 10, 190...390, -outer, -edge + 1, 0)
        let orange = streak(0xFFF16B2D, 0.3, 12, 215...410, -1, center + 1, 1)
        let pink = streak(0xFFF08FB5, 0.52, 9, 270...450, edge - 1, outer, 2)
        let yellow = streak(0xFFF6B41C, -0.07, 9, 250...440, -center - 1, 1, 3)
        if now < Opening.full.opens {
            let base = LaunchBand(color: green, left: -reach, right: reach, top: -far, bottom: far)
            return [base, blue, pink, a, b, orange, yellow, small(progress(40, 140, Curve.turn), progress(130, 400, Curve.fling))]
        }

        // 가운데부터 갈라진다. 왼쪽은 기울기를 따라 아래로, 오른쪽은 위로 물러난다.
        func leave(_ band: LaunchBand, _ order: Double, _ side: Double) -> LaunchBand {
            let gone = progress(Opening.full.opens + order * 9, Opening.full.end - (3 - order) * 9, Curve.part)
            let aside = side * outer * gone
            let along = reach * (1.06 - 0.11 * order) * gone
            return LaunchBand(color: band.color, left: band.left + aside, right: band.right + aside,
                              top: side < 0 ? -far + along : -far, bottom: side < 0 ? far : far - along)
        }
        let left = LaunchBand(color: green, left: -reach, right: -outer + 1, top: -far, bottom: far)
        let right = LaunchBand(color: green, left: outer - 1, right: reach, top: -far, bottom: far)
        return [leave(left, 3, -1), leave(right, 3, 1), leave(blue, 2, -1), leave(pink, 2, 1),
                leave(a, 1, -1), leave(b, 1, 1), leave(yellow, 0, -1), leave(orange, 0, 1)]
    }

    private func short() -> [LaunchBand] {
        let gone = progress(Opening.short.opens, Opening.short.end, Curve.part)
        let aside = reach * 0.62 * gone, along = reach * gone
        let pale = Color.white.mix(with: mint, by: progress(Opening.short.opens, 260, Curve.turn), in: .perceptual)
        var a = leap(pale, at: -9.5 * unit, width: 10 * unit, from: 0, crouch: 16, up: 50...190, down: 75...205)
        var b = leap(pale, at: 7.5 * unit, width: 10 * unit, from: 0, crouch: 16, up: 64...204, down: 89...219)
        a.left -= aside
        a.right -= aside
        a.top += along * 1.06
        b.left += aside
        b.right += aside
        b.bottom -= along * 1.06
        let left = LaunchBand(color: green, left: -reach, right: -unit + 1 - aside, top: -far + along, bottom: far)
        let right = LaunchBand(color: green, left: -unit - 1 + aside, right: reach, top: -far, bottom: far - along)
        return [left, right, a, b, small(progress(0, 60, Curve.turn), progress(60, 230, Curve.fling))]
    }
}
