package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.followup.subscriptionServices

/** 사용자가 고른 출처의 알림 한 건을 읽는다. 원문과 알림 키는 결과에 포함하지 않는다. */
object PaymentParser {
    private const val MAX_PAYMENT = 100_000_000L

    // 회사 이름만으로 구독과 API 사용료, 통신비와 단말 구매 등을 구별할 수 없다.
    private val merchants = subscriptionServices.associate { it.id to it.aliases } + mapOf(
        "power" to listOf("전기요금", "전기 요금", "전기료"),
        "mobile" to listOf("통신비", "통신요금", "통신 요금", "휴대폰요금", "휴대폰 요금", "휴대전화요금", "휴대전화 요금"),
        "insurance" to listOf("보험료"),
    )

    private val excluded = nonReceiptTerms + listOf(
        "승인코드", "승인번호", "미승인", "미결제", "미취소", "승인여부", "승인될", "결제될",
        "가승인", "임시승인", "사전승인", "카드등록", "승인시", "결제시", "승인가능", "승인한도",
        "이상", "미만", "정기결제취소",
        "할인", "적립", "특가",
        "부분", "일부", "할부", "분할", "개월", "재승인", "취소가능", "취소방법", "구독취소",
        "해지", "청구서", "명세서",
    )
    // CAPITAL의 API처럼 상호에 들어간 글자는 API 사용료로 보지 않는다.
    private val apiUsage = Regex("(?<![A-Z])API(?![A-Z])")
    // "가맹점: 할인마트"처럼 라벨이 붙은 상호에서만 봐준다. 거절, 실패, 취소는 어디에 있어도 건너뛴다.
    private val usualInNames = listOf("이상", "할인", "특가", "이벤트", "신청", "대기", "부분", "일부")

    private val cardApprovals = listOf(
        "승인", "결제완료", "결제되었습니다", "결제됐습니다", "결제됐어요",
    )
    private val approvals = cardApprovals + listOf(
        "납부완료", "납부되었습니다", "납부됐어요", "자동이체완료", "자동이체되었습니다",
        "출금완료", "출금되었습니다", "출금됐어요",
    )
    private val reversals = listOf("승인취소", "취소승인", "결제취소", "환불완료")
    // "부분취소 5,000원"은 원래 결제를 지우지 않고 돌려받은 금액만 뺀다.
    private val partialReversal = Regex("(?:부분|일부)(?:금액)?(?:승인|결제)?(?:취소(?:승인|완료|처리)?|환불(?:완료|되었|됐))")
    private val originalAmount = Regex("원거래|원승인|최초|당초|취소전|변경전")
    private val summaries = listOf(
        "잔액", "잔고", "누적", "누계", "합계", "총액", "한도", "남은금액", "이용가능금액",
        "이용가능액", "사용가능금액", "사용가능액", "결제가능금액", "출금가능금액", "남은돈",
        "누적금액", "누적이용금액", "누적사용액", "총이용금액", "총사용액", "총결제금액",
    )

    // Only retain a bounded, explicitly labelled field. Never copy the rest of the notification.
    private val shopLabel = Regex("""(?:^|[\s|,])(?:가맹점명?|상호명?|사용처|이용처) *[:：] *""")
    private val endField = Regex("""[\n\r|,;/]| +(?:승인|취소|해외|일시불|결제|잔액|누적|금액|[0-9₩￦]|(?:KRW|USD|EUR|JPY|CNY|GBP)(?![A-Z]))""")
    private val safeShop = Regex("""[가-힣A-Z0-9][가-힣A-Z0-9 &().-]{2,28}[가-힣A-Z0-9)]""")
    private val privateField = Regex("계좌|송금|입금|출금|이체|예금주|고객|님|전화|연락처|카드번호|잔액|결제|승인|취소")
    private val knownShops = listOf(
        "스타벅스", "배달의민족", "쿠팡", "쿠팡이츠", "요기요", "올리브영", "이마트", "이마트24", "다이소", "마켓컬리", "무신사",
        "GS25", "CU", "세븐일레븐", "홈플러스", "롯데마트", "코스트코", "이디야커피", "메가MGC커피", "컴포즈커피", "투썸플레이스",
        "파리바게뜨", "뚜레쥬르", "맥도날드", "버거킹", "롯데리아", "카카오T",
    )
    private val branch = Regex("[가-힣A-Z0-9]{0,11}점(?![가-힣A-Z0-9])")
    // 카드 승인 문자의 "12/22 10:11 새봄카페 누적..." 배열. 날짜와 시각 바로 뒤의 한 칸만 읽는다.
    private val afterTime = Regex("""(?<![0-9])[0-9]{1,2}/[0-9]{1,2} +[0-9]{1,2}:[0-9]{2} +""")

    private fun fieldAfter(text: String, match: MatchResult): String {
        val rest = text.substring(match.range.last + 1)
        return rest.substring(0, endField.find(rest)?.range?.first ?: rest.length)
            .replace("(주)", " ").replace("㈜", " ").trim()
    }

    private fun safeName(name: String): String? {
        if (name in knownShops) return name
        return name.takeIf {
            // GS25나 1호점은 받되 전화번호, 카드번호, 주문번호처럼 숫자가 긴 값은 남기지 않는다.
            safeShop.matches(it) && it.count(Char::isDigit) <= 3 && it.any { c -> c.isLetter() } &&
                !privateField.containsMatchIn(it) &&
                PaymentChannel.entries.none { channel -> channel.aliases.any { alias -> mentions(it, alias) } }
        }
    }

    private fun shopName(text: String): String? {
        val labelled = shopLabel.findAll(text).take(2).toList()
        if (labelled.size > 1) return null
        labelled.singleOrNull()?.let { return safeName(fieldAfter(text, it)) }
        knownShops.filter { mentions(text, it, branches = true) }.let { if (it.isNotEmpty()) return it.singleOrNull() }
        val times = afterTime.findAll(text).take(2).toList()
        return times.singleOrNull()?.let { safeName(fieldAfter(text, it)) }
    }

    private fun statusWords(text: String): String {
        val name = shopLabel.findAll(text).take(2).toList().singleOrNull()?.let { fieldAfter(text, it) }
        // 저장할 수 있는 상호일 때만 예외를 둔다. "스타벅스승인대기"는 상태 문구로 본다.
        if (name == null || safeName(name) == null) return text.compact()
        val plain = usualInNames.fold(name) { value, term -> value.replace(term, " ") }
        return text.replaceFirst(name, plain).compact()
    }

    fun parse(raw: RawNotification, id: String, day: Long, includeShops: Boolean = false): Payment? {
        if (id.isBlank()) return null
        val text = raw.completeText()?.withCurrencyCodes() ?: return null
        if (text.hasSeveralTransactions() || text.hasOneTimeCode() || apiUsage.containsMatchIn(text)) return null
        val spoken = statusWords(text)
        val partial = partialReversal.containsMatchIn(spoken)
        // 원래 결제액이 먼저 적힌 알림에서는 어느 금액을 돌려받았는지 알 수 없다.
        if (partial && originalAmount.containsMatchIn(spoken)) return null
        val words = if (partial) partialReversal.replaceFirst(spoken, "결제취소") else spoken
        val foreign = text.isForeign()
        if (excluded.any { it in words && !(foreign && it == "외화") }) return null
        val cancelled = isReversal(words) ?: return null
        val matches = merchants.filterValues { names -> names.any { name -> mentions(text, name) } }
        if (matches.size > 1 || (matches.isEmpty() && !includeShops)) return null
        val channel = PaymentChannel.entries.singleOrNull { route -> route.aliases.any { mentions(text, it) } }
        val merchant = matches.keys.singleOrNull()
        val shop = if (merchant == null) shopName(text) else null
        if (merchant == null) {
            if (shop == null && channel == null) return null
            if (!cancelled && cardApprovals.none { it in words }) return null
        }
        val first = text.payment(foreign) ?: return null
        val prefix = text.substring(0, first.start).trimEnd()
        // A trailing "+" belongs to some product names. Preserve the signed-amount guard.
        if (prefix.isNotEmpty() && prefix.last() in "-+.,−") {
            val namedPlus = prefix.endsWith('+') && first.start > prefix.length &&
                matches.values.flatten().any { it.endsWith('+') && prefix.endsWith(it) }
            if (!namedPlus) return null
        }
        return Payment(id, merchant ?: SHOP, first.amount, day, raw.postedAtEpochMillis,
            cancelled, channel, shop = shop, currency = first.currency, partial = partial)
    }

    private fun String.payment(foreign: Boolean): ForeignAmount? = if (foreign) foreignAmount(MAX_PAYMENT, summaries)
        else transactionAmount(MAX_PAYMENT, summaries)?.let { ForeignAmount(it.start, Currency.KRW, it.amountWon) }

    /** 승인과 취소를 함께 설명하는 안내문이나 완료 여부가 불명확한 문구는 건너뛴다. */
    private fun isReversal(words: String): Boolean? {
        val reversal = reversals.firstOrNull { it in words }
        val rest = if (reversal == null) words else words.replaceFirst(reversal, "")
        if ("취소" in rest || "환불" in rest) return null
        val approved = approvals.any { it in rest }
        return when {
            approved && reversal == null -> false
            !approved && reversal != null -> true
            else -> null
        }
    }

    private val benefits = listOf("할인", "적립", "특가", "이벤트", "프로모션", "혜택", "캐시백", "쿠폰", "무료", "원권")
    private val partial = listOf("부분", "일부", "할부", "분할", "개월")
    private val unclearStatus = listOf("승인번호", "승인코드", "재승인")
    // 광고, 인증, 거절, 예정처럼 끝난 결제가 아닌 알림이다. 놓친 결제로 세지 않는다.
    private val notCompleted = excluded - (benefits + partial + unclearStatus + "외화").toSet()
    private val moneyLike = Regex("[0-9] ?(?:원|만|천)|(?:₩|￦|KRW) ?[0-9]")

    /**
     * [parse]가 읽지 못한 알림이 끝난 결제로 보이면 그 이유, 아니면 null.
     * 일반 결제처 기록을 끈 사용자의 모르는 상점은 놓친 것이 아니라 기록하지 않기로 한 것이다.
     */
    fun missed(raw: RawNotification, includeShops: Boolean = false): MissReason? {
        if (parse(raw, "check", 0L, includeShops) != null) return null
        val text = raw.completeText()?.withCurrencyCodes() ?: return null
        if (apiUsage.containsMatchIn(text) || text.hasOneTimeCode()) return null
        val words = statusWords(text)
        if (notCompleted.any { it in words }) return null
        val reversed = "취소" in words || "환불" in words
        val known = merchants.count { (_, names) -> names.any { mentions(text, it) } }
        // 상점을 모를 때는 카드 승인만 센다. 계좌 출금은 결제가 아닐 수 있다.
        if (known == 0 && (!includeShops || !reversed && cardApprovals.none { it in words })) return null
        if (!reversed && approvals.none { it in words }) return null
        val foreign = "외화" in words || text.isForeign()
        if (if (foreign) text.none(Char::isDigit) else !moneyLike.containsMatchIn(text)) return null
        val amount = text.payment(foreign)
        return when {
            text.hasSeveralTransactions() -> MissReason.SEVERAL
            partial.any { it in words } -> MissReason.INSTALLMENT
            benefits.any { it in words } -> MissReason.BENEFIT
            unclearStatus.any { it in words } || isReversal(words) == null -> MissReason.STATUS
            amount != null && (known > 1 || known == 0 && shopName(text) == null) -> MissReason.SHOP
            foreign -> MissReason.FOREIGN
            else -> MissReason.AMOUNT
        }
    }

    private fun mentions(text: String, name: String, branches: Boolean = false): Boolean {
        var start = text.indexOf(name)
        while (start >= 0) {
            val end = start + name.length
            val left = text.getOrNull(start - 1)?.isLetterOrDigit() != true
            val right = text.getOrNull(end)?.isLetterOrDigit() != true ||
                text.startsWith("승인", end) || text.startsWith("결제", end) ||
                // "스타벅스강남점"은 지점이지만 "쿠팡이츠"는 다른 상호다.
                branches && branch.matchesAt(text, end)
            if (left && right) return true
            start = text.indexOf(name, end)
        }
        return false
    }
}
