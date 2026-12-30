import SwiftUI

/// 둘러볼 예시를 고른다. 내 기록은 그대로 두고 지어낸 기록으로 바꿔 보여 준다.
struct ScenariosView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @State private var picked: String?
    @State private var isAsking = false

    var body: some View {
        // 내 기록을 쓰는 중에는 본 적 없는 예시를 고른 것처럼 두지 않는다.
        let chosen = picked ?? model.scenario
        Page(isQuiet: true) {
            PageTitle("어떤 예시로 둘러볼까요?")
            if model.isExample {
                Button("내 기록으로 돌아가기") {
                    Task {
                        await model.resumeLive()
                        router.reset()
                    }
                }
                .buttonStyle(.secondary)
            }
            Note("예시 내역과 내 기록은 따로 관리해요. 체험 중 바꾼 내용은 저장되지 않으며 내 기록과 실제 알림은 그대로 유지돼요.")
            VStack(spacing: 0) {
                ForEach(LedgerModel.examples) { example in
                    RadioRow(title: example.title, note: example.note, isSelected: example.id == chosen) { picked = example.id }
                }
            }
            Button(model.isExample && chosen == model.scenario ? "처음부터 다시 체험하기" : "선택한 상황 체험하기") { isAsking = true }
                .buttonStyle(.primary)
                .disabled(chosen == nil || model.isSaving)
                .padding(.top, 8)
        }
        .barTitle("체험 시나리오")
        .alert(model.isExample ? "다시 시작할까요?" : "예시로 둘러볼까요?", isPresented: $isAsking) {
            Button(model.isExample ? "다시 시작" : "둘러보기") {
                if let chosen { model.startExample(chosen) }
                router.reset()
            }
            Button("취소", role: .cancel) {}
        } message: {
            let title = LedgerModel.examples.first { $0.id == chosen }?.title ?? ""
            Text("‘\(title)’ 예시로 시작해요. 직접 저장한 기록은 그대로 유지돼요.")
        }
    }
}

// MARK: 혜택

/// 예시의 혜택. 내 기록에서는 실제 지원 자격을 조회할 수 없으므로 안내만 한다.
struct PerksView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        if model.isExample {
            Page {
                PageTitle("혜택").titleLine()
                Panel(bottom: 20) {
                    HStack(spacing: 14) {
                        if !typeSize.isAccessibilitySize {
                            Mark(name: (model.hasApplied ? KindMark.check : .gift).rawValue, size: 52)
                        }
                        VStack(alignment: .leading, spacing: 0) {
                            Note(status, model.hasApplied ? Palette.mint : Palette.blue)
                            SectionTitle(ExampleBenefit.title)
                        }
                    }
                    Note("한 달에 대중교통을 15회 이상 이용하면").padding(.top, 20)
                    Text("최대 10,000원을 돌려받아요").textStyle(.heading)
                    Button(action) { router.open(.benefit) }
                        .buttonStyle(.primary)
                        .padding(.top, 18)
                }
                Note("체험용 가상 혜택이에요. 실제 서류를 올릴 필요 없이 준비한 항목을 체크해 신청 과정을 살펴보세요.")
                    .padding(.horizontal, 16)
                    .padding(.top, 4)
            }
            .barTitle("혜택")
        } else {
            PerksInfo()
        }
    }

    private var status: String {
        switch model.readyDocuments {
        case _ where model.hasApplied: "모의 신청 완료 · 결과 대기 중"
        case ExampleBenefit.documents.count: "서류 준비 완료 · 신청 가능"
        case 0: "새로 발견한 혜택"
        case let count: "서류 준비 중 · \(count)개 확인"
        }
    }

    private var action: String {
        if model.hasApplied { "신청 내역 보기" } else if model.readyDocuments > 0 { "신청 준비 이어가기" } else { "필요한 서류 확인하기" }
    }
}

struct PerksInfo: View {
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            Panel(bottom: 20) {
                Mark(name: KindMark.gift.rawValue, size: 50)
                SectionTitle("혜택 안내를 준비하고 있어요").padding(.top, 14)
                Note("아직 실제 지원 자격을 조회할 수 없어요. 예시 모드에서 서류 준비와 신청 과정을 살펴보세요.").padding(.top, 8)
                Button("체험 시나리오 보기") { router.open(.scenarios) }
                    .buttonStyle(.secondary)
                    .padding(.top, 18)
            }
        }
        .barTitle("혜택")
    }
}

/// 서류를 준비했다고 표시하고 신청해 본다. 예시를 다시 시작하면 처음으로 돌아간다.
struct BenefitDetail: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        let hasApplied = model.hasApplied
        Page(isQuiet: true) {
            PageTitle(ExampleBenefit.title)
            if hasApplied {
                VStack(alignment: .leading, spacing: 0) {
                    LineItem(title: "모의 신청 완료", note: "\(model.todayText) 신청 · 결과 대기 중", mark: KindMark.check.rawValue, ending: .none)
                    Note("체험이 끝났어요. 실제로 제출한 서류나 신청 내역은 없어요.")
                }
            } else {
                Note("교통비 지원을 신청하려면 아래 서류가 필요해요. 준비했다고 가정하고 하나씩 체크해 보세요.")
            }
            VStack(alignment: .leading, spacing: 8) {
                SectionTitle(hasApplied ? "확인한 서류" : "서류 준비")
                Note("\(ExampleBenefit.documents.count)개 중 \(model.readyDocuments)개 준비", Palette.blue)
            }
            .padding(.top, 16)
            VStack(spacing: 0) {
                ForEach(ExampleBenefit.documents, id: \.self) { name in
                    if hasApplied {
                        LineItem(title: name, mark: KindMark.check.rawValue, ending: .none)
                    } else {
                        TickRow(title: name, isOn: Binding { model.documents.contains(name) } set: { model.setDocument(name, $0) })
                    }
                }
            }
            if hasApplied {
                Button("서류 준비로 돌아가기") {
                    model.apply(false)
                    router.say("모의 신청을 취소했어요")
                }
                .buttonStyle(.secondary)
                .padding(.top, 8)
            } else {
                Note("가상 신청으로 진행해요. 외부로 보내는 정보는 없어요.").padding(.top, 8)
                Button("모의 신청하기") {
                    model.apply(true)
                    router.say("모의 신청을 마쳤어요", isDone: true)
                }
                .buttonStyle(.primary)
                .disabled(model.readyDocuments < ExampleBenefit.documents.count)
                .padding(.top, 4)
            }
        }
        .barTitle("혜택 상세")
    }
}

// MARK: 구독과 고정비의 상세

struct SubscriptionDetail: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Group {
            if let item = model.exampleSubscription(id) {
                Page(isQuiet: true, rises: false) {
                    VStack(alignment: .leading, spacing: 8) {
                        Mark(name: item.mark, size: 52).padding(.bottom, 6)
                        PageTitle(item.title)
                        HeroAmount(text: item.price, place: .subscription(id))
                        Note(item.note)
                    }
                    Rule().padding(.vertical, 12)
                    SectionTitle("최근 결제 내역")
                    VStack(spacing: 6) {
                        ForEach(item.charges) { ValueRow(title: $0.title, value: $0.price) }
                    }
                    Note("해지 기록을 남겨도 실제 구독과 예시 결제액은 바뀌지 않아요.").padding(.top, 12)
                }
                .bottomAction(on: Palette.paper) {
                    Button("해지 방법 찾기") { router.sheet = .cancel(CancelService.all.first { $0.id == id }) }
                        .buttonStyle(.primary)
                }
            } else {
                Page(isQuiet: true) {
                    PageTitle("추적에서 제외된 구독이에요")
                    Button("돌아가기", action: router.back).buttonStyle(.textAction)
                }
            }
        }
        .barTitle("구독 상세")
    }
}

struct BillDetail: View {
    let id: String

    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        Page(isQuiet: true) {
            if let bill = model.exampleBill(id) {
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 12) {
                        if !typeSize.isAccessibilitySize { Mark(name: bill.mark) }
                        PageTitle(bill.title)
                    }
                    .padding(.bottom, 6)
                    HeroAmount(text: bill.current.amount.text, place: .bill(id))
                    Note(bill.changeNote, bill.change > 0 ? Palette.danger : bill.change < 0 ? Palette.mint : Palette.muted)
                }
                if let bank = bill.bank {
                    LineItem(title: bank, note: "자동이체 · 예시 출금 계좌", mark: KindMark.bank.rawValue, ending: .none)
                        .padding(.horizontal, 14)
                        .background(Palette.wash, in: .rect(cornerRadius: 20))
                        .padding(.top, 6)
                }
                SectionTitle("월별 비교").padding(.top, 12)
                BillComparison(months: [bill.previous, bill.current])
                SectionTitle("납부 일정").padding(.top, 12)
                VStack(spacing: 0) {
                    row(bill.current, .calendar)
                    row(bill.previous, .check)
                }
                if bill.change > 0 {
                    Note("금액이 오른 이유는 고지서에서 확인해 보세요. 지난달 사용량과 할인 내역을 비교하면 도움이 돼요.")
                }
            } else {
                PageTitle("고정비 내역을 찾을 수 없어요")
                Button("돌아가기", action: router.back).buttonStyle(.secondary)
            }
        }
        .barTitle("고정비 상세")
    }

    private func row(_ month: ExampleBill.Month, _ mark: KindMark) -> some View {
        LineItem(title: month.date, note: month.isPaid ? "납부 완료" : "납부 예정", value: month.amount.text, mark: mark.rawValue, ending: .none)
    }
}

/// 지난달과 이번 달의 금액. 두 막대가 같은 기준을 쓰고, 색을 구별하기 어려워도 달과 금액을 함께 읽을 수 있다.
private struct BillComparison: View {
    let months: [ExampleBill.Month]

    var body: some View {
        let scale = Double(max(1, months.map(\.amount.amount).max() ?? 0))
        VStack(spacing: 16) {
            ForEach(months) { month in
                VStack(spacing: 6) {
                    HStack(spacing: 12) {
                        Note(month.id).frame(maxWidth: .infinity, alignment: .leading)
                        Text(month.amount.text).textStyle(.note)
                    }
                    GeometryReader { box in
                        RoundedRectangle(cornerRadius: 4)
                            .fill(month.id == months.last?.id ? Palette.blue : Palette.muted)
                            .frame(width: box.size.width * CGFloat(Double(month.amount.amount) / scale))
                            .growingBar()
                    }
                    .frame(height: 8)
                    .watchChart()
                    .background(Palette.wash, in: .rect(cornerRadius: 4))
                    .accessibilityHidden(true)
                }
                .accessibilityElement(children: .combine)
            }
        }
    }
}
