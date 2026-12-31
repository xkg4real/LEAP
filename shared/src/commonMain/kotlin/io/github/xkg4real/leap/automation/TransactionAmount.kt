package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.extract.AmountCandidate
import io.github.xkg4real.leap.extract.AmountExtractor

// 공백 한 칸은 그대로다. 탭과 특수 공백, 이어진 공백만 바꾼다.
private val horizontalSpace = Regex("[ \t\u00A0\u202F]{2,}|[\t\u00A0\u202F]")
private val timeBeforeWon = Regex(" (?=원[가-힣])(?<=[0-9]:[0-9]{2} )")
private val multipleTransactions = Regex("(?:외 *1|[2-9]|[0-9]{2}) *건")
internal val nonReceiptTerms = listOf(
    "인증", "비밀번호", "본인확인", "로그인", "보안코드", "일회용번호", "확인코드",
    "거절", "거부", "실패", "불가", "불능", "오류", "차단", "부족", "미납", "미완료", "미처리", "미확정",
    "보류", "접수", "대기", "요청", "신청", "예약", "예정", "예상", "예고", "진행중", "처리중", "필요", "해주세요",
    "안됨", "안되", "안된", "안될", "안됩", "안돼", "안됐", "안함", "안했", "안한",
    "지않", "지못", "못함", "못했", "아님", "아닙",
    "광고", "이벤트", "프로모션", "혜택", "캐시백", "쿠폰", "무료", "원권", "수수료",
    "외화", "환전",
)
// 영문 약어는 낱말로만 찾는다. HOTPLACE의 OTP나 EUROPE의 EUR 때문에 거래를 버리지 않는다.
private const val CODES = "USD|EUR|JPY|CNY|GBP"
// "3엔진"이나 "10유로파크"는 금액이 아니다.
private const val UNITS = "(?:달러|유로|엔|위안|파운드)(?:(?![가-힣])|(?=승인|결제|취소|(?:을|를|이|가)(?![가-힣])))"
private val foreignCode = Regex("(?<![A-Z])(?:$CODES)(?![A-Z])|[0-9] ?$UNITS")
private val oneTimeCode = Regex("(?<![A-Z])OTP(?![A-Z])")

internal fun String.isForeign() = any { it in "\$€¥￥£" } || foreignCode.containsMatchIn(this)
// "생수 12개 외 2건"은 한 번에 결제한 주문의 상품 수다.
private val orderedItems = Regex("(?:개|병|팩|봉|권|벌|세트|롤|입) ?외 ?[0-9]{1,2} ?건")
internal fun String.hasSeveralTransactions() =
    multipleTransactions.containsMatchIn(if ("주문" in this) orderedItems.replace(this, " ") else this)
internal fun String.hasOneTimeCode() = oneTimeCode.containsMatchIn(this)

/** 카드·은행 파서에 똑같이 적용한다. 공백을 정리하되 줄이 다른 숫자와 통화는 합치지 않는다. */
internal fun RawNotification.transactionText(id: String): String? {
    if (id.isBlank()) return null
    return completeText()?.takeUnless { it.isForeign() || it.hasSeveralTransactions() || it.hasOneTimeCode() }
}

/** 한 알림의 글 전체. 일부만 읽게 되는 알림과 묶음 알림은 null. */
internal fun RawNotification.completeText(): String? {
    if (isGroupSummary || isOngoing || sourceApp.isBlank() || postedAtEpochMillis < 0) return null
    // 일부만 읽으면 끝에 있는 실패 사유나 두 번째 거래를 놓칠 수 있다.
    if (listOf(title, text, bigText, subText).any { it != null && it.length > 4096 }) return null
    // "18:58 원할머니보쌈"의 58과 원은 금액이 아니다.
    return searchableText().uppercase().replace(horizontalSpace, " ").replace(timeBeforeWon, " | ").withWonUnits()
}

private const val PLAIN = "[0-9]{1,3}(?:,[0-9]{3})*(?![0-9,.])"
private val plainBalance = Regex("잔액 ?[:：]? ?$PLAIN(?! ?원)")
private val anyUnit = Regex("[0-9] ?원|[₩￦$€¥￥£]|(?<![A-Z])(?:KRW|$CODES)(?![A-Z])")
private val plainAmount = Regex("(잔액 ?[:：]? ?|금액 ?[:：]? ?|(?:출금|입금|결제|승인) ?)($PLAIN)(?=\\s|$)|(?:^|(?<=\\n))([-+]?[0-9]{1,3}(?:,[0-9]{3})+)(?![^\\n])")

/** "체크카드출금\n6,500\n잔액318,204"처럼 단위를 적지 않는 은행 문자. 잔액이라는 말이 있고 다른 단위가 하나도 없을 때만 원으로 읽는다. */
private fun String.withWonUnits(): String =
    if (!plainBalance.containsMatchIn(this) || anyUnit.containsMatchIn(this)) this else plainAmount.replace(this) { it.value + "원" }

private const val NUMBER = "(?:[0-9]{1,3}(?:,[0-9]{3})+|[0-9]+)(?:[.][0-9]{2})?(?![0-9]|[.,][0-9])"
private val foreignMoney = Regex(
    "(?<![A-Z0-9])(?:$CODES) ?$NUMBER|(?<![0-9A-Z.,:/])$NUMBER ?(?:(?:$CODES)(?![A-Z])|$UNITS)"
)
private val words = mapOf("달러" to Currency.USD, "유로" to Currency.EUR, "엔" to Currency.JPY,
    "위안" to Currency.CNY, "파운드" to Currency.GBP)

internal data class ForeignAmount(val start: Int, val currency: Currency, val amount: Long)

private val conversion = Regex("\\((?:약 ?|환산 ?)?[0-9][0-9,]{0,14} ?원(?: ?출금)?\\)|(?:[≒≈=]|약) ?[0-9][0-9,]{0,14} ?원|원화 ?(?:환산|환율)?(?: ?금액)? ?[:：]? ?[0-9][0-9,]{0,14} ?원")

/** 뜻이 하나뿐인 기호만 통화 코드로 바꾼다. ¥는 엔과 위안에 함께 쓰이고 HK$나 A$는 미국 달러가 아니다. */
internal fun String.withCurrencyCodes(): String = replace(Regex("달러 ?\\((?:US[$]|USD|[$])\\)"), "달러 ")
    // 엔화라고 적혀 있으면 ¥의 뜻이 하나뿐이다. 결제하고 남은 외화 잔액은 거래액이 아니다.
    .let { if ("엔화" in it || "일본" in it || "JPY" in it) it.replace(Regex("[¥￥] ?(?=[0-9])"), "JPY ") else it }
    .replace(Regex("남은 ?(?:엔화|외화|달러|유로)? ?(?:잔액)? ?[:：]? ?(?:[$€£]|US[$]|USD|EUR|JPY|GBP|CNY) ?[0-9][0-9,.]*|(?:USD|EUR|JPY|GBP|CNY|달러|유로|엔화|파운드|외화) ?(?:통장 ?|계좌 ?)?잔액 ?[:：]? ?(?:[$€£¥￥]|US[$]|USD|EUR|JPY|GBP|CNY)? ?[0-9][0-9,.]*(?: ?(?:달러|유로|엔|위안|파운드))?"), " ")
    // "(약 178,900원)", "≒ 30,580원", "(9,120원 출금)"은 외화 거래를 원화로 바꾼 참고 금액이다.
    .let { if (it.isForeign()) conversion.replace(it, " ") else it }
    .replace(Regex("(?<![0-9A-Z.,])([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+) ?KRW(?![A-Z0-9])"), "$1원")
    .replace(Regex("(?<![A-Z])US[$]"), "USD ")
    .replace(Regex("(?<![A-Z])USD ?[$]"), "USD ").replace(Regex("(?<![A-Z])[$]"), "USD ")
    .replace("€", "EUR ").replace("£", "GBP ").replace(horizontalSpace, " ")

/** 외화 거래액 한 건만 허용한다. 함께 적힌 원화는 누적액이나 잔액이라고 표시된 경우만 지나친다. */
internal fun String.foreignAmount(max: Long, summaries: List<String>): ForeignAmount? {
    if (any { it in "¥￥$" }) return null
    val match = foreignMoney.findAll(this).take(2).toList().singleOrNull() ?: return null
    // 아이폰의 정규식은 실패한 후보에서 잡은 그룹을 지우지 않아 "03:12 USD 45.20"의 0이 금액에 섞인다. 찾은 글자에서 바로 읽는다.
    val unit = match.value.filter(Char::isLetter)
    val currency = Currency.entries.find { it.name == unit } ?: words.getValue(unit)
    val number = match.value.filter { it.isDigit() || it == '.' }
    val fraction = number.substringAfter('.', "")
    if (fraction.length > currency.digits) return null
    val amount = (number.substringBefore('.') + fraction.padEnd(currency.digits, '0')).toLongOrNull()
    if (amount == null || amount !in 1..max) return null
    if (summaries.any { it in substring(0, match.range.first).compact() }) return null
    // 다른 통화 코드가 남아 있으면 어느 금액이 청구액인지 알 수 없다.
    val rest = replaceRange(match.range, " | ")
    if (rest.isForeign()) return null
    var end = 0
    for (candidate in AmountExtractor.candidates(rest)) {
        val gap = rest.substring(end, candidate.start)
        if (partialAmount.containsMatchIn(gap) || summaries.none { gap.compact().endsWith(it) }) return null
        end = candidate.end
    }
    if (partialAmount.containsMatchIn(rest.substring(end))) return null
    return ForeignAmount(match.range.first, currency, amount)
}

/**
 * 띄어쓰기를 무시하고 [term]을 찾는다. "안 됨"과 "승인 요청"은 붙여 쓴 것과 같지만, 두 글자 낱말은 원문에도 붙어 있어야 한다.
 * 그러지 않으면 "써브웨이 상암점"에서 "이상"을, "결제가 승인"에서 "가승인"을 찾는다.
 */
internal fun String.says(term: String, spoken: String): Boolean =
    term in spoken && (term.length > 2 && term != "가승인" || term.first() in "안지못" || term in this)

internal fun String.compact() = filter { it.isLetterOrDigit() }

// 후보로 읽히지 않은 금액 표현도 검사한다. "1만 3,500원"을 3,500원으로 저장하면 안 된다.
private val partialAmount = Regex("[₩￦]|KRW|[0-9] *[원십백천만억조]")

/** 첫 거래액 한 건과 뒤에 명확히 표시된 잔액·누적액만 허용한다. */
internal fun String.transactionAmount(maxWon: Long, summaries: List<String>): AmountCandidate? {
    val amounts = AmountExtractor.candidates(this)
    val first = amounts.firstOrNull() ?: return null
    if (first.amountWon !in 1L..maxWon) return null
    // 마스킹한 계좌·카드 번호의 뒷자리가 금액으로 쓰이지 않도록 한다.
    val previous = getOrNull(first.start - 1)
    if (previous != null && previous in "*●•X" && this[first.start].isDigit()) return null
    var end = 0
    for (candidate in amounts) {
        val gap = substring(end, candidate.start)
        if (partialAmount.containsMatchIn(gap)) return null
        val label = gap.compact()
        if (end == 0) {
            if (summaries.any { it in label }) return null
        } else if (summaries.none { label.endsWith(it) || label.endsWith(it + "은") }) return null
        end = candidate.end
        val next = if (this[end - 1] != '원' && getOrNull(end) == ' ') end + 1 else end
        if (next < length && this[next] in "십백천만억조") return null
    }
    val tail = substring(end)
    if (partialAmount.containsMatchIn(tail)) return null
    val suffix = tail.compact()
    return first.takeUnless { summaries.any { it in suffix } }
}
