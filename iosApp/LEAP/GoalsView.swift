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
                    Button("목표 만들기") { router.sheet = .goal(nil) }.buttonStyle(.textAction)
                }
                .padding(.horizontal, 8)
                .padding(.top, 8)
                ExampleNote()
                Panel(top: 6, bottom: 6) {
                    let count = book.goals.tasks.count
                    Button { router.open(.tasks(nil)) } label: {
                        LineItem(
                            title: "점검 일정", note: count == 0 ? "다시 확인할 날짜를 정해요." : "예정 \(count)건", value: "관리",
                            mark: Icon.calendar.rawValue, ending: .pill(Palette.blue)
                        )
                    }
                    .buttonStyle(.press)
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

extension Set {
    /// 하나가 들어 있는지. 스위치처럼 켜고 끌 때 쓴다.
    fileprivate subscript(has item: Element) -> Bool {
        get { contains(item) }
        set { if newValue { insert(item) } else { remove(item) } }
    }
}

/// 양 끝에 놓는 두 부분. 아주 큰 글자에서는 위아래로 놓아 앞의 글이 좁아지지 않게 한다.
struct SplitRow<Leading: View, Trailing: View>: View {
    @ViewBuilder let leading: Leading
    @ViewBuilder let trailing: Trailing

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        let layout = typeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0)) : AnyLayout(HStackLayout(spacing: 12))
        layout {
            leading.frame(maxWidth: .infinity, alignment: .leading)
            trailing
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
                        LineItem(title: record.service.name, note: record.stage == .due ? "결제 내역 확인" : "재결제 문의 확인", mark: record.service.id)
                    }
                    .buttonStyle(.press)
                }
                if records.count > Self.limit {
                    Button("구독 점검 전체 보기") { router.showSubscriptions(records: true) }.buttonStyle(.textAction)
                }
                ForEach(plans.prefix(Self.limit)) { plan in
                    Button { router.sheet = .plan(plan.id) } label: {
                        LineItem(title: plan.title, note: plan.note, value: "확인", mark: Icon.bank.rawValue, ending: .pill(Palette.blue))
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

    var body: some View {
        Panel {
            SplitRow { SectionTitle(goal.title) } trailing: {
                Button("목표 수정") { router.sheet = .goal(goal.id) }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title) 목표 수정")
            }
            Note(goal.caption).padding(.bottom, 12)
            GoalBar(goal: goal).padding(.bottom, 10)
            Note(goal.status)
            if isReview, !goal.isCap {
                Note("이번 달 확인액 \(goal.confirmed)이 반영돼 있어요. 점검을 예약해도 금액은 그대로예요.").padding(.top, 8)
            }
            if let kind = goal.missingPlan {
                row("연결된 일정이 없어요", "일정을 추가한 뒤 목표 수정에서 연결하세요.", mark: .savings) {
                    router.sheet = .plan(nil, kind: kind)
                }
            }
            SplitRow {
                Button(isOpen ? "내역 닫기" : "진행 내역") { isOpen.toggle() }
                    .buttonStyle(.textAction)
                    .accessibilityLabel("\(goal.title) \(isOpen ? "내역 닫기" : "진행 내역")")
            } trailing: {
                Button("AI에게 묻기") { router.open(.assistant(scope: "goal:\(goal.id)")) }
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
            row("다음 점검", task.day, value: "일정 보기", mark: .calendar, ending: .pill(Palette.blue)) {
                router.openGoalCheck(goal.id, model.book)
            }
        } else {
            row("다음 점검 예약", "확인할 날짜를 직접 정해요.", mark: .calendar) { router.openGoalCheck(goal.id, model.book) }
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
            row(plan.title, plan.note, value: plan.isChecked ? "확인 완료" : "미확인", mark: plan.isChecked ? .check : .calendar) {
                router.sheet = .plan(plan.id)
            }
        }
        if goal.months.isEmpty { Note("아직 확인한 납입 내역이 없어요.") }
        ForEach(goal.months) { ValueRow(title: $0.title, value: $0.price) }
    }

    private func row(
        _ title: String, _ note: String, value: String? = nil, mark: Icon? = nil, ending: LineItem.Ending = .arrow,
        open: @escaping @MainActor () -> Void
    ) -> some View {
        Button(action: open) { LineItem(title: title, note: note, value: value, mark: mark?.rawValue, ending: ending) }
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
                        LineItem(title: goal.title, note: goal.kind, mark: Icon.goal.rawValue)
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

// MARK: 만들기와 고치기

struct GoalSheet: View {
    let id: String?
    /// 자금 계획에서 왔다. 적금과 CMA를 미리 고르고, 저장한 뒤에 검토 화면을 연다.
    let forPlan: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        if let draft = model.goalDraft(id, forPlan: forPlan) {
            GoalForm(draft, forPlan: forPlan)
        } else {
            Page(isQuiet: true) {
                PageTitle("목표가 변경됐어요")
                Button("돌아가기") { router.sheet = nil }.buttonStyle(.secondary)
            }
            .barTitle("목표 설정")
        }
    }
}

private struct GoalForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var draft: GoalDraft
    /// 저장하거나 지운 결과. 화면을 닫은 뒤에 되돌리기를 권할 때 쓴다.
    @State private var change: GoalChange?
    private let original: GoalDraft
    private let forPlan: Bool

    init(_ draft: GoalDraft, forPlan: Bool) {
        _draft = State(initialValue: draft)
        original = draft
        self.forPlan = forPlan
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        FormPage(
            bar: "목표 설정", title: isNew ? "목표 만들기" : "목표 수정",
            note: forPlan ? "자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요." : "",
            action: isNew ? "목표 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, save: { await finish(model.save(draft)) },
            saved: {
                if forPlan, let id = change?.id { router.open(.goal(id)) }
                router.say(isNew ? "목표를 만들었어요." : "목표를 수정했어요.", undo: change?.undo)
            }
        ) {
            if isNew { kinds } else { Note(check.kind) }
            EntryField(
                title: "목표 이름", prompt: check.isCap ? "이번 달 지출 관리" : "여행 자금", text: $draft.title, problem: check.titleProblem,
                hint: "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요."
            )
            EntryField(
                title: check.isCap ? "매월 상한" : "목표 금액", unit: draft.countsSubscriptions ? "개" : "원", keyboard: .numberPad,
                text: $draft.amount, problem: check.amountProblem
            )
            if check.isCap {
                Note("매달 등록된 \(draft.countsSubscriptions ? "구독 수" : "구독료와 고정비 합계")를 기준으로 비교해요.")
            } else {
                period(check)
                plans(check.plans)
            }
            if model.isExample { Note("예시 내역에만 반영돼요.", Palette.blue) }
            if let id = original.id {
                DeleteButton(
                    title: "목표 삭제", question: "목표를 삭제할까요?",
                    message: "이 목표와 월별 진행 내역만 지워져요. 연결한 일정은 유지돼요.",
                    delete: { await finish(model.deleteGoal(id)) },
                    done: {
                        router.sheet = nil
                        router.close(.goal(id))
                        router.say("목표를 삭제했어요.", undo: change?.undo)
                    }
                )
            }
        }
    }

    private func finish(_ result: GoalChange) -> String? {
        change = result
        return result.problem
    }

    private var kinds: some View {
        VStack(spacing: 0) {
            ForEach(LedgerModel.goalKinds) { kind in
                RadioRow(title: kind.title, isSelected: draft.kind == kind.id) { draft.choose(kind.id) }
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityLabel("목표의 종류")
    }

    private func period(_ check: GoalCheck) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            EntryField(title: "이번 달 포함 남은 기간", unit: "개월", keyboard: .numberPad, text: $draft.months, problem: check.monthsProblem)
            if let until = check.until { Note(until, Palette.blue) }
        }
    }

    /// 목표에 넣을 입출금 일정. 사용자가 확인한 달의 금액만 목표에 더한다.
    private func plans(_ choices: [GoalPlan]) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("연결할 일정")
            Note("직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요.")
            if choices.isEmpty { Note("목표 저장 후 입출금에서 일정을 만들고 목표 수정에서 연결하세요.", Palette.blue) }
            VStack(spacing: 0) {
                ForEach(choices) { plan in
                    SwitchRow(title: plan.title, note: plan.note, isOn: $draft.plans[has: plan.id])
                }
            }
        }
        .padding(.top, 8)
    }
}
