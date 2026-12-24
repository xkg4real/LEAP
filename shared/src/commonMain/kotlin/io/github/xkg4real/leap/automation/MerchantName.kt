package io.github.xkg4real.leap.automation

private const val WON = "[-−]?(?:(?:[₩￦]|KRW) ?[0-9][0-9,]*(?: ?원)?|[0-9][0-9,]* ?원)"
private const val FOREIGN = "[-−]?(?:(?:USD|EUR|JPY|CNY|GBP) ?[0-9][0-9.,]*[0-9]|(?:USD|EUR|JPY|CNY|GBP) ?[0-9]|[0-9][0-9.,]* ?(?:(?:USD|EUR|JPY|CNY|GBP)(?![A-Z])|(?:달러|유로|엔|위안|파운드)(?![가-힣])))"
internal const val MONEY = "(?:$WON|$FOREIGN)"

/** 카드 문자에 가려서 적힌 이용자 이름. "정*아님"의 "아님"이 거래 실패 문구로 읽히지 않게 먼저 지운다. */
internal val maskedPerson = Regex("(?<![가-힣])[가-힣][*○●〇]{1,2}[가-힣]?(?: ?님)?(?![가-힣])")

/**
 * 카드 승인 문구에서 결제처 이름만 찾는다. 아는 요소(카드, 이용자, 날짜, 금액, 상태)를 모두 지우고 남은 조각이
 * 하나일 때만 이름으로 본다. 설명할 수 없는 글이 하나라도 더 있으면 짐작하지 않는다.
 * 사람 이름, 전화번호, 계좌번호, 주문번호로 보이는 값은 어떤 경우에도 돌려주지 않는다.
 */
internal object MerchantName {
    // 이름이 짧거나 다른 상호의 일부라서 따로 적어 두는 상점. 목록에 없어도 카드 문구의 자리로 읽을 수 있다.
    private val knownShops = listOf(
        "스타벅스", "배달의민족", "쿠팡", "쿠팡이츠", "요기요", "올리브영", "이마트", "이마트24", "다이소", "마켓컬리", "무신사",
        "GS25", "CU", "세븐일레븐", "홈플러스", "롯데마트", "코스트코", "이디야커피", "메가MGC커피", "컴포즈커피", "투썸플레이스",
        "파리바게뜨", "뚜레쥬르", "맥도날드", "버거킹", "롯데리아", "카카오T", "본죽", "던킨", "공차", "이디야", "김가네", "써브웨이",
        "한샘몰", "예스24", "지마켓", "11번가", "오늘의집", "하이마트", "하나로마트", "유니클로", "이케아", "교보문고",
    )

    // 카드사 명세에 결제 대행사의 법인 이름만 남는 경우가 많다.
    private const val ISSUER = "(?:KB국민|국민|신한|삼성|현대|롯데|하나|우리|NH농협|농협|NH|BC|비씨|씨티|IBK기업|IBK|KB|SC제일|카카오|토스|케이|새마을금고|신협|수협|우체국|트래블)"
    private const val LEFT = "(?<![가-힣A-Z0-9])"
    private const val CARD_NUMBER = "(?:\\([0-9*]{3,5}\\)|[*]{2,4} ?[0-9]{4}(?![0-9,])|[0-9][0-9*]{3}(?![0-9,]))"
    private const val STATUS = "(?:해외 ?)?(?:승인 ?취소|취소 ?승인|부분 ?승인 ?취소|(?:부분|일부|전체) ?(?:취소|환불)|(?:결제|승인|이용) ?(?:취소|내역|알림|완료|안내)|승인|취소|환불|결제|사용|출금|" +
        "자동 ?(?:납부|결제|이체)|정기 ?결제|일시불|완료|안내|이용|알림|내역|합계|체크카드|신용카드|주문|예매|반품|부분 ?반품|QR|정상|처리|카드)"

    private val noise = listOf(
        // 줄 앞의 [Web발신], [카카오뱅크]. "롯데마트[서울역점]"처럼 이름에 붙은 괄호는 남긴다.
        "(?<![^\\s])\\[[^\\]\\n]{1,12}\\]",
        "$LEFT(?:$ISSUER(?:카드|은행|뱅크)?|카드)(?: ?체크(?:카드)?)? ?$CARD_NUMBER",
        // "현대카드 ZERO 승인"처럼 카드 상품 이름이 상태 앞이나 줄 끝에 온다.
        "$LEFT$ISSUER(?:카드|은행|뱅크)(?: [A-Z][A-Z0-9 ]{0,11})?(?= ?(?:해외|승인|취소|부분|결제|사용|일시불)|\\n|$)",
        "$LEFT$ISSUER(?:카드|은행|뱅크)(?![가-힣A-Z0-9])",
        "(?<![^\\n])(?:KB PAY|토스|신한 SOL페이|SOL페이|하나PAY|디지로카|페이북|우리WON카드)(?= |\\n|$)",
        "(?<![^\\n])[^\\n]{0,12}(?:체크카드|신용카드) ?\\([0-9*]{3,5}\\)",
        "$LEFT[0-9*-]{2,}[*][0-9*-]*",
        maskedPerson.pattern + "(?: ?\\([0-9*]{3,5}\\))?",
        "$LEFT[가-힣]{2,4} ?님(?![가-힣])",
        // 뜻을 모르는 항목은 줄째 지운다. 상품명이나 예금주를 결제처로 쓰지 않는다.
        "(?<![^\\n])[가-힣 ]{1,10} ?[:：][^\\n]*",
        "(?:이용)? ?문의[^\\n]*",
        "\\([^)\\n]*(?:수 있음|기준|참고)[^)\\n]*\\)",
        "\\(?[0-9]{2,4}-[0-9]{3,4}(?:-[0-9]{4})?\\)?",
        "(?:20)?[0-9]{2}[./-] ?[0-9]{1,2}[./-] ?[0-9]{1,2}(?![0-9])",
        "(?:[0-9]{4}년 ?)?[0-9]{1,2}월 ?[0-9]{1,2}일",
        "(?<![0-9])[0-9]{1,2}/[0-9]{1,2}(?![0-9])",
        "(?<![0-9])[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?(?![0-9])",
        "(?:총 ?|이번 ?달 ?)?(?:누적|누계|잔액|잔고|한도)(?:액|금액|이용금액|사용액)? ?[:：]? ?$MONEY",
        "(?:[가-힣]{0,6} ?금액 ?[:：]? ?)?$MONEY(?:이|을|를)?",
        "$LEFT$STATUS(?:${"$STATUS| "}){0,3}(?![가-힣A-Z])",
    ).map(::Regex)

    private val shopLabel = Regex(
        """(?:^|[\s|,])(?:가맹점명?|상호명?|사용처|이용처|결제처|구매처|판매처|판매자명?|스토어) *[:：] *|(?:^|\n)(?:가맹점명?|상호명?|사용처|이용처|결제처|구매처|판매처|판매자) +"""
    )
    private val endField = Regex("""[\n\r|,;/]| +(?:승인|취소|해외|일시불|결제|잔액|누적|금액|[₩￦]|$MONEY|(?:KRW|USD|EUR|JPY|CNY|GBP)(?![A-Z]))""")
    // "버거킹 신도림점에서 11,700원 결제했어요", "마켓컬리에서 결제하신 38,640원이 정상 승인되었습니다"
    private val paidAt = Regex("""(?:^|\n|\] ?)([^\n\]]{2,30}?)에서 (?:결제하신 )?$MONEY(?:을|를|이)? """)
    // "지그재그 19,800원 결제가 취소됐어요"
    private val paidLine = Regex("""(?:^|\n)([^\n]{2,30}?) $MONEY(?:을|를)? ?결제(?:가 ?|를 ?)?(?:취소|완료|했|됐|되었)""")
    private val sentence = Regex("(?:니다|어요|해요|세요|예요|에요|네요|군요)[.!~]*$")
    private val afterTime = Regex("""(?<![0-9])[0-9]{1,2}/[0-9]{1,2}[ \n]+[0-9]{1,2}:[0-9]{2}[ \n]+""")

    private val safeShop = Regex("""[가-힣A-Z0-9][가-힣A-Z0-9 &().·#'\[\]-]{0,28}[가-힣A-Z0-9)\]]""")
    private val privateField = Regex("계좌|송금|입금|출금|이체|예금주|고객|회원|님|전화|연락처|카드번호|주문번호|잔액|결제|승인|취소|환불|누적|금액|합계|한도")
    private val phrase = Regex("하신|드립|드려|주셔|감사|안내|확인|까지|부터|상품의|이용권|요금제|구독료|월회비|이용료")
    private const val SURNAMES = "김이박최정강조윤장임한오서신권황안송류유전홍고문양손배백허남심노하곽성차주우구민진지엄채원천방공현함변염여추도소석선설마길연위표명기반왕금옥육인맹제모탁국어은편용"
    private val person = Regex("[$SURNAMES][가-힣]{1,2}|(?:남궁|황보|제갈|선우|독고|사공|서문)[가-힣]{1,2}")
    // "1988포차"의 연도는 전화번호나 카드번호가 아니다.
    private val year = Regex("^(?:19|20)[0-9]{2}(?=[가-힣])")
    private val corporation = Regex("\\(주\\)|㈜|주식회사|\\(유\\)|유한회사")
    // 결제 경로와 상점 이름을 이어 적는 방식: "토스페이먼츠_그린핑거화원", "네이버페이(달빛문구)", "KG이니시스-알라딘"
    private val joint = Regex("[ _*:·()\\[\\]-]+")

    /** 저장해도 되는 결제처 이름이면 다듬어서, 아니면 null. */
    fun safe(raw: String): String? {
        var name = raw.replace(corporation, " ").replace(Regex(" +"), " ").trim(' ', '.', ',', '-', '·', '_', '*', '/')
        PaymentChannel.entries.flatMap { it.aliases.toList() }.sortedByDescending { it.length }.firstOrNull { alias ->
            name.startsWith(alias) && (name.length == alias.length || joint.matchesAt(name, alias.length))
        }?.let { alias ->
            val enclosed = name.getOrNull(alias.length) == '('
            name = name.substring(alias.length).trimStart(' ', '_', '*', ':', '·', '(', '-').let { if (enclosed) it.trimEnd(')') else it }.trim()
        }
        if (name in knownShops) return name
        val letters = shopKey(name)
        val safe = letters.length >= 3 && safeShop.matches(name) && name.replace(year, "").count(Char::isDigit) <= 3 && name.any(Char::isLetter) &&
            name.count { it == ' ' } <= 4 && name.count { it == '(' } == name.count { it == ')' } && name.count { it == '[' } == name.count { it == ']' } &&
            !person.matches(letters) && !privateField.containsMatchIn(name) && !phrase.containsMatchIn(name) &&
            PaymentChannel.entries.none { channel -> channel.aliases.any { mentions(name, it) } } &&
            // 상점 두 곳이 함께 적혀 있으면 어디에서 샀는지 알 수 없다.
            knownShops.count { mentions(name, it) } <= 1
        return name.takeIf { safe }
    }

    private fun fieldAfter(text: String, match: MatchResult): String {
        val rest = text.substring(match.range.last + 1)
        return rest.substring(0, endField.find(rest)?.range?.first ?: rest.length).trim()
    }

    /** 결제처라고 표시된 값. 표시가 두 개면 null. */
    fun labelled(text: String): Pair<Boolean, String?> {
        val labels = shopLabel.findAll(text).take(2).toList()
        return labels.isNotEmpty() to labels.singleOrNull()?.let { fieldAfter(text, it) }
    }

    fun find(text: String): String? {
        val (labelled, field) = labelled(text)
        // 표시된 값이 사람 이름이나 번호라면 다른 자리에서 이름을 찾지 않는다.
        if (labelled) return field?.let(::safe)
        for (pattern in listOf(paidAt, paidLine)) {
            pattern.findAll(text).take(2).toList().singleOrNull()?.let { return safe(strip(it.groupValues[1])) }
        }
        val parts = leftover(text)
        // 결제 경로만 남았다면 상점 이름은 알림에 없다.
        if (parts != null && parts.isEmpty()) return null
        return parts?.singleOrNull()?.let(::safe) ?: timed(text) ?: brand(text)
    }

    private fun strip(part: String) = noise.fold(part) { value, pattern -> pattern.replace(value, "\n") }.trim()

    /** 아는 요소를 지우고 남은 조각. 결제 경로는 뺀다. 문장이 섞여 알 수 없으면 null. */
    private fun leftover(text: String): List<String>? {
        val lines = text.split('\n').map { it.trim() }
        val plain = lines.filterNot { sentence.containsMatchIn(it) }
        // 문장에서는 어디까지가 이름인지 알 수 없다. 상태만 알리는 문장이 아니면 포기한다.
        if (lines.any { sentence.containsMatchIn(it) && !statusSentence.containsMatchIn(it) }) return null
        val parts = strip(plain.joinToString("\n")).split('\n')
            .map { it.replace(corporation, " ").trim(' ', '.', ',', '/', '-', '·', '_', '*', '|', '(', ')').let { part -> if (part.count { c -> c == '(' } > part.count { c -> c == ')' }) "$part)" else part } }
            .filter { part -> part.any(Char::isLetterOrDigit) && PaymentChannel.entries.none { part in it.aliases } }
        // 제목이 "CGV"이고 본문이 "CGV 왕십리"면 자세한 쪽을 쓴다.
        return parts.filter { part -> parts.none { it != part && shopKey(it).startsWith(shopKey(part)) } }.distinctBy(::shopKey)
    }

    private val statusSentence = Regex("^(?:주문하신 상품의 )?(?:정상 ?)?(?:결제|승인|취소|부분 ?취소|환불)(?:가|이)? ?(?:정상 ?)?(?:완료|승인|취소|처리)?")

    /** "12/22 10:11 새봄카페 누적..." 배열. 날짜와 시각이 한 번만 나올 때 바로 뒤의 한 칸만 읽는다. */
    private fun timed(text: String): String? = afterTime.findAll(text).take(2).toList().singleOrNull()
        ?.let { fieldAfter(text, it) }?.takeIf { strip(it) == it }?.let(::safe)

    private fun brand(text: String) = knownShops.filter { mentions(text, it, branches = true) }.singleOrNull()

    private val branch = Regex("[가-힣A-Z0-9]{0,11}점(?![가-힣A-Z0-9])")

    private val particle = Regex("(?:에서|으로|로|가) ")

    fun mentions(text: String, name: String, branches: Boolean = false, routes: Boolean = false): Boolean {
        var start = text.indexOf(name)
        while (start >= 0) {
            val end = start + name.length
            val left = text.getOrNull(start - 1)?.isLetterOrDigit() != true
            val right = text.getOrNull(end)?.isLetterOrDigit() != true ||
                text.startsWith("승인", end) || text.startsWith("결제", end) ||
                // "스타벅스강남점"은 지점이지만 "쿠팡이츠"는 다른 상호다.
                branches && branch.matchesAt(text, end) || routes && particle.matchesAt(text, end)
            if (left && right) return true
            start = text.indexOf(name, end)
        }
        return false
    }

    /** 지점 이름을 뺀 상호. 아는 상점이 아니면 그대로 둔다. */
    fun brandOf(name: String): String = knownShops.filter { mentions(name.uppercase(), it, branches = true) }.maxByOrNull { it.length } ?: name
}
