import SwiftUI

/// 캐릭터가 지금 하는 일. `listen`은 적는 동안 입력란을 내려다보는 것이다.
enum CharacterMood: Sendable {
    case rest, listen, think, glad

    /// 눈이 향하는 곳.
    fileprivate var look: CGPoint {
        switch self {
        case .rest, .glad: .zero
        case .listen: CGPoint(x: -1, y: 6)
        case .think: CGPoint(x: 3, y: -6)
        }
    }
}

/// 막대 셋이 떠오른 높이와 눈의 모양.
struct CharacterPose: Equatable, Sendable {
    /// 막대가 자리에 온 정도. 처음 나타날 때 아래에서 하나씩 뛰어오른다.
    var arrived = [1.0, 1, 1]
    var lifts = [0.0, 0, 0]
    /// 눈을 뜬 정도.
    var lids = 1.0
    var look = CGPoint.zero
    var isSmiling = false
}

// MARK: 움직임

/// 시간에 따른 캐릭터의 모습. 안드로이드의 `Character.kt`와 같은 값이고, 시간은 밀리초다.
struct CharacterMotion: Equatable, Sendable {
    private(set) var mood = CharacterMood.rest
    /// 처음 나타난 때. 없으면 아직 보이지 않는다.
    var arrival: Date?
    /// 지금 기분이 된 때와 그때의 모습. 뛰던 중이면 그 자리에서 이어진다.
    private var start: Date
    private var before = CharacterPose()

    init(at start: Date = .now) { self.start = start }

    mutating func turn(to mood: CharacterMood, at date: Date = .now) {
        before = pose(at: date)
        start = date
        self.mood = mood
    }

    func pose(at date: Date) -> CharacterPose {
        guard let arrival else { return CharacterPose(arrived: [0, 0, 0]) }
        let age = date.timeIntervalSince(arrival) * 1000, time = date.timeIntervalSince(start) * 1000
        let turned = ChatMotion.part(time, length: Self.turning, Self.ease)
        return CharacterPose(
            arrived: (0..<3).map { Self.arrive(age, order: $0) },
            lifts: (0..<3).map { lift(time, order: $0) },
            lids: min(ChatMotion.part(age, from: 340, length: 160, Self.ease), blinks ? Self.blink(time) : 1),
            look: CGPoint(
                x: ChatMotion.mix(before.look.x, mood.look.x, turned), y: ChatMotion.mix(before.look.y, mood.look.y, turned)
            ),
            isSmiling: mood == .glad
        )
    }

    /// 움직임 줄이기를 켰을 때의 모습. 눈길과 표정만 바뀐다.
    var still: CharacterPose { CharacterPose(look: mood.look, isSmiling: mood == .glad) }

    /// `date` 다음에 다시 그릴 때. 쉬는 동안에는 눈을 깜빡일 때까지 그리지 않는다.
    func nextFrame(after date: Date) -> Date? {
        guard let arrival else { return nil }
        let frame = 1.0 / 60, time = date.timeIntervalSince(start) * 1000
        let isArriving = date.timeIntervalSince(arrival) * 1000 < Self.arriving
        let end = switch mood {
        case .think: Double.infinity
        case .glad: Self.hopping
        case .rest, .listen: before.lifts.contains { $0 != 0 } ? Self.landing : Self.turning
        }
        if isArriving || time < end { return date + frame }
        guard blinks else { return nil }
        let phase = time.truncatingRemainder(dividingBy: Self.round)
        // 셈하다 생긴 오차로 깜빡이기 직전의 같은 때를 되풀이하지 않는다.
        if Self.starts.contains(where: { phase > $0 - 1 && phase < $0 + 200 }) { return date + frame }
        return date + ((Self.starts.first { $0 > phase } ?? Self.round + Self.starts[0]) - phase) / 1000
    }

    private var blinks: Bool { mood == .rest || mood == .listen }

    private func lift(_ time: Double, order: Int) -> Double {
        let from = before.lifts[order]
        switch mood {
        case .rest, .listen: return Self.land(from, time)
        case .glad: return Self.hop(time, order: order, to: 17, from: from)
        case .think:
            // 다 내려앉으면 잠깐 쉬고 다시 뛴다.
            let round = Self.hopping + 180
            return Self.hop(time.truncatingRemainder(dividingBy: round), order: order, to: 12, from: time < round ? from : 0)
        }
    }

    // MARK: 움직임마다의 셈

    private static let ease = UnitCurve.bezier(startControlPoint: UnitPoint(x: 0.4, y: 0), endControlPoint: UnitPoint(x: 0.2, y: 1))
    private static let turning = 220.0, landing = 600.0
    /// 막대가 모두 자리에 올 때까지와, 한 번씩 뛰었다가 내려앉을 때까지.
    static let arriving = 560.0, hopping = 2 * 90 + 190 + landing
    /// 눈을 깜빡이기 시작하는 때. 똑같은 간격이면 기계처럼 보이므로 가끔 두 번 이어서 깜빡인다.
    private static let starts = [2600.0, 7100, 10400, 10840, 16240]
    private static let round = 16440.0

    /// 막대가 왼쪽부터 자리에 온 정도. 조금 넘쳤다가 돌아온다.
    static func arrive(_ time: Double, order: Int) -> Double {
        let time = max(time - 70 * Double(order), 0)
        return time < 230 ? 1.12 * time / 230 : ChatMotion.mix(1.12, 1, ChatMotion.part(time, from: 230, length: 190, ease))
    }

    /// 막대가 왼쪽부터 한 번씩 뛰었다가 내려앉는다.
    static func hop(_ time: Double, order: Int, to height: Double, from start: Double = 0) -> Double {
        let time = time - 90 * Double(order)
        return time < 190 ? ChatMotion.mix(start, height, ChatMotion.part(time, length: 190, ease)) : land(height, time - 190)
    }

    /// `height`에서 내려앉는다. 감쇠비 0.6, 강성 400인 스프링이라 조금 눌렸다가 돌아온다.
    private static func land(_ height: Double, _ time: Double) -> Double {
        guard time < landing else { return 0 }
        let time = max(time, 0) / 1000
        return height * exp(-12 * time) * (cos(16 * time) + 0.75 * sin(16 * time))
    }

    static func blink(_ time: Double) -> Double {
        let phase = time.truncatingRemainder(dividingBy: round)
        guard let start = starts.last(where: { $0 <= phase }) else { return 1 }
        let time = phase - start
        return time < 70
            ? ChatMotion.mix(1, 0.06, ChatMotion.part(time, length: 70, ease))
            : ChatMotion.mix(0.06, 1, ChatMotion.part(time, from: 70, length: 130, ease))
    }
}

/// 움직일 때만 다시 그린다. `motion`이 없으면 멈춰 있다.
private struct CharacterSchedule: TimelineSchedule {
    let motion: CharacterMotion?

    func entries(from start: Date, mode: Mode) -> UnfoldFirstSequence<Date> {
        sequence(first: start) { motion?.nextFrame(after: $0) }
    }
}

// MARK: 그림

/// LEAP AI의 캐릭터. 로고의 기울어진 막대 셋이 그대로 몸이고, 앞의 두 막대에 눈이 하나씩 있다.
/// 하는 일이 없는 그림이라 화면 읽기에는 나오지 않는다.
struct ChatCharacter: View {
    let motion: CharacterMotion
    let height: CGFloat
    /// 보이지 않는 동안에는 멈춘다.
    let isShown: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        TimelineView(CharacterSchedule(motion: isShown && !reduceMotion ? motion : nil)) { moment in
            let pose = reduceMotion ? motion.still : motion.pose(at: moment.date)
            Canvas { CharacterArt.paint(&$0, $1, pose) }
        }
        .frame(width: height * 120 / 116, height: height)
        .accessibilityIgnoresInvertColors()
        .accessibilityHidden(true)
    }
}

private enum CharacterArt {
    /// 가운데의 자리와 길이, 굵기. 로고처럼 셋째만 짧다.
    private struct Bar {
        let x, y, long, thick: Double
        let fill: Gradient
    }

    private static let bars = [
        Bar(x: 36.5, y: 65, long: 78, thick: 27, fill: shades(0xFF2F_A683, 0xFF1B_7A64, 0xFF12_5446)),
        // 흰 눈이 또렷하도록 눈이 있는 곳의 대비를 3:1보다 크게 둔다.
        Bar(x: 65.5, y: 65, long: 78, thick: 27, fill: shades(0xFF55_BC9B, 0xFF2B_9477, 0xFF1A_7A62)),
        Bar(x: 94, y: 87, long: 34, thick: 24, fill: shades(0xFFD6_F5EA, 0xFFA6_E4D0, 0xFF7C_D3B8)),
    ]
    private static let rim = shades(0xB3FF_FFFF, 0x0FFF_FFFF, 0x66FF_FFFF)
    private static let shine = shades(0x80FF_FFFF, 0x00FF_FFFF)
    private static let shade = shades(0x471C_5F6B, 0x001C_5F6B)
    /// 로고의 막대가 누운 만큼.
    private static let lean = atan(17.0 / 36)
    /// 그림자가 놓이는 바닥.
    private static let floor = 110.0

    private static func shades(_ colors: UInt32...) -> Gradient { Gradient(colors: colors.map { Color(argb: $0) }) }

    static func paint(_ context: inout GraphicsContext, _ size: CGSize, _ pose: CharacterPose) {
        // 막대 셋이 뛰어오를 자리와 바닥의 그림자까지 120×116 칸에 그린다.
        context.scaleBy(x: size.width / 120, y: size.width / 120)
        for (order, bar) in bars.enumerated() {
            let near = min(pose.arrived[order], 1), high = max(pose.lifts[order], 0)
            // 높이 뜰수록 그림자가 작고 옅다.
            let wide = near * (1 - high / 50), radius = 17 * bar.thick / 27
            guard wide > 0 else { continue }
            var ground = context
            ground.translateBy(x: bar.x - bar.long * 0.19, y: floor)
            ground.scaleBy(x: wide, y: 0.22 * wide)
            ground.opacity = near * max(1 - high / 34, 0)
            ground.fill(
                Path(ellipseIn: CGRect(x: -radius, y: -radius, width: radius * 2, height: radius * 2)),
                with: .radialGradient(shade, center: .zero, startRadius: 0, endRadius: 17)
            )
        }
        for (order, bar) in bars.enumerated() where pose.arrived[order] > 0 {
            let near = pose.arrived[order]
            var body = context
            body.opacity = min(near * 2, 1)
            // 바닥에서 자라며 올라온다. 바닥 아래의 글자를 덮지 않는다.
            body.translateBy(x: bar.x, y: floor - pose.lifts[order])
            body.scaleBy(x: ChatMotion.mix(0.6, 1, min(near, 1)), y: ChatMotion.mix(0.12, 1, near))
            body.translateBy(x: 0, y: bar.y - floor)
            body.rotate(by: .radians(lean))
            let frame = CGRect(x: -bar.thick / 2, y: -bar.long / 2, width: bar.thick, height: bar.long)
            body.fill(round(frame), with: .linearGradient(
                bar.fill, startPoint: CGPoint(x: 0, y: frame.minY), endPoint: CGPoint(x: 0, y: frame.maxY)
            ))
            let light = CGRect(x: frame.minX + 4, y: frame.minY + 4, width: bar.thick * 0.28, height: bar.long * 0.2)
            body.fill(round(light), with: .linearGradient(
                shine, startPoint: CGPoint(x: 0, y: light.minY), endPoint: CGPoint(x: 0, y: light.maxY)
            ))
            body.stroke(round(frame.insetBy(dx: 0.6, dy: 0.6)), with: .linearGradient(
                rim, startPoint: CGPoint(x: frame.minX, y: frame.minY), endPoint: CGPoint(x: frame.maxX, y: frame.maxY)
            ), lineWidth: 1.2)
        }
        for order in 0..<2 where pose.arrived[order] >= 0.9 && pose.lids > 0 {
            var eye = context
            eye.translateBy(x: (order == 0 ? 45 : 67) + pose.look.x, y: 52 + pose.look.y - pose.lifts[order])
            if pose.isSmiling {
                var smile = Path()
                smile.move(to: CGPoint(x: -5, y: 2.5))
                smile.addQuadCurve(to: CGPoint(x: 5, y: 2.5), control: CGPoint(x: 0, y: -6))
                eye.stroke(smile, with: .color(.white), style: StrokeStyle(lineWidth: 3.8, lineCap: .round))
            } else {
                // 두 눈은 몸보다 덜 누워 앞을 보는 얼굴이 된다.
                eye.rotate(by: .radians(lean / 2))
                let long = ChatMotion.mix(2.8, 15, pose.lids), lid = CGRect(x: -4, y: -long / 2, width: 8, height: long)
                eye.fill(long < 8 ? Path(ellipseIn: lid) : round(lid), with: .color(.white))
            }
        }
    }

    private static func round(_ rect: CGRect) -> Path { Capsule(style: .circular).path(in: rect) }
}
