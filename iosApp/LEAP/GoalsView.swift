import SwiftUI

/// 목표 탭. 점검 일정과 이번 달에 확인할 일을 먼저 보여 주고 목표를 하나씩 카드에 담는다.
struct GoalsView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// 진행 내역을 펼친 목표.
    @State private var opened: Set<String> = []

    var body: some View {
        let book = model.book
        ScrollViewReader { proxy in
            Page {
                SplitRow { PageTitle("나의 목표") } trailing: {
                    Button("목표 만들기") { router.sheet = .goal(nil) }.buttonStyle(.textAction).guidedText("목표 만들기")
                }
                .padding(.horizontal, 8)
                .padding(.top, 8)
                ExampleNote()
                Panel(top: 6, bottom: 6) {
                    let count = book.goals.tasks.count
                    Button { router.open(.tasks(nil)) } label: {
                        LineItem(
                            title: "점검 일정", note: count == 0 ? "다시 확인할 날짜를 정해요." : "예정 \(count)건", value: "관리",
                            mark: KindMark.task.rawValue, ending: .pill(Palette.blue)
                        )
                    }
                    .buttonStyle(.press)
                    .guidedRow("점검 일정")
                }
                MonthlyChecks(records: book.records.filter { $0.stage == .due || $0.stage == .charged }, plans: book.goals.openPlans)
                if book.goals.goals.isEmpty {
                    EmptyPanel(
                        title: "어떤 목표를 세워 볼까요?",
                        note: "매월 나가는 돈에 상한을 정하거나, 여러 적금과 CMA를 하나로 묶어 모은 금액을 확인해요."
                    ) {
                        Button("첫 목표 설정") { router.sheet = .goal(nil) }.buttonStyle(.secondary)
                    }
                }
                ForEach(book.goals.goals) { goal in
                    GoalCard(goal: goal, isOpen: $opened[has: goal.id])
                        .id(goal.id)
                }
            }
            .brandBar()
            .task(id: router.focusedGoal) {
                guard let id = router.focusedGoal else { return }
                opened.insert(id)
                // 펼친 카드가 놓인 뒤에 그 자리로 옮긴다.
                guard (try? await Task.sleep(for: .milliseconds(100))) != nil else { return }
                withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { proxy.scrollTo(id, anchor: .top) }
                router.focusedGoal = nil
            }
        }
    }
}

private struct ExampleNote: View {
    @Environment(LedgerModel.self) private var model

    var body: some View {
        if model.isExample { Note("예시 내역으로 체험해요. 내 기록에는 저장되지 않아요.").padding(.horizontal, 8) }
    }
}

/// 이번 달에 명세서나 은행 앱에서 직접 확인할 기록. 종류마다 세 건까지 보여 준다.
private struct MonthlyChecks: View {
    let records: [RecordRow]
    let plans: [GoalPlan]

    @Environment(Router.self) private var router

    private static let limit = 3

    var body: some View {
        if !records.isEmpty || !plans.isEmpty {
            Panel {
                SectionTitle("이번 달 확인할 일")
                ForEach(records.prefix(Self.limit)) { record in
                    Button { router.open(.record(record.id)) } label: {
                        LineItem(title: record.service.name, note: record.stage == .due ? "결제 내역 확인" : "재결제 문의 확인", mark: record.service.mark)
                    }
                    .buttonStyle(.press)
                }
                if records.count > Self.limit {
                    Button("구독 점검 전체 보기") { router.showSubscriptions(records: true) }.buttonStyle(.textAction)
                }
                ForEach(plans.prefix(Self.limit)) { plan in
                    Button { router.sheet = .plan(plan.id) } label: {
                        LineItem(title: plan.title, note: plan.note, value: "확인", mark: plan.mark, ending: .pill(Palette.blue))
                    }
                    .buttonStyle(.press)
                }
                if plans.count > Self.limit {
                    Button("입출금 일정 전체 보기") { router.open(.bank) }.buttonStyle(.textAction)
                }
            }
        }
    }
}

/// 목표 하나. 펼치면 다음 점검과 납입 내역이 나온다.
private struct GoalCard: View {
    let goal: GoalRow
    /// 검토 화면에서는 이번 달에 확인한 금액도 말한다.
    var isReview = false
    @Binding var isOpen: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Panel {
            HStack(spacing: 12) {
                if !typeSize.isAccessibilitySize { Mark(name: goal.mark) }
                VStack(alignment: .leading, spacing: 0) {
                    SplitRow { SectionTitle(goal.title) } trailing: {
                        Button("수정") { router.sheet = .goal(goal.id) }
                            .buttonStyle(.textAction)
                            .accessibilityLabel("\(goal.title) 목표 수정")
                    }
                    Note(goal.caption)
                }
            }
            .padding(.bottom, 14)
            GoalBar(goal: goal).padding(.bottom, 10)
            Note(goal.status)
            if isReview, !goal.isCap {
                Note("이번 달 확인액 \(goal.confirmed)이 반영돼 있어요. 점검을 예약해도 금액은 그대로예요.").padding(.top, 8)
            }
            if let kind = goal.missingPlan {
                row("연결된 일정이 없어요", "일정을 추가한 뒤 목표 수정에서 연결하세요.", mark: KindMark.savings.rawValue) {
                    router.sheet = .plan(nil, kind: kind)
                }
            }
            SplitRow {
                Button(isOpen ? "내역 닫기" : "진행 내역") { isOpen.toggle() }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title) \(isOpen ? "내역 닫기" : "진행 내역")")
            } trailing: {
                Button("AI에게 묻기") { router.open(.assistant) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title)에 대해 AI에게 묻기")
            }
            .padding(.top, 6)
            if isOpen {
                Rule()
                actions
                Rule()
                if goal.isCap { basis } else { savings }
            }
        }
    }

    /// 다음 점검과, 자금 계획을 공간에 보관하는 길.
    @ViewBuilder
    private var actions: some View {
        if let task = model.book.goals.tasks.first(where: { $0.goalID == goal.id }) {
            row("다음 점검", task.day, value: "일정 보기", mark: KindMark.task.rawValue, ending: .pill(Palette.blue)) {
                router.openGoalCheck(goal.id, model.book)
            }
        } else {
            row("다음 점검 예약", "확인할 날짜를 직접 정해요.", mark: KindMark.task.rawValue) { router.openGoalCheck(goal.id, model.book) }
        }
        if !goal.isCap, model.book.spaces.plan != nil {
            Button("전체 자금 계획 보관") { router.sheet = .savePlan(.goal(goal.id)) }.buttonStyle(.textAction)
        }
    }

    private var basis: some View {
        row(goal.countsSubscriptions ? "등록한 구독 보기" : "등록한 정기지출 보기", "실제 결제 여부는 명세서에서 확인하세요.") {
            if goal.countsSubscriptions { router.showSubscriptions(records: false) } else { router.open(.month) }
        }
    }

    @ViewBuilder
    private var savings: some View {
        Note("연결한 일정에서 직접 확인한 금액만 더해요. 다른 목표와 같은 일정을 공유할 수 있어요.").padding(.top, 12)
        ForEach(goal.plans) { plan in
            row(plan.title, plan.note, value: plan.isChecked ? "확인 완료" : "미확인", mark: plan.mark) {
                router.sheet = .plan(plan.id)
            }
        }
        if goal.months.isEmpty { Note("아직 확인한 납입 내역이 없어요.") }
        ForEach(goal.months) { ValueRow(title: $0.title, value: $0.price) }
    }

    private func row(
        _ title: String, _ note: String, value: String? = nil, mark: String? = nil, ending: LineItem.Ending = .arrow,
        open: @escaping @MainActor () -> Void
    ) -> some View {
        Button(action: open) { LineItem(title: title, note: note, value: value, mark: mark, ending: ending) }
            .buttonStyle(.press)
    }
}

/// 목표를 얼마나 채웠는지 보여 주는 막대와 글. 글이 같은 내용을 말하므로 화면 읽기에서는 막대를 건너뛴다.
struct GoalBar: View {
    let goal: GoalRow

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(goal.summary).textStyle(.label, goal.isOver ? Palette.danger : Palette.ink)
            Palette.wash
                .frame(height: 9)
                .overlay(alignment: .leading) {
                    GeometryReader { box in
                        RoundedRectangle(cornerRadius: 5)
                            .fill(goal.isOver ? Palette.danger : goal.isCap ? Palette.blue : Palette.mint)
                            .frame(width: box.size.width * goal.progress)
                    }
                }
                .clipShape(.rect(cornerRadius: 5))
                .animation(reduceMotion ? nil : .easeOut(duration: 0.26), value: goal.progress)
                .accessibilityHidden(true)
        }
        // 단추 안의 글은 여러 줄이 되면 가운데로 모인다.
        .multilineTextAlignment(.leading)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// 이번 달 자금 계획과 견주어 볼 목표 하나.
struct GoalReview: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var isOpen = true

    var body: some View {
        Page {
            if let goal = model.book.goals.goals.first(where: { $0.id == id }) {
                ExampleNote()
                GoalCard(goal: goal, isReview: true, isOpen: $isOpen)
            } else {
                Note("이 목표는 삭제됐어요.").padding(.horizontal, 8)
                Button("돌아가기") { router.back() }.buttonStyle(.secondary)
            }
        }
        .barTitle("목표 검토")
    }
}

/// 이번 달에 해당하는 저축 목표가 여럿일 때 고르는 화면. 앱이 말없이 하나를 고르지 않는다.
struct GoalPicker: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book.goals
        Page {
            VStack(alignment: .leading, spacing: 12) {
                PageTitle("어떤 목표를 확인할까요?")
                Note("같은 일정이 여러 목표에 연결될 수 있어요. 각 목표의 확인액은 서로 더하지 않아요.")
            }
            .padding(.horizontal, 8)
            .padding(.bottom, 4)
            ForEach(book.goals.filter { book.planGoals.contains($0.id) }) { goal in
                Button { router.open(.goal(goal.id)) } label: {
                    Panel {
                        LineItem(title: goal.title, note: goal.kind, mark: goal.mark)
                        GoalBar(goal: goal)
                    }
                }
                .buttonStyle(.press)
            }
            Button("다른 목표 만들기") { router.sheet = .goal(nil, forPlan: true) }
                .buttonStyle(.textAction)
                .padding(.horizontal, 8)
        }
        .barTitle("검토할 목표")
    }
}
