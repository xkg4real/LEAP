package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification

/** 사용자가 고른 출처의 알림 한 건을 읽는다. 원문과 알림 키는 결과에 포함하지 않는다. */
object PaymentParser {
    // 회사 이름만으로 구독과 API 사용료, 통신비와 단말 구매 등을 구별할 수 없다.
    private val merchants = mapOf(
        "chatgpt" to listOf("CHATGPT", "CHAT GPT", "챗GPT", "챗 GPT", "챗지피티"),
        "claude" to listOf("CLAUDE", "클로드"),
        "youtube" to listOf("YOUTUBE", "유튜브", "유튜브프리미엄", "YOUTUBEPREMIUM"),
        "netflix" to listOf("NETFLIX", "넷플릭스"),
        "spotify" to listOf("SPOTIFY", "스포티파이"),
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

    private val approvals = listOf(
        "승인", "결제완료", "결제되었습니다", "결제됐습니다", "결제됐어요",
        "납부완료", "납부되었습니다", "납부됐어요", "자동이체완료", "자동이체되었습니다",
        "출금완료", "출금되었습니다", "출금됐어요",
    )
    private val reversals = listOf("승인취소", "취소승인", "결제취소", "환불완료")
    private val summaries = listOf(
        "잔액", "잔고", "누적", "누계", "합계", "총액", "한도", "남은금액", "이용가능금액",
        "이용가능액", "사용가능금액", "사용가능액", "결제가능금액", "출금가능금액", "남은돈",
        "누적금액", "누적이용금액", "누적사용액", "총이용금액", "총사용액", "총결제금액",
    )

    fun parse(raw: RawNotification, id: String, day: Long): Payment? {
        val text = raw.transactionText(id) ?: return null
        val words = text.compact()
        if (excluded.any { it in words }) return null
        val cancelled = isReversal(words) ?: return null
        val merchant = merchants.entries.singleOrNull { (_, names) ->
            names.any { name -> mentions(text, name) }
        }?.key ?: return null
        val first = text.transactionAmount(100_000_000L, summaries) ?: return null
        val prefix = text.substring(0, first.start).trimEnd()
        if (prefix.isNotEmpty() && prefix.last() in "-+.,−") return null
        return Payment(id, merchant, first.amountWon.toInt(), day, raw.postedAtEpochMillis, cancelled)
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
