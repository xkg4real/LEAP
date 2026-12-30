import Foundation
import Shared

/// 붙여 넣은 글을 읽는 창구. 읽는 규칙과 문구는 안드로이드와 같은 공용 코어의 `PastedPayment`가 정한다.
extension LedgerModel {
    /// 결제 문자 한 건에서 읽은 내용. 글이 비어 있으면 `nil`이다. 글은 읽기만 하고 어디에도 남기지 않는다.
    func read(pasted text: String) -> PastedRead? {
        // 원장은 화면이 관찰하지 못하므로 함께 바뀌는 값을 읽어 둔다.
        _ = book
        guard let read = PastedPayment.companion.read(pasted: text, expenses: ledger.expenses, records: ledger.records, today: today) else { return nil }
        guard let payment = read.payment else { return .problem(read.problem ?? Self.incomplete) }
        let charge = PaidCharge(
            currency: payment.currency.name, amount: payment.currency.plain(amount: payment.amount),
            day: read.day?.int64Value, every: read.every.map { Int($0.int32Value) }
        )
        return .payment(PastedCharge(
            title: read.title, detail: read.detail, price: read.price, mark: read.mark, notes: read.notes,
            matches: read.matches.compactMap { match in
                guard var draft = expenseDraft(match.item.id) else { return nil }
                // 금액이 같거나 제외해 둔 항목은 적어 둔 그대로 연다.
                if match.changes {
                    draft.fill(charge)
                    if let moved = MovedDates.companion.of(item: match.item, every: read.every, day: read.day, today: today) { draft.move(moved) }
                }
                return PastedCharge.Match(title: match.item.title, note: match.note, action: match.action, mark: match.item.mark, draft: draft)
            },
            review: read.review.map { PastedCharge.Review(id: $0.id, note: read.reviewNote ?? "") },
            action: read.action, actionNote: read.actionNote, next: next(for: payment, named: read.name, charge)
        ))
    }

    /// 이 결제를 새로 적을 화면. 결제 대행의 이름만 읽었으면 서비스를 비워 어떤 서비스인지부터 묻는다.
    /// 목록에 없는 가게는 이름 칸에만 넣는다. 따로 남기면 이름을 바꿔 저장해도 원래 가게 이름이 기록에 숨어 있게 된다.
    private func next(for payment: Payment, named name: String, _ charge: PaidCharge) -> ExpenseStep {
        var draft = ExpenseDraft()
        if !name.isEmpty { draft.choose(payment.merchantId == PaymentKt.SHOP ? .custom(name) : .listed(payment.merchantId)) }
        draft.fill(charge)
        return .form(draft)
    }
}

extension ExpenseDraft {
    /// 붙여 넣은 결제에서 읽은 값을 채운다. 이미 적어 둔 결제일과 주기는 그대로 두고, 글에 주기가 적혀 있을 때만 바꾼다.
    mutating func fill(_ charge: PaidCharge) {
        // 새로 적는 항목과 따로 내지 않던 구독에는 지킬 결제일이 없다.
        let isFresh = id == nil || cycle == 0
        isPasted = true
        currency = charge.currency
        amount = charge.amount
        // 다른 요금에 포함돼 있던 구독이 따로 결제됐으면 이제 따로 내는 것이다.
        cycle = charge.every ?? max(cycle, 1)
        if isFresh {
            move(MovedDates.companion.fresh(every: charge.every.map { KotlinInt(value: Int32($0)) }, day: charge.day.map { KotlinLong(value: $0) }))
        } else if next == nil {
            next = charge.day
        }
    }

    /// 결제일을 글의 날짜로 바꾼다. 글에 날짜가 없으면 비워서 적게 한다.
    fileprivate mutating func move(_ moved: MovedDates) {
        kept = KeptDates(moved)
        day = moved.filled.day
        next = moved.filled.next?.int64Value
    }

    /// 결제 주기를 바꾼다. 날짜를 고르던 항목을 매월로 바꾸면 고른 날짜의 일을 이어서 쓴다.
    /// 글에서 읽은 결제일이 어떻게 달라지는지는 공용 코어의 `MovedDates`가 정한다.
    mutating func pay(every cycle: Int) {
        if cycle > 0 { cycleBefore = nil } else if self.cycle > 0 { cycleBefore = self.cycle }
        self.cycle = cycle
        if cycle > 0, let paid = kept?.core.pay(picked: Int32(cycle), now: KeptDates.Dates(day: day, next: next).core) {
            kept = KeptDates(paid.moved)
            day = paid.now.day
            next = paid.now.next?.int64Value
        }
        if cycle == 1, day.isEmpty, let next { day = "\(LocalDate.companion.ofEpochDay(epochDay: next).dayOfMonth)" }
    }
}

private extension KeptDates {
    init(_ moved: MovedDates) {
        self.init(cycle: Int(moved.every), written: Dates(moved.written), read: Dates(moved.read), filled: Dates(moved.filled))
    }

    var core: MovedDates { MovedDates(every: Int32(cycle), written: written.core, read: read.core, filled: filled.core) }
}

private extension KeptDates.Dates {
    init(_ dates: PaidDates) { self.init(day: dates.day, next: dates.next?.int64Value) }

    var core: PaidDates { PaidDates(day: day, next: next.map { KotlinLong(value: $0) }) }
}
