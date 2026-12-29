import SwiftUI

/// 화면을 조작하는 선 아이콘. 안드로이드와 같은 Lucide 그림이다. 항목의 종류는 `KindMark`로 나타낸다.
enum Icon: String, CaseIterable {
    case bell, chat, done, down, goal, home, lock, more, next, send, subs

    var name: String { "icon-\(rawValue)" }
}

/// 화면이 직접 고르는 종류 그림의 이름. 공용 코어의 `kindPictures`와 같은지는 시험이 확인한다.
enum KindMark: String, CaseIterable {
    case savings, bank, income, receipt, subs, goal, calendar, deposit, cma, invest, cash, loan, asset
    case transfer, incoming, outgoing, fixed, together, cap, task, check, history, detect, search
    case chat, bell, lock, gift, space, storage, sample, guide, paste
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

/// 항목 앞의 그림. 결제처와 앱이 정한 종류의 그림이 모두 여기를 지난다. 색은 화면 모드가 바뀌어도 그대로다.
/// 허락받지 않은 회사의 로고는 넣지 않는다. 근거는 `docs/brand-services.md`에 있다.
struct Mark: View {
    /// 종류의 이름이나, 공용 코어의 `payeeMark`가 고른 결제처의 이름.
    let name: String
    var size: CGFloat = 42

    @Environment(\.colorSchemeContrast) private var contrast

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: size * 0.36)
        // 흰 바탕의 로고는 밝은 카드에서도 타일이 보이게 테두리를 두른다. 대비 높이기를 켜면 카드에 묻히는 색이 있어 모두 두른다.
        let edge = contrast == .increased ? Palette.outline : name.hasPrefix("brand-") ? Palette.line : .clear
        Image(Self.asset(name))
            .resizable()
            .clipShape(shape)
            .overlay { shape.strokeBorder(edge) }
            .frame(width: size, height: size)
            .accessibilityIgnoresInvertColors()
            .accessibilityHidden(true)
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
                RoundedRectangle(cornerRadius: 13).fill(Color(argb: 0xFFCF_E2FF)).offset(y: 4)
                RoundedRectangle(cornerRadius: 13).fill(Color(argb: 0xFFE9_F1FF))
                UnevenRoundedRectangle(topLeadingRadius: 13, topTrailingRadius: 13).fill(Color(argb: 0xFF26_7EE0)).frame(height: 17)
                Text("\(day)")
                    .font(.custom(Pretendard.bold.face, fixedSize: 26))
                    .foregroundStyle(Color(argb: 0xFF17_335C))
                    .padding(.top, 19)
                HStack(spacing: 14.7) {
                    ForEach(0..<2, id: \.self) { _ in Capsule().fill(Color(argb: 0xFF0F_55C0)).frame(width: 6, height: 13) }
                }
                .offset(y: -4)
            }
            .frame(width: 56, height: 54)
            .rotationEffect(.degrees(9))
            .padding(.leading, 8)
            .padding(.top, 6)
            .frame(width: 78, height: 70, alignment: .topLeading)
            clock
        }
        .accessibilityHidden(true)
    }

    private var clock: some View {
        Circle()
            .fill(Color(argb: 0xFF00_755B))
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
