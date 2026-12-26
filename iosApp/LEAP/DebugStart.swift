#if DEBUG
import Foundation

/// 화면을 찍거나 UI 시험을 할 때만 쓰는 시작 방법. 배포 빌드에는 들어가지 않는다.
///
/// `-empty`는 빈 임시 폴더로 시작한다. `-sample`은 거기에 지어낸 기록을 저장한다. 둘 다 실제 기록 파일은 열지 않는다.
/// `-screen <이름>`은 그 화면을 연다.
@MainActor
enum DebugStart {
    private static var usesSample: Bool { ProcessInfo.processInfo.arguments.contains("-sample") }
    static var usesTemporaryFile: Bool { usesSample || ProcessInfo.processInfo.arguments.contains("-empty") }

    static func temporaryFile() -> LedgerFile {
        LedgerFile(folder: .temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory))
    }

    static func prepare(_ model: LedgerModel, _ router: Router, _ conversation: Conversation) async {
        if usesSample { await fill(model) }
        switch UserDefaults.standard.string(forKey: "screen") {
        case "records": router.tab = .records
        case "expenses": router.show(.expenses)
        case "plans": router.show(.plans)
        case "assets": router.show(.assets)
        case "cancellations": router.show(.cancellations)
        case "review-due": show(.due, model, router)
        case "review-charged": show(.charged, model, router)
        case "add-expense": router.sheet = .expense(nil)
        case "calm-today": for id in model.book.records.map(\.id) { _ = await model.deleteRecord(id) }
        case "licenses": router.show(.licenses)
        case "edit-expense": router.sheet = .expense("netflix")
        case "edit-plan": router.sheet = .plan(model.book.plans.first?.id)
        case "add-plan": router.sheet = .plan(nil)
        case "edit-asset": router.sheet = .asset(model.book.assets.first?.id)
        case "follow-up": router.sheet = model.book.records.first { $0.stage == .due }.map { .followUp($0.id) }
        case "cancel": router.sheet = .cancel(CancelService.all.first)
        case "guide":
            guard let service = CancelService.all.first, let route = service.routes.first else { return }
            router.show(.guide(service, route))
        case "assistant": router.tab = .assistant
        case "answer":
            router.tab = .assistant
            conversation.ask("이번 달 정기지출 얼마야?", model)
        default: break
        }
    }

    private static func show(_ stage: RecordRow.Stage, _ model: LedgerModel, _ router: Router) {
        guard let record = model.book.records.first(where: { $0.stage == stage }) else { return }
        router.show(.cancellations, .record(record.id))
    }

    private static func fill(_ model: LedgerModel) async {
        let today = model.today
        var problems: [String?] = []
        for expense in [
            ExpenseDraft(service: "netflix", amount: "17000", day: "28"),
            ExpenseDraft(service: "mobile", amount: "55000", day: "31"),
            ExpenseDraft(service: "claude", currency: "USD", amount: "20.00", day: "30"),
            ExpenseDraft(service: "spotify", amount: "11990", day: "12"),
            ExpenseDraft(service: "youtube", cycle: 0),
            ExpenseDraft(service: "custom", name: "새봄헬스", amount: "360000", cycle: 12, next: today + 5),
        ] { problems.append(await model.save(expense)) }
        problems.append(await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25", isChecked: true)))
        problems.append(await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "300000", day: "27")))
        for asset in [
            AssetDraft(kind: "DEPOSIT", name: "비상금 통장", amount: "9400000"),
            AssetDraft(kind: "SAVINGS", name: "여행 적금", amount: "2100000", hasMaturity: true, maturity: today + 6),
            AssetDraft(kind: "INVEST", name: "연금저축", amount: "3600000"),
            AssetDraft(kind: "LOAN", name: "학자금대출", amount: "8000000"),
        ] { problems.append(await model.save(asset, on: today - 62)) }
        for (name, amount, days) in [("비상금 통장", "9800000", 31), ("비상금 통장", "10000000", 0), ("여행 적금", "2400000", 0), ("학자금대출", "7500000", 0)] {
            guard let id = model.book.assets.first(where: { $0.name == name })?.id, var draft = model.assetDraft(id) else { continue }
            draft.amount = amount
            problems.append(await model.save(draft, on: today - Int64(days)))
        }
        problems.append(await model.save(FollowUpDraft(service: "netflix", channel: "WEB", requested: today - 12, due: today - 1)))
        problems.append(await model.save(FollowUpDraft(service: "spotify", channel: "WEB", requested: today - 40, due: today - 20)))
        if let record = model.book.records.first(where: { $0.service.id == "spotify" }) {
            problems.append(await model.review(record.id, .charged))
        }
        // 예시가 조용히 빠지면 빈 화면을 찍고도 모르므로 멈춘다.
        precondition(problems.allSatisfy { $0 == nil }, "예시를 저장하지 못했어요: \(problems.compactMap(\.self))")
    }
}
#endif
