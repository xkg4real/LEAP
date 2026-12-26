import SwiftUI

struct TodayView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let book = model.book
        NavigationStack {
            Page {
                if book.isEmpty { FirstDay(day: book.month.day) } else { records(book) }
            }
            .brandBar()
            .toolbar {
                ToolbarItem(placement: .primaryAction) { AddMenu() }
            }
        }
    }

    @ViewBuilder
    private func records(_ book: RecordBook) -> some View {
        if !book.expenses.isEmpty {
            Button { router.show(.expenses) } label: { SpendSummary(title: "이번 달 정기지출", month: book.month, isLink: true) }
                .buttonStyle(.press)
        }
        headline(book)
        // 다음 결제를 위에서 크게 말했으면 그다음 것부터 놓는다.
        let later = book.checks.isEmpty ? Array(book.upcoming.dropFirst()) : book.upcoming
        if !later.isEmpty { Schedule(title: "남은 결제 일정", rows: later) }
        let plans = book.plans.filter { !$0.isChecked }
        if !plans.isEmpty {
            Panel {
                SectionTitle("이번 달 입출금 예정").padding(.bottom, 8)
                ForEach(plans) { PlanButton(plan: $0) }
            }
        }
        VStack(spacing: 10) {
            Button("정기지출 추가") { router.sheet = .expense(nil) }
                .buttonStyle(.primary)
            Button("해지 방법 찾기") { router.sheet = .cancel(nil) }
                .buttonStyle(.secondary)
        }
        .padding(.top, 4)
    }

    /// 오늘 가장 먼저 볼 것 하나를 크게 말한다. 확인할 일, 다음 결제, 이번 달의 끝 순서다.
    @ViewBuilder
    private func headline(_ book: RecordBook) -> some View {
        if !book.checks.isEmpty {
            Panel {
                Headline(Text("오늘 확인할 일이\n\(Text("\(book.checks.count)개").foregroundStyle(Palette.blue)) 있어요"), day: book.month.day)
                    .padding(.bottom, 12)
                ForEach(book.checks) { row in
                    if row.id != book.checks.first?.id { Rule() }
                    Button { router.open(row) } label: {
                        LineItem(title: row.title, note: row.detail, value: row.action, mark: row.mark, ending: .pill(Palette.blue))
                    }
                    .buttonStyle(.press)
                }
            }
        } else if let next = book.upcoming.first {
            Panel {
                Headline(Text(next.day == "오늘" ? "오늘 결제\n예정이에요" : "다음 결제 예정일은\n\(next.day ?? "")이에요"), day: book.month.day)
                    .padding(.bottom, 8)
                Button { router.sheet = .expense(next.id) } label: {
                    LineItem(title: next.title, note: next.note, value: next.price, mark: next.mark)
                }
                .buttonStyle(.press)
            }
        } else if !book.expenses.isEmpty {
            Panel(bottom: 20) {
                Headline(Text(book.month.count == 0 ? "이번 달에 나갈\n정기지출이 없어요" : "이번 달 결제 예정일이\n모두 지났어요"), day: book.month.day)
                if book.month.count > 0 {
                    Text("실제로 결제됐는지는 명세서에서 확인해 주세요.")
                        .textStyle(.note, Palette.muted)
                        .padding(.top, 10)
                }
            }
        }
    }
}

/// 카드 안에서 크게 말하는 두 줄과 달력 그림.
private struct Headline: View {
    let text: Text
    let day: Int

    @Environment(\.dynamicTypeSize) private var typeSize

    init(_ text: Text, day: Int) {
        self.text = text
        self.day = day
    }

    var body: some View {
        HStack(spacing: 12) {
            text
                .textStyle(.title)
                .accessibilityAddTraits(.isHeader)
                .frame(maxWidth: .infinity, alignment: .leading)
            if !typeSize.isAccessibilitySize { CalendarMark(day: day) }
        }
    }
}

/// 아무것도 적지 않았을 때의 오늘 화면.
private struct FirstDay: View {
    let day: Int

    @Environment(Router.self) private var router

    var body: some View {
        Panel(bottom: 20) {
            Headline(Text("구독과 고정비를\n한곳에서 관리해요"), day: day)
            Text("목록에 없는 구독이나 같은 서비스의 다른 계정, 달러로 내는 구독도 등록할 수 있어요.")
                .textStyle(.note, Palette.muted)
                .padding(.top, 12)
                .padding(.bottom, 20)
            Button("정기지출 추가") { router.sheet = .expense(nil) }
                .buttonStyle(.primary)
        }
        Panel {
            SectionTitle("구독 해지 안내")
            Text("서비스를 고르면 결제처에 맞는 해지 방법을 알려드려요.")
                .textStyle(.note, Palette.muted)
                .padding(.top, 6)
                .padding(.bottom, 12)
            ForEach(CancelService.withLink) { service in
                Button { router.sheet = .cancel(service) } label: { LineItem(title: service.name, mark: service.id) }
                    .buttonStyle(.press)
            }
        }
        Button("해지 방법 찾기") { router.sheet = .cancel(nil) }
            .buttonStyle(.secondary)
        Text(Notice.storage)
            .textStyle(.caption, Palette.muted)
            .padding(.horizontal, 20)
            .padding(.top, 4)
    }
}

/// 입출금 일정 한 줄. 누르면 고칠 수 있다.
struct PlanButton: View {
    let plan: PlanRow

    @Environment(Router.self) private var router

    var body: some View {
        Button { router.sheet = .plan(plan.id) } label: {
            LineItem(title: plan.title, note: plan.note, value: plan.price, mark: plan.mark)
        }
        .buttonStyle(.press)
    }
}

/// 새 기록을 추가하는 메뉴.
struct AddMenu: View {
    @Environment(Router.self) private var router

    var body: some View {
        Menu("기록 추가", systemImage: "plus") {
            Button { router.sheet = .expense(nil) } label: { Label("정기지출", image: Icon.receipt.name) }
            Button { router.sheet = .cancel(nil) } label: { Label("해지 신청", image: Icon.subs.name) }
            Button { router.sheet = .plan(nil) } label: { Label("입출금 일정", image: Icon.bank.name) }
            Button { router.sheet = .asset(nil) } label: { Label("자산", image: Icon.savings.name) }
        }
    }
}
