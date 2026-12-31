import SwiftUI

/// 네 공간의 카드와 직접 만든 공간. 카드의 순서를 바꾸거나 숨길 수 있다.
struct SpacesView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize
    /// 네 공간의 이름과 순서만 담긴 글이라 기록 파일과 따로 둔다.
    @AppStorage(SpaceOrder.key) private var saved = ""
    /// 예시에서 바꾼 배치. 저장하지 않는다.
    @State private var example = ""

    private var layout: String {
        get { model.isExample ? example : saved }
        nonmutating set { if model.isExample { example = newValue } else { saved = newValue } }
    }

    var body: some View {
        let order = SpaceOrder(layout)
        Page {
            TitleRow(title: "나의 공간", action: router.isEditingSpaces ? "완료" : "편집") { router.isEditingSpaces.toggle() }
            Swap(id: router.isEditingSpaces, spacing: 12, verticalMargin: 6) {
                if router.isEditingSpaces {
                    editor(order)
                } else {
                    SpaceTiles(items: order.items.filter(\.isShown))
                    Panel(top: 8, bottom: 8) { shortcuts }
                    CustomSpaces()
                }
            }
        }
        .brandBar()
        // 같은 예시를 다시 시작해도 처음으로 돌아가게 횟수를 본다.
        .onChange(of: model.run) {
            example = ""
            router.isEditingSpaces = false
        }
    }

    private var shortcuts: some View {
        let isLarge = typeSize.isAccessibilitySize
        let row = isLarge ? AnyLayout(VStackLayout(spacing: 0)) : AnyLayout(HStackLayout(spacing: 0))
        let items: [(title: String, mark: KindMark, screen: Screen)] = [
            ("구독", .subs, .subscriptions(records: nil)), ("고정비", .fixed, .fixed), ("입출금", .bank, .bank),
        ]
        return row {
            ForEach(items, id: \.title) { item in
                Button { router.open(item.screen) } label: {
                    VStack(spacing: 6) {
                        if !isLarge { Mark(name: item.mark.rawValue, size: 40) }
                        Text(item.title).textStyle(.label)
                    }
                    .padding(.vertical, 10)
                    .frame(maxWidth: .infinity, minHeight: 44)
                }
                .buttonStyle(.press(.row))
            }
        }
    }

    private func editor(_ order: SpaceOrder) -> some View {
        Panel {
            SectionTitle("공간 표시 순서")
            Note("한 공간을 맨 앞에 고정할 수 있어요. 숨겨도 기록과 계산에는 영향을 주지 않아요.").padding(.top, 6)
            ForEach(order.items) { item in
                SwitchRow(
                    title: item.title, note: item.isPinned ? "맨 앞에 고정" : nil,
                    isOn: Binding { item.isShown } set: { _ in change(order, to: order.toggling(item.id)) }
                )
                if item.isShown {
                    HStack(spacing: 24) {
                        Button(item.isPinned ? "고정 해제" : "맨 앞에 고정") { change(order, to: order.pinning(item.id, !item.isPinned)) }
                            .accessibilityLabel(item.title + (item.isPinned ? " 고정 해제" : " 고정"))
                            // 음성 명령은 화면에 보이는 말로 단추를 찾는다.
                            .accessibilityInputLabels([Text(item.isPinned ? "고정 해제" : "맨 앞에 고정")])
                        if item.canMoveUp {
                            Button("위로") { change(order, to: order.movingUp(item.id)) }
                                .accessibilityLabel("\(item.title) 위로")
                        }
                    }
                    .buttonStyle(.textAction)
                }
            }
        }
    }

    /// 바꾸는 대로 저장하고, 바꾸기 전으로 되돌릴 수 있게 한다.
    private func change(_ order: SpaceOrder, to next: SpaceOrder) {
        guard next != order else { return router.say("공간을 하나 이상 표시해 주세요.") }
        let before = layout
        layout = next.text
        router.say("공간 배치를 바꿨어요", isDone: true) {
            layout = before
            return nil
        }
    }
}

/// 화면의 큰 제목과 그 옆의 글자 단추.
struct TitleRow: View {
    let title: String
    let action: String
    let perform: @MainActor () -> Void

    var body: some View {
        SplitRow { PageTitle(title) } trailing: {
            Button(action: perform) { Text(action).frame(minWidth: 44, alignment: .trailing) }
                .buttonStyle(.textAction)
                .fixedSize()
        }
        .titleLine()
    }
}

private struct SpaceTiles: View {
    let items: [SpaceOrder.Item]

    @Environment(LedgerModel.self) private var model
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var isNarrow = false

    var body: some View {
        VStack(spacing: 12) {
            // 글자를 키우거나 화면이 360pt보다 좁으면 반쪽 카드에서 이름과 금액이 잘리므로 한 줄에 하나씩 놓는다.
            if typeSize > .large || isNarrow {
                ForEach(items) { tile($0) }
            } else {
                Grid(horizontalSpacing: 12, verticalSpacing: 12) {
                    ForEach(Array(stride(from: 0, to: items.count, by: 2)), id: \.self) { start in
                        GridRow {
                            tile(items[start])
                            if start + 1 < items.count { tile(items[start + 1]) } else { Color.clear.frame(height: 0) }
                        }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity)
        // 양옆의 여백 24를 뺀 폭이다.
        .onGeometryChange(for: Bool.self) { $0.size.width < 336 } action: { isNarrow = $0 }
    }

    @ViewBuilder
    private func tile(_ item: SpaceOrder.Item) -> some View {
        if let space = model.book.spaces.presets.first(where: { $0.id == item.id }) {
            SpaceTile(space: space, isPinned: item.isPinned, wide: typeSize > .large || isNarrow)
        }
    }
}

private struct SpaceTile: View {
    let space: SpaceRow
    let isPinned: Bool
    let wide: Bool

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.open(.space(space.id)) } label: {
            SpaceAmount(space: space, isPinned: isPinned)
                .padding(.horizontal, 20)
                .padding(.vertical, 18)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .background { CardSurface() }
                .accessibilityElement(children: .combine)
        }
        .buttonStyle(.press(wide ? .card : .row))
        .guided(space.title, radius: 24, across: 3, along: 3)
        .modifier(RisingCard())
    }
}

/// 공간의 이름과 금액, 금액의 뜻. 공간을 열면 더 크게 보여 준다.
private struct SpaceAmount: View {
    let space: SpaceRow
    var isPinned = false
    var isDetail = false

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                if !typeSize.isAccessibilitySize {
                    Mark(name: space.mark, size: isDetail ? 42 : 36).padding(.trailing, isDetail ? 12 : 10)
                }
                if isDetail {
                    SectionTitle(space.title)
                } else {
                    Text(space.title).textStyle(.label).frame(maxWidth: .infinity, alignment: .leading)
                    Symbol(.next, 17, Palette.muted)
                }
            }
            .padding(.bottom, 14)
            let place = ValuePlace.space(space.id, detail: isDetail)
            price(space.amount, at: place)
            FlowLayout(spacing: 4) {
                ForEach(space.foreign.indices, id: \.self) { index in
                    price("+ \(space.foreign[index])", at: .foreign(place, index), scale: 0.8)
                }
            }
            Note(isDetail ? space.hint : space.caption(isPinned: isPinned)).padding(.top, 2)
        }
        .multilineTextAlignment(.leading)
    }

    /// `textStyle`에 없는 크기라 글꼴만 따로 정한다.
    private func price(_ text: String, at place: ValuePlace, scale: CGFloat = 1) -> some View {
        let size: CGFloat = isDetail ? 26 : 18
        return RollingAmount(text: text, place: place)
            .font(.custom(Pretendard.bold.face, size: size * scale, relativeTo: isDetail ? .title : .headline).monospacedDigit())
            .textStyle(isDetail ? .title : .item)
            .lineLimit(1)
            .minimumScaleFactor(0.6)
    }
}

/// 직접 만든 공간의 목록과, 아직 어느 공간에도 담지 않은 목표.
private struct CustomSpaces: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let spaces = model.book.spaces.custom
        Panel {
            SectionTitle("맞춤 공간")
            if spaces.isEmpty { Note("일정과 목표, 자금 계획을 한곳에 모아 보세요. 목표 없이 시작해도 돼요.").padding(.top, 8) }
            ForEach(spaces) { space in
                Button { router.open(.customSpace(space.id)) } label: { LineItem(title: space.title, note: space.note, mark: KindMark.space.rawValue) }
                    .buttonStyle(.press)
            }
            Button("새로운 공간 만들기") { router.sheet = .customSpace(nil) }.buttonStyle(.textAction)
        }
        let others = model.book.goals.goals.filter { goal in !spaces.contains { $0.goals.contains(goal.id) } }
        if !others.isEmpty {
            Panel(bottom: 18) {
                SectionTitle("공간에 담지 않은 목표")
                ForEach(others) { GoalLine(goal: $0).padding(.bottom, 8) }
            }
        }
    }
}

/// 목표를 여는 행과 그 목표의 막대.
struct GoalLine: View {
    let goal: GoalRow

    @Environment(Router.self) private var router

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { router.open(.goals(goal.id)) } label: { LineItem(title: goal.title, note: goal.kind, mark: goal.mark) }
                .buttonStyle(.press)
            GoalBar(goal: goal, location: .space)
        }
    }
}

// MARK: 공간 상세

struct SpaceDetail: View {
    /// 공용 코어의 `Space.key`.
    let key: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let space = model.book.spaces.presets.first(where: { $0.id == key }) {
            Page {
                if key == "asset" { AssetSpace() }
                // 금액을 적은 뒤에는 이번 달 이체가 자산의 일부일 뿐이다. 둘 다 없으면 첫 자산을 적으라는 말로 충분하다.
                if key != "asset" || model.book.assets.isEmpty && !space.plans.isEmpty { summary(space) }
                Panel(top: 8, bottom: 8) {
                    if key == "expense" { expenses } else { plans(space) }
                }
                add(space).padding(.top, 2)
            }
            .spaceBar(space.title)
        } else {
            MissingRecord()
        }
    }

    private func summary(_ space: SpaceRow) -> some View {
        Panel {
            SpaceAmount(space: space, isDetail: true).accessibilityElement(children: .combine)
            Note(space.basis).padding(.top, 12)
            Button { router.open(.assistant) } label: {
                LineItem(title: "AI에게 묻기", note: space.prompt, mark: KindMark.chat.rawValue)
            }
            .buttonStyle(.press)
            .padding(.top, 8)
        }
    }

    @ViewBuilder
    private var expenses: some View {
        row("구독", value: model.book.spaces.subscriptions, mark: .subs) { router.open(.subscriptions(records: nil)) }
        row("고정비", value: model.book.spaces.fixed, mark: .fixed) { router.open(.fixed) }
        row("이번 달 정기지출", mark: .calendar) { router.open(.month) }
    }

    @ViewBuilder
    private func plans(_ space: SpaceRow) -> some View {
        ForEach(space.plans) { PlanLine(plan: $0) }
        if key == "savings" {
            row("예금·적금 잔액과 만기", note: "자산 공간에 적은 금액이에요.", mark: .deposit) { router.open(.space("asset")) }
        }
        if key == "asset" {
            row("CMA 이체 일정 추가", note: "매월 옮길 날짜와 금액을 정해요.", mark: .cma) { router.sheet = .plan(nil, kind: space.planKind) }
        }
        row("입출금 전체 보기", note: "다른 일정도 함께 확인", mark: .bank) { router.open(.bank) }
    }

    @ViewBuilder
    private func add(_ space: SpaceRow) -> some View {
        if key == "asset" {
            // 적어 둔 자산이 없으면 위의 카드에 "첫 자산 적기"가 있다.
            if !model.book.assets.isEmpty {
                Button("자산 추가") { router.sheet = .asset(nil) }.buttonStyle(.primary)
                    .accessibilityIdentifier("space-add-asset")
            }
        } else if let kind = space.planKind {
            Button("\(space.title) 일정 추가") { router.sheet = .plan(nil, kind: kind) }.buttonStyle(.primary)
        } else if !model.isExample {
            Button("정기지출 추가") { router.sheet = .expense(nil) }.buttonStyle(.primary)
                .accessibilityIdentifier("space-add-expense")
        }
    }

    private func row(_ title: String, note: String? = nil, value: String? = nil, mark: KindMark, open: @escaping @MainActor () -> Void) -> some View {
        Button(action: open) { LineItem(title: title, note: note, value: value, mark: mark.rawValue) }.buttonStyle(.press)
    }
}

/// 입출금 일정을 고치러 가는 행.
struct PlanLine: View {
    let plan: SpacePlanRow

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.sheet = .plan(plan.id) } label: { LineItem(title: plan.title, note: plan.note, value: plan.price, mark: plan.mark) }
            .buttonStyle(.press)
    }
}
