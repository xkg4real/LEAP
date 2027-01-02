import SwiftUI

/// 서비스 → 결제처 → 해지 순서 → 신청 기록. 서비스를 알고 열면 결제처부터 고른다.
struct CancelSheet: View {
    let service: CancelService?
    /// 대화에서 이미 말한 결제처. 있으면 다시 고르게 하지 않는다.
    let route: CancelRoute?

    @Environment(Router.self) private var router

    var body: some View {
        Group {
            if let service, let route {
                GuideView(service: service, route: route, canRecord: true)
            } else if let service {
                RoutePicker(service: service)
            } else {
                ServicePicker()
            }
        }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("닫기") { router.sheet = nil }
            }
        }
    }
}

private struct ServicePicker: View {
    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 8) {
                PageTitle("어떤 구독을 해지하나요?")
                Note("서비스와 결제처에 맞는 해지 방법을 알려드려요.")
            }
            VStack(spacing: 0) {
                ForEach(CancelService.all) { service in
                    NavigationLink { RoutePicker(service: service) } label: { LineItem(title: service.name, mark: service.mark) }
                        .buttonStyle(.press)
                }
            }
        }
        .barTitle("해지 안내")
    }
}

/// 서비스의 타일과 이름. 해지 흐름의 화면마다 맨 위에 둔다.
private struct ServiceHeading: View {
    let service: CancelService
    var caption: String?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        HStack(spacing: 14) {
            if !typeSize.isAccessibilitySize { Mark(name: service.mark, size: 48) }
            VStack(alignment: .leading, spacing: 0) {
                Text(service.name)
                    .textStyle(.title)
                    .accessibilityAddTraits(.isHeader)
                if let caption { Note(caption) }
            }
        }
        .padding(.bottom, 4)
    }
}

private struct RoutePicker: View {
    let service: CancelService

    @State private var chosen: CancelRoute?

    var body: some View {
        Page(isQuiet: true) { RouteList(service: service) { chosen = $0 } }
            .barTitle("결제처 선택")
            .navigationDestination(item: $chosen) { GuideView(service: service, route: $0, canRecord: true) }
    }
}

private struct RouteList: View {
    let service: CancelService
    /// 해지 방법에서 결제처를 바꿀 때 지금 보고 있는 것.
    var current: CancelRoute?
    let choose: (CancelRoute) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle("어디에서 결제했나요?")
            Note("\(service.name) 영수증에 표시된 결제처를 선택하세요.")
        }
        VStack(spacing: 0) {
            ForEach(service.routes) { route in
                let isCurrent = route.id == current?.id
                Button { choose(route) } label: {
                    LineItem(title: route.name, value: isCurrent ? "선택됨" : nil, ending: isCurrent ? .pill(Palette.blue) : .arrow)
                }
                .buttonStyle(.press)
            }
        }
    }
}

struct GuideView: View {
    let service: CancelService
    /// 기록에서 해지 방법만 다시 볼 때는 새 기록을 권하지 않는다.
    let canRecord: Bool

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    /// 다른 결제처의 방법을 보아도 적어 둔 기록은 바뀌지 않는다.
    @State private var route: CancelRoute
    @State private var isChoosing = false

    init(service: CancelService, route: CancelRoute, canRecord: Bool = false) {
        self.service = service
        self.canRecord = canRecord
        _route = State(initialValue: route)
    }

    var body: some View {
        Page(isQuiet: true) {
            ServiceHeading(service: service)
            Button { isChoosing = true } label: { LineItem(title: "결제처", note: route.name, value: "변경") }
                .buttonStyle(.press)
            Rule().padding(.bottom, 8)
            // '잘 모르겠어요'의 안내는 결제처를 찾는 방법이다.
            SectionTitle(route.canRecord ? "해지 순서" : "결제처 찾기")
            ForEach(Array(route.steps.enumerated()), id: \.offset) { index, step in
                HStack(alignment: .firstTextBaseline, spacing: 14) {
                    Text("\(index + 1)").textStyle(.item, Palette.blue)
                    Text(step).textStyle(.body)
                }
                .accessibilityElement(children: .combine)
            }
            if let link = route.link { RouteLink(title: route.linkTitle, link: link).id(route.id) }
            if canRecord, route.canRecord {
                Note(model.isExample ? "해지는 결제처에서 직접 신청해요. 여기서는 예시 날짜로 기록만 남길 수 있어요."
                    : "결제처에서 해지 신청을 마친 뒤 날짜를 기록하세요. 환불은 결제처에 직접 문의해야 해요.")
                    .padding(.top, 4)
            }
        }
        .barTitle("해지 방법")
        .bottomAction(on: Palette.paper) { action.buttonStyle(.primary) }
        .sheet(isPresented: $isChoosing) {
            NavigationStack {
                Page(isQuiet: true) {
                    RouteList(service: service, current: route) {
                        route = $0
                        isChoosing = false
                    }
                }
                .barTitle("결제처 선택")
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("닫기") { isChoosing = false } }
                }
            }
            .presentationDetents([.medium, .large])
        }
    }

    @ViewBuilder
    private var action: some View {
        if !canRecord {
            Button("기록으로 돌아가기") { router.back() }
        } else if route.canRecord {
            NavigationLink("해지 신청 기록하기") {
                FollowUpForm(FollowUpDraft(service: service.id, channel: route.id, requested: model.today), canCancel: false)
            }
        } else {
            Button("결제처 다시 선택") { isChoosing = true }
        }
    }
}

/// 공용 목록의 고정 주소만 연다. 다녀와도 해지했다고 짐작하거나 기록을 추가하지 않는다.
private struct RouteLink: View {
    let title: String
    let link: URL

    @Environment(\.openURL) private var openURL
    @State private var hasFailed = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button(title) { openURL(link) { hasFailed = !$0 } }
                .buttonStyle(.secondary)
                .accessibilityAddTraits(.isLink)
            AnswerNote(
                problem: hasFailed ? "이 기기에서 링크를 열 수 없어요. 위 안내를 참고해 주세요." : nil,
                hint: "실제 결제처 사이트에서 열려요 · \(link.host() ?? "")"
            )
        }
        .padding(.top, 12)
    }
}

/// 이미 적은 해지 기록의 날짜와 알림을 고친다.
struct FollowUpSheet: View {
    let id: String
    /// 앞 화면에서 들어왔으면 취소 대신 뒤로 가기가 보인다.
    var canCancel = true

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.followUpDraft(id) { FollowUpForm(draft, canCancel: canCancel) } else { MissingRecord() }
    }
}

struct FollowUpForm: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @State private var draft: FollowUpDraft
    @State private var trail: StepTrail
    private let original: FollowUpDraft
    private let canCancel: Bool

    init(_ draft: FollowUpDraft, canCancel: Bool = true) {
        _draft = State(initialValue: draft)
        let isNew = draft.id == nil
        // 대화에서 말한 기록은 결제 예정일까지 차 있다.
        _trail = State(initialValue: StepTrail(isSaved: !isNew, isHanded: isNew && draft.due != nil))
        original = draft
        self.canCancel = canCancel
    }

    var body: some View {
        let isNew = original.id == nil
        let service = CancelService.all.first { $0.id == original.service }
        let name = service?.name ?? "", channel = service?.routes.first { $0.id == original.channel }?.name ?? ""
        StepFlow(
            bar: isNew ? "해지 신청 기록" : "일정 수정", trail: $trail, draft: $draft, original: original,
            mark: service?.mark ?? "", title: name, subtitle: channel, about: "\(name) · \(channel)",
            saving: Saving(
                label: isNew ? "기록 저장" : "수정 저장", isReady: model.isReady(draft),
                save: { await model.save(draft) }, saved: saved
            ),
            canCancel: canCancel, items: { model.questions($0, reminders: reminders.isOn(model)) }, answer: answer
        ) { item in
            if let row = item.row { ReminderSwitch(title: row.title, note: row.note, showsNotice: false, isOn: $draft.reminds) }
        } top: {
        } more: {
            if draft.reminds, reminders.isOn(model) { ReminderNotice() }
        }
    }

    @ViewBuilder
    private func answer(_ item: StepItem, _ reply: Reply<FollowUpDraft>) -> some View {
        switch item.key {
        case "requested":
            MonthGrid(selected: reply.draft.requested, today: model.today, id: "requestedDate") { day in reply.pick { $0.requested = day } }
            AnswerNote(problem: item.problem, hint: item.hint).padding(.top, 10)
        case "due":
            MonthGrid(selected: reply.draft.due, today: model.today, id: "dueDate") { day in reply.pick { $0.due = day } }
            AnswerNote(problem: item.problem, hint: item.hint).padding(.top, 10)
        default:
            if let hint = item.hint { Note(hint) }
        }
    }

    /// 새로 적었으면 보던 화면 위에 그 기록을 연다. 고쳤으면 보던 기록에 남는다.
    private func saved() {
        if original.id == nil, let id = model.newestRecord { router.open(.record(id)) }
        router.say(FollowUpText.saved(isNew: original.id == nil), isDone: true)
    }
}

/// 해지한 뒤 또 결제됐는지 확인한 결과를 적는 화면.
struct ReviewView: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders
    @Environment(\.isInSheet) private var isInSheet
    @State private var problem: String?
    /// 지우고 닫히는 동안 보일, 지우기 전의 모습.
    @State private var kept: RecordRow?
    /// 결과를 적고 있다.
    @State private var isReviewing = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        if let record = kept ?? model.book.records.first(where: { $0.id == id }) {
            Page(isQuiet: true, rises: false) {
                ServiceHeading(service: record.service, caption: record.channel.name)
                ZStack(alignment: .leading) {
                    status(record)
                        .id(record.stage)
                        .transition(still ? .identity : AnyTransition(StatusChange()))
                }
                .animation(still ? nil : .easeInOut(duration: 0.2), value: record.stage)
                if let refund = record.refund {
                    SectionTitle("환불 내역")
                    VStack(spacing: 0) {
                        ValueRow(title: "환불 예정일", value: refund.due)
                        ValueRow(title: "약속받은 금액", value: refund.expected)
                        ValueRow(title: "직접 확인한 금액", value: refund.confirmed)
                        ValueRow(title: "남은 금액", value: refund.remaining, isStrong: true)
                    }
                    Note(FollowUpText.refundProtected)
                } else {
                    result(record)
                }
                if record.stage == .noCharge, !model.isExample {
                    ForEach(record.expenses) { ExclusionChoice(expense: $0, problem: $problem) }
                }
                if record.checked != nil, record.refund == nil {
                    Button("확인 전으로 되돌리기") { review(.undo) }.buttonStyle(.editAction)
                }
                details(record)
            }
            .disabled(model.isSaving)
            // 결과를 적으면 같은 자리에 다른 결과의 단추가 놓인다.
            .ignoresHurriedTaps(after: record.stage)
            .barTitle("결제 확인")
            .problemAlert($problem)
        } else {
            MissingRecord()
        }
    }

    private struct StatusChange: Transition {
        func body(content: Content, phase: TransitionPhase) -> some View {
            let enters = phase == .willAppear
            return content
                .visualEffect { view, geometry in view.offset(y: enters ? geometry.size.height / 3 : 0) }
                .animation(.easeInOut(duration: phase.isIdentity ? 0.2 : 0.1)) { $0.opacity(phase.isIdentity ? 1 : 0) }
                .leaving(phase)
        }
    }

    private func status(_ record: RecordRow) -> some View {
        let tone = record.stage.tone
        let text = Palette.softText(tone)
        return HStack(spacing: 5) {
            if record.stage == .noCharge || record.stage == .resolved { Symbol(.done, 17, text) }
            Note(record.status, text)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 3)
        .background { SoftSurface(color: tone, radius: 12) }
    }

    @ViewBuilder
    private func result(_ record: RecordRow) -> some View {
        switch record.stage {
        case .due, .upcoming:
            let isDue = record.stage == .due
            SectionTitle(isDue ? "추가로 결제된 내역이 있나요?" : "결제 예정일에 다시 확인해 주세요")
            Note("\(record.due) 전후 명세서에서 결제처와 이용 기간을 확인해 주세요.").padding(.bottom, 8)
            if isDue { Button("결제 내역이 없어요") { review(.noCharge) }.buttonStyle(.primary) }
            Button("결제 내역이 있어요") { review(.charged) }.buttonStyle(.secondary)
        case .charged:
            if let inquiry = record.inquiry {
                SectionTitle("문의 초안")
                InquiryDraft(text: inquiry)
            }
            Button("문의가 해결됐어요") { review(.resolved) }.buttonStyle(.secondary)
        case .noCharge, .resolved:
            SectionTitle(record.stage == .noCharge ? "명세서 확인을 마쳤어요" : "문의를 마쳤어요")
            Note("나중에 결제 내역을 발견하면 이 기록에서 다시 확인할 수 있어요.").padding(.bottom, 8)
            Button("추가 결제가 있었어요") { review(.charged) }.buttonStyle(.secondary)
        }
    }

    private func details(_ record: RecordRow) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Rule().padding(.bottom, 12)
            ValueRow(title: "해지 신청일", value: record.requested)
            ValueRow(title: "결제 예정일", value: record.due)
            if let checked = record.checked {
                ValueRow(title: "직접 확인한 때", value: model.checkedTime(id) ?? checked)
            } else {
                ValueRow(title: "결제일 알림", value: reminder(record))
                Button("날짜 및 알림 수정") {
                    if isInSheet { router.steps.append(.followUp(id)) } else { router.sheet = .followUp(id) }
                }
                .buttonStyle(.editAction)
            }
            Rule().padding(.top, 12)
            Button {
                if isInSheet { router.steps.append(.guide(record.service, record.channel)) } else { router.open(.guide(record.service, record.channel)) }
            } label: {
                LineItem(title: "해지 방법 보기", mark: KindMark.guide.rawValue)
            }
            .buttonStyle(.press)
            DeleteButton(
                title: "기록 삭제", question: "기록을 삭제할까요?",
                message: record.refund == nil
                    ? "\(record.service.name)의 이 기록만 지워요. 실제 구독에는 영향이 없어요."
                    : "\(record.service.name)의 해지 기록과 환불 내역을 함께 지워요. 실제 구독과 환불에는 영향이 없어요.",
                delete: {
                    kept = record
                    let problem = await model.deleteRecord(id)
                    if problem != nil { kept = nil }
                    return problem
                },
                done: {
                    router.close(.record(id))
                    router.say(FollowUpText.removed)
                }
            )
        }
        .padding(.top, 8)
    }

    /// 켜 두었어도 울리지 않을 까닭이 있으면 그것을 먼저 말한다.
    private func reminder(_ record: RecordRow) -> String {
        if !record.reminds { return "꺼짐" }
        if !reminders.isOn(model) { return "전체 알림 꺼짐" }
        if model.isExample { return "켜짐 · 체험용" }
        if reminders.access != .allowed { return "휴대폰 알림 꺼짐" }
        return reminders.hasFailed ? "예약 확인 필요" : "켜짐 · 오전 9시 무렵"
    }

    private func review(_ result: ReviewResult) {
        guard !isReviewing else { return }
        isReviewing = true
        Task {
            let change = await model.recordResult(id, result)
            problem = change.problem
            // 또 결제된 것은 잘된 일이 아니므로 기록했어도 체크를 붙이지 않는다.
            if problem == nil { router.say(result.message, isDone: result == .noCharge || result == .resolved, undo: change.undo) }
            isReviewing = false
        }
    }
}

extension ReviewResult {
    fileprivate var message: String {
        switch self {
        case .noCharge: "지금까지 청구가 없다고 기록했어요."
        case .charged: "추가 결제를 기록했어요."
        case .resolved: "문의를 해결했다고 기록했어요."
        case .undo: "확인 전으로 되돌렸어요."
        }
    }
}

@MainActor
extension RecordRow.Stage {
    /// 확인이 필요하면 파랑, 또 결제됐으면 빨강, 마쳤으면 초록.
    var tone: Color {
        switch self {
        case .due: Palette.blue
        case .upcoming: Palette.muted
        case .charged: Palette.danger
        case .noCharge, .resolved: Palette.mint
        }
    }
}

/// 해지한 구독을 다음 달부터 합계에서 뺄지 고른다. 앱이 짐작해서 빼지 않는다.
private struct ExclusionChoice: View {
    let expense: RecordRow.Expense
    @Binding var problem: String?

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    /// 그대로 두기로 했다. 저장하는 값은 없다.
    @State private var isKept = false

    var body: some View {
        Panel(bottom: 20) {
            SectionTitle("\(expense.title) 정기지출")
            Note(expense.note).padding(.top, 6).padding(.bottom, 10)
            if let exclusion = expense.exclusion {
                Note(exclusion)
                Button("일정 다시 포함") { exclude(false, "정기지출 일정과 기존 알림 설정을 복원했어요.") }.buttonStyle(.editAction)
            } else if isKept {
                Note("일정과 알림 설정을 유지해요.")
                Button("다시 선택") { isKept = false }.buttonStyle(.editAction)
            } else {
                Note("제외하면 다음 달부터 LEAP의 합계와 결제일 알림에서 빠져요. 이번 달 일정과 실제 구독은 그대로예요.")
                    .padding(.bottom, 12)
                Button("다음 달부터 제외") { exclude(true, "다음 달부터 \(expense.title) 일정을 제외해요.") }.buttonStyle(.secondary)
                Button("유지") { isKept = true }.buttonStyle(.editAction)
            }
        }
    }

    private func exclude(_ excludes: Bool, _ message: String) {
        Task {
            problem = await model.exclude(expense.id, excludes)
            if problem == nil { router.say(message, isDone: !excludes) }
        }
    }
}
