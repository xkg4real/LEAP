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
        List {
            Section {
                ForEach(services) { service in
                    NavigationLink(service.name) { RoutePicker(service: service) }
                }
            } footer: {
                if !services.isEmpty { Text("서비스와 결제처에 맞는 해지 방법을 알려드려요.") }
            }
        }
        .overlay { if services.isEmpty { ContentUnavailableView.search(text: query) } }
        .navigationTitle("해지할 구독")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "서비스 이름 검색")
    }
}

private struct RoutePicker: View {
    let service: CancelService

    var body: some View {
        List {
            Section {
                ForEach(service.routes) { route in
                    NavigationLink(route.name) { GuideView(service: service, route: route, canRecord: route.canRecord) }
                }
            } header: {
                Text("어디에서 결제했나요?")
            } footer: {
                Text("\(service.name) 영수증에 표시된 결제처를 선택하세요.")
            }
        }
        .navigationTitle(service.name)
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct GuideView: View {
    let service: CancelService
    let route: CancelRoute
    /// 기록에서 해지 방법만 다시 볼 때는 새 기록을 권하지 않는다.
    var canRecord = false

    @Environment(LedgerModel.self) private var model

    var body: some View {
        List {
            Section {
                ForEach(Array(route.steps.enumerated()), id: \.offset) { index, step in
                    Label {
                        Text(step)
                    } icon: {
                        Text("\(index + 1)")
                            .font(.headline)
                            .foregroundStyle(.tint)
                    }
                    .accessibilityElement(children: .combine)
                }
            } header: {
                // '잘 모르겠어요'의 안내는 결제처를 찾는 방법이다.
                Text(route.canRecord ? "해지 순서" : "결제처 찾기")
            }
            if let link = route.link {
                Section {
                    Link(destination: link) {
                        Label(route.linkTitle, systemImage: "arrow.up.right.square")
                    }
                } footer: {
                    Text("실제 결제처 사이트에서 열려요 · \(link.host() ?? "")")
                }
            }
            if canRecord {
                Section {
                    NavigationLink("해지 신청 기록하기") {
                        FollowUpForm(FollowUpDraft(service: service.id, channel: route.id, requested: model.today), canCancel: false)
                    }
                } footer: {
                    Text("결제처에서 해지 신청을 마친 뒤 날짜를 기록하세요. 이 앱은 해지나 환불을 대신 신청하지 않아요.")
                }
            }
        }
        .navigationTitle("\(service.name) 해지")
        .navigationBarTitleDisplayMode(.inline)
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
        Form {
            Section {
                DateRow(
                    title: "해지 신청일",
                    day: Binding { draft.requested } set: { draft.requested = $0 ?? draft.requested },
                    start: model.today
                )
                DateRow(title: "다음 결제 예정일", day: $draft.due, start: model.today)
            } footer: {
                FieldNote(problem: check.problem, hint: "해지 전에 예정돼 있던 다음 결제일을 선택해 주세요. 지난 날짜도 선택할 수 있어요.")
            }
            Section {
                Text("결제 예정일이 되면 오늘 화면의 확인할 일에 보여 드려요. 아이폰 알림은 아직 보내지 않아요.")
                    .foregroundStyle(.secondary)
            }
        }
        .navigationTitle(original.id == nil ? "해지 신청 기록" : "날짜 수정")
        .modifier(FormActions(
            isReady: check.isReady, isChanged: draft != original, canCancel: canCancel,
            landing: original.id == nil ? .cancellations : nil
        ) { await model.save(draft) })
    }
}

struct CancellationList: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let rows = model.book.records
        List {
            if !rows.isEmpty {
                Section {
                    ForEach(rows) { row in
                        NavigationLink(value: Screen.record(row.id)) {
                            ValueRow(title: row.service.name, note: "\(row.channel.name) · 결제 예정일 \(row.due)", value: row.status)
                        }
                    }
                } footer: {
                    Text("직접 적은 기록이에요. 해지가 됐는지는 결제처와 명세서에서 확인하세요.")
                }
            }
        }
        .overlay {
            if rows.isEmpty {
                ContentUnavailableView {
                    Label("해지 기록이 없어요", systemImage: "xmark.circle")
                } description: {
                    Text("해지를 신청한 날과 다음 결제일을 적으면, 그 뒤에 또 결제됐는지 확인할 때를 알려 드려요.")
                } actions: {
                    Button("해지할 구독 찾기") { router.sheet = .cancel(nil) }
                        .buttonStyle(.borderedProminent)
                }
            }
        }
        .navigationTitle("해지 기록")
        .toolbar {
            ToolbarItem(placement: .primaryAction) { AddButton(title: "해지 신청 추가", sheet: .cancel(nil)) }
        }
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
            List {
                result(record)
                if record.stage == .noCharge {
                    ForEach(record.expenses) { ExpenseChoice(expense: $0, problem: $problem) }
                }
                details(record)
                Section {
                    DeleteButton(
                        title: "기록 삭제", question: "기록을 삭제할까요?",
                        message: "\(record.service.name)의 이 기록만 지워요. 실제 구독에는 영향이 없어요.",
                        delete: { await model.deleteRecord(id) }, done: { router.path.removeAll { $0 == .record(id) } }
                    )
                }
            }
            .disabled(model.isSaving)
            .navigationTitle(record.service.name)
            .problemAlert($problem)
        } else {
            MissingRecord()
        }
    }

    @ViewBuilder
    private func result(_ record: RecordRow) -> some View {
        switch record.stage {
        case .due, .upcoming:
            let isDue = record.stage == .due
            Section {
                if isDue { Button("결제 내역이 없어요") { review(.noCharge) } }
                Button("결제 내역이 있어요") { review(.charged) }
            } header: {
                Text(isDue ? "추가로 결제된 내역이 있나요?" : "결제 예정일에 다시 확인해 주세요")
            } footer: {
                Text("\(record.due) 전후 명세서에서 결제처와 이용 기간을 확인해 주세요.")
            }
        case .charged:
            if let inquiry = record.inquiry {
                Section {
                    Text(inquiry)
                        .textSelection(.enabled)
                    CopyButton(text: inquiry)
                } header: {
                    Text("문의 초안")
                } footer: {
                    Text(CopyButton.note)
                }
            }
            Section {
                Button("문의가 해결됐어요") { review(.resolved) }
                Button("확인 전으로 되돌리기") { review(.undo) }
            }
        case .noCharge, .resolved:
            Section {
                Button("추가 결제가 있었어요") { review(.charged) }
                Button("확인 전으로 되돌리기") { review(.undo) }
            } header: {
                Text(record.stage == .noCharge ? "명세서 확인을 마쳤어요" : "문의를 마쳤어요")
            } footer: {
                Text("나중에 결제 내역을 발견하면 이 기록에서 다시 확인할 수 있어요.")
            }
        }
    }

    private func details(_ record: RecordRow) -> some View {
        Section("기록") {
            ValueRow(title: "상태", value: record.status)
            ValueRow(title: "결제처", value: record.channel.name)
            ValueRow(title: "해지 신청일", value: record.requested)
            ValueRow(title: "결제 예정일", value: record.due)
            if let checked = record.checked {
                ValueRow(title: "직접 확인한 날", value: checked)
            } else {
                Button("날짜 수정") { router.sheet = .followUp(record.id) }
            }
            NavigationLink("해지 방법 보기", value: Screen.guide(record.service, record.channel))
        }
    }

    private func review(_ result: ReviewResult) {
        Task { problem = await model.review(id, result) }
    }
}

/// 해지한 구독을 다음 달부터 합계에서 뺄지 고른다. 앱이 짐작해서 빼지 않는다.
private struct ExpenseChoice: View {
    let expense: RecordRow.Expense
    @Binding var problem: String?

    @Environment(LedgerModel.self) private var model

    var body: some View {
        let isExcluded = expense.exclusion != nil
        Section {
            ValueRow(title: expense.title, note: expense.note)
            Button(isExcluded ? "일정 다시 포함" : "다음 달부터 제외") {
                Task { problem = await model.exclude(expense.id, !isExcluded) }
            }
        } header: {
            Text("등록한 정기지출")
        } footer: {
            Text(expense.exclusion ?? "제외하면 다음 달부터 합계에서 빠져요. 이번 달 일정과 실제 구독은 그대로예요.")
        }
    }
}
