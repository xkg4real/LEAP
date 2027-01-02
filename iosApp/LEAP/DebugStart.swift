#if DEBUG
import Foundation

/// 화면을 찍거나 UI 시험을 할 때만 쓰는 시작 방법. 배포 빌드에는 들어가지 않는다.
///
/// `-empty`는 빈 임시 폴더로 시작한다. `-sample`은 거기에 지어낸 기록을, `-salary`는 월급 하나만 저장한다. 모두 실제 기록 파일은 열지 않는다.
/// `-broken`은 읽을 수 없는 기록 파일로 시작한다. `-example <이름>`은 그 예시를, `-screen <이름>`은 그 화면을 연다.
/// `-today <2026-12-20>`은 오늘을 그날로 고정한다.
/// 임시 폴더로 시작하면 처음 안내를 끈다. `-guide`를 함께 넘기면 처음부터 보여 준다. 어느 쪽이든 휴대폰에 남긴 값은 바꾸지 않는다.
@MainActor
enum DebugStart {
    private static let tripSpace = "trip"

    private static func has(_ argument: String) -> Bool { ProcessInfo.processInfo.arguments.contains(argument) }
    static var usesTemporaryFile: Bool { ["-sample", "-salary", "-empty", "-broken"].contains(where: has) }

    static var showsGuide: Bool { has("-guide") }

    static func temporaryFile() -> LedgerFile {
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        if has("-broken") {
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try? Data("{".utf8).write(to: folder.appending(path: LedgerFile.name))
        }
        // 캡처와 백업 시험에서 같은 가상 원장을 연다. 앱의 실제 저장 폴더에는 접근하지 않는다.
        if has("-empty"), let version = ["-v8": 8, "-v9": 9].first(where: { has($0.key) })?.value {
            do {
                try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                try sampleLedger(version).write(to: folder.appending(path: LedgerFile.name))
            } catch {
                preconditionFailure("시험 원장을 만들지 못했어요.")
            }
        }
        return LedgerFile(folder: folder)
    }

    /// 공용 코어의 인코더와 독립적으로 만든 원장이다. v8은 일부 환불, v9는 외화 환불을 전부 확인한 경우다.
    static func sampleLedger(_ version: Int) throws -> Data {
        var record: [String: Any] = [
            "id": "r", "service": "netflix", "channel": "WEB", "requested": 20054, "due": 20062,
            "remind": false, "outcome": "CHARGED", "checked": 20062,
        ]
        var plan: [String: Any] = [
            "id": "p", "kind": "SAVINGS", "label": "여행 적금", "amount": 300000, "day": 5, "remind": true,
        ]
        var goal: [String: Any] = [
            "id": "g", "title": "여행", "kind": "SAVINGS", "target": 1000000, "start": "2024-12", "deadline": "2025-06",
            "planIds": ["p"], "history": ["2024-12": 300000],
        ]
        let cash: [String: Any] = [
            "id": "cash", "kind": "CASH", "name": "비상금", "history": ["2024-12": 3000000], "checkedDay": 20062, "remind": false,
        ]
        var data: [String: Any] = [
            "version": version, "assets": [cash], "expenses": [], "tasks": [], "spaces": [], "ideaPauses": [:],
        ]
        if version >= 8 {
            goal["additional"] = ["2024-12": 50000]
            data["savingsGuard"] = ["month": "2024-12", "deleted": false, "pendingCash": ["cash"]] as [String: Any]
            let complete = version >= 9
            record["refund"] = [
                "expected": 10000, "currency": complete ? "USD" : "KRW", "due": 20072,
                "recorded": 20063, "recordedAt": 1733443200000, "confirmed": complete ? 10000 : 3500, "confirmedAt": 1733788800000,
            ] as [String: Any]
            if complete {
                record["outcome"] = "RESOLVED"
                record["checked"] = 20067
                record["checkedAt"] = 1733788800000
            } else {
                record["inquiryDueDay"] = 20072
            }
        }
        if version >= 9 {
            plan["reservation"] = [
                "amount": 300000, "first": 20093, "started": 20062, "status": "MATCHED", "reviewed": 20063,
            ] as [String: Any]
        }
        data["records"] = [record]
        data["bankPlans"] = [plan]
        data["goals"] = [goal]
        return try JSONSerialization.data(withJSONObject: data, options: .sortedKeys)
    }

    /// 대화 화면이 처음에 스스로 물을 말.
    static var firstQuestion: String?
    /// 붙여 넣기 화면에 처음부터 들어 있을 글.
    static var firstPaste: String?
    /// 달력에서 처음부터 골라 둘 날. 이번 달부터 센 달과 그달의 날이다. 날이 없으면 그 달을 열 때 고르는 날이다.
    static var firstDay: (month: Int, day: Int?)?
    /// 대화의 안내 창을 연 채로 시작한다.
    static var opensChatGuide = false
    /// 첫 질문에 답이 나오면 그 카드에서 이어서 할 일.
    static var firstAct: (@MainActor (Conversation, LedgerModel, Conversation.Turn.ID) async -> Void)?
    /// 답을 기다리는 모습을 찍는 동안 답하지 않는다.
    static var keepsWaiting: Bool { UserDefaults.standard.string(forKey: "screen") == "chat-waiting" }

    /// 화면을 찍는 쪽이 기다리는 파일. 기록을 다 적고 화면을 열면 걸린 시간을 적는다.
    private static let ready = URL.temporaryDirectory.appending(path: "ready")

    static func prepare(_ model: LedgerModel, _ router: Router) async {
        let start = ContinuousClock.now
        defer { try? Data("\(ContinuousClock.now - start)".utf8).write(to: ready) }
        if has("-sample") { await fill(model) }
        if has("-empty"), has("-bundle") { await fillBundle(model) }
        if has("-empty"), has("-basic") {
            let problem = await model.save(PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "500000", day: "14"))
            precondition(problem == nil, "여행 적금을 저장하지 못했어요.")
        }
        if has("-salary") {
            let problem = await model.save(PlanDraft(kind: "SALARY", amount: "3000000", day: "25"))
            precondition(problem == nil, "월급을 저장하지 못했어요: \(problem ?? "")")
        }
        if let example = UserDefaults.standard.string(forKey: "example") { model.startExample(example) }
        switch UserDefaults.standard.string(forKey: "screen") {
        case "today-picked": firstDay = (0, 28)
        case "today-next": firstDay = (1, nil)
        case "spaces": router.tab = .spaces
        case "space-edit":
            router.tab = .spaces
            router.isEditingSpaces = true
        case "custom-space": open(.customSpace(tripSpace), in: .spaces, router)
        case "goals": router.tab = .goals
        case "more": router.tab = .more
        case "assistant": router.tab = .assistant
        case "answer": ask("이번 달 정기지출 얼마야?", router)
        case "record": ask("티빙 9,500원 매달 3일", router)
        case "chat-more":
            opensChatGuide = true
            router.tab = .assistant
        case "chat-waiting": ask("이번 달 정기지출 얼마야?", router)
        case "chat-choices": ask("챗GPT 해지 방법 알려줘", router)
        case "chat-undone":
            ask("티빙 9,500원 매달 3일", router) { conversation, model, id in
                await conversation.record(id, model)
                await conversation.undo(id, model)
            }
        // 해지 카드의 단계마다. 화면을 찍는 동안에는 인터넷 앱을 열지 않고, 다녀온 것으로 친다.
        case "cancel-ask": ask("클로드 해지해 줘", router)
        case "cancel-way": ask("직접 결제한 클로드 해지해 줘", router)
        case "cancel-site": ask("직접 결제한 새봄헬스 해지해 줘", router)
        case "cancel-guide": ask("직접 결제한 새봄헬스 해지해 줘", router) { conversation, _, id in conversation.press(id) { $0.start() } }
        case "cancel-check":
            ask("직접 결제한 클로드 해지해 줘", router) { conversation, _, id in
                conversation.press(id) { $0.start() }
                conversation.comeBack()
            }
        case "cancel-done":
            ask("직접 결제한 클로드 해지해 줘", router) { conversation, model, id in
                conversation.press(id) { $0.start() }
                _ = await conversation.finishCancel(id, model)
            }
        case "plan-answer": router.open(.openPlan)
        case "month": router.open(.month)
        case "subscriptions": router.showSubscriptions(records: false)
        case "cancellations": router.showSubscriptions(records: true)
        case "fixed": open(.fixed, in: .spaces, router)
        case "bank": open(.bank, in: .spaces, router)
        case "assets": open(.space("asset"), in: .spaces, router)
        case "expenses": open(.space("expense"), in: .spaces, router)
        case "savings": open(.space("savings"), in: .spaces, router)
        case "notices": router.open(.notices)
        case "review-due": show(.due, model, router)
        case "review-charged": show(.charged, model, router)
        case "review-resolved": show(.resolved, model, router)
        case "add-expense": router.sheet = .expense(nil)
        case "add-asset": router.sheet = .asset(nil)
        // 하나씩 묻는 화면. 비워 둔 값부터 묻고, 빠진 것이 없으면 확인 화면이 나온다.
        case "ask-amount": router.sheet = .spoken(.asset(AssetDraft(kind: "SAVINGS")))
        case "ask-day": router.sheet = .spoken(.expense(ExpenseDraft(service: "tving", amount: "9500")))
        case "ask-date": router.sheet = .spoken(.expense(ExpenseDraft(service: "tving", amount: "95000", cycle: 12)))
        case "ask-review": router.sheet = .spoken(.expense(ExpenseDraft(service: "tving", amount: "9500", day: "3")))
        case "paste": router.sheet = .paste
        // 금액이 오른 항목과, 해지를 신청한 뒤에 결제된 항목.
        case "paste-result": paste("스포티파이 12,900원 승인", model, router)
        case "paste-review": paste("넷플릭스 19,000원 승인", model, router)
        case "manual": open(.manual, in: .more, router)
        case "calm-today": for id in model.book.records.map(\.id) { _ = await model.deleteRecord(id) }
        case "licenses": open(.licenses, in: .more, router)
        case "reminders": open(.reminders, in: .more, router)
        case "moneyRules": open(.moneyRules(""), in: .more, router)
        case "log": open(.log, in: .more, router)
        case "scenarios": open(.scenarios, in: .more, router)
        case "data": open(.data, in: .more, router)
        case "privacy": open(.privacy, in: .more, router)
        case "policy": open(.policy, in: .more, router)
        case "perks": open(.perks, in: .more, router)
        case "benefit": open(.benefit, in: .more, router)
        case "subscription": open(.subscription("youtube"), in: .spaces, router)
        case "bill": open(.bill("power"), in: .spaces, router)
        case "backup": router.sheet = .backup
        case "restore": router.sheet = .restore
        case "edit-expense": router.sheet = .expense("netflix")
        case "edit-plan": router.sheet = .plan(model.book.plans.first?.id)
        case "add-plan": router.sheet = .plan(nil)
        case "edit-asset": router.sheet = .asset(model.book.assets.first?.id)
        case "goal": router.sheet = .goal(nil)
        case "goal-review":
            guard let goal = model.book.goals.goals.first else { return }
            open(.goal(goal.id), in: .goals, router)
        case "task": router.sheet = .task(.new)
        case "tasks": open(.tasks(nil), in: .goals, router)
        case "space-form": router.sheet = .customSpace(nil)
        case "save-plan": router.sheet = .savePlan(.any)
        case "follow-up": router.sheet = model.book.records.first { $0.stage == .due }.map { .followUp($0.id) }
        case "cancel": router.sheet = .cancel(CancelService.all.first)
        case "guide":
            guard let service = CancelService.all.first, let route = service.routes.first else { return }
            router.open(.guide(service, route))
        default: break
        }
    }

    private static func ask(
        _ question: String, _ router: Router, then act: (@MainActor (Conversation, LedgerModel, Conversation.Turn.ID) async -> Void)? = nil
    ) {
        (firstQuestion, firstAct) = (question, act)
        router.tab = .assistant
    }

    private static func open(_ screen: Screen, in tab: AppTab, _ router: Router) {
        router.tab = tab
        router.open(screen)
    }

    /// 지어낸 결제 문구에 어제 날짜를 붙여 넣은 모습. 날짜를 정해 두면 해가 바뀐 뒤 다른 해의 결제로 읽힌다.
    private static func paste(_ text: String, _ model: LedgerModel, _ router: Router) {
        let day = Calendar(identifier: .gregorian).dateComponents([.month, .day], from: LocalDay.date(of: model.today - 1))
        firstPaste = "[Web발신]\n\(text)\n\(String(format: "%02d/%02d", day.month ?? 1, day.day ?? 1)) 09:12"
        router.sheet = .paste
    }

    private static func show(_ stage: RecordRow.Stage, _ model: LedgerModel, _ router: Router) {
        guard let record = model.book.records.first(where: { $0.stage == stage }) else { return }
        router.open(.record(record.id))
    }

    /// 안드로이드 LiveLadderTest의 합성 원장. 질문에 없는 월급·통신비·여행 목표도 둔다.
    static func fillBundle(_ model: LedgerModel) async {
        var problems: [String?] = []
        for plan in [
            PlanDraft(kind: "SAVINGS", label: "여행 적금", amount: "500000", day: "14"),
            PlanDraft(kind: "CMA", label: "비상금", amount: "200000", day: "8"),
            PlanDraft(kind: "SAVINGS", label: "주택 적금", amount: "300000", day: "17"),
            PlanDraft(kind: "TRANSFER", label: "월세", amount: "600000", day: "11"),
            PlanDraft(kind: "SAVINGS", label: "교육 적금", amount: "100000", day: "21"),
            PlanDraft(kind: "TRANSFER", label: "가족 용돈", amount: "150000", day: "24"),
            PlanDraft(kind: "SALARY", amount: "3100000", day: "25"),
        ] { problems.append(await model.save(plan)) }
        problems.append(await model.save(ExpenseDraft(service: "custom", name: "통신비", isFixed: true, amount: "55000", day: "19")))
        problems.append(await model.save(GoalDraft(title: "여행", amount: "2400000", months: "7")).problem)
        precondition(problems.allSatisfy { $0 == nil }, "여러 일정의 예시를 저장하지 못했어요.")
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
        let plans = Set(model.book.plans.filter { $0.title == "여행 적금" }.map(\.id))
        let goal = await model.save(GoalDraft(title: "가족 여행", amount: "1250000", months: "4", plans: plans))
        problems.append(goal.problem)
        problems.append(await model.save(TaskDraft(title: "가족 여행 점검", due: today, isMonthly: true, goalID: goal.id)))
        problems.append(await model.save(SpaceDraft(title: "가족 여행", goals: Set([goal.id].compactMap(\.self)), plans: plans), newID: tripSpace))
        guard let plan = model.savePlanDraft(.space(tripSpace)) else { preconditionFailure("자금 계획을 계산하지 못했어요.") }
        problems.append(await model.save(plan, newID: tripSpace))
        // 예시가 조용히 빠지면 빈 화면을 찍고도 모르므로 멈춘다.
        precondition(problems.allSatisfy { $0 == nil }, "예시를 저장하지 못했어요: \(problems.compactMap(\.self))")
    }
}
#endif
