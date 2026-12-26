import Foundation
import Testing
@testable import LEAP

/// 예시, 활동 기록, 처리방침과 라이선스. 예시의 값은 공용 코어의 `Examples`에서 온다.
@MainActor
struct MoreTests {
    private let folder = URL.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
    private var path: URL { folder.appending(path: "ledger.json") }

    private func open(_ example: String? = nil) async -> LedgerModel {
        let model = LedgerModel(file: LedgerFile(folder: folder))
        await model.reload()
        if let example { model.startExample(example) }
        return model
    }

    // MARK: 예시

    @Test func onlyExamplesThatNeedNoDetectionAreOffered() async {
        #expect(LedgerModel.examples.map(\.id) == ["FIRST", "NORMAL", "CHARGED", "TRIP"])
        #expect(LedgerModel.examples.map(\.title) == ["처음 사용", "일반 사용", "재결제 발생", "가족 여행 자금 계획"])
        #expect(LedgerModel.examples.contains { $0.id == LedgerModel.firstExample })
        // 결제 알림을 읽는 예시는 이름을 알아도 열리지 않는다.
        #expect(await !open("DETECTION").isExample)
    }

    @Test func eachExampleHasItsOwnRecords() async {
        let model = await open("FIRST")
        #expect(model.isExample && model.book.isEmpty && model.todayText == "12월 20일")
        model.startExample("NORMAL")
        #expect(model.book.month.total.text == "96,000원" && model.book.month.past.text == "57,000원")
        #expect(model.book.month.subscriptions.text == "27,000원" && model.book.month.fixed.text == "69,000원")
        #expect(model.book.records.map(\.stage) == [.upcoming])
        model.startExample("CHARGED")
        #expect(Set(model.book.records.map(\.stage)) == [.charged, .upcoming])
        model.startExample("TRIP")
        #expect(model.book.plans.count == 3 && model.book.assets.count == 4 && model.book.records.isEmpty)
    }

    @Test func whateverHappensInAnExampleLeavesMyRecordsAlone() async throws {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "31")) == nil)
        let mine = model.book
        let file = try Data(contentsOf: path)

        model.startExample("NORMAL")
        #expect(model.events.isEmpty)
        #expect(await model.save(ExpenseDraft(service: "custom", name: "월세", isFixed: true, amount: "500000", day: "1")) == nil)
        #expect(await model.deleteExpense("youtube") == nil)
        #expect(model.book.month.total.text == "578,000원" && model.events.count == 2)
        #expect(try Data(contentsOf: path) == file)

        // 다시 시작하면 처음의 예시로 돌아간다. 화면도 이것을 보고 바꾼 배치를 비운다.
        let run = model.exampleRun
        model.startExample("NORMAL")
        #expect(model.exampleRun == run + 1 && model.book.month.total.text == "96,000원" && model.events.isEmpty)

        await model.resumeLive()
        #expect(!model.isExample && model.phase == .ready && model.book == mine && model.events.isEmpty)
        #expect(try Data(contentsOf: path) == file)
    }

    @Test func subscriptionDetailsListTheLastThreePayments() async throws {
        let model = await open("NORMAL")
        let paid = try #require(model.exampleSubscription("youtube"))
        #expect(paid.title == "YouTube Premium" && paid.price == "18,000원" && paid.note == "매월 8일 · 이번 달 결제 완료")
        #expect(paid.charges.map(\.title) == ["12월 8일", "11월 8일", "10월 8일"])
        let due = try #require(model.exampleSubscription("claude"))
        #expect(due.note == "매월 25일 · 이번 달 결제 예정")
        #expect(due.charges.map(\.title) == ["11월 25일", "10월 25일", "9월 25일"])
        #expect(due.charges.allSatisfy { $0.price == "9,000원" })
        #expect(model.exampleSubscription("power") == nil)
    }

    @Test func billDetailsCompareWithLastMonth() async throws {
        let model = await open("NORMAL")
        let power = try #require(model.exampleBill("power"))
        #expect(power.title == "전기요금" && power.changeNote == "지난달보다 6,000원 늘었어요" && power.bank == "하나은행")
        #expect(power.current == ExampleBill.Month(id: "12월", date: "12월 22일", isPaid: false, amount: Won(amount: 30_000, text: "30,000원")))
        #expect(power.previous == ExampleBill.Month(id: "11월", date: "11월 22일", isPaid: true, amount: Won(amount: 24_000, text: "24,000원")))
        #expect(model.exampleBill("mobile")?.changeNote == "지난달보다 2,000원 줄었어요" && model.exampleBill("mobile")?.current.isPaid == true)
        #expect(model.exampleBill("insurance")?.changeNote == "지난달과 같아요")
        #expect(model.exampleBill("youtube") == nil)
    }

    /// 내 기록은 실제로 결제했는지 모르므로 예시의 상세를 보여 주지 않는다.
    @Test func myRecordsHaveNoExampleDetails() async {
        let model = await open()
        #expect(await model.save(ExpenseDraft(service: "netflix", amount: "17000", day: "1")) == nil)
        #expect(await model.save(ExpenseDraft(service: "mobile", amount: "55000", day: "1")) == nil)
        #expect(model.book.expenses.count == 2)
        for id in model.book.expenses.map(\.id) { #expect(model.exampleSubscription(id) == nil && model.exampleBill(id) == nil) }
    }

    @Test func theBenefitIsTriedAndThenForgotten() async {
        let model = await open("FIRST")
        for name in ExampleBenefit.documents { model.setDocument(name, true) }
        model.setDocument("주소 확인서", true)
        #expect(model.readyDocuments == 3 && model.events.count == 3)
        model.setDocument("주소 확인서", false)
        #expect(model.readyDocuments == 2 && model.events.first == "주소 확인서 준비 표시 해제")
        model.setDocument("주소 확인서", true)
        #expect(model.events.first == "주소 확인서 준비 완료")
        model.apply(true)
        #expect(model.hasApplied && model.events.first == "혜택 신청 체험 완료")
        model.apply(false)
        #expect(!model.hasApplied && model.readyDocuments == 3 && model.events.first == "혜택 신청 체험 취소")
        model.startExample("FIRST")
        #expect(model.readyDocuments == 0 && !model.hasApplied && model.events.isEmpty)
    }

    // MARK: 처리방침

    @Test func everyLineOfThePolicyIsShownWithoutMarkup() {
        let blocks = PolicyBlock.blocks(PolicyView.text)
        var titles = 0, sections: [String] = [], entries = 0, shown: [String] = []
        for block in blocks {
            switch block {
            case .heading(let text, let isMain):
                shown.append(text)
                if isMain { titles += 1 } else { sections.append(String(text.prefix { $0 != "." })) }
            case .notice(let text), .body(let text), .item(_, let text): shown.append(text)
            case .entry(let title, let fields):
                entries += 1
                #expect(!fields.isEmpty && fields.allSatisfy { !$0.isEmpty }, "\(title)")
                shown += [title] + fields
            }
        }
        for text in shown {
            let plain = PolicyBlock.parts(text)
            // 굵게 쓸 곳을 열고 닫지 않으면 뒤가 모두 굵어진다.
            #expect(!plain.count.isMultiple(of: 2), "\(text)")
            #expect(["](", "|", "##"].allSatisfy { !plain.joined().contains($0) }, "\(text)")
        }
        #expect(titles == 1 && sections == (1...14).map(String.init))
        let lines = PolicyView.text.split(whereSeparator: \.isNewline)
        #expect(entries == lines.count { $0.hasPrefix("|") } - 2 * lines.count { $0.hasPrefix("|---") })
        #expect(entries > 0)
    }

    // 초안 표시만 지우고 빈칸을 남긴 채 공개하는 실수를 막는다.
    @Test func aPolicyWithBlanksIsMarkedAsADraft() {
        let isDraft = PolicyBlock.blocks(PolicyView.text).contains { if case .notice(let text) = $0 { text.contains("초안") } else { false } }
        #expect(PolicyView.text.contains("【") == isDraft)
    }

    // 안드로이드의 방침에만 맞는 말이 섞이면 이 앱에 관해 거짓을 적게 된다.
    @Test func thePolicyDescribesOnlyThisApp() {
        #expect(PolicyView.text.contains("다른 앱의 알림을 읽지 않습니다"))
        for word in ["Google Play", "Android", "키 저장소", "자동 감지", "알림 접근", "인터넷 권한"] { #expect(!PolicyView.text.contains(word), "\(word)") }
    }

    @Test func tablesBecomeRowsWithTheirColumnNames() {
        #expect(PolicyBlock.blocks("| 하나 | 둘 | 셋 |\n|---|:-:|---|\n| 가 | 나 | 다 |\n\n끝") == [
            .entry(title: "가", fields: ["**둘** 나", "**셋** 다"]), .body("끝"),
        ])
        #expect(PolicyBlock.blocks("| 하나 | 둘 |\n|---|---|\n| 가 | 나 |\n1. 다") == [.entry(title: "가", fields: ["나"]), .item(mark: "1.", text: "다")])
        #expect(PolicyBlock.parts("**가** 나") == ["", "가", " 나"])
    }

    // MARK: 라이선스

    @Test func everyBundledLicenseIsShownInFull() {
        for license in License.allCases {
            let shown = License.paragraphs(license.text)
            #expect(!shown.isEmpty && shown.allSatisfy { !$0.isEmpty && !$0.contains("\n") }, "\(license.id)")
            #expect(shown.joined().filter { !$0.isWhitespace } == license.text.filter { !$0.isWhitespace }, "\(license.id)")
        }
        #expect(License.pretendard.text.contains("SIL OPEN FONT LICENSE") && License.apache.text.contains("END OF TERMS"))
    }
}
