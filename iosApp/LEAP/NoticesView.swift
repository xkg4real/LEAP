import SwiftUI

/// 오늘 볼 것의 목록. 알림을 켜지 않은 일정도 보여 주고, 해지 기록은 알림을 켠 것만 보여 준다.
struct NoticesView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders

    var body: some View {
        let board = model.book.board
        let tasks = model.book.goals.tasks.filter(\.isDue)
        Page(isQuiet: true) {
            PageTitle("결제 알림").padding(.vertical, 8)
            if !model.isExample, let entry = model.rules.history.first {
                Button { router.open(.moneyRules("")) } label: {
                    LineItem(title: "최근 자동 점검", note: entry, mark: KindMark.task.rawValue)
                }
                .buttonStyle(.press)
            }
            if !tasks.isEmpty {
                Panel {
                    SectionTitle("확인할 점검 일정")
                    ForEach(tasks) { task in
                        Button { router.open(.tasks(task.id)) } label: {
                            LineItem(title: task.title, note: task.when, mark: KindMark.task.rawValue)
                        }
                        .buttonStyle(.press)
                    }
                }
            }
            if model.isExample { example(board, hasTasks: !tasks.isEmpty) } else { records(board) }
        }
        .barTitle("알림")
    }

    @ViewBuilder
    private func records(_ board: TodayBook) -> some View {
        group("오늘의 입출금 일정", board.plans)
        group("오늘의 정기지출", board.payments, note: TodayBook.scheduleNote)
        group("곧 결제되는 항목", board.renewals, note: "계속 쓰지 않을 구독은 결제일 전에 결제처에서 해지하세요.")
        group("곧 만기되는 자산", board.maturing, note: "직접 적은 만기일이에요. 받을 금액과 자동 연장 여부는 금융사에서 확인하세요.")
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle("해지 후 결제 확인").padding(.bottom, 8)
            if board.reviews.isEmpty { Note("지금 확인할 해지 기록이 없어요.") }
            ForEach(board.reviews) { RecordButton(record: $0) }
        }
        .padding(.vertical, 10)
        Rule()
        VStack(alignment: .leading, spacing: 0) {
            Note(status)
            Button { router.open(.reminders) } label: { LineItem(title: "알림 설정", mark: KindMark.bell.rawValue) }
                .buttonStyle(.press)
        }
        .padding(.top, 8)
    }

    /// 볼 것이 없는 묶음은 카드째 감춘다.
    @ViewBuilder
    private func group(_ title: String, _ lines: [TodayBook.Line], note: String? = nil) -> some View {
        if !lines.isEmpty {
            Panel {
                SectionTitle(title)
                if let note { Note(note).padding(.top, 6) }
                VStack(spacing: 0) {
                    ForEach(lines) { LineButton(line: $0) }
                }
                .padding(.top, 8)
            }
        }
    }

    private var status: String {
        if !reminders.isOn(model) { return "결제 알림이 꺼져 있어요." }
        if reminders.access != .allowed { return "기기에서 알림을 허용해 주세요." }
        return "점검 일정, 입출금, 정기지출, 해지 기록에서 알림을 켜면 예정일 오전 9시 무렵에 알려드려요."
    }

    @ViewBuilder
    private func example(_ board: TodayBook, hasTasks: Bool) -> some View {
        if !reminders.isOn(model) {
            Note("결제 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켤 수 있어요.")
        } else if !board.reviews.isEmpty {
            VStack(spacing: 0) {
                ForEach(board.reviews) { RecordButton(record: $0) }
            }
        } else if !hasTasks {
            Note("오늘 확인할 알림이 없어요.")
        }
        Rule().padding(.vertical, 8)
        Note("체험용 알림 목록이에요. 실제 알림을 보내거나 다른 앱의 알림을 읽지 않아요.")
    }
}
