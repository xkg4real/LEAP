import Foundation
import Shared

/// 해지 카드의 문구. 안드로이드와 글자까지 같게 공용 코어의 것을 쓴다.
enum CancelText {
    static let wherePaid = Shared.CancelText.shared.WHERE_PAID
    static let channel = Shared.CancelText.shared.CHANNEL
    static let changeChannel = Shared.CancelText.shared.CHANGE_CHANNEL
    static let start = Shared.CancelText.shared.START
    static let keep = Shared.CancelText.shared.KEEP
    static let example = Shared.CancelText.shared.EXAMPLE

    static let siteField = Shared.CancelText.shared.SITE_FIELD
    static let siteHint = Shared.CancelText.shared.SITE_HINT
    static let useSite = Shared.CancelText.shared.USE_SITE
    static let site = Shared.CancelText.shared.SITE
    static let changeSite = Shared.CancelText.shared.CHANGE_SITE
    /// 사이트 칸 아래의 말. `isMisread`면 적은 글을 사이트의 이름으로 읽을 수 없었다.
    static func siteNote(isMisread: Bool) -> String { Shared.CancelText.shared.siteNote(misread: isMisread) }

    static func steps(isShown: Bool) -> String { Shared.CancelText.shared.stepsLabel(shown: isShown) }
    static let copyRequest = Shared.CancelText.shared.REQUEST_COPY
    static let requestCopied = Shared.CancelText.shared.REQUEST_COPIED

    static let comeBack = Shared.CancelText.shared.COME_BACK
    static let asksDay = Shared.CancelText.shared.ASKS_DAY
    static let finished = Shared.CancelText.shared.FINISHED
    static let notYet = Shared.CancelText.shared.NOT_YET

    static let checkDate = Shared.CancelText.shared.CHECK_DATE
    static let undo = Shared.CancelText.shared.UNDO
    static let kept = Shared.CancelText.shared.KEPT
}

/// 해지 카드 하나의 상태와 단계를 옮기는 규칙. 안드로이드의 `CancelFlow`와 같고, 버튼을 대신 누르는 일만 없다.
/// 화면을 열었다는 것만으로는 해지했다고 적지 않는다.
struct CancelFlow {
    /// 고른 결제처와 정한 사이트까지 담은 구독.
    private var offer: CancelOffer
    /// 신청일로 적을 오늘.
    private var today: LocalDate
    private var stage = CancelCard.Stage.asking
    /// 사이트 칸에 적었지만 아직 이 사이트로 하겠다고 하지 않은 글.
    private var typed = ""
    private(set) var isMisread = false
    /// 열지 못했거나, 저장하거나 되돌리지 못한 까닭.
    private var problem: String?
    /// 남긴 기록과 되돌리는 길.
    private var entry: (any Entry)?
    private var undo: (@MainActor () async -> String?)?

    init(_ offer: CancelOffer, by assistant: LedgerAssistant, today: Int64) {
        self.offer = assistant.renewed(offer: offer)
        self.today = LocalDate.companion.ofEpochDay(epochDay: today)
    }

    private var way: any CancelWay { CancelOffersKt.cancelWay(offer: offer) }
    /// 해지를 시작했고 아직 마쳤다고 하지 않았다.
    private var isOpen: Bool { stage == .opened || stage == .checking }

    /// 카드가 떠 있는 사이 정기지출을 고쳤거나 날이 바뀌었으면 지금 값으로 바꾼다. 남긴 기록은 바꾸지 않는다.
    mutating func renew(by assistant: LedgerAssistant, today: Int64) {
        guard stage == .asking || isOpen else { return }
        offer = assistant.renewed(offer: offer)
        self.today = LocalDate.companion.ofEpochDay(epochDay: today)
    }

    // MARK: 묻는 동안

    /// 결제처를 고른다. `nil`이면 다시 고르게 한다. 적은 사이트는 남긴다.
    mutating func pick(_ channel: String?) {
        guard stage == .asking else { return }
        offer = offer.chosen(channel: BillingChannel.entries.first { $0.name == channel }, site: offer.site)
    }

    mutating func type(_ text: String) {
        let text = String(text.prefix(200))
        // 입력란이 같은 글을 다시 넣어도 방금 띄운 안내를 지우지 않는다.
        guard text != typed else { return }
        typed = text
        isMisread = false
    }

    /// 결제한 사이트를 정한다. 사이트의 이름으로 읽을 수 없으면 거짓이다. 비우면 다시 묻는다.
    @discardableResult
    mutating func visit(_ text: String?) -> Bool {
        guard stage == .asking else { return false }
        // 적지 않아도 되는 칸이라 빈 글은 잘못 적은 것이 아니다.
        let text = text.flatMap { $0.allSatisfy(\.isWhitespace) ? nil : $0 }
        let site = text.flatMap { CancelOffersKt.siteIn(typed: $0) }
        isMisread = text != nil && site == nil
        guard !isMisread else { return false }
        offer = offer.chosen(channel: offer.channel, site: site)
        typed = ""
        return true
    }

    mutating func keep() { if stage == .asking { stage = .kept } }

    /// ‘해지하기’. 인터넷이나 메일 앱에 넘길 주소를 돌려준다. 순서만 알려 주는 구독이면 없다.
    mutating func start() -> URL? {
        guard stage == .asking, offer.channel != nil else { return nil }
        // 적기만 한 사이트가 있으면 시작하지 않는다. 그 사이트에서 무엇을 하는지 보고 한 번 더 누르게 한다.
        guard offer.site != nil || !offer.lacksSite || typed.allSatisfy(\.isWhitespace) else {
            visit(typed)
            return nil
        }
        stage = .opened
        let link = way.link
        if link == nil { failToOpen() }
        return link
    }

    // MARK: 다녀온 뒤

    /// 열지 못했다. 까닭 자리에 직접 할 일을 적는다. 늦게 알면 이미 마쳤는지 묻고 있을 수 있다.
    mutating func failToOpen() { if isOpen { problem = CancelCardKt.openProblem(way) } }

    /// 다른 앱이나 화면에 다녀왔다.
    mutating func comeBack() { if stage == .opened { stage = .checking } }

    /// ‘아직이에요’. 화면을 다시 열 수 있다.
    mutating func later() {
        guard isOpen else { return }
        problem = nil
        stage = .asking
    }

    /// ‘마쳤어요’. 저장할 기록을 돌려준다. 다음 결제일을 모르면 없고, 그때는 `form`으로 묻는다.
    mutating func finish() -> (any Entry)? {
        guard isOpen else { return nil }
        problem = nil
        guard let made = offer.record(today: today) else {
            // 묻는 화면을 그냥 닫으면 마쳤는지 다시 묻는다.
            stage = .checking
            return nil
        }
        stage = .saving
        return made
    }

    /// 다음 결제일을 묻는 입력 화면이 적을 기록. 확인할 날은 아직 몰라서 신청일로 둔다.
    var unfinished: EntryStop? {
        guard isOpen, let service = offer.serviceId, let channel = offer.channel, offer.record(today: today) == nil else { return nil }
        let day = today.toEpochDay()
        return EntryStop(service: service, channel: channel, requested: day, due: day)
    }

    /// 그 입력 화면에 채울 값.
    var form: SpokenDraft? {
        unfinished.map { .followUp(FollowUpDraft(service: $0.service, channel: $0.channel.name, requested: $0.requested)) }
    }

    mutating func finished(_ made: any Entry, _ result: Undoable) {
        problem = result.problem
        if problem == nil { (entry, undo, stage) = (made, result.undo, .recorded) } else { stage = .checking }
    }

    /// 되돌리는 길을 한 번만 내준다. 단추도 함께 사라진다.
    mutating func takeUndo() -> (@MainActor () async -> String?)? {
        defer { undo = nil }
        return undo
    }

    /// `problem`은 되돌리지 못한 까닭이다. 되돌렸으면 마쳤는지 다시 묻는다.
    mutating func undone(_ problem: String?) {
        self.problem = problem
        guard problem == nil else { return }
        entry = nil
        stage = .checking
    }

    // MARK: 화면이 보는 값

    var card: CancelCard {
        let way = way, hasFailed = problem != nil
        return CancelCard(
            stage: stage, name: offer.name,
            status: offer.statusLabel(stage: stage.shared, failed: hasFailed, entry: entry),
            rows: offer.rows.map(Conversation.RecordCard.Row.init),
            channels: offer.channels.map(Choice.init), channel: offer.channel.map(Choice.init),
            asksSite: offer.lacksSite, site: offer.site, typed: typed, isMisread: isMisread,
            promise: CancelOffersKt.promise(way), steps: way.steps, opensSteps: CancelCardKt.opensSteps(way, failed: hasFailed),
            request: CancelCardKt.requestText(way, failed: hasFailed), asksDay: offer.record(today: today) == nil,
            problem: problem, checkDate: entry.flatMap { CancelCardKt.checkDate($0) }, after: offer.afterRecord(entry: entry),
            canUndo: undo != nil
        )
    }
}

extension CancelCard.Stage {
    fileprivate var shared: CancelStage {
        switch self {
        case .asking: .asking
        case .opened: .opened
        case .checking: .checking
        case .saving: .saving
        case .recorded: .recorded
        case .kept: .kept
        }
    }
}

extension Choice {
    fileprivate init(_ channel: BillingChannel) { self.init(id: channel.name, title: channel.label) }
}

extension CancelWay {
    /// 앱에 든 고정 주소와 메일, 사용자가 카드에 적은 사이트만 연다. 주소에는 사용자 정보를 붙이지 않는다.
    fileprivate var link: URL? {
        switch self {
        case let page as CancelWayOpen: URL(string: page.url).flatMap { $0.scheme == "https" ? $0 : nil }
        case let mail as CancelWayMail: URL.mail(to: mail.to, subject: mail.subject, body: mail.body)
        default: nil
        }
    }
}

extension URL {
    /// 메일 앱에 써 둘 메일. 보내기는 사용자가 누른다. 안드로이드의 `Uri.encode`와 같은 글자만 그대로 둔다.
    static func mail(to address: String, subject: String, body: String) -> URL? {
        let plain = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-!.~'()*")
        guard let subject = subject.addingPercentEncoding(withAllowedCharacters: plain),
              let body = body.addingPercentEncoding(withAllowedCharacters: plain) else { return nil }
        return URL(string: "mailto:\(address)?subject=\(subject)&body=\(body)")
    }
}
