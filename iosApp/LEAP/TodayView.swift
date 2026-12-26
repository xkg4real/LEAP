import SwiftUI

struct TodayView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        NavigationStack {
            Group {
                if book.isEmpty { EmptyToday() } else { list(book) }
            }
            .navigationTitle("오늘")
            .toolbar {
                ToolbarItem(placement: .primaryAction) { AddMenu() }
            }
        }
    }

    private func list(_ book: RecordBook) -> some View {
        List {
            if !book.expenses.isEmpty {
                Section { MonthTotal(month: book.month) }
            }
            checks(book.checks)
            if !book.upcoming.isEmpty {
                Section("남은 결제 예정") {
                    ForEach(book.upcoming) { row in
                        Button { router.sheet = .expense(row.id) } label: {
                            ValueRow(title: row.title, note: row.day, value: row.price)
                        }
                    }
                }
            }
            let plans = book.plans.filter { !$0.isChecked }
            if !plans.isEmpty {
                Section("이번 달 입출금 예정") {
                    ForEach(plans) { PlanButton(plan: $0) }
                }
            }
        }
    }

    private func checks(_ rows: [CheckRow]) -> some View {
        Section("확인할 일") {
            if rows.isEmpty {
                Label("오늘 확인할 일이 없어요", systemImage: "checkmark.circle")
                    .foregroundStyle(.secondary)
            }
            ForEach(rows) { row in
                Button { router.open(row) } label: {
                    ValueRow(title: row.title, note: row.detail)
                }
            }
        }
    }
}

private struct MonthTotal: View {
    let month: RecordBook.Month

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("\(month.number)월 정기지출 예정")
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Text(month.total)
                .font(.largeTitle.bold())
                .monospacedDigit()
                .lineLimit(1)
                .minimumScaleFactor(0.6)
            if let foreign = month.foreign {
                Text("외화 \(foreign)")
                    .monospacedDigit()
            }
            Text("오늘부터 말일까지 \(month.remaining)")
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .monospacedDigit()
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

private struct EmptyToday: View {
    @Environment(Router.self) private var router

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                Image(systemName: "calendar.badge.plus")
                    .font(.largeTitle)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                Text("매달 나가는 돈부터 적어 보세요")
                    .font(.title2.bold())
                    .accessibilityAddTraits(.isHeader)
                Text("금액과 결제일을 적으면 이번 달 합계와 다음 결제일을 보여 드려요.")
                    .foregroundStyle(.secondary)
                Button("정기지출 추가") { router.sheet = .expense(nil) }
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .padding(.top, 8)
                Button { router.sheet = .cancel(nil) } label: {
                    Text("구독 해지 방법 찾기")
                        .frame(minHeight: 44)
                }
                Text(Notice.storage)
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .padding(.top, 8)
            }
            .multilineTextAlignment(.center)
            .padding(.horizontal, 32)
            .frame(maxWidth: .infinity)
        }
        // 넘치면 맨 위부터 보여 주고, 남을 때만 가운데에 놓는다.
        .defaultScrollAnchor(.center, for: .alignment)
    }
}

/// 입출금 일정 한 줄. 누르면 고칠 수 있다.
struct PlanButton: View {
    let plan: PlanRow

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.sheet = .plan(plan.id) } label: {
            ValueRow(
                title: plan.title,
                note: plan.note + (plan.isChecked ? " · 이번 달 확인함" : ""),
                value: plan.price
            )
        }
    }
}
