package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.RawNotification

/** 사용자가 고른 은행·증권 앱의 원화 입출금 한 건만 읽는다. 반복 여부는 별도로 판정한다. */
object BankParser {
    private val excluded = nonReceiptTerms + listOf(
        "승인", "사기", "피싱", "미입금", "미출금", "미이체", "미송금",
        "취소", "환불", "반환", "정정", "해지", "만기", "중단", "제한", "정지",
        "등록", "변경", "해제", "하세요", "기한", "여부", "연체", "금리", "우대",
        "입금하면", "이체하면", "출금하면", "원이상", "원미만", "한도",
        "입금될", "출금될", "입금할", "출금할", "이체될", "보낼금액", "받을금액",
    )

    private val summaries = listOf(
        "잔액", "잔고", "출금가능금액", "출금가능액", "이체가능금액", "이체가능액",
        "출금가능", "이체가능", "입금가능", "사용가능금액", "사용가능액", "남은금액", "남은돈", "이용가능금액",
        "누계", "누적", "합계", "총액", "총입금", "총출금", "총이체", "총거래", "총금액",
    )
    private val neutral = summaries + listOf(
        "입출금", "입금출금알림", "출금계좌", "입금계좌", "급여통장", "월급통장", "급여계좌", "월급계좌",
        "퇴직급여", "실업급여", "생계급여", "주거급여",
    )

    fun parse(raw: RawNotification, id: String, day: Long): BankEvent? {
        val text = raw.transactionText(id) ?: return null
        val words = text.compact()
        // "정*아님"의 "아님"이나 떨어져 있는 두 낱말의 끝과 처음은 거래 상태가 아니다.
        val spaced = maskedPerson.replace(text, " ")
        val status = spaced.compact()
        if (excluded.any { spaced.says(it, status) }) return null
        val first = text.transactionAmount(MAX_BANK_AMOUNT, summaries) ?: return null
        val prefix = text.substring(0, first.start).trimEnd()

        // '입출금 알림'은 제목이고 '출금가능금액'은 잔액이다. 둘 다 거래 방향을 뜻하지 않는다.
        val transaction = neutral.fold(words) { value, term -> value.replace(term, "") }
        val (kind, incoming) = classify(transaction) ?: return null
        val sign = prefix.lastOrNull()
        if (sign == ',' || sign == '.') return null
        if (sign == '+' || sign == '-' || sign == '−') {
            if (incoming != (sign == '+')) return null
            // 하이픈으로 나뉜 계좌번호의 마지막 조각은 금액으로 쓰지 않는다.
            val previous = prefix.getOrNull(prefix.lastIndex - 1)
            if (previous != null && (previous.isDigit() || previous in "*●X+-−")) return null
        }
        return BankEvent(id, raw.sourceApp, kind, first.amountWon, day, raw.postedAtEpochMillis, incoming)
    }

    private fun classify(words: String): Pair<BankKind, Boolean>? {
        val salary = "월급" in words || "급여" in words
        val savings = "적금" in words
        val cma = "CMA" in words || "씨엠에이" in words || "종합자산관리계좌" in words
        if (listOf(salary, savings, cma).count { it } > 1) return null

        val incoming = "입금" in words || "들어왔" in words || "받았" in words || "받으셨" in words
        val outgoing = "출금" in words || "나갔" in words || "보냈" in words || "보내셨" in words
        if (incoming && outgoing || salary && !incoming) return null
        // "○○님이 보냈어요"처럼 어느 계좌에서 돈이 움직였는지 모르는 알림은 보류한다.
        if (("님이" in words || "님께서" in words) && "입금" !in words && "출금" !in words) return null
        val transfer = "이체" in words || "송금" in words || "보냈" in words || "보내셨" in words
        val scheduled = "자동이체" in words || "정기이체" in words || "자동송금" in words || "정기송금" in words
        val complete = "완료" in words || "성공" in words || "되었습니다" in words || "됐" in words
        val contribution = savings && "납입" in words && "납입일" !in words
        if (!incoming && !outgoing && !scheduled && !(transfer && complete) && !contribution) return null

        val kind = when {
            salary -> BankKind.SALARY
            savings -> BankKind.SAVINGS
            cma -> BankKind.CMA
            transfer -> BankKind.TRANSFER
            incoming -> BankKind.DEPOSIT
            else -> BankKind.WITHDRAWAL
        }
        return kind to incoming
    }
}
