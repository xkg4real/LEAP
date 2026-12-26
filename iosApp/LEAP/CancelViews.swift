import SwiftUI

/// 서비스 → 결제처 → 해지 순서 → 신청 기록. 서비스를 알고 열면 결제처부터 고른다.
struct CancelSheet: View {
    let service: CancelService?

    @Environment(Router.self) private var router

    var body: some View {
        Group {
            if let service { RoutePicker(service: service) } else { ServicePicker() }
        }
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("닫기") { router.sheet = nil }
            }
        }
    }
}

private struct ServicePicker: View {
    @State private var query = ""

    var body: some View {
        let services = LedgerModel.cancelServices(matching: query)
        Page(isQuiet: true) {
            if query.isEmpty {
                VStack(alignment: .leading, spacing: 8) {
                    Text("어떤 구독을 해지하나요?")
                        .textStyle(.title)
                        .accessibilityAddTraits(.isHeader)
                    Text("서비스와 결제처에 맞는 해지 방법을 알려드려요.").textStyle(.note, Palette.muted)
                }
            }
            if services.isEmpty { Text("일치하는 항목이 없어요.").textStyle(.note, Palette.muted) }
            VStack(spacing: 0) {
                ForEach(services) { service in
                    NavigationLink { RoutePicker(service: service) } label: { LineItem(title: service.name, mark: service.id) }
                        .buttonStyle(.press)
                }
            }
        }
        .barTitle("해지할 구독")
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "서비스 이름 검색")
    }
}

/// 서비스의 타일과 이름. 해지 흐름의 화면마다 맨 위에 둔다.
private struct ServiceHeading: View {
    let service: CancelService
    var caption: String?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        HStack(spacing: 14) {
            if !typeSize.isAccessibilitySize { Mark(name: service.id, size: 48) }
            VStack(alignment: .leading, spacing: 0) {
                Text(service.name)
                    .textStyle(.title)
                    .accessibilityAddTraits(.isHeader)
                if let caption { Text(caption).textStyle(.note, Palette.muted) }
            }
        }
        .padding(.bottom, 4)
    }
}

private struct RoutePicker: View {
    let service: CancelService

    var body: some View {
        Page(isQuiet: true) {
            ServiceHeading(service: service)
            VStack(alignment: .leading, spacing: 8) {
                SectionTitle("어디에서 결제했나요?")
                Text("영수증에 표시된 결제처를 선택하세요.").textStyle(.note, Palette.muted)
            }
            VStack(spacing: 0) {
                ForEach(service.routes) { route in
                    if route.id != service.routes.first?.id { Rule() }
                    NavigationLink { GuideView(service: service, route: route, canRecord: route.canRecord) } label: { LineItem(title: route.name) }
                        .buttonStyle(.press)
                }
            }
        }
        .barTitle("구독 해지")
    }
}

struct GuideView: View {
    let service: CancelService
    let route: CancelRoute
    /// 기록에서 해지 방법만 다시 볼 때는 새 기록을 권하지 않는다.
    var canRecord = false

    @Environment(LedgerModel.self) private var model

    var body: some View {
        let page = Page(isQuiet: true) {
            ServiceHeading(service: service, caption: route.name)
            // '잘 모르겠어요'의 안내는 결제처를 찾는 방법이다.
            SectionTitle(route.canRecord ? "해지 순서" : "결제처 찾기")
            ForEach(Array(route.steps.enumerated()), id: \.offset) { index, step in
                HStack(alignment: .firstTextBaseline, spacing: 14) {
                    Text("\(index + 1)").textStyle(.item, Palette.blue)
                    Text(step).textStyle(.body)
                }
                .accessibilityElement(children: .combine)
            }
            if let link = route.link {
                VStack(alignment: .leading, spacing: 8) {
                    Link(route.linkTitle, destination: link).buttonStyle(.secondary)
                    Text("실제 결제처 사이트에서 열려요 · \(link.host() ?? "")").textStyle(.note, Palette.muted)
                }
                .padding(.top, 12)
            }
            if canRecord {
                Text("결제처에서 해지 신청을 마친 뒤 날짜를 기록하세요. 이 앱은 해지나 환불을 대신 신청하지 않아요.")
                    .textStyle(.note, Palette.muted)
                    .padding(.top, 4)
            }
        }
        .barTitle("해지 방법")
        if canRecord {
            page.bottomAction {
                NavigationLink("해지 신청 기록하기") {
                    FollowUpForm(FollowUpDraft(service: service.id, channel: route.id, requested: model.today), canCancel: false)
                }
                .buttonStyle(.primary)
            }
        } else {
            page
        }
    }
}

/// 이미 적은 해지 기록의 날짜를 고친다.
struct FollowUpSheet: View {
    let id: String

    @Environment(LedgerModel.self) private var model

    var body: some View {
        if let draft = model.followUpDraft(id) { FollowUpForm(draft) } else { MissingRecord() }
    }
}

private struct FollowUpForm: View {
    @Environment(LedgerModel.self) private var model
    @State private var draft: FollowUpDraft
    private let original: FollowUpDraft
    private let canCancel: Bool

    init(_ draft: FollowUpDraft, canCancel: Bool = true) {
        _draft = State(initialValue: draft)
        original = draft
        self.canCancel = canCancel
    }

    var body: some View {
        let check = model.check(draft)
        let isNew = original.id == nil
        FormPage(
            bar: isNew ? "해지 신청 기록" : "날짜 수정",
            title: isNew ? "언제 해지를\n신청했나요?" : "해지 날짜를\n고쳐요",
            note: "결제 예정일이 되면 오늘 화면의 확인할 일에 보여 드려요. 아이폰 알림은 아직 보내지 않아요.",
            action: isNew ? "기록 저장" : "수정 저장",
            isReady: check.isReady, isChanged: draft != original, canCancel: canCancel, landing: isNew ? .cancellations : nil,
            save: { await model.save(draft) }
        ) {
            VStack(alignment: .leading, spacing: 0) {
                DateRow(
                    title: "해지 신청일",
                    day: Binding { draft.requested } set: { draft.requested = $0 ?? draft.requested },
                    start: model.today
                )
                Rule()
                DateRow(title: "다음 결제 예정일", day: $draft.due, start: model.today)
            }
            FieldNote(problem: check.problem, hint: "해지 전에 예정돼 있던 다음 결제일을 선택해 주세요. 지난 날짜도 선택할 수 있어요.")
        }
    }
}

struct CancellationList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let rows = model.book.records
        Page {
            if rows.isEmpty {
                EmptyPanel(title: "해지 기록이 없어요", note: "해지를 신청한 날과 다음 결제일을 적으면, 그 뒤에 또 결제됐는지 확인할 때를 알려 드려요.") {
                    Button("해지할 구독 찾기") { router.sheet = .cancel(nil) }.buttonStyle(.primary)
                }
            } else {
                Panel(top: 8, bottom: 14) {
                    ForEach(rows) { row in
                        if row.id != rows.first?.id { Rule() }
                        NavigationLink(value: Screen.record(row.id)) {
                            LineItem(title: row.service.name, note: row.note, value: row.status, mark: row.service.id, ending: .pill(row.stage.tone))
                        }
                        .buttonStyle(.press)
                    }
                    Text("직접 적은 기록이에요. 해지가 됐는지는 결제처와 명세서에서 확인하세요.")
                        .textStyle(.note, Palette.muted)
                        .padding(.top, 8)
                }
                Button("해지할 구독 찾기") { router.sheet = .cancel(nil) }
                    .buttonStyle(.secondary)
                    .padding(.top, 4)
            }
        }
        .barTitle("해지 기록")
    }
}

/// 해지한 뒤 또 결제됐는지 확인한 결과를 적는 화면.
struct ReviewView: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var problem: String?

    var body: some View {
        if let record = model.book.records.first(where: { $0.id == id }) {
            Page(isQuiet: true) {
                ServiceHeading(service: record.service, caption: record.channel.name)
                status(record)
                result(record)
                if record.stage == .noCharge {
                    ForEach(record.expenses) { ExpenseChoice(expense: $0, problem: $problem) }
                }
                details(record)
            }
            .disabled(model.isSaving)
            .barTitle("해지 확인")
            .problemAlert($problem)
        } else {
            MissingRecord()
        }
    }

    private func status(_ record: RecordRow) -> some View {
        HStack(spacing: 5) {
            if record.stage == .noCharge || record.stage == .resolved { Symbol(.done, 17, record.stage.tone) }
            Text(record.status).textStyle(.note, record.stage.tone)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 3)
        .background(record.stage.tone.opacity(0.11), in: .rect(cornerRadius: 12))
    }

    @ViewBuilder
    private func result(_ record: RecordRow) -> some View {
        switch record.stage {
        case .due, .upcoming:
            let isDue = record.stage == .due
            SectionTitle(isDue ? "추가로 결제된 내역이 있나요?" : "결제 예정일에 다시 확인해 주세요")
            Text("\(record.due) 전후 명세서에서 결제처와 이용 기간을 확인해 주세요.")
                .textStyle(.note, Palette.muted)
                .padding(.bottom, 8)
            if isDue { Button("결제 내역이 없어요") { review(.noCharge) }.buttonStyle(.primary) }
            Button("결제 내역이 있어요") { review(.charged) }.buttonStyle(.secondary)
        case .charged:
            if let inquiry = record.inquiry {
                SectionTitle("문의 초안")
                InquiryDraft(text: inquiry)
            }
            Button("문의가 해결됐어요") { review(.resolved) }.buttonStyle(.secondary)
            undo
        case .noCharge, .resolved:
            SectionTitle(record.stage == .noCharge ? "명세서 확인을 마쳤어요" : "문의를 마쳤어요")
            Text("나중에 결제 내역을 발견하면 이 기록에서 다시 확인할 수 있어요.")
                .textStyle(.note, Palette.muted)
                .padding(.bottom, 8)
            Button("추가 결제가 있었어요") { review(.charged) }.buttonStyle(.secondary)
            undo
        }
    }

    private var undo: some View {
        Button("확인 전으로 되돌리기") { review(.undo) }.buttonStyle(.textAction)
    }

    private func details(_ record: RecordRow) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Rule().padding(.bottom, 12)
            ValueRow(title: "해지 신청일", value: record.requested)
            ValueRow(title: "결제 예정일", value: record.due)
            if let checked = record.checked {
                ValueRow(title: "직접 확인한 날", value: checked)
            } else {
                Button("날짜 수정") { router.sheet = .followUp(record.id) }.buttonStyle(.textAction)
            }
            Rule().padding(.top, 12)
            NavigationLink(value: Screen.guide(record.service, record.channel)) {
                LineItem(title: "해지 방법 보기", mark: Icon.help.rawValue)
            }
            .buttonStyle(.press)
            DeleteButton(
                title: "기록 삭제", question: "기록을 삭제할까요?",
                message: "\(record.service.name)의 이 기록만 지워요. 실제 구독에는 영향이 없어요.",
                delete: { await model.deleteRecord(id) }, done: { router.path.removeAll { $0 == .record(id) } }
            )
        }
        .padding(.top, 8)
    }

    private func review(_ result: ReviewResult) {
        Task { problem = await model.review(id, result) }
    }
}

extension RecordRow.Stage {
    /// 확인이 필요하면 파랑, 또 결제됐으면 빨강, 마쳤으면 초록.
    fileprivate var tone: Color {
        switch self {
        case .due: Palette.blue
        case .upcoming: Palette.muted
        case .charged: Palette.danger
        case .noCharge, .resolved: Palette.mint
        }
    }
}

/// 해지한 구독을 다음 달부터 합계에서 뺄지 고른다. 앱이 짐작해서 빼지 않는다.
private struct ExpenseChoice: View {
    let expense: RecordRow.Expense
    @Binding var problem: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        let isExcluded = expense.exclusion != nil
        Panel(bottom: 20) {
            SectionTitle("\(expense.title) 정기지출")
            Text(expense.note).textStyle(.note, Palette.muted).padding(.top, 6)
            Text(expense.exclusion ?? "제외하면 다음 달부터 합계에서 빠져요. 이번 달 일정과 실제 구독은 그대로예요.")
                .textStyle(.note, Palette.muted)
                .padding(.top, 10)
                .padding(.bottom, 12)
            Button(isExcluded ? "일정 다시 포함" : "다음 달부터 제외") {
                Task { problem = await model.exclude(expense.id, !isExcluded) }
            }
            .buttonStyle(.secondary)
        }
    }
}
