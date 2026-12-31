import SwiftUI

extension EnvironmentValues {
    /// 보고 있는 탭의 첫 화면에 떠 있는 안내. 하위 화면과 입력 화면에는 없다.
    @Entry var guideStep: GuideCardStep?
}

// MARK: 테두리

extension View {
    /// 처음 안내가 `name`을 말하는 동안 파란 테두리를 두른다. 단추 바깥에 그려 파란 단추에서도 보이고, 움직이지 않는다.
    func guided(_ name: String, radius: CGFloat = 18, across: CGFloat = 4, along: CGFloat = 4) -> some View {
        modifier(GuideRing(name: name, radius: radius, across: across, along: along))
    }

    /// 카드 안의 한 줄. 글보다 넓고 줄 사이에는 닿지 않게 두른다.
    func guidedRow(_ name: String) -> some View { guided(name, radius: 10, across: 8, along: -2) }

    /// 바탕이 없는 글자 단추.
    func guidedText(_ name: String) -> some View { guided(name, radius: 14, across: 8, along: -4) }
}

private struct GuideRing: ViewModifier {
    let name: String
    let radius: CGFloat
    let across: CGFloat
    let along: CGFloat

    @Environment(FirstGuide.self) private var guide
    @Environment(\.guideStep) private var step
    @Environment(\.scroller) private var scroller
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var id = UUID()

    func body(content: Content) -> some View {
        content
            .overlay {
                if step?.tips.contains(where: { $0.press == name }) == true {
                    RoundedRectangle(cornerRadius: radius + max(across, 0))
                        .strokeBorder(Palette.blue, lineWidth: 2)
                        .padding(.horizontal, -across)
                        .padding(.vertical, -along)
                        .allowsHitTesting(false)
                        .accessibilityHidden(true)
                }
            }
            .id(id)
            // 이미 보이면 움직이지 않고, 가려져 있으면 다 보일 만큼만 민다.
            .onChange(of: guide.landings) {
                guard step?.tips.first?.press == name else { return }
                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { scroller?.scrollTo(id) }
            }
    }
}

// MARK: 카드

/// 탭 막대 위에 붙는 안내 한 장. 설명은 누를 수 없는 글이고, 누를 수 있는 것은 두 단추뿐이다.
struct GuideCard: View {
    let step: GuideCardStep
    /// 카드까지 넣은 화면의 높이. 아직 재지 못했으면 0이다.
    let room: CGFloat
    let skip: @MainActor () -> Void
    let advance: @MainActor () -> Void

    @Environment(FirstGuide.self) private var guide
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dynamicTypeSize) private var typeSize
    @AccessibilityFocusState private var isTitleFocused: Bool

    /// 카드 위로 늘 보이게 둘 화면의 높이. 테두리를 두른 단추가 가려지면 안내가 뜻을 잃는다.
    private static let open: CGFloat = 200

    private var limit: CGFloat {
        if step.tab == .assistant, height != .compact, typeSize.isAccessibilitySize {
            // 큰 글자에서는 안내와 대화가 서로의 높이를 바꾸지 않게 위아래로 나눈다.
            // 처음 높이를 재기 전에도 단추 자리를 남기고, 긴 설명만 밀어 본다.
            return max(room / 2 - 16, 160)
        }
        guard room > 0 else { return .infinity }
        let kept = step.tab == .assistant ? max(Self.open, guide.chatHeight) : Self.open
        return max(room - kept - 16, 160)
    }

    var body: some View {
        // 가로 화면에서는 제목과 단추만 한 줄로 남긴다. 누를 곳은 테두리로 알 수 있다.
        let isShort = height == .compact
        HeightCap(limit: limit) {
            Group {
                if isShort {
                    HStack(spacing: 8) {
                        // 보이지 않는 설명도 화면 읽기로는 모두 들려준다.
                        title
                            .accessibilityLabel(step.spoken)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        buttons
                    }
                } else {
                    VStack(alignment: .leading, spacing: 6) {
                        // 글자를 크게 써서 넘칠 때만 밀린다. 단추는 늘 보인다.
                        ViewThatFits(in: .vertical) {
                            words
                            ScrollView { words }
                        }
                        footer
                    }
                }
            }
            .padding(.leading, 18)
            .padding(.trailing, 12)
            .padding(.top, isShort ? 4 : 14)
            .padding(.bottom, isShort ? 4 : 10)
            .background { surface }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .frame(maxWidth: 600)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityLabel("처음 안내")
        .onChange(of: guide.focusMoves) { isTitleFocused = true }
    }

    private var title: some View {
        Text(step.title)
            .textStyle(.item)
            .accessibilityAddTraits(.isHeader)
            .accessibilityFocused($isTitleFocused)
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 6) {
            title
            ForEach(step.tips, id: \.press) { tip in
                // 한 문장으로 이어 읽히게 글 하나로 만든다. 누르는 곳으로 보이지 않게 이름도 파란색으로 쓰지 않는다.
                Text("\(Text(verbatim: tip.press.unbroken).font(.custom(Pretendard.bold.face, size: 15, relativeTo: .subheadline)))\(Text(verbatim: tip.result.unbroken))")
                    .textStyle(.label, Palette.ink, .regular)
                    .accessibilityLabel(tip.press + tip.result)
            }
            if let note = step.note { Note(note) }
        }
        .padding(.trailing, 6)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private var footer: some View {
        // 아주 큰 글자에서는 단추를 세로로 쌓아 글자가 잘리지 않게 한다.
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 8) {
                count
                Spacer(minLength: 0)
                buttons
            }
            VStack(alignment: .trailing, spacing: 0) { buttons }
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    private var count: some View {
        Text(verbatim: "\(step.count)/\(GuideCardStep.total)")
            .textStyle(.caption, Palette.muted)
            .fixedSize()
            .accessibilityLabel(step.progress)
    }

    @ViewBuilder
    private var buttons: some View {
        if !step.isLast { Button("건너뛰기", action: skip).buttonStyle(.textAction).fixedSize() }
        Button(step.isLast ? "시작하기" : "다음", action: advance).buttonStyle(GuideButtonStyle()).fixedSize()
    }

    /// 뒤에서 밀리는 글이 비치지 않게 카드의 바탕 아래를 한 번 더 칠한다. 어두운 화면에서도 뒤의 카드와 구분되게 테두리를 긋는다.
    private var surface: some View {
        ZStack {
            RoundedRectangle(cornerRadius: 24).fill(Palette.paper).shadow(color: .black.opacity(0.14), radius: 8, y: 3)
            CardSurface()
            RoundedRectangle(cornerRadius: 24).strokeBorder(Palette.line)
        }
    }
}

/// 카드 안의 작은 파란 단추. 화면의 주된 행동보다 작게 둔다.
private struct GuideButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .textStyle(.label, Palette.onBlue)
            .padding(.horizontal, 20)
            .frame(minHeight: 44)
            .background(Palette.blue, in: .rect(cornerRadius: 16))
            .modifier(PressEffect(pressed: configuration.isPressed, kind: .button))
    }
}

/// 내용이 `limit`보다 작으면 제 높이만큼만 차지한다. `frame(maxHeight:)`은 남는 자리까지 차지해 화면을 가린다.
private struct HeightCap: Layout {
    let limit: CGFloat

    private func proposal(_ width: CGFloat?) -> ProposedViewSize { ProposedViewSize(width: width, height: limit) }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        subviews.first?.sizeThatFits(self.proposal(proposal.width)) ?? .zero
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: self.proposal(bounds.width))
    }
}

// MARK: 사용법

/// 하고 싶은 일로 찾는 사용법. 줄을 누르면 그 화면이 바로 열린다.
struct ManualView: View {
    @Environment(FirstGuide.self) private var guide
    @Environment(Router.self) private var router

    var body: some View {
        Page {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("무엇을 하고 싶으세요?")
                Note("줄을 누르면 그 화면이 바로 열려요.")
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 4)
            Button("처음 안내 다시 보기") {
                guide.restart()
                // 다른 탭에 쌓인 화면이 카드를 가리지 않게 모두 첫 화면으로 되돌린다.
                router.reset()
            }
            .buttonStyle(.secondary)
            ForEach(ManualSection.all) { section in
                Panel {
                    SectionTitle(section.title).padding(.bottom, 6)
                    ForEach(section.rows) { row in
                        Button { router.open(row.target) } label: { LineItem(title: row.title, note: row.path, mark: row.mark) }
                            .buttonStyle(.press)
                    }
                }
            }
        }
        .barTitle("사용법")
    }
}
