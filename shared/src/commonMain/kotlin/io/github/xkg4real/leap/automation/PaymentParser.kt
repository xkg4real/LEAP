package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.followup.subscriptionServices

/** 사용자가 고른 출처의 알림 한 건을 읽는다. 원문과 알림 키는 결과에 포함하지 않는다. */
object PaymentParser {
    private const val MAX_PAYMENT = 100_000_000L

    // 회사 이름만으로 구독과 API 사용료, 통신비와 단말 구매 등을 구별할 수 없다.
    private val merchants = subscriptionServices.associate { it.id to it.aliases } + mapOf(
        "power" to listOf("전기요금", "전기 요금", "전기료"),
        "mobile" to listOf("KT통신요금", "SKT통신요금", "LGU+통신요금", "LG유플러스요금", "LGU+요금", "KT요금", "SKT요금", "SK텔레콤요금", "통신비", "통신요금", "통신 요금", "휴대폰요금", "휴대폰 요금", "휴대전화요금", "휴대전화 요금"),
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
    private val usualInNames = listOf("이상", "할인", "특가", "이벤트", "신청", "대기", "부분", "일부", "불가")

    private val cardApprovals = listOf(
        "승인", "결제완료", "결제됨", "결제되었습니다", "결제됐습니다", "결제됐어요", "결제했어요", "결제했습니다", "결제가완료", "결제를완료", "체크카드출금", "체크출금",
    )
    private val approvals = cardApprovals + listOf(
        "납부완료", "납부되었습니다", "납부됐어요", "자동이체완료", "자동이체되었습니다",
        "출금완료", "출금되었습니다", "출금됐어요",
    )
    // "9,800원 결제", "체크카드 결제 9,800원", "17,200원 사용"처럼 동사 없이 끝난 카드 알림.
    private val paidMoney = Regex("$MONEY ?(?:결제|사용)(?= *(?:\\n|$|[|/·,(]))|$MONEY(?:을|를)? 썼(?:어요|습니다)|체크카드 ?(?:결제|사용) ?$MONEY|결제 ?$MONEY(?:이|가)? ?(?:정상 ?)?(?:완료|처리)(?:되었|됐|[!.]|\\n|$)|결제(?:가|이)? ?정상(?:적으로)? ?처리(?:되었|됐)")
    // 이체 뒤의 잔액이 함께 있으면 예정이 아니라 끝난 자동이체다.
    private val debited = Regex("(?:자동이체|CMS)? ?출금(?:\\n[^\\n]{2,20}\\n| ?)$MONEY[^\\n]*(?:\\n[^\\n]*){0,3}잔액 ?[0-9]")
    // 승인이라는 말 없이 카드, 날짜와 시각, 금액만 적는 카드 문구. 청구나 한도, 예고처럼 끝나지 않은 일을 말하면 쓰지 않는다.
    private val cardWord = Regex("$ISSUER ?(?:카드|체크)|카드|체크|일시불|PAY|페이")
    private val spent = Regex("결제|사용|이용|일시불|출금")
    private val cardNumber = Regex("\\([0-9]{0,4}[*][0-9*]{0,7}\\)|(?<![0-9*])[0-9][*][0-9][*](?![0-9*])")
    // Google 지갑 알림은 제목이 상점이고 본문은 금액과 카드 이름뿐이다.
    private val wallet = Regex("^[^\\n]+\\n$MONEY,? (?:[·|] ?|WITH )?[^\\n]{0,12}(?:카드|CARD|VISA|MASTERCARD|뱅크)[^\\n]{0,12}$")
    private val unsettled = Regex("까지|부터|대금|결제일|납부|청구|가능|하면|하시면|하실|주세요|하세요|바랍니다|드려요|드립니다|도착|충전|송금|이체|입금|발급|배송|배달|한도|상향|만료|소멸|유효|기간|마감|기한|등록|변경|이번 ?달|이번 ?주|지난 ?달|총 ?[0-9]|합계|최대|문의하|할까요|시겠|시도|감지|신고|오류|포인트|마일리지|(?:자동|정기) ?결제 ?안내|(?<!체크카드 )이용 ?안내")
    private val dated = Regex("일시불[^가-힣]{0,20}[0-9]{1,2}/[0-9]{1,2}(?![0-9])")
    private val reversal = Regex("승인취소|취소승인|(?:매출|사용|거래|주문이?|이용)취소(?:되어|로|에따른)?|취소처리|환불처리(?:가완료(?:되었|됐))?|결제(?:가|를)?취소|전체취소|(?:전액)?환불(?:이|가)?(?:완료|되었|됐|됨)|취소(?:가|이)?(?:완료|되었|됐|됨)")
    // "부분취소 5,000원"은 원래 결제를 지우지 않고 돌려받은 금액만 뺀다.
    private val partialReversal = Regex("(?:부분|일부)환불(?=[0-9])|(?:부분|일부)(?:금액)?(?:승인|결제)?(?:취소(?:(?:가|이)?(?:승인|완료|처리))?|(?:반품)?환불(?:이|가)?(?:완료|되었|됐))")
    private val originalAmount = Regex("원거래|원승인|최초|당초|취소전|변경전")
    // 원래 결제액과 남은 결제액은 이번에 돌려받은 금액이 아니다. 라벨이 금액 바로 앞에 있을 때만 지운다.
    private val otherAmount = Regex("(?:(?<![0-9])(?<![0-9] )원 ?(?:승인|거래|결제) ?(?:금액)?(?: ?[0-9]{1,2}/[0-9]{1,2})?|(?:최초|당초) ?(?:결제|승인) ?(?:금액)?(?: ?[0-9]{1,2}/[0-9]{1,2})?|(?:출금|이체|사용|이용|결제) ?가능 ?(?:금액|액)|취소 ?후 ?(?:승인 ?)?(?:잔액|금액)|잔여 ?(?:결제 ?)?(?:금액|액)|남은 ?[가-힣]{0,8}(?: ?[가-힣]{0,6})?|원화 ?환산 ?(?:참고 ?)?금액) ?[:：]? ?$MONEY(?:이에요|이예요|입니다)?[.]?")
    // "결제금액 87,000원 중 29,000원이 취소"의 앞 금액. 취소가 아니면 "13,500원 중 포인트 3,500원"의 앞 금액이 낸 돈이므로 지우지 않는다.
    private val refundedFrom = Regex("\\(?(?:결제|승인) ?(?:금액 ?)?$MONEY 중\\)?")
    private val orderAmount = Regex("주문 ?금액 ?[:：]? ?$MONEY")
    // "포인트 적립 135P"는 결제가 끝났다는 안내이지 조건이 아니다.
    private val earned = Regex("(?:^|(?<=\\n)| ?[·/|,] )[^\\n·/|,]{0,10}(?:적립|캐시백)(?: ?예정)?(?: ?포인트)? ?[:：|]? ?[0-9][0-9,]{0,9} ?(?:P|원|포인트|점)(?: ?받았어요)?(?=\\n|$| ?[·/|])" +
        "|(?:포인트|적립금|캐시백|POINT) ?[0-9][0-9,]{0,9} ?(?:P|원|점)?(?:을|를)? ?(?:적립|지급|받았어요)(?: ?예정)?[.]?|\\([^()\\n]{0,20}(?:포인트|POINT|적립)[^()\\n]{0,20}\\)" +
        "| ?[·/|] ?[0-9][0-9,]{0,9} ?(?:P|원|포인트) ?적립(?=\\n|$| ?[·/|])")
    private val lumpSum = Regex("할부 ?[:：]? ?일시불")
    // 할부로 산 물건도 끝난 결제다. 승인된 전체 금액을 한 번만 적는다.
    private val instalment = Regex("(?:무이자 ?)?(?:할부 ?[:：]? ?)?(?<![0-9])(?:0?[2-9]|[1-3][0-9]) ?개월(?: ?(?:무이자 ?)?할부)?(?= ?(?:승인|결제|[\\n|/,·()]|$|[0-9]))")
    // "승인취소 금액"의 취소는 상태이고 "취소금액"의 취소는 항목 이름이다.
    private val refundLabel = Regex("(?<!승인|결제|부분|일부|전체|전액)(?:취소|환불)(금액|일시|일자|시각|가맹점|수단|상품)|환불(?=[0-9])")
    private val cancelledCard = Regex("((?:\\([0-9*]{3,9}\\)|[0-9][0-9*]{3}|카드(?= ?취소(?: ?입금|\\n|$)))) ?취소(?: ?입금)?(?![가-힣])")
    // "현대카드 M 취소", "136,000원 취소"처럼 취소로 끝난 줄.
    private val cancelledLine = Regex("(?:^|(?<=\\n))([^\\n]{0,24}(?:$ISSUER ?(?:카드|체크)|$MONEY)[^\\n가-힣]{0,12}) 취소(?=\\n|$)")
    // 은행 앱은 체크카드 결제도 출금이라고만 적는다. 받는 쪽이 아는 상점이나 지점일 때만 결제로 읽는다.
    private val withdrawn = Regex("출금 ?$MONEY")
    // 인증번호가 아닌 거래 번호와 거래 시각. 승인이라는 말이 따로 있어야 끝난 결제로 본다.
    private val receiptNumber = Regex("승인 ?번호 ?[:：]? ?[0-9]{8}(?![0-9])")
    private val approvedAt = Regex("승인 ?(?:시각|시간)(?= ?[:：]? ?[0-9])")
    // "(쿠폰할인 2,000원 적용)"은 이미 끝난 결제에 붙은 설명이다.
    private val appliedBenefit = Regex("\\([^()\\n]*(?:할인|쿠폰|적립)[^()\\n]*(?:적용|완료|됨)\\)")
    private val summaries = listOf(
        "잔액", "잔고", "누적", "누적액", "누계", "남은머니", "합계", "총액", "한도", "남은금액", "이용가능금액",
        "이용가능액", "사용가능금액", "사용가능액", "결제가능금액", "출금가능금액", "남은돈",
        "누적금액", "누적이용금액", "누적사용액", "총이용금액", "총사용액", "총결제금액",
    )

    /** 금액과 상태를 읽을 글. 이용자 이름, 이번 결제액이 아닌 금액, 적립 안내를 뺀다. */
    private fun prepare(raw: RawNotification): String? {
        val text = raw.completeText()?.withCurrencyCodes() ?: return null
        val own = approvedAt.replace(receiptNumber.replace(appliedBenefit.replace(lumpSum.replace(text, "일시불"), " "), " "), "승인일시")
        val rest = otherAmount.replace(if ("취소" in own || "환불" in own) refundedFrom.replace(own, " ") else own, " ")
        val plain = earned.replace(rest, "").replace(cancelledCard, "$1 승인취소").replace(cancelledLine, "$1 승인취소")
        return if ("취소" in plain || "환불" in plain) orderAmount.replace(plain, " ") else plain
    }

    /** "승인이네분식", "한도초과포차"처럼 업종이 드러나는 상호 안의 글자는 상태나 금액 설명이 아니다. */
    private fun withoutTradeName(text: String, shop: String?): String =
        shop?.takeIf(MerchantName::isMisleading)?.let { text.replace(it, "가게") } ?: text

    private fun spaced(text: String, shop: String?, known: Boolean): String {
        val named = withoutTradeName(text, shop)
        // 등록할 수 있는 정기지출은 매달 같은 금액이어야 하므로 할부를 그대로 거부한다.
        val plain = if (!known) instalment.replace(named, " ") else named
        // 저장할 수 있는 상호일 때만 예외를 둔다. "스타벅스승인대기"는 상태 문구로 본다.
        val name = MerchantName.labelled(plain).second?.takeIf { MerchantName.safe(it, labelled = true) != null }
        val marked = if (name == null) plain else plain.replaceFirst(name, usualInNames.fold(name) { value, term -> value.replace(term, " ") })
        return maskedPerson.replace(marked, " ")
    }

    /** 이름이 적힌 구독과 고정비. "MICROSOFT*365"처럼 별표로 이은 청구 이름도 같은 이름이다. */
    private fun known(text: String): Set<String> {
        val joined = if ('*' in text) text.replace('*', ' ') else null
        return merchants.filterValues { names -> names.any { MerchantName.mentions(text, it) || joined != null && MerchantName.mentions(joined, it) } }.keys
    }

    private fun statusWords(spaced: String) = refundLabel.replace(spaced.compact(), "$1")

    private fun isPaid(text: String, words: String) = cardApprovals.any { it in words } || paidMoney.containsMatchIn(text) || isSettled(text)

    private fun isSettled(text: String): Boolean {
        val numbered = cardNumber.containsMatchIn(text)
        return wallet.matches(text) || (timestamp.containsMatchIn(text) || dated.containsMatchIn(text)) && (numbered || cardWord.containsMatchIn(text) && spent.containsMatchIn(text)) &&
            !unsettled.containsMatchIn(text)
    }

    fun parse(raw: RawNotification, id: String, day: Long, includeShops: Boolean = false): Payment? {
        if (id.isBlank()) return null
        val text = prepare(raw) ?: return null
        if (text.hasSeveralTransactions() || text.hasOneTimeCode() || apiUsage.containsMatchIn(text)) return null
        val found = MerchantName.find(text)
        val matches = known(text)
        val spaced = spaced(text, found, matches.isNotEmpty())
        val spoken = statusWords(spaced)
        val partial = partialReversal.containsMatchIn(spoken)
        // 원래 결제액이 먼저 적힌 알림에서는 어느 금액을 돌려받았는지 알 수 없다.
        if (partial && originalAmount.containsMatchIn(spoken)) return null
        val words = if (partial) partialReversal.replace(spoken, "결제취소") else spoken
        val foreign = text.isForeign()
        if (excluded.any { spaced.says(it, words) && !(foreign && it == "외화") }) return null
        val cancelled = isReversal(text, words, partial) ?: return null
        if (matches.size > 1 || (matches.isEmpty() && !includeShops)) return null
        val shop = found.takeIf { matches.isEmpty() || includeShops }
        // 구독에는 지점이 없다. "멜론 빙수 강남점"은 구독 이름이 들어간 가게다.
        val branch = matches.isNotEmpty() && shop != null && shop.contains(' ') && MerchantName.hasTrade(shop)
        val merchant = matches.singleOrNull().takeUnless { branch }
        val channel = PaymentChannel.entries.singleOrNull { route -> route.aliases.any { MerchantName.mentions(text, it, routes = true) } }
        if (merchant == null) {
            if (shop == null && channel == null) return null
            val atShop = shop != null && MerchantName.isPlace(shop) && withdrawn.containsMatchIn(text)
            if (!cancelled && !isPaid(text, words) && !atShop) return null
        }
        val priced = withoutTradeName(text, found)
        val first = priced.payment(foreign) ?: priced.takeIf { "결제완료" in words || "결제가완료" in words }?.let(::orderTotal) ?: return null
        val prefix = priced.substring(0, first.start).trimEnd()
        // A trailing "+" belongs to some product names. Preserve the signed-amount guard.
        // 잔액에서 빠진 금액을 "-29,000원"으로 적는 앱이 있다. "승인 -4,500원"은 취소일 수 있어 읽지 않는다.
        val outflow = prefix.lastOrNull() in setOf('-', '−') && (cancelled || "승인" !in words && ("결제완료" in words || "카드결제" in words))
        if (prefix.isNotEmpty() && prefix.last() in "-+.,−" && !outflow) {
            val namedPlus = prefix.endsWith('+') && first.start > prefix.length &&
                matches.flatMap(merchants::getValue).any { it.endsWith('+') && prefix.endsWith(it) }
            // "새봄카페, 8,700원"의 쉼표는 항목을 나눈 것이다. "1, 200원"처럼 숫자 뒤에 오면 금액의 일부일 수 있다.
            val listed = prefix.last() == ',' && first.start > prefix.length && prefix.getOrNull(prefix.length - 2)?.isDigit() == false
            // "결제가 완료되었어요. 4,500원"의 마침표는 문장의 끝이다.
            val sentence = prefix.endsWith("니다.") || prefix.endsWith("요.")
            if (!namedPlus && !listed && !sentence) return null
        }
        return Payment(id, merchant ?: SHOP, first.amount, day, raw.postedAtEpochMillis,
            cancelled, channel, shop = shop.takeIf { merchant == null }, currency = first.currency, partial = partial)
    }

    /** 주문 한 건의 "총 결제금액"은 이번에 낸 돈이다. 기간을 말하는 합계는 읽지 않는다. */
    private fun orderTotal(text: String): ForeignAmount? = text.takeUnless { period.containsMatchIn(it) }
        ?.transactionAmount(MAX_PAYMENT, summaries - "총결제금액")?.let { ForeignAmount(it.start, Currency.KRW, it.amountWon) }
    private val period = Regex("이번 ?달|지난 ?달|[0-9]월|월간|누적|합계|기간|까지")

    private fun String.payment(foreign: Boolean): ForeignAmount? = if (foreign) foreignAmount(MAX_PAYMENT, summaries)
        else transactionAmount(MAX_PAYMENT, summaries)?.let { ForeignAmount(it.start, Currency.KRW, it.amountWon) }

    /** 승인과 취소를 함께 설명하는 안내문이나 완료 여부가 불명확한 문구는 건너뛴다. */
    private fun isReversal(text: String, words: String, partial: Boolean): Boolean? {
        val found = reversal.findAll(words).count()
        // 부분 취소에 전체 취소까지 적혀 있으면 어느 쪽인지 알 수 없다.
        if (partial && (found == 0 || "전체취소" in words || "전액환불" in words)) return null
        // 취소라고 따로 밝힌 문구 안의 "취소 45,000원"은 돌려받은 금액의 이름이다.
        val rest = reversal.replace(words, "").let { if (found > 0) it.replace(Regex("취소(?=[0-9])"), "") else it }
        if ("취소" in rest || "환불" in rest) return null
        val approved = approvals.any { it in rest } || found == 0 && (paidMoney.containsMatchIn(text) || debited.containsMatchIn(text) || isSettled(text))
        return when {
            approved && found == 0 -> false
            !approved && found > 0 -> true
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
        val text = prepare(raw) ?: return null
        if (apiUsage.containsMatchIn(text) || text.hasOneTimeCode()) return null
        val found = MerchantName.find(text)
        val matches = known(text)
        val spaced = spaced(text, found, matches.isNotEmpty())
        val words = statusWords(spaced)
        if (notCompleted.any { spaced.says(it, words) }) return null
        val reversed = "취소" in words || "환불" in words
        val known = matches.size
        // 상점을 모를 때는 카드 승인만 센다. 계좌 출금은 결제가 아닐 수 있다.
        if (known == 0 && (!includeShops || !reversed && !isPaid(text, words))) return null
        if (!reversed && approvals.none { it in words } && !isPaid(text, words) && !debited.containsMatchIn(text)) return null
        val foreign = "외화" in words || text.isForeign()
        if (if (foreign) text.none(Char::isDigit) else !moneyLike.containsMatchIn(text)) return null
        val amount = withoutTradeName(text, found).payment(foreign)
        return when {
            text.hasSeveralTransactions() -> MissReason.SEVERAL
            partial.any { spaced.says(it, words) } -> MissReason.INSTALLMENT
            benefits.any { spaced.says(it, words) } -> MissReason.BENEFIT
            unclearStatus.any { it in words } || isReversal(text, words, partial = false) == null -> MissReason.STATUS
            amount != null && (known > 1 || known == 0 && found == null) -> MissReason.SHOP
            foreign -> MissReason.FOREIGN
            else -> MissReason.AMOUNT
        }
    }
}
