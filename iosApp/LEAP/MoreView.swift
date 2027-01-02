import SwiftUI

/// 내 정보 탭. 둘러보기, 설정, 화면 모드, 앱 정보를 모은다.
struct MoreView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router
    @Environment(Reminders.self) private var reminders

    var body: some View {
        Page {
            PageTitle("내 정보와 설정").titleLine()
            Panel(top: 8, bottom: 8) {
                if model.isExample {
                    Button {
                        Task {
                            await model.resumeLive()
                            router.reset()
                        }
                    } label: {
                        LineItem(title: "내 기록으로 돌아가기", note: "예시 모드 종료", mark: KindMark.storage.rawValue)
                    }
                    .buttonStyle(.press)
                }
                // 처음 안내가 말하는 두 줄이다. 카드에 가리지 않게 맨 위에 둔다.
                if !model.isExample { row("사용법", "하고 싶은 일마다 누를 곳", .guide, to: .manual).guidedRow("사용법") }
                row("체험 시나리오", example ?? "예시 내역으로 둘러보기", .sample, to: .scenarios).guidedRow("체험 시나리오")
                row("AI에게 묻기", "구독료와 다음 결제일 확인", .chat, to: .assistant)
                if !model.isExample {
                    row("자동 점검", "잔액과 결제일 알림, AI 처리 내역", .task, to: .moneyRules(""))
                }
                row("혜택", "예시로만 체험할 수 있어요", .gift, to: model.isExample ? .perks : .perksInfo)
                row("활동 기록", nil, .history, to: .log)
            }
            Panel(bottom: 8) {
                SectionTitle("설정").padding(.bottom, 6)
                // 앱에서 켰어도 휴대폰에서 막혀 있으면 울리지 않는다.
                let isRinging = reminders.isOn(model) && (model.isExample || reminders.access == .allowed)
                row("결제 알림", reminders.summary(model), .bell, value: isRinging ? "켬" : "끔", to: .reminders)
                if !model.isExample { row("데이터 관리", "백업, 되살리기, 모두 지우기", .storage, to: .data) }
                row("개인정보 보호", nil, .lock, to: .privacy)
            }
            Panel {
                SectionTitle("화면 모드").padding(.bottom, 4)
                ForEach(DisplayMode.allCases) { mode in
                    RadioRow(title: mode.title, isSelected: mode == Theme.shared.mode) { Theme.shared.mode = mode }
                }
            }
            Panel(bottom: 20) {
                SectionTitle("앱 정보").padding(.bottom, 6)
                row("오픈소스 라이선스", nil, nil, to: .licenses)
                // 문의할 때 알려 줄 수 있어야 한다.
                LineItem(title: "버전", value: version, ending: .none)
                // 이름이나 허락받은 로고를 써도 제휴로 보이지 않게 한다. 근거는 docs/brand-services.md에 있다.
                Note("앱에 나오는 서비스 이름과 상표는 각 회사의 것이에요. LEAP은 이 회사들과 제휴하지 않았어요.").padding(.top, 8)
            }
        }
        .brandBar()
    }

    private var example: String? { LedgerModel.examples.first { $0.id == model.scenario }?.title }
    private var version: String { Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "" }

    private func row(_ title: String, _ note: String?, _ mark: KindMark?, value: String? = nil, to screen: Screen) -> some View {
        Button { router.open(screen) } label: { LineItem(title: title, note: note, value: value, mark: mark?.rawValue) }
            .buttonStyle(.press)
    }
}

/// 앱을 켠 뒤에 바꾼 일.
struct ActivityLog: View {
    @Environment(LedgerModel.self) private var model

    var body: some View {
        Page(isQuiet: true) {
            PageTitle("앱을 켠 뒤에 한 일이에요")
            if !model.isExample { Note("앱을 닫으면 이 목록은 비워지고, 저장한 기록은 그대로 남아요.") }
            if model.events.isEmpty {
                Note(model.isExample
                    ? "아직 활동이 없어요. 해지 신청을 기록하거나 혜택 서류를 체크하면 여기에 표시돼요."
                    : "아직 활동이 없어요. 정기지출을 등록하거나 해지 신청을 기록하면 여기에 표시돼요.")
            } else {
                Note("최근 활동부터 보여 드려요.")
                VStack(alignment: .leading, spacing: 24) {
                    ForEach(Array(model.events.enumerated()), id: \.offset) { _, event in
                        HStack(alignment: .top, spacing: 12) {
                            Circle().fill(Palette.blue).frame(width: 7, height: 7).padding(.top, 9)
                            Text(event).textStyle(.body)
                        }
                    }
                }
                .padding(.top, 12)
            }
        }
        .barTitle("활동 기록")
    }
}

/// 무엇을 어디에 두는지. 지금 아이폰 앱에서 사실인 것만 적는다.
struct PrivacyView: View {
    @Environment(LedgerModel.self) private var model
    @Environment(Router.self) private var router

    var body: some View {
        Page(isQuiet: true) {
            PageTitle("내 기록은 이렇게 지켜요").padding(.bottom, 12)
            VStack(alignment: .leading, spacing: 20) {
                if model.isExample {
                    section("예시 데이터로 체험해요", "구독과 결제 내역은 모두 예시예요. 은행이나 카드 계정을 연결하지 않고 문자나 메신저도 읽지 않아요.")
                    section("기기 안에서만 처리해요", "체험 기록과 설정은 앱을 실행하는 동안만 유지돼요. 앱이 완전히 종료되면 사라져요.")
                    section("직접 열거나 복사할 때", "공식 링크는 실제 사이트로 연결돼요. 복사한 문의 문구와 해지 요청 문구는 이 아이폰의 클립보드에만 두고 10분 뒤에 지워요.")
                    section("직접 초기화할 수 있어요", "체험 시나리오를 다시 시작하면 화면 모드를 제외하고 모든 체험 기록과 설정을 초기화해요.")
                    Button("시나리오 선택하기") { router.open(.scenarios) }.buttonStyle(.secondary)
                } else {
                    section("저장한 내역은 이 기기에서만 사용해요", "직접 입력한 정기지출과 입출금 일정, 자산, 목표와 해지 기록, 점검, 공간과 보관한 계획은 이 아이폰에만 저장해요. 휴대폰에 암호를 설정했다면 잠근 동안에는 기록 파일을 열 수 없어요. 계좌를 연결하거나 실제 결제를 조회하지 않아요.")
                    section("다른 앱의 알림은 읽지 않아요", "결제 알림, 문자와 메일을 스스로 읽지 않아요.")
                    section("자동 점검은 이 아이폰에서만 해요", "승인한 조건과 최근 실행일은 규칙을 지우면 함께 사라져요. 예시 찾기를 켜면 문장을 해석하지 못할 때 아이폰의 AI가 입력문과 예시만 보고 하나를 골라요. 외부 AI에는 보내지 않아요.")
                    section("붙여 넣은 결제 문구는 저장하지 않아요", "결제처와 금액, 날짜와 주기를 읽는 데만 쓰고, 확인해서 저장한 항목만 남겨요. 클립보드는 붙여 넣기 단추를 누를 때만 읽어요.")
                    section("AI 대화는 저장하지 않아요", "기기에서 질문의 주제를 이어서 해석해요. 직접 보관한 계산 요약과 기준일은 공간에서 지울 수 있어요. 문의 초안은 정해진 두 문안 중에서 선택해요. 복사한 초안과 해지 요청 문구는 이 아이폰의 클립보드에만 두고 10분 뒤에 지워요.")
                    VStack(alignment: .leading, spacing: 0) {
                        section("기록 삭제", "기록을 열어 하나씩 지우거나 한 번에 모두 지울 수 있어요. 앱을 삭제하면 직접 만든 백업 파일이 없는 한 되살릴 수 없어요.")
                        row("데이터 관리", .storage, to: .data)
                    }
                    row("개인정보 처리방침", .lock, to: .policy)
                }
            }
        }
        .barTitle("개인정보 보호")
    }

    private func section(_ title: String, _ note: String) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionTitle(title)
            Note(note)
        }
    }

    private func row(_ title: String, _ mark: KindMark, to screen: Screen) -> some View {
        Button { router.open(screen) } label: { LineItem(title: title, mark: mark.rawValue) }
            .buttonStyle(.press)
    }
}

// MARK: 처리방침

/// 처리방침의 한 덩어리. `privacy-policy.md`에 쓰는 표기만 읽으며 범용 마크다운 해석기가 아니다.
enum PolicyBlock: Equatable {
    case heading(String, isMain: Bool)
    case notice(String)
    case body(String)
    case item(mark: String, text: String)
    /// 표의 한 줄. 휴대폰에서는 네 칸짜리 표를 읽을 수 없으므로 첫 칸을 제목으로 삼아 풀어 쓴다.
    case entry(title: String, fields: [String])

    static func blocks(_ markdown: String) -> [PolicyBlock] {
        var columns: [String]?
        return markdown.split(whereSeparator: \.isNewline).compactMap { raw in
            let line = raw.trimmingCharacters(in: .whitespaces)
            guard line.hasPrefix("|") else {
                columns = nil
                return block(line)
            }
            let cells = line.split(separator: "|").map { $0.trimmingCharacters(in: .whitespaces) }
            guard let names = columns else {
                columns = cells
                return nil
            }
            guard let title = cells.first, !cells.allSatisfy({ $0.wholeMatch(of: /:?-+:?/) != nil }) else { return nil }
            // 두 칸짜리 표는 제목과 내용만으로 뜻이 통한다.
            let fields = zip(names, cells).dropFirst().map { names.count == 2 ? $1 : "**\($0)** \($1)" }
            return .entry(title: title, fields: fields)
        }
    }

    private static func block(_ line: String) -> PolicyBlock? {
        if line.isEmpty { return nil }
        if line.hasPrefix("# ") { return .heading(String(line.dropFirst(2)), isMain: true) }
        if line.hasPrefix("## ") { return .heading(String(line.dropFirst(3)), isMain: false) }
        if line.hasPrefix("> ") { return .notice(String(line.dropFirst(2))) }
        if line.hasPrefix("- ") { return .item(mark: "•", text: String(line.dropFirst(2))) }
        if let match = line.wholeMatch(of: /([0-9]+\.) (.+)/) { return .item(mark: String(match.1), text: String(match.2)) }
        return .body(line)
    }

    /// 굵게 쓸 곳을 나눈 글. 홀수 번째 조각이 굵다.
    static func parts(_ text: String) -> [String] { text.components(separatedBy: "**") }
}

/// 처리방침 전문. 공개하기 전의 초안이라는 말과 채우지 않은 자리도 그대로 보여 준다.
struct PolicyView: View {
    var body: some View {
        Page(isQuiet: true) {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(Array(PolicyBlock.blocks(Self.text).enumerated()), id: \.offset) { PolicyRow(block: $1) }
            }
            .textSelection(.enabled)
        }
        .barTitle("개인정보 처리방침")
    }

    static var text: String {
        Bundle.main.url(forResource: "privacy-policy", withExtension: "md").flatMap { try? String(contentsOf: $0, encoding: .utf8) } ?? ""
    }
}

private struct PolicyRow: View {
    let block: PolicyBlock

    var body: some View {
        switch block {
        case .heading(let title, isMain: true): PageTitle(title)
        case .heading(let title, isMain: false): SectionTitle(title).padding(.top, 28)
        case .notice(let text): styled(text, Palette.danger).padding(.top, 14)
        case .body(let text): styled(text).padding(.top, 12)
        case .item(let mark, let text):
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(mark).textStyle(.label, Palette.muted, .regular)
                styled(text)
            }
            .accessibilityElement(children: .combine)
            .padding(.top, 8)
        case .entry(let title, let fields):
            VStack(alignment: .leading, spacing: 4) {
                Text(title).textStyle(.label)
                ForEach(Array(fields.enumerated()), id: \.offset) { styled($1) }
            }
            .accessibilityElement(children: .combine)
            .padding(.top, 16)
        }
    }

    private func styled(_ text: String, _ color: Color = Palette.ink) -> some View {
        PolicyBlock.parts(text).enumerated().reduce(Text(verbatim: "")) { whole, part in
            let next = Text(verbatim: part.element)
            // `label`과 같은 크기의 굵은 글씨.
            return Text("\(whole)\(part.offset.isMultiple(of: 2) ? next : next.font(.custom(Pretendard.bold.face, size: 15, relativeTo: .subheadline)))")
        }
        .textStyle(.label, color, .regular)
    }
}
