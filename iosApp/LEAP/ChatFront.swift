import SwiftUI

/// 대화를 시작하기 전의 화면. 위쪽 가운데에 캐릭터, 창의 한가운데에 인사, 아래에 대화를 다루는 방법을 적는다.
///
/// 대화를 시작하면 글은 사라지고 캐릭터가 위 막대로 올라간다. 막대 안의 작은 캐릭터는 `ChatHeader`가 이어받는다.
struct ChatFront: View {
    let isBlank: Bool
    let isUp: Bool
    let motion: CharacterMotion
    /// 보고 있는 화면이다.
    let isVisible: Bool
    let greeted: Double
    /// 캐릭터가 올라가 있는 동안에만 막대 아래에 있는 줄의 높이.
    let bar: CGFloat
    /// 큰 캐릭터 아래에 인사가 다 들어가는지 알린다.
    let measure: @MainActor (Bool) -> Void
    let touch: @MainActor () -> Void
    let about: @MainActor () -> Void

    @Environment(Conversation.self) private var conversation
    /// 막대로 다 올라가 보이지 않는다. 올라가는 동안에는 멈추지 않는다.
    @State private var isGone = false

    var body: some View {
        GeometryReader { area in
            FrontLayout(middle: (area.size.height + area.safeAreaInsets.bottom - area.safeAreaInsets.top) / 2, bar: bar) {
                ChatCharacter(motion: motion, height: FrontRoom.tall, isShown: isVisible && !(isUp && isGone))
                    .contentShape(.rect)
                    .onTapGesture { touch() }
                    .scaleEffect(isUp ? ChatHeader.small / FrontRoom.tall : 1, anchor: .top)
                    .modifier(Rising(isUp: isUp, by: -10, isVisible: isVisible))
                    .accessibilityHidden(true)
                Button(action: about) {
                    // 글자의 자리는 그대로 두고 누를 자리만 아래로 넓힌다.
                    PlaceLine().multilineTextAlignment(.center).padding(.top, 4).padding(.bottom, FrontRoom.spare).padding(.horizontal, 12)
                }
                .buttonStyle(.press)
                .accessibilityHint(ChatText.openPrivacy)
                .modifier(Rising(isUp: isUp, by: -92, isVisible: isVisible))
                .accessibilityHidden(isUp)
                if isBlank, !Cut.has(19) {
                    // 자리를 정하는 곳에서는 상태를 바꿀 수 없어, 캐릭터가 들어가는지를 이 칸의 높이로 돌려받는다.
                    // 한 번에 여러 번 자리를 잡으면 마지막 답이 오지 않을 때가 있어, 화면의 높이가 바뀔 때마다 새로 묻는다.
                    ZStack {
                        Color.clear.onGeometryChange(for: Bool.self) { $0.size.height > 0 } action: { measure($0) }
                            .id(area.size.height)
                            .transition(.identity)
                    }
                    FrontWords(greeted: greeted).transition(Self.leaving)
                    notes.transition(Self.leaving)
                }
            }
        }
        .task(id: isUp) {
            isGone = false
            guard isUp, (try? await Task.sleep(for: .milliseconds(320))) != nil else { return }
            isGone = true
        }
    }

    /// 인사는 첫 말이 떠날 때 함께 사라진다.
    private static let leaving = AnyTransition.asymmetric(insertion: .identity, removal: .opacity.animation(.linear(duration: 0.11)))

    private var notes: some View {
        ViewThatFits(in: .vertical) {
            VStack(spacing: 4) {
                if conversation.isHealthy == false { Note(ChatText.checkFailed, Palette.danger) }
                Text(ChatText.note).textStyle(.mini, Palette.muted)
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 20)
            .padding(.bottom, 4)
            .coming(greeted, from: ChatMotion.lag * 2)
            .accessibilityElement(children: .combine)
            .accessibilityIdentifier("privacy-note")
            Color.clear.frame(height: 0)
        }
        .allowsHitTesting(false)
    }
}

/// 막대로 올라가며 작아지고, 다 올라가면 막대 안의 것에 자리를 넘긴다. 다른 탭에서 대화를 시작하고 왔으면 이미 올라가 있다.
private struct Rising: ViewModifier {
    let isUp: Bool
    let by: CGFloat
    let isVisible: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func body(content: Content) -> some View {
        let isStill = reduceMotion || !isVisible
        content
            .offset(y: isUp ? by : 0)
            .animation(isStill ? nil : .timingCurve(0.4, 0, 0.1, 1, duration: isUp ? 0.32 : 0.38), value: isUp)
            .opacity(isUp ? 0 : 1)
            .animation(isStill || !isUp ? nil : .linear(duration: 0.08).delay(0.24), value: isUp)
            .allowsHitTesting(!isUp)
    }
}

/// 시간대의 인사와 도울 일을 묻는 말. 자리가 모자라면 묻는 말만 남기고, 그마저 들어가지 않으면 비운다.
private struct FrontWords: View {
    let greeted: Double

    @Environment(\.scenePhase) private var scenePhase
    /// 보고 있는 동안에는 시간이 지나도 바꾸지 않는다.
    @State private var greeting = Greeting()

    var body: some View {
        ViewThatFits(in: .vertical) {
            said {
                Text(greeting.hello).textStyle(.amount, Palette.muted, .medium).coming(greeted, from: 0)
                offer
            }
            said { offer }
            Color.clear.frame(height: 0)
        }
        .allowsHitTesting(false)
        .onAppear { greeting = Greeting() }
        .onChange(of: scenePhase) { old, _ in
            if old == .background { greeting = Greeting() }
        }
    }

    private var offer: some View { Text(greeting.offer).textStyle(.title).coming(greeted, from: ChatMotion.lag) }

    private func said(@ViewBuilder _ words: () -> some View) -> some View {
        VStack(spacing: 6) { words() }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 24)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            .accessibilityIdentifier("greeting")
    }
}

// MARK: 자리

/// 첫 화면에서 인사가 설 자리. 높이는 모두 위 막대의 아래부터 센다.
struct FrontRoom {
    /// 첫 화면의 캐릭터의 높이.
    static let tall: CGFloat = 108
    /// 가운데가 빈 막대 안까지 캐릭터가 올라간다. 막대의 높이는 54다.
    static let top: CGFloat = 6 - 54
    /// 처리하는 곳을 적은 글자 아래로 넓힌 누를 자리. 인사는 이 자리를 비켜 가지 않는다.
    static let spare: CGFloat = 28
    /// 인사와 그 위아래 사이에 비워 두는 만큼.
    static let apart: CGFloat = 12
    /// 아래의 안내까지 이보다 가까워지면 창의 한가운데에서 비켜난다.
    private static let near: CGFloat = 64

    /// 큰 캐릭터와 그 아래의 글자가 내려온 곳.
    let hanging: CGFloat
    /// 아래의 안내가 시작하는 곳.
    let bottom: CGFloat
    /// 창의 한가운데.
    let middle: CGFloat

    /// 인사를 모두 적은 높이가 `words`일 때 큰 캐릭터 아래에 들어가는지.
    func fits(_ words: CGFloat) -> Bool { hanging + words + Self.apart * 2 <= bottom }

    /// 인사가 쓸 수 있는 가장 큰 높이.
    var limit: CGFloat { max(bottom - Self.apart * 2, 0) }

    /// 높이가 `words`인 인사의 윗변. 아래가 좁아질수록 창의 한가운데에서 남은 자리의 한가운데로 옮겨 간다.
    func place(_ words: CGFloat, isUp: Bool) -> CGFloat {
        let top = (isUp ? 0 : hanging) + Self.apart, low = bottom - Self.apart - words, centre = middle - words / 2
        let pushed = min(max((Self.near - (low - centre)) / Self.near, 0), 1)
        return max(min(ChatMotion.mix(centre, (top + low) / 2, pushed), low), min(top, low))
    }
}

/// 캐릭터, 처리하는 곳, 캐릭터가 들어가는지 알리는 칸, 인사, 안내의 차례로 받는다. 대화를 시작하면 앞의 둘만 있다.
private struct FrontLayout: Layout {
    let middle: CGFloat
    let bar: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        func height(_ index: Int, _ limit: CGFloat = .infinity) -> CGFloat {
            subviews[index].sizeThatFits(ProposedViewSize(width: bounds.width, height: limit)).height
        }
        func put(_ index: Int, _ top: CGFloat, _ limit: CGFloat = .infinity) {
            subviews[index].place(
                at: CGPoint(x: bounds.midX, y: bounds.minY + top), anchor: .top, proposal: ProposedViewSize(width: bounds.width, height: limit)
            )
        }
        // 캐릭터가 내려오면 막대 아래의 줄이 사라진다. 그 줄이 있어도 없어도 같은 자리에 놓아야 들어가는지의 답이 바뀌지 않는다.
        let top = FrontRoom.top - bar, place = top + FrontRoom.tall
        put(0, top)
        put(1, place)
        guard subviews.count == 5 else { return }
        let bottom = bounds.height - height(4, bounds.height)
        let room = FrontRoom(hanging: place + height(1) - FrontRoom.spare + 10, bottom: bottom, middle: middle)
        let fits = room.fits(height(3))
        subviews[2].place(at: bounds.origin, proposal: ProposedViewSize(width: 0, height: fits ? 1 : 0))
        put(3, room.place(height(3, room.limit), isUp: !fits), room.limit)
        put(4, bottom, bounds.height)
    }
}

// MARK: 위 막대

/// 답을 어디에서 만드는지. 누르면 대화와 개인정보 안내가 열린다.
struct PlaceLine: View {
    @Environment(LedgerModel.self) private var model

    var body: some View {
        HStack(spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 3) {
                Symbol(.lock, 15, Palette.muted).alignmentGuide(.firstTextBaseline) { $0[.bottom] - 2 }
                Text(ChatText.place(isExample: model.isExample)).typeface(.note, Palette.muted)
            }
            Symbol(.next, 14, Palette.muted)
        }
    }
}

/// 위 막대의 가운데. 첫 화면에서는 큰 캐릭터에 자리를 비워 주고, 대화를 시작하면 작은 캐릭터와 처리하는 곳을 놓는다.
struct ChatHeader: View {
    static let small: CGFloat = 30

    let isUp: Bool
    /// 큰 글자에서는 두 줄이 막대에 들어가지 않아 처리하는 곳을 막대 아래에 따로 둔다.
    let hasPlace: Bool
    let motion: CharacterMotion
    let isVisible: Bool
    let about: @MainActor () -> Void

    @Environment(\.verticalSizeClass) private var height
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        // 가로 화면은 막대가 낮아 옆으로 놓는다.
        let layout = height == .compact ? AnyLayout(HStackLayout(spacing: 6)) : AnyLayout(VStackLayout(spacing: 1))
        ZStack {
            // 화면 읽기에는 그림 대신 이름이 나온다.
            Color.clear
                .frame(width: 44, height: 44)
                .accessibilityElement()
                .accessibilityLabel("LEAP AI")
                .accessibilityAddTraits(.isHeader)
            Button(action: about) {
                layout {
                    // 그림의 위쪽은 막대가 뛰어오를 자리라 비어 있다.
                    ChatCharacter(motion: motion, height: Self.small, isShown: isVisible && isUp).padding(.top, -5)
                    if hasPlace { PlaceLine().lineLimit(1) }
                }
                .frame(minWidth: 44, minHeight: 44)
            }
            .buttonStyle(.press)
            .accessibilityHint(ChatText.openPrivacy)
            .accessibilityHidden(!isUp || !hasPlace)
            .opacity(isUp ? 1 : 0)
            .animation(reduceMotion || !isUp || !isVisible ? nil : .linear(duration: 0.08).delay(0.24), value: isUp)
            .allowsHitTesting(isUp)
        }
        .dynamicTypeSize(...DynamicTypeSize.xLarge)
    }
}

// MARK: 처음 할 말

/// 처음 할 말 한 줄. 질문은 셋까지만 두고 나머지는 더 보기에 모은다. 옆으로 밀지 않아도 더 보기는 늘 보인다.
struct OpenerRow: View {
    let example: String?
    let asks: [String]
    /// 쓰던 글이 있어 바로 물을 수 없다.
    let isHeld: Bool
    let send: (String, CGRect) -> Void
    /// 예시 금액을 그대로 기록하지 않게 보내지 않고 입력란에만 넣는다.
    let fill: (String) -> Void
    let more: () -> Void

    /// 양 끝에 가려진 말이 있는 정도.
    private struct Hidden: Equatable { var left = 0.0, right = 0.0 }
    @State private var hidden = Hidden()

    var body: some View {
        HStack(spacing: 0) {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    if let example {
                        ChatPill(text: example, look: .plain, lead: ChatText.exampleLead) { _ in fill(example) }
                            .accessibilityHint(ChatText.fill(example))
                            // 옆으로 미는 줄이라 바깥에 그리면 잘린다.
                            .guided(example, radius: 20, across: 0, along: 0)
                    }
                    ForEach(asks, id: \.self) { ask in ChatPill(text: ask, look: .plain) { send(ask, $0) }.unless(23) { $0.disabled(isHeld) }.unless(24) { $0.modifier(SeenPart()) } }
                }
                .padding(.leading, 14)
                .padding(.trailing, 8)
                .padding(.vertical, 4)
            }
            .scrollIndicators(.hidden)
            .onScrollGeometryChange(for: Hidden.self) { row in
                // 가로 화면에서는 카메라를 비킨 만큼 앞에서 시작한다.
                let left = row.contentOffset.x + row.contentInsets.leading
                let right = row.contentSize.width - row.containerSize.width - row.contentOffset.x
                return Hidden(left: min(max(left / 20, 0), 1), right: min(max(right / 20, 0), 1))
            } action: { _, now in
                hidden = now
            }
            .unless(20) { $0.mask { fade } }
            // 예시가 새로 놓이면 옆으로 밀어 둔 자리에서 돌아와 보이게 한다.
            .unless(21) { $0.id(example) }
            .unless(22) { $0.accessibilityElement(children: .contain).accessibilityIdentifier("openers") }
            ChatPill(text: ChatText.more) { _ in more() }
                .fixedSize()
                .unless(25) { $0.accessibilityHint(ChatText.openMore) }
                .padding(.trailing, 14)
        }
    }

    /// 화면 읽기가 짚는 자리를 줄에서 보이는 만큼으로 줄인다. 그러지 않으면 `더 보기`를 짚었을 때 그 뒤에 가려진 말이 대신 읽히기도 한다.
    /// 다 가려진 말은 빼 둔다. 모두 `더 보기` 안에 있다.
    private struct SeenPart: ViewModifier {
        private struct Part: Shape {
            let seen: CGRect
            func path(in rect: CGRect) -> Path { Path(rect.intersection(seen)) }
        }

        @State private var seen = CGRect.infinite

        func body(content: Content) -> some View {
            content
                .contentShape(.accessibility, Part(seen: seen))
                .accessibilityHidden(seen.isEmpty)
                .onGeometryChange(for: CGRect.self) { pill in
                    let whole = CGRect(origin: .zero, size: pill.size)
                    return pill.bounds(of: .scrollView(axis: .horizontal))?.intersection(whole) ?? whole
                } action: { seen = $0 }
        }
    }

    /// 옆에 더 있으면 끝을 흐리게 해 밀 수 있음을 보인다.
    private var fade: some View {
        HStack(spacing: 0) {
            LinearGradient(colors: [.black.opacity(1 - hidden.left), .black], startPoint: .leading, endPoint: .trailing).frame(width: 20)
            Color.black
            LinearGradient(colors: [.black, .black.opacity(1 - hidden.right)], startPoint: .leading, endPoint: .trailing).frame(width: 20)
        }
    }
}
