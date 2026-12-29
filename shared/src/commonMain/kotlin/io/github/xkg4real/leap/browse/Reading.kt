package io.github.xkg4real.leap.browse

import io.github.xkg4real.leap.agent.sentences
import io.github.xkg4real.leap.date.LocalDate

// ---- 어디에 있는지 ----

private val hostname = Regex("([a-z0-9-]+(?:\\.[a-z0-9-]+)+)(?::[0-9]{1,5})?")

/** https가 아니거나 계정 이름이 섞인 주소는 null이다. "example.com:x@evil.example"을 example.com으로 읽지 않는다. */
internal val PageView.host: String? get() =
    if (!url.startsWith("https://", ignoreCase = true)) null
    else hostname.matchEntire(url.drop(8).takeWhile { it !in "/?#\\" }.lowercase())?.groupValues?.get(1)

/** 물음표와 우물 정 뒤는 뺀다. 누구인지 알려 주는 값이 들어 있을 수 있다. */
private val PageView.path get() = url.drop(8).dropWhile { it !in "/?#\\" }.takeWhile { it !in "?#" }

internal val PageView.place get() = host.orEmpty() + path

internal fun String.within(domain: String) = domain.lowercase().let { this == it || endsWith(".$it") }

// ---- 비서가 보면 안 되는 화면 ----

private val loginPaths = listOf("login", "log-in", "log_in", "signin", "sign-in", "sign_in", "logon", "authorize", "auth")
private val loginHosts = setOf("login", "signin", "auth", "accounts", "account", "nid", "sso", "id", "kauth", "appleid", "idp")
private val loginTitle = Regex("(?:.{0,20} )?(?:로그인|로그인하기|로그인 ?해 ?주세요|로그인하세요|로그인이 ?필요(?:합니다|해요)|sign ?in|log ?in)|(?:sign|log) ?in (?:to|with) .{1,40}|welcome back", RegexOption.IGNORE_CASE)
private val loginWay = Regex(".{1,20}로 ?(?:로그인|시작하기|계속하기)|(?:sign|log) ?in with .{1,20}|continue with (?:google|apple|facebook|microsoft|kakao|naver|email|github|x|line)", RegexOption.IGNORE_CASE)

/** 비밀번호 칸이 있거나, 로그인이라고 적힌 화면에 적는 칸이나 "카카오로 로그인"이 있다. 다른 화면의 "로그인" 링크는 아니다. */
internal fun PageView.asksLogin(): Boolean {
    if (items.any { it.role == PageRole.PASSWORD }) return true
    val ways = items.count { (it.role == PageRole.BUTTON || it.role == PageRole.LINK) && loginWay.matches(it.text.clean()) }
    val named = path.lowercase().split('/').any { it.substringBefore('.') in loginPaths } ||
        title.split('|', '-', '–', '·', ':').any { loginTitle.matches(it.clean().trim()) } ||
        items.any { it.role == PageRole.HEADING && loginTitle.matches(it.text.clean().trimEnd('.', '!')) }
    return ways >= 2 || named && (ways > 0 || items.any { it.role == PageRole.FIELD || it.role == PageRole.FRAME })
}

internal val String.loginHost get() = substringBefore('.') in loginHosts

internal val robot = listOf("captcha", "캡차", "challenge", "turnstile", "로봇이아닙니다", "로봇이아니", "사람인지확인", "사람임을확인", "자동입력방지", "보안문자", "notarobot", "arearobot", "youarehuman", "youreahuman", "checkingyourbrowser")
private val identity = listOf("본인인증", "본인확인", "휴대폰인증", "휴대전화인증", "인증번호", "인증코드", "2단계인증", "이단계인증", "추가인증", "간편인증", "공동인증서", "verificationcode", "verifyityou", "verifyitsyou", "verifyyouridentity",
    "twofactor", "2stepverification", "twostepverification", "onetimecode", "onetimepassword", "securitycode", "authenticationcode", "6digitcode")
/** 본인인증 회사의 틀은 이름만 적혀 있다. */
private val identityFrames = listOf("nice", "kcb", "kmc", "danal", "다날", "mobileok", "드림시큐리티", "verify", "auth", "인증")

/** 사람 확인이나 본인인증이라고 알려 주는 글. 없으면 null이다. */
internal fun PageView.verifies(): String? {
    val asks = items.any { it.role == PageRole.FIELD || it.role == PageRole.FRAME }
    return items.firstOrNull { item ->
        val text = item.text.letters()
        when (item.role) {
            PageRole.FRAME -> (robot + identity + identityFrames).any { it in text }
            PageRole.FIELD -> (robot + identity).any { it in text }
            PageRole.CHECK -> robot.any { it in text }
            PageRole.HEADING -> robot.any { it in text } || asks && identity.any { it in text }
            PageRole.TEXT -> text.length <= 60 && robot.any { it in text }
            else -> false
        }
    }?.text?.clean()
}

private val common = setOf("the", "your", "you", "and", "with", "my", "this", "from", "cancel", "account", "billing", "change", "current", "manage", "settings", "subscription")

/** 한국어나 영어 화면인지. 모르는 말의 단추는 해지인지 구매인지 가를 수 없다. */
internal fun PageView.readable(): Boolean {
    val text = items.joinToString(" ") { it.text }
    val letters = text.filter { it.isLetter() }
    val hangul = letters.count { it in '가'..'힣' }
    if (hangul * 10 >= letters.length) return true
    if (letters.count { it in 'A'..'\u024F' } * 5 < letters.length * 4) return false
    val words = text.lowercase().split(' ', '\n').filter { it.isNotEmpty() }
    return words.size < 12 || words.any { it in common }
}

// ---- 비서에게 주는 글 ----

private const val MAX_TEXT = 10_000
private const val MAX_ITEM = 300
/** 이 이름 바로 뒤는 사람을 가리킨다. "users/johnsmith". */
private val people = setOf("user", "users", "u", "member", "members", "profile", "profiles", "people")
private val subject = listOf("해지", "취소", "구독", "멤버십", "이용권", "요금제", "플랜", "결제", "계정", "내 정보", "마이", "설정", "관리", "종료", "만료", "갱신", "위약금", "환불", "cancel", "subscri", "member", "plan", "billing", "account", "setting", "manage", "renew", "expire", "refund")

private val PageRole.label get() = when (this) {
    PageRole.HEADING -> "제목"
    PageRole.TEXT -> "글"
    PageRole.BUTTON -> "단추"
    PageRole.LINK -> "링크"
    PageRole.CHECK -> "체크"
    PageRole.RADIO -> "하나 고르기"
    PageRole.OPTION -> "선택지"
    PageRole.FIELD -> "적는 칸"
    PageRole.PASSWORD -> "비밀번호 칸"
    PageRole.FRAME -> "다른 사이트의 틀"
}
internal val PageRole.pressed get() = this in setOf(PageRole.BUTTON, PageRole.LINK, PageRole.CHECK, PageRole.RADIO, PageRole.OPTION)

internal fun String.clip(length: Int) = if (this.length <= length) this else take(length - 1) + "…"

/** 비서에게 보내는 화면. 가린 글만 담는다. 글 안의 따옴표와 줄바꿈으로 다른 단추를 지어내지 못하게 한다. */
internal fun PageView.tell(veil: Veil, acts: Acts): String {
    val texts = veil.cover(items)
    val lines = items.mapIndexed { at, item ->
        val marks = listOfNotNull(
            when (item.checked) { true -> "켜짐"; false -> "꺼짐"; null -> null }, "지금은 누를 수 없음".takeIf { !item.enabled },
            "막힘".takeIf { item.role.pressed && acts.of(item) == Act.NEVER })
        "[${item.ref}] ${item.role.label} \"${texts[at].replace('"', '\'').clip(MAX_ITEM)}\"" + if (marks.isEmpty()) "" else marks.joinToString(", ", " (", ")")
    }
    val kept = if (lines.sumOf { it.length + 1 } <= MAX_TEXT) lines.indices.toSet() else buildSet {
        var room = MAX_TEXT
        // 해지와 관계있는 것, 제목과 단추, 나머지 글의 차례로 남긴다.
        for (at in lines.indices.sortedBy { rank(items[it], texts[it]) }) {
            room -= lines[at].length + 1
            if (room < 0) break
            add(at)
        }
    }
    val parts = path.split('/')
    val route = parts.mapIndexed { at, part -> if (part.length <= 30 && part.none { it == '%' || it == '@' } && parts.getOrNull(at - 1)?.lowercase() !in people && veil.cover(part) == part) part else "····" }.joinToString("/")
    return listOfNotNull(
        "주소: ${host.orEmpty()}$route", lines.filterIndexed { at, _ -> at in kept }.joinToString("\n"),
        "길어서 ${lines.size - kept.size}개를 뺐어요.".takeIf { kept.size < lines.size }, if (more) "아래로 더 내릴 수 있어요." else "화면의 끝이에요.",
    ).joinToString("\n")
}

private fun rank(item: PageItem, text: String): Int {
    val near = text.lowercase().let { said -> subject.any { it in said } }
    return when {
        near && (item.role.pressed || act(text) == Act.CANCELS) -> 0
        near || risks(text).isNotEmpty() || item.role == PageRole.HEADING || dated(text) -> 1
        item.role.pressed -> 2
        else -> 3
    }
}

// ---- 승인할 때 보여 줄 것 ----

private const val MAX_WARNINGS = 5
private const val MAX_LINE = 120

private enum class Risk { PENALTY, NO_REFUND, AT_ONCE, DATA_LOSS }

private val penalty = Regex("위약금|해지수수료|해지비용|조기해지금|(?:중도|조기)해지(?:수수료|금)|수수료[가를]?(?:발생|부과|청구)|반환금|할인(?:받은)?금액.{0,16}(?:청구|반환|돌려)|(?:남은|잔여)[가-힣]{0,8}(?:요금|이용료)[가-힣0-9]{0,12}(?:청구|결제|부과)|cancellation(?:fee|charge)|termination(?:fee|charge)|chargeda[0-9]+fee|penalty")
private val noPenalty = Regex("(?:위약금|수수료|비용)[은이도을]?(?:없|0원|면제|발생하지않|부과되지않|부과하지않|청구되지않|내지않아도)|(?:no|without|zero)(?:a|any)?(?:early)?(?:cancellationfee|terminationfee|penalty)")
private val noRefund = Regex("환[불급](?:[이은을도]|금은|금이)?(?:되지않|안(?!내)|불가|어렵|받을수없|받으실수없|해드리지않|하지않|제공되지않|대상이아|없)|돌려(?:드리지않|주지않|받지못|받을수없|받으실수없)|nonrefundable|norefund|notrefundable|not(?:be|receive|get|eligiblefor)?(?:a|any)?refund|refundsarenot|dont(?:offer|give|provide|issue)[a-z]{0,8}refund|wontbe?(?:get|receive)?(?:a|any)?refund")
private val atOnce = Regex("(?:즉시|바로|곧바로)[가-힣]{0,12}(?:해지|취소|종료|중단|만료|정지|끝나|사라|이용(?:이|할수|하실수)?(?:없|불가)|볼수없)|남은(?:이용)?기간[가-힣]{0,6}(?:이용할수없|사라|소멸)|immediately|rightaway|instantly|effectivetoday|loseaccesstoday")
private val dataLoss = Regex("(?:삭제|소멸|초기화|파기)(?:[됩되돼될]|예정|하|처리)|복[구원](?:할수없|되지않|불가|하실수없)|되돌릴수없|지워[지져집진]|(?:포인트|적립금|쿠폰|마일리지)[가-힣]{0,8}(?:사라|없어|쓸수없)|(?:자료|데이터|기록|파일|사진|목록|작품|책|보관함[가-힣]{0,8}|저장한[가-힣]{0,8})[이가은는도을를에]?[가-힣]{0,8}(?:사라|잃|삭제)|" +
    "be(?:deleted|removed)|permanently|erased|forfeit|lose(?:all)?(?:your|the)?[a-z]{0,20}(?:data|files|photos|history|library|content|projects|work|storage)|cannotberecovered|cantberecovered")
private val noLoss = Regex("(?:삭제|소멸|초기화)되지않|not(?:be)?(?:deleted|erased)|wontbedeleted")

private fun risks(text: String): List<Risk> {
    val said = text.letters()
    // "위약금 안내"는 안내로 가는 이름이다.
    if (said.length <= 12 && (said.endsWith("안내") || said.endsWith("보기") || said.endsWith("정책"))) return emptyList()
    // 없다는 말을 빼고 본다. "7일 안에는 위약금이 없지만 이후에는 위약금 30%"에는 위약금이 있다.
    return listOfNotNull(
        Risk.PENALTY.takeIf { penalty.containsMatchIn(noPenalty.replace(said, "")) }, Risk.NO_REFUND.takeIf { noRefund.containsMatchIn(said) },
        Risk.AT_ONCE.takeIf { atOnce.containsMatchIn(said) }, Risk.DATA_LOSS.takeIf { dataLoss.containsMatchIn(noLoss.replace(said, "")) })
}

private val money = Regex("[0-9][0-9,.]*[0-9]|[0-9]")

/** 해지하기 전에 알아야 할 말. 열쇠는 종류와 위약금의 금액이라, 같은 말을 다르게 적은 것은 새것으로 보지 않는다. */
internal fun warnings(lines: List<String>): Map<String, String> = buildMap {
    for (line in lines) for (sentence in line.clean().sentences()) for (risk in risks(sentence)) {
        val sum = if (risk == Risk.PENALTY) money.findAll(sentence).joinToString(" ") { it.value } else ""
        val key = "$risk $sum".trim()
        if (key !in this) put(key, sentence.clip(MAX_LINE))
    }
}

/** 위약금은 금액마다 하나씩이라 여러 줄이 될 수 있다. 나머지 종류가 밀려나지 않게 위약금을 줄인다. */
internal fun Map<String, String>.shown(): List<String> {
    val (fees, rest) = entries.partition { it.key.startsWith(Risk.PENALTY.name) }
    return (fees.take(MAX_WARNINGS - rest.size) + rest.sortedBy { (key, _) -> Risk.entries.indexOfFirst { it.name == key } }).map { it.value }.distinct()
}

private val short = Regex("(?:.{0,12}(?:위약금|수수료|결제일|종료일|만료일|해지일|이용 ?기간|까지|요금제|플랜|이용권|멤버십|상품|상품명)|(?:current |your |next )?(?:plan|membership|subscription|billing date|payment|fee|cancellation fee|ends|expires|end date|renewal date|renews)) ?:?", RegexOption.IGNORE_CASE)

/** 화면이 알려 주는 글. "위약금"과 "32,000원"처럼 이름과 값이 나뉜 것은 잇는다. */
internal fun PageView.lines(): List<String> {
    val told = items.filter { it.told || it.role == PageRole.CHECK || it.role == PageRole.RADIO }.map { it.text.clean() }.filter { it.isNotEmpty() }
    return told.mapIndexed { at, text -> if (at < told.lastIndex && short.matches(text) && told[at + 1].length <= 40) "${text.trimEnd(':', ' ')} ${told[at + 1]}" else text }
}

private val planLabel = Regex("(?:(?:현재|이용 ?중인|구독 ?중인|사용 ?중인|나의|내) ?)(?:요금제|플랜|이용권|멤버십|구독 ?상품|상품|구독)(?:[은는]? ?: ?|[은는]? )(?!관리|설정|정보|안내|내역|혜택)(.{1,40})|(?:요금제|플랜|이용권|상품명|구독 ?상품) ?: ?(.{1,40})|(?:current|your|my) (?:plan|subscription|membership)(?: is | ?: ?)(.{1,40})", RegexOption.IGNORE_CASE)
private val planName = Regex("(?:you(?:'|’)?re (?:on|subscribed to) (?:the )?)?([^.!?]{1,30} ?(?:요금제|플랜|멤버십|이용권|plan|membership))(?:[을를]? ?(?:이용|구독|사용) ?중(?:이에요|입니다|이세요)?)?[.!]?", RegexOption.IGNORE_CASE)

/** 단추에 가장 가까운 요금제의 이름. 여러 구독이 한 화면에 있으면 바로 위의 것이다. */
internal fun PageView.plan(before: Int): String? {
    val above = items.take(before).filter { it.told }.map { it.text.clean() }
    for (at in above.indices.reversed()) {
        val text = above[at]
        val labelled = planLabel.matchEntire(text)?.groupValues?.drop(1)?.firstOrNull { it.isNotBlank() }
        val name = labelled ?: if (at < above.lastIndex && short.matches(text) && (planLabel.matches("$text x"))) above[at + 1].takeIf { it.length <= 40 } else planName.matchEntire(text)?.groupValues?.get(1)
        if (name != null && act(name) == Act.PLAIN) return name.trim().trimEnd('.')
    }
    return null
}

/** 목록에서 이 단추가 딸린 구독. 같은 이름의 단추가 여럿일 때 어느 것을 누르는지 알려 준다. */
internal fun List<PageItem>.row(at: Int): String? {
    val told = take(at).takeLastWhile { it.told }
    return told.drop(maxOf(0, told.indexOfLast { it.role == PageRole.HEADING })).joinToString(" ") { it.text.clean() }.ifEmpty { null }
}

/** 이 단추가 화면마다 하나씩 있어도 목록인지. 아래에 붙어 있는 단추는 내리면 앞의 글만 달라지고, 목록의 단추는 제 글을 따라간다. */
internal fun List<List<PageItem>>.holdsMany(button: String): Boolean {
    fun List<PageItem>.spots() = indices.filter { this[it].role.pressed && this[it].text.letters() == button.letters() }
    fun same(one: String?, two: String?) = one == null || two == null || one.endsWith(two) || two.endsWith(one)
    val views = map { view -> view to view.spots().map { it to view.row(it)?.untimed() } }.filter { it.second.isNotEmpty() }
    // 화면 끝에서 잘린 같은 줄은 하나로 본다.
    if (views.any { (_, rows) -> rows.any { one -> rows.any { !same(one.second, it.second) } } }) return true
    return views.zipWithNext().any { (above, under) ->
        val (at, row) = above.second.last()
        val last = above.first.take(at).lastOrNull { it.told }?.text
        val (to, next) = under.second.first()
        val moved = under.first.take(to).indexOfLast { it.told && it.text == last }
        !same(row, next) && !(moved >= 0 && under.first.subList(moved + 1, to).any { it.told })
    }
}

private val clock = Regex("(?<![0-9])[0-9]{1,2}(?:(?: : |:)[0-5][0-9]){1,2}(?![0-9]|[,.:][0-9])|(?:[0-9]{1,2} ?분 ?)?[0-9]{1,3} ?초(?=$|[^가-힣]|[가는를에만]|뒤|후|안|남|동안)|" +
    "[0-9]{1,2} ?min(?:ute)?s? ?[0-9]{1,2} ?s(?:ec(?:ond)?s?)?(?![a-z])|[0-9]{1,3} ?sec(?:ond)?s?(?![a-z])", RegexOption.IGNORE_CASE)

/** 저절로 흐르는 시간을 뺀 글. 남은 시간만 다른 줄은 같은 줄이다. 금액과 날짜는 남긴다. */
internal fun String.untimed() = replace(clock, "")

private val bare = Regex("(?:(?:구독|멤버십|이용권) ?)?(?:해지|취소)(?:하기)?|cancel(?: (?:your )?(?:subscription|membership|plan))?", RegexOption.IGNORE_CASE)

/** 승인 창에 보일 구독의 이름. ‘해지’라고만 적힌 제목은 이름이 아니다. */
internal fun String.named(): String? = bare.find(this)?.takeIf { it.range.first == 0 && (it.value.length == length || this[it.value.length] == ' ') }.let { if (it == null) this else drop(it.value.length).trim().ifEmpty { null } }

/** 할인이 끝나는 날은 구독이 끝나는 날이 아니다. */
private val event = Regex("할인|이벤트|쿠폰|특가|프로모션|offer|sale|discount|promo")
private val ending = Regex("까지|종료|만료|끝나|until|ends?(?![a-z])|ending|expires?|expiration")
private val billing = Regex("다음 ?결제|다음 ?청구|갱신|renews?|next (?:billing|payment|charge)")

/** 언제까지 쓸 수 있는지 적힌 글. 없으면 다음 결제일이 적힌 글이다. */
internal fun ends(lines: List<String>): String? = lines.flatMap { it.sentences() }.filter { dated(it) && !event.containsMatchIn(it.lowercase()) }.let { sentences ->
    listOf(ending, billing).firstNotNullOfOrNull { cue -> sentences.find { cue.containsMatchIn(it.lowercase()) } }
}?.clip(MAX_LINE)

// ---- 해지됐는지 ----

/** 끝났다고 풀어 쓴 말. */
private val done = Regex("해지(?:[가이를]|신청이|신청을|신청|예약이|예약|요청이|요청|처리가|처리|접수가|접수)?(?:정상적으로|성공적으로|정상)?(?:완료)?(?:되었|됐|접수되었|접수됐|접수했|처리되었|처리됐|했|하였|하셨|된상태)|" +
    "(?:(?:구독|멤버십|이용권|정기결제|자동결제|자동갱신|요금제|플랜)[이가을를]?(?:정상적으로)?(?:취소|해제|중단|종료)|취소)[가이]?(?:완료)?(?:되었|됐|된상태|했|하였|하셨)|(?:갱신|결제|청구)[이가]?(?:꺼졌|꺼져)|" +
    "(?:^| )(?:has|have|was|were|is|are|been|you|youve|weve)(?: now| been| successfully| already){0,3} (?:cancell?ed|unsubscribed)(?: |$)|cancellation (?:is|was|has been) (?:confirmed|complete|completed|successful|scheduled|processed|received)|" +
    "(?:auto ?renew(?:al)?|recurring billing) (?:is |was |has been )?(?:now )?(?:turned )?(?:off|disabled|cancell?ed)|(?:will not|wont) (?:auto ?)?renew")
/** 끝났다는 짧은 이름. "03 해지 완료"처럼 다음 단계의 이름으로도 적히므로, 제목이 아니면 갈 길이 남은 화면에서는 믿지 않는다. */
private val named = Regex("해지(?:신청|처리|접수|예약)?(?:완료|됨)|취소(?:완료|됨)|(?:갱신|결제|청구)(?:꺼짐|해제됨|안함)|(?:^| )(?:subscription|membership|plan) (?:now |successfully |already )?cancell?ed$|^cancell?ed(?: access| on|$)|^cancellation (?:confirmed|complete|completed|successful|scheduled|processed|received)")
/** 끝날 것이라는 말. 해지하기 전의 화면에도 적히므로 해지 단추가 남아 있으면 믿지 않는다. */
private val due = Regex("(?:종료|만료|해지|취소)(?:가)?(?:될)?예정|(?:종료|만료|해지|취소)(?:됩니다|돼요|될거)|(?:갱신|결제|청구)되지않|will end |ends on |expires on |will expire|will be cancell?ed|set to cancel|not be (?:charged|billed)|no longer be (?:charged|billed)|wont be (?:charged|billed)")
private val unsure = Regex("(?:해지|취소|완료|종료|처리|접수)된(?! ?상태(?:[입이예]|$))|(?:해지|취소|종료)[가-힣]{0,6}(?:었|였|됐|했)(?:을|다면|던|더라도|으면|다는|는지|는데)|꺼졌을|(?:이전|지난)(?:구독|멤버십|이용권)|니다라는|완료까지|(?:[되하할시신]|받으)면|경우|려면|기전|완료되지|되지않았|하지않았|못했|못하|실패|오류|까요|니까|나요|방법|[다라]고|세요$|십시오$|(?:해지|취소|종료|완료)(?:[시후]|하신뒤|한뒤|하고나)|" +
    "^to |^have you |(?:^| )(?:previous|who|if|when|once|before|unless|after|until you|(?:how|want|wish|like|need|trying) to|not cancell?ed|not been|not yet|unable|failed|could not|couldnt|cannot|cant|would you|do you|are you sure|can be|say|tell|reply|answer) ")

private fun String.plainWords() = lowercase().replace("'", "").replace("’", "").map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("").clean().trim()

private fun Regex.says(sentence: String) = containsMatchIn(sentence.letters()) || containsMatchIn(sentence.plainWords())

/** 해지를 알려 주는 곳으로 가는 이름. "안내를 확인했고 해지할게요"는 아니다. */
internal val guidance = Regex("(?:안내|방법|도움말|문의|정책|내역|사유)(?: ?보기)?$|[?]|어떻게|policy|help|^how|faq|reason", RegexOption.IGNORE_CASE)

private fun sure(sentence: String) = '?' !in sentence && sentence.length <= MAX_LINE && !unsure.says(sentence)

/** 이미 해지됐다는 말. */
internal fun String.settled() = sure(this) && (done.says(this) || named.says(this))

/** 해지됐다고 풀어 쓴 문장이나 제목. 화면에 다른 단추가 남아 있어도 믿는다. */
internal fun PageView.proves(sentence: String) = sure(sentence) && (done.says(sentence) || named.says(sentence) && items.any { it.role == PageRole.HEADING && it.text.clean() == sentence })

/** 해지됐거나 끝날 날이 정해졌다는 말인지. 묻는 말이나 "해지하면"은 아니다. */
internal fun PageView.confirms(sentence: String) = proves(sentence) || sure(sentence) && (named.says(sentence) || due.says(sentence)) && !Acts(this).ahead

/** 화면에 적힌 문장과 비서에게 보인 모습. */
internal class Line(val raw: String, val shown: String)

internal fun PageView.told(veil: Veil): List<Line> {
    veil.learn(items)
    return items.filter { it.told }.flatMap { it.text.clean().sentences() }.map { Line(it, veil.cover(it)) }
}

/** 비서가 옮긴 글이 실제로 적힌 곳마다, 거기에 걸친 문장들. */
internal fun List<Line>.quoted(words: String): Sequence<List<String>> {
    val letters = map { it.shown.letters() }
    val all = letters.joinToString("")
    val wanted = words.letters()
    if (wanted.isEmpty()) return emptySequence()
    return generateSequence(all.indexOf(wanted)) { all.indexOf(wanted, it + 1) }.takeWhile { it >= 0 }.map { from ->
        var at = 0
        filterIndexed { index, _ -> (at < from + wanted.length && at + letters[index].length > from).also { at += letters[index].length } }.map { it.raw }
    }
}

// ---- 날짜 ----

private const val MONTHS = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
private val yearFirst = Regex("(?<![0-9])((?:20)?[0-9]{2}) ?[-./년] ?([0-9]{1,2}) ?[-./월] ?([0-9]{1,2})(?![0-9])")
private val yearLast = Regex("(?<![0-9])([0-9]{1,2})[-./]([0-9]{1,2})[-./](20[0-9]{2})(?![0-9])")
private val monthDay = Regex("(?<![0-9])([0-9]{1,2})월 ?([0-9]{1,2})일")
private val englishMonth = Regex("(?<![a-z])($MONTHS)[a-z]*\\.? ([0-9]{1,2})(?:st|nd|rd|th)?(?:,? (20[0-9]{2}))?(?![0-9])", RegexOption.IGNORE_CASE)
private val englishDay = Regex("(?<![0-9])([0-9]{1,2})(?:st|nd|rd|th)? ($MONTHS)[a-z]*\\.?(?:,? (20[0-9]{2}))?(?![0-9])", RegexOption.IGNORE_CASE)

private fun dated(text: String) = listOf(yearFirst, yearLast, monthDay, englishMonth, englishDay).any { it.containsMatchIn(text) }

/** 비서가 적은 "2027-01-05". 없는 날짜면 null이다. */
internal fun dayOf(text: String): LocalDate? = yearFirst.matchEntire(text.trim())?.destructured?.let { (year, month, day) ->
    runCatching { LocalDate.of(year.toInt(), month.toInt(), day.toInt()) }.getOrNull()
}

/** [day]가 이 글에 적혀 있는지. 연도를 적지 않은 글은 [today]에서 한 해 안의 날짜로 본다. */
internal fun String.shows(day: LocalDate, today: LocalDate): Boolean {
    val near = day.toEpochDay() - today.toEpochDay() in -366..366
    fun same(year: String, month: Int?, date: String) = month == day.monthValue && date.toInt() == day.dayOfMonth && (if (year.isEmpty()) near else year.toInt() % 100 == day.year % 100)
    fun month(name: String) = MONTHS.split('|').indexOf(name.lowercase()) + 1
    val text = clean()
    return yearFirst.findAll(text).any { it.destructured.let { (year, month, date) -> same(year, month.toInt(), date) } } ||
        // 달과 날의 차례는 나라마다 다르다.
        yearLast.findAll(text).any { it.destructured.let { (first, second, year) -> same(year, first.toInt(), second) || same(year, second.toInt(), first) } } ||
        monthDay.findAll(text).any { it.destructured.let { (month, date) -> same("", month.toInt(), date) && !yearFirst.containsMatchIn(text.substring(0, it.range.last + 1).takeLast(16)) } } ||
        englishMonth.findAll(text).any { it.destructured.let { (month, date, year) -> same(year, month(month), date) } } ||
        englishDay.findAll(text).any { it.destructured.let { (date, month, year) -> same(year, month(month), date) } }
}
