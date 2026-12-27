import SwiftUI

/// 아이콘. 안드로이드와 같은 Lucide 그림이다.
enum Icon: String, CaseIterable {
    case bank, bell, calendar, chat, check, done, fixed, folder, gift, goal, help, history, home
    case lock, more, next, receipt, salary, savings, send, shield, subs

    var name: String { "icon-\(rawValue)" }

    /// 공용 코어가 적은 이름으로 찾는다. 월급만 그림의 이름과 다르다.
    init?(core name: String) { self.init(rawValue: name == "income" ? "salary" : name) }
}

/// 옆의 글을 되풀이하는 아이콘이므로 화면 읽기에서는 건너뛴다.
struct Symbol: View {
    let icon: Icon
    let color: Color
    @ScaledMetric private var size: CGFloat

    init(_ icon: Icon, _ size: CGFloat = 22, _ color: Color = Palette.ink) {
        self.icon = icon
        self.color = color
        _size = ScaledMetric(wrappedValue: size)
    }

    var body: some View {
        Image(icon.name)
            .resizable()
            .frame(width: size, height: size)
            .foregroundStyle(color)
            .accessibilityHidden(true)
    }
}

/// 항목 앞의 색 타일. 결제처는 그림을, 나머지는 아이콘을 보여 준다.
/// 허락받지 않은 회사의 로고는 넣지 않는다. 근거는 `docs/brand-services.md`에 있다.
struct Mark: View {
    /// 공용 코어의 `payeeMark`가 고른 그림이나 아이콘의 이름. 그림의 이름은 에셋의 이름과 같다.
    let name: String
    var size: CGFloat = 42

    private var isLogo: Bool { name.hasPrefix("brand-") }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: size * 0.36)
        Group {
            if Self.pictures.contains(name) {
                Image(name)
                    .resizable()
                    .clipShape(shape)
                    // 흰 바탕의 로고는 밝은 카드에서도 타일이 보이게 테두리를 두른다.
                    .overlay { if isLogo { shape.strokeBorder(Palette.line, lineWidth: 1) } }
            } else {
                shape
                    .fill(tone.opacity(0.13))
                    .overlay {
                        Image((Icon(core: name) ?? .receipt).name)
                            .resizable()
                            .frame(width: size * 0.55, height: size * 0.55)
                            .foregroundStyle(tone)
                    }
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }

    private var tone: Color {
        switch Icon(core: name) {
        case .check, .done, .salary, .shield: Palette.mint
        case .bell, .folder, .savings: Palette.amber
        case .gift: Palette.danger
        default: Palette.blue
        }
    }
}

/// LEAP의 빗금 세 개.
struct BrandMark: Shape {
    static let ratio: CGFloat = 49 / 36

    private static let bars: [[CGPoint]] = [
        [CGPoint(x: 0, y: 36), CGPoint(x: 17, y: 0), CGPoint(x: 27, y: 0), CGPoint(x: 10, y: 36)],
        [CGPoint(x: 17, y: 36), CGPoint(x: 34, y: 0), CGPoint(x: 44, y: 0), CGPoint(x: 27, y: 36)],
        [CGPoint(x: 34, y: 36), CGPoint(x: 39, y: 25), CGPoint(x: 49, y: 25), CGPoint(x: 44, y: 36)],
    ]

    func path(in rect: CGRect) -> Path {
        var path = Path()
        for bar in Self.bars {
            path.addLines(bar.map { CGPoint(x: rect.minX + rect.width * $0.x / 49, y: rect.minY + rect.height * $0.y / 36) })
            path.closeSubpath()
        }
        return path
    }
}

/// 첫 화면들의 왼쪽 위에 놓는 이름.
struct BrandTitle: View {
    var body: some View {
        HStack(spacing: 6) {
            BrandMark()
                .fill(Palette.mint)
                .frame(width: 20 * BrandMark.ratio, height: 20)
            Text("LEAP")
                .font(.custom(Pretendard.heavy.face, fixedSize: 21))
                .foregroundStyle(Palette.ink)
        }
        .fixedSize()
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("LEAP")
    }
}

/// 오늘 날짜를 적은 달력 그림. 꾸밈이므로 화면 읽기에서는 건너뛴다.
struct CalendarMark: View {
    let day: Int

    var body: some View {
        ZStack(alignment: .bottomTrailing) {
            ZStack(alignment: .top) {
                RoundedRectangle(cornerRadius: 13).fill(Color(argb: 0xFFA7_C5FB)).offset(y: 4)
                RoundedRectangle(cornerRadius: 13).fill(Color(argb: 0xFFE9_F1FF))
                UnevenRoundedRectangle(topLeadingRadius: 13, topTrailingRadius: 13).fill(Color(argb: 0xFF38_83F6)).frame(height: 17)
                Text("\(day)")
                    .font(.custom(Pretendard.bold.face, fixedSize: 26))
                    .foregroundStyle(Color(argb: 0xFF19_3B74))
                    .padding(.top, 19)
                HStack(spacing: 15) {
                    ForEach(0..<2, id: \.self) { _ in Capsule().fill(Color(argb: 0xFF9B_BDF2)).frame(width: 6, height: 13) }
                }
                .offset(y: -4)
            }
            .frame(width: 56, height: 54)
            .rotationEffect(.degrees(9))
            .frame(width: 78, height: 70)
            clock
        }
        .accessibilityHidden(true)
    }

    private var clock: some View {
        Circle()
            .fill(Color(argb: 0xFF0C_A480))
            .frame(width: 29, height: 29)
            .overlay {
                Path { path in
                    path.move(to: CGPoint(x: 14.5, y: 7.5))
                    path.addLine(to: CGPoint(x: 14.5, y: 14.5))
                    path.addLine(to: CGPoint(x: 19.5, y: 17.5))
                }
                .stroke(.white, style: StrokeStyle(lineWidth: 2.6, lineCap: .round, lineJoin: .round))
            }
    }
}
