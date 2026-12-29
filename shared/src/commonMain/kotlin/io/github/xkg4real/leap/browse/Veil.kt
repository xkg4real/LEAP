package io.github.xkg4real.leap.browse

import io.github.xkg4real.leap.automation.maskedPerson

private const val HIDDEN = "[가림]"
private const val NAME = "[이름]"
private const val NUMBER = "[번호]"

private val unseen = setOf(CharCategory.FORMAT, CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK)

/** 전각 글자를 반각으로 바꾸고 보이지 않는 글자와 글자에 덧그린 선을 뺀다. 숨긴 글자로 숫자나 단추의 이름을 끊어 놓지 못하게 한다. */
internal fun String.clean(): String = buildString {
    for (raw in this@clean) {
        val char = if (raw in '！'..'～') raw - 0xfee0 else raw
        if (char.isWhitespace() || char.category == CharCategory.CONTROL) { if (isNotEmpty() && last() != ' ') append(' ') }
        else if (char.category !in unseen) append(char)
    }
}.trimEnd()

private val Char.hangul get() = this in '가'..'힣'
private val Char.latin get() = this in 'a'..'z' || this in 'A'..'Z'

/** 이름 뒤에 이어지는 말. "홍길동의"는 홍길동이고 "지우기"는 지우가 아니다. */
private val tails = listOf("님", "의", "은", "는", "이", "가", "을", "를", "에", "께", "과", "와", "도", "씨", "고객", "회원")

/** 부르는 말이지 사람의 이름이 아닌 것. */
private val roles = listOf("고객", "회원", "사용자", "이용자", "구독자", "가입자", "멤버", "선생", "사장", "손", "담당자", "판매자", "부모", "여러분")

private const val SURNAMES = "김이박최정강조윤장임한오서신권황안송류전홍고문양손배백허유남심노하곽성차주우구민진지엄채원천방공현함변염추도"
/** 성씨로 시작하지만 해지 화면에 흔히 나오는 말의 앞부분. 가리면 화면의 뜻이 사라진다. */
private val commons = listOf(
    "이용", "이미", "이제", "이번", "이후", "이전", "이런", "이메", "이벤", "이름", "이상", "구독", "구매", "유료", "유지", "유의", "유효", "신규", "신청", "신용", "정기", "정말", "정보", "정상", "정책", "우리",
    "최근", "최대", "최신", "최고", "현재", "지금", "지난", "지원", "전체", "전국", "전화", "연간", "주문", "주요", "주소", "주의", "한정", "한국", "한달", "한도", "안내", "안녕", "안전", "남은", "문의", "배송", "방문",
    "방법", "방금", "변경", "성인", "오늘", "원래", "원하", "임시", "장기", "장바", "진행", "차단", "하나", "하지", "하루", "하단", "하시", "고객", "공지", "공유", "공연", "서비", "서재", "강의", "강좌", "조회", "조건", "추천", "추가",
    "채팅", "도움", "도서", "권한", "양식", "황금", "백업", "천원", "고급", "고정", "오류", "오전", "오후", "임직", "문자", "문화", "성공", "허용", "노래", "노트", "남기", "손쉽", "공통", "공식", "조기", "지역", "지급", "지불", "심사", "신고", "안심", "전용", "전환", "전자", "유튜", "오디", "정규", "남성", "한글", "안드", "조선", "문제", "전문", "고화", "고음", "주말", "주간", "유일", "유명", "이것",
)
/** 인사말 뒤에 오는 이름이 아닌 말. */
private val plain = words("there again welcome back everyone all we you your yours how what what's this that it its let let's thanks thank to and is are was the a an i i'm im our my me us of for from with on in at by or if so " +
    "now sure not no yes new vip customer member user users subscriber valued guest friend friends sir madam team home menu account accounts plan plans premium standard basic plus pro free family student subscription " +
    "subscriptions membership memberships billing payment payments settings help support search log sign login manage cancel cancelled canceled cancellation upgrade downgrade change switch keep end next renew learn view see get start stop " +
    "monthly yearly annual annually weekly " +
    "please before after when while today today's tomorrow here click continue go skip close save share details history profile privacy security contact info admin apple google microsoft it's here's that's there's who's " +
    "january february march april may june july august september october november december jan feb mar apr jun jul aug sep sept oct nov dec monday tuesday wednesday thursday friday saturday sunday")

/** 뒤에 오는 값이 사람을 알려 주는 항목의 이름. "상품 이름"은 아니다. */
private const val LABELS = "이름|성명|성함|회원명|고객명|예금주|명의자|소유자|카드 ?소유자|구독자|결제자|가입자|계약자|신청자|신청인|받는 ?분|받는 ?사람|수령인|닉네임|별명|아이디|회원 ?번호|생년월일|생일|주소|배송지|청구지|이메일|이메일 ?주소|전화 ?번호|휴대폰|휴대폰 ?번호|휴대전화|연락처|" +
    "name|full name|first name|last name|username|user name|user id|id|nickname|account holder|account owner|owner|cardholder|name on card|address|billing address|shipping address|email|email address|phone|phone number|mobile|date of birth|birthday"
private val label = Regex("(?:$LABELS) ?:?", RegexOption.IGNORE_CASE)
private val labelled = Regex("(^|[·|,;(/] ?)($LABELS) ?: ?([^·|;/)]{0,79}[^·|;/) ])", RegexOption.IGNORE_CASE)

private val email = Regex("[A-Za-z0-9._%+*•●·…-]+@[A-Za-z0-9*•-]+(?:\\.[A-Za-z0-9*•-]+)*")
private val handle = Regex("(?<![A-Za-z0-9])@[A-Za-z0-9_.]{2,30}")

private const val REGION = "(?:서울|부산|대구|인천|광주|대전|울산|세종|경기|강원|충청?[북남]|충북|충남|전라?[북남]|전북|전남|경상?[북남]|경북|경남|제주)(?:특별자치시|특별자치도|특별시|광역시|[시도])?"
private val koreanAddress = Regex("(?:$REGION )?(?:[가-힣]{1,5}[시군구] ?){1,2}(?:[가-힣]{1,6}[읍면] ?)?[가-힣0-9]{1,12}(?:대로|[로길동리가]) ?[0-9]{1,5}(?:-[0-9]{1,5})?(?:번길|번지)?[0-9 -]*" +
    "(?:,? ?(?:\\([가-힣0-9, ]{2,30}\\)|[가-힣A-Za-z0-9-]{1,15}(?:[동호층]|아파트|빌딩|타워|빌라|오피스텔)(?![가-힣])))*")
private val englishAddress = Regex("(?<![0-9])[0-9]{1,6} (?:[A-Z][A-Za-z.']* ){1,4}(?:Street|St|Avenue|Ave|Road|Rd|Boulevard|Blvd|Lane|Ln|Drive|Dr|Way|Court|Ct|Place|Pl|Square|Sq|Parkway|Pkwy|Highway|Hwy)(?![A-Za-z])\\.?" +
    "(?:,? (?:Apt|Suite|Ste|Unit|Floor)\\.? ?[A-Za-z0-9-]{1,6}|,? #[A-Za-z0-9-]{1,6})?(?:, [A-Z][A-Za-z. ]{1,25})?(?:,? [A-Z]{2}(?![A-Za-z]))?(?: [0-9]{5}(?:-[0-9]{4})?)?")

// 카드 끝자리가 "2027"이어도 연도로 보지 않도록 연도를 남기기 전에 가린다.
private val tail = Regex("((?:끝 ?번호|끝 ?자리|뒷 ?자리|뒤 ?[네4] ?자리|마지막 ?[네4] ?자리)[^0-9가-힣A-Za-z]{0,4}|(?:끝 ?번호|끝 ?자리|뒷 ?자리)[는가이] ?)([0-9]{2,4})(?![0-9])")
private val card = Regex("((?:카드|계좌|통장|은행|뱅크|페이|번호|visa|master ?card|amex|american express|jcb|unionpay|discover|checking|savings|card|account|number|ending(?: in| with)?|ends in|last (?:four|4)(?: digits)?|no\\.|#|·{2,})[^0-9가-힣A-Za-z]{0,4})" +
    "([0-9]{4})(?![0-9,]| ?[년원%]|[-./][0-9*•]|[ ][0-9*•]{3})", RegexOption.IGNORE_CASE)
private val closing = Regex("[0-9]{2,4}(?= ?(?:으로|로|번으로) ?끝)")
private val masked = Regex("(?<![A-Za-z])[0-9*•●∙xX][0-9*•●∙xX -]*[0-9*•●∙xX](?![A-Za-z])")

private val romanAddress = Regex("(?<![A-Za-z])[A-Za-z]+-(?:gu|si|gun|daero|ro|gil|dong)(?![a-z])[A-Za-z0-9 ,-]{0,60}")

private const val EDGE = "(?<![0-9])(?<![0-9][.-])"
private const val DAY = "(?:3[01]|[12][0-9]|0?[1-9])"
private const val MONTH = "(?:1[0-2]|0?[1-9])"
private const val DATE = "(?:19|20)[0-9]{2} ?[-./년] ?$MONTH ?[-./월] ?$DAY"
/** 가리지 않는 숫자. 날짜, 금액, 연도다. */
private val kept = listOf(
    Regex("$EDGE$DATE ?[-~–] ?$DATE(?![0-9]|[.-][0-9])"),
    Regex("$EDGE$DATE(?![0-9]|[.-][0-9])"),
    Regex("$EDGE[0-9]{1,2}[-./][0-9]{1,2}[-./](?:19|20)[0-9]{2}(?![0-9]|[.-][0-9])"),
    Regex("(?:[₩￦$€£¥]|(?<![A-Za-z])(?:KRW|USD|EUR|JPY|GBP)) ?[0-9]{1,9}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?(?![0-9])", RegexOption.IGNORE_CASE),
    Regex("$EDGE[0-9]{1,3}(?:,[0-9]{3})+(?:\\.[0-9]{1,2})?(?![0-9])"),
    Regex("$EDGE[0-9]{1,9}(?:\\.[0-9]{1,2})? ?(?:[만천] ?)?(?:원|달러|엔(?![가-힣])|유로|(?:won|krw|usd|eur|jpy|gbp|dollars?)(?![A-Za-z]))", RegexOption.IGNORE_CASE),
    Regex("$EDGE[0-9]{1,4}\\.[0-9]{2}(?![0-9]|[.-][0-9])"),
    Regex("(?<![0-9가-힣])(?:매?월|매?년|연|요금|가격|금액|합계) ?[0-9]{1,9}(?![0-9]|[-. ][0-9])"),
    Regex("$EDGE(?:19|20)[0-9]{2}[-./]$MONTH(?![0-9]|[.-][0-9])"),
    // 카드번호의 네 자리 묶음이 연도처럼 보일 수 있어 옆에 세 자리 넘는 숫자가 붙어 있으면 남기지 않는다.
    Regex("(?<![0-9])(?<![0-9]{3}[-. ])(?:19|20)[0-9]{2}(?![0-9]|[-. ][0-9]{3})"),
)
private val run = Regex("\\+?[0-9](?:[-. ()]{0,2}[0-9]){3,}")

private val honored = Regex("([^ ,!?:;()<>\\[\\]\"'‘’“”·|/~]{1,30}) ?님(?=$|[^가-힣]|[의은이께도을과만아]|에게|한테)")
private val titled = Regex("([가-힣]{2,4}|[A-Za-z][A-Za-z.]*(?: [A-Z][a-z]+)?) ?(?:고객|회원|사용자|이용자|구독자) ?님")
private val greeting = Regex("(?<![A-Za-z가-힣])(?:hi|hello|hey|dear|welcome back|welcome|good (?:morning|afternoon|evening)|(?:signed|logged) in as|billed to|switch from|thanks|thank you|see you go|안녕하세요|안녕하십니까|반갑습니다|반가워요|환영합니다|환영해요|어서 ?오세요)[,!.]? ", RegexOption.IGNORE_CASE)
private val notYou = Regex("(?<![A-Za-z])Not ([A-Z][A-Za-z]+)\\?")
private val owned = Regex("(?<![A-Za-z])([A-Z][A-Za-z]+(?: [A-Z][a-z]+)?)['’]s (?:account|profile|plan|subscription|membership|library|workspace|space|team|family)", RegexOption.IGNORE_CASE)
private val koreanOwned = Regex("(?<![가-힣])(?:([가-힣]{2,4})의 (?:계정|프로필|멤버십|구독|요금제|이용권|서재|보관함)|([가-힣]{3})(?:의 | ?씨(?![가-힣])| ?회원(?![가-힣])))")
/** 호칭 없이 이메일과 나란히 적은 이름과 "John Smith님". */
private val signed = Regex("(?<![A-Za-z])((?:[A-Z][A-Za-z'’-]+ ){1,2}[A-Z][A-Za-z'’-]+) ?(?:님|[(<]?[A-Za-z0-9._%+*•-]+@)")
private val called = Regex("^([A-Z][a-z]+), (?:we|you|your|are|thanks|thank|here)(?![a-z])")
/** 이름과 나란히 적히는 말. 이런 글에 든 석 자 이름은 호칭이 없어도 가린다. */
private val beside = Regex("@|님|회원|고객|구독자|결제자|소유자|가입자|계약자|신청자|신청인|로그아웃|01[0-9][-. ]?[0-9]")
private val single = Regex("(?<![가-힣])[가-힣]{3}(?![가-힣])")

/**
 * 해지 화면의 글에서 누구인지 알 수 있는 것을 가린다. 날짜, 요금, 요금제와 단추의 이름은 남긴다.
 * 한 번 알아낸 이름은 다음 화면에서 호칭 없이 나와도 가리므로 해지 한 건에 하나를 쓴다.
 */
internal class Veil {
    private val names = mutableSetOf<String>()

    /** 화면 하나. 값은 화면의 글이므로 "이름" 옆에 있어도 단추의 이름은 남긴다. */
    fun cover(items: List<PageItem>): List<String> {
        learn(items)
        return items.mapIndexed { at, item ->
            val text = item.text.clean()
            val before = items.getOrNull(at - 1)?.takeIf { it.told && item.told }?.text?.clean()
            if (before != null && label.matches(before) && !label.matches(text) && text.length <= 80) HIDDEN else hide(text)
        }
    }

    fun cover(text: String): String = text.clean().let { learn(it); hide(it) }

    fun learn(items: List<PageItem>) {
        val texts = items.map { it.text.clean() }
        texts.forEach(::learn)
        // "홍길동"과 "님"이 두 항목으로 나뉘어 있기도 하다.
        for ((first, second) in texts.zipWithNext()) if (first.length <= 60 && second.length <= 60) learn("$first $second")
        // 계정 화면에는 호칭 없이 이름만 적히기도 한다.
        for ((at, text) in texts.withIndex()) if (items[at].told && text.length == 3 && text.koreanName()) know(text)
    }

    private fun hide(text: String): String {
        var rest = email.replace(text, "[이메일]")
        rest = labelled.replace(rest) { "${it.groupValues[1]}${it.groupValues[2]}: $HIDDEN" }
        rest = handle.replace(rest, "[아이디]")
        for (address in listOf(koreanAddress, englishAddress, romanAddress)) rest = address.replace(rest, "[주소]")
        for (name in names.sortedByDescending { it.length }) rest = rest.without(name)
        rest = maskedPerson.replace(rest, NAME)
        rest = tail.replace(rest) { it.groupValues[1] + NUMBER }
        rest = card.replace(rest) { it.groupValues[1] + NUMBER }
        rest = closing.replace(rest, NUMBER)
        rest = masked.replace(rest) { found -> if (found.value.count { it in "*•●∙xX" } > 1 && found.value.any { it.isDigit() }) NUMBER else found.value }
        return rest.numbers()
    }

    /** 날짜, 금액, 연도가 아닌 네 자리 이상의 숫자를 가린다. 빈칸과 붙임표로 끊어 적은 것도 하나로 본다. */
    private fun String.numbers(): String {
        var open = this
        for (pattern in kept) open = pattern.replace(open) { "\u0000".repeat(it.value.length) }
        var text = this
        for (found in run.findAll(open).toList().asReversed()) text = text.replaceRange(found.range, NUMBER)
        return text
    }

    private fun learn(text: String) {
        for (found in email.findAll(text)) found.value.substringBefore('@').let { if (it.length >= 4 && '*' !in it) know(it) }
        for (found in labelled.findAll(text)) found.groupValues[3].trim().let { if (it.count { char -> char == ' ' } <= 2 && it.length <= 30) know(it) }
        for (found in honored.findAll(text)) {
            val word = found.groupValues[1]
            val role = roles.find { word.endsWith(it) }
            if (role == null) know(word) else word.removeSuffix(role).let { if (it.koreanName()) know(it) }
        }
        for (found in titled.findAll(text)) found.groupValues[1].let { if (it.first().latin || it.koreanName()) know(it) }
        for (found in greeting.findAll(text)) greeted(text.substring(found.range.last + 1))
        for (pattern in listOf(notYou, owned, called)) for (found in pattern.findAll(text)) know(found.groupValues[1])
        for (found in signed.findAll(text)) found.groupValues[1].let { if (words(it.lowercase()).none { word -> word in plain }) know(it) }
        for (found in koreanOwned.findAll(text)) found.groupValues.drop(1).filter { it.koreanName() }.forEach(::know)
        if (beside.containsMatchIn(text)) for (found in single.findAll(text)) if (found.value.koreanName()) know(found.value)
    }

    /** 인사말 뒤의 "John Smith"나 "홍길동". */
    private fun greeted(rest: String) {
        val name = mutableListOf<String>()
        for (word in rest.split(' ').take(4)) {
            val bare = word.trimEnd(',', '.', '!', '?', ':')
            // "Hi there, John"
            if (name.isEmpty() && bare != word && bare.lowercase() in plain) continue
            if (bare.isEmpty() || bare.lowercase() in plain || name.size == 3) break
            if (name.isEmpty() && bare.all { it.hangul }) return bare.removeSuffix("님").let { if (it.koreanName()) know(it) }
            // 소문자로 적은 이름은 한 낱말만 이름으로 본다.
            if (!bare.first().isLetter() || name.isNotEmpty() && !bare.first().isUpperCase()) break
            name += bare
            if (bare != word) break
        }
        if (name.isEmpty()) return
        know(name.joinToString(" "))
        know(name.first())
    }

    private fun know(raw: String) {
        val name = raw.trim(' ', ',', '.', '!', '[', ']').removeSuffix("님")
        if (name.length < 2 && !(name.length == 1 && name[0].hangul) || name.lowercase() in plain || name in roles || name.none { it.isLetter() }) return
        // 화면의 말을 이름으로 잘못 알면 단추가 가려진다. 다른 글자로 적은 이름은 단추의 뜻을 보지 않는다.
        if (commons.any { name.startsWith(it) } || name.none { it.foreign } && act(name) != Act.PLAIN) return
        names += name
    }

    private fun String.koreanName() = length in 2..4 && all { it.hangul } && first() in SURNAMES && commons.none { startsWith(it) }

    /** 이름이 낱말로 끊긴 곳만 가린다. */
    private fun String.without(name: String): String = buildString {
        val text = this@without
        // "Will"이라는 이름 때문에 "will be canceled"가 가려지지 않게 짧은 영문 이름은 대소문자를 가린다.
        val loose = name.length >= 6
        var at = 0
        while (at < text.length) {
            val end = at + name.length
            val before = text.getOrNull(at - 1)
            if (text.startsWith(name, at, ignoreCase = loose) && (before == null || !before.isLetterOrDigit()) && text.breaks(end, single = name.length == 1)) {
                append(NAME)
                at = end
            } else append(text[at++])
        }
    }

    private fun String.breaks(at: Int, single: Boolean): Boolean {
        val next = getOrNull(at) ?: return !single
        // 한 글자 이름은 호칭이 붙었을 때만 가린다.
        if (single) return startsWith("님", at) || startsWith(" 님", at)
        return !next.isLetterOrDigit() || next.hangul && (!this[at - 1].hangul || tails.any { startsWith(it, at) })
    }
}
