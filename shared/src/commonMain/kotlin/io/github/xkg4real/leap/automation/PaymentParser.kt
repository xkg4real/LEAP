package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.followup.subscriptionServices

/** 사용자가 고른 출처의 알림 한 건을 읽는다. 원문과 알림 키는 결과에 포함하지 않는다. */
object PaymentParser {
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
        "해지", "청구서", "명세서", "API",
    )

    private val cardApprovals = listOf(
        "승인", "결제완료", "결제되었습니다", "결제됐습니다", "결제됐어요",
    )
    private val approvals = cardApprovals + listOf(
        "납부완료", "납부되었습니다", "납부됐어요", "자동이체완료", "자동이체되었습니다",
        "출금완료", "출금되었습니다", "출금됐어요",
    )
    private val reversals = listOf("승인취소", "취소승인", "결제취소", "환불완료")
    private val summaries = listOf(
        "잔액", "잔고", "누적", "누계", "합계", "총액", "한도", "남은금액", "이용가능금액",
        "이용가능액", "사용가능금액", "사용가능액", "결제가능금액", "출금가능금액", "남은돈",
        "누적금액", "누적이용금액", "누적사용액", "총이용금액", "총사용액", "총결제금액",
    )

    // Only retain a bounded, explicitly labelled field. Never copy the rest of the notification.
    private val shopLabel = Regex("""(?:^|[\s|,])(?:가맹점명?|상호명?|사용처|이용처) *[:：] *""")
    private val endField = Regex("""[\n\r|,;/]| +(?:승인|취소|일시불|결제|잔액|누적|금액|[0-9₩￦]|KRW)""")
    private val safeShop = Regex("""[가-힣A-Z][가-힣A-Z &().-]{2,28}[가-힣A-Z)]""")
    private val privateField = Regex("계좌|송금|입금|출금|이체|예금주|고객|님|전화|연락처|카드번호|잔액|결제|승인|취소")
    private val knownShops = listOf("스타벅스", "배달의민족", "쿠팡", "올리브영", "이마트", "다이소", "마켓컬리", "무신사")

    private fun shopName(text: String): String? {
        val fields = shopLabel.findAll(text).take(2).toList()
        if (fields.size > 1) return null
        val field = fields.singleOrNull()
        if (field != null) {
            val rest = text.substring(field.range.last + 1)
            val name = rest.substring(0, endField.find(rest)?.range?.first ?: rest.length).trim()
            if (name in knownShops) return name
            return name.takeIf {
                safeShop.matches(it) && !privateField.containsMatchIn(it) &&
                    PaymentChannel.entries.none { channel -> channel.aliases.any { alias -> mentions(it, alias) } }
            }
        }
        return knownShops.singleOrNull { mentions(text, it) }
    }

    fun parse(raw: RawNotification, id: String, day: Long, includeShops: Boolean = false): Payment? {
        val text = raw.transactionText(id) ?: return null
        val words = text.compact()
        if (excluded.any { it in words }) return null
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
        val first = text.transactionAmount(100_000_000L, summaries) ?: return null
        val prefix = text.substring(0, first.start).trimEnd()
        // A trailing "+" belongs to some product names. Preserve the signed-amount guard.
        if (prefix.isNotEmpty() && prefix.last() in "-+.,−") {
            val namedPlus = prefix.endsWith('+') && first.start > prefix.length &&
                matches.values.flatten().any { it.endsWith('+') && prefix.endsWith(it) }
            if (!namedPlus) return null
        }
        return Payment(id, merchant ?: "shop", first.amountWon.toInt(), day, raw.postedAtEpochMillis,
            cancelled, channel, shop = shop)
    }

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

    private fun mentions(text: String, name: String): Boolean {
        var start = text.indexOf(name)
        while (start >= 0) {
            val end = start + name.length
            val left = text.getOrNull(start - 1)?.isLetterOrDigit() != true
            val right = text.getOrNull(end)?.isLetterOrDigit() != true ||
                text.startsWith("승인", end) || text.startsWith("결제", end)
            if (left && right) return true
            start = text.indexOf(name, end)
        }
        return false
    }
}
