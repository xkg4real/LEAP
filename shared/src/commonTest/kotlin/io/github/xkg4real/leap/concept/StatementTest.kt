package io.github.xkg4real.leap.concept

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatementTest {
    @Test fun quotedFieldsAndMonthlyTotalsKeepNoRawDetails() {
        val report = parseStatement("\uFEFF계좌번호,00123456789\r\n" +
            "거래일시,입금액(원),출금 금액,업종,계좌번호,메모\r\n" +
            "2026.3.1 10:21:16,\"1,300,000\",-,급여,00123456789,\"개인 \"\"메모\"\"\r\n다음 줄\"\r\n" +
            "2026-03-02,,\"2,500원\",식비,00123456789,\"사람, 가게\"\r\n" +
            "20260228235959,0,9999,카드대금,00123456789,내용\r\n")
        assertEquals(listOf("2026-03", "2026-02"), report.months.map { it.month.toString() })
        assertEquals(0, report.skipped)
        assertEquals(StatementTotals(2, 1_300_000, 2_500, mapOf("식비·카페" to 2_500L)), report.months.first().unique)
        assertEquals(mapOf("금융·이체" to 9_999L), report.months.last().unique.categories)
        for (detail in listOf("메모", "00123456789", "급여", "카드대금", "가게", "사람", "10:21")) {
            assertFalse(detail in report.toString())
        }
    }

    @Test fun repeatedRowsAreCandidatesWhileDistinctTransactionsAreAlwaysIncluded() {
        val text = """
            거래일시,구분,거래금액,거래후 잔액,거래구분,내용,메모
            2026/01/03,출금,"-7,000","17,000",일반출금,이체,첫째
            2026/01/03,출금,"-7,000","17,000",일반출금,이체,첫째
            2026/01/03,출금,"-7,000","10,000",일반출금,이체,둘째
            2026/01/04,입금,"+200,000","210,000",일반입금,입금,
        """.trimIndent()
        val month = parseStatement(text).months.single()
        assertEquals(1, month.duplicates)
        assertEquals(14_000L, month.unique.spending)
        assertEquals(21_000L, month.all.spending)
        assertEquals(200_000L, month.unique.income)
        assertEquals(month, parseStatement(text).months.single())
    }

    @Test fun cardReversalsNeverBecomeIncomeAndDeclinedOrForeignChargesAreExcluded() {
        val report = parseStatement("""
            이용일자,이용금액(원),가맹점명,승인상태,취소여부,통화
            20240229,"51,000",상점,승인,N,원화
            20240229,51000,상점,승인취소,Y,KRW
            20240229,-48000,상점,,N,KRW
            20240229,30000,상점,환불,N,KRW
            20240229,700,상점,승인,Y,KRW
            20240229,999,상점,승인거절,N,KRW
            20240229,150,상점,승인,N,USD
        """.trimIndent())
        assertEquals(4, report.reversals)
        assertEquals(2, report.skipped)
        assertEquals(0L, report.months.single().all.income)
        assertEquals(51_000L, report.months.single().all.spending)
    }

    @Test fun rejectAmbiguousAmountsWrongDatesAndUnsignedSingleColumn() {
        val result = parseStatement("""
            거래일,거래금액,입출금구분
            2026-02-29,300,출금
            2026-03-02,200,
            2026-03-03,"1,9",출금
            2026-03-03,"=3+9",입금
            2026-03-03,-100,입금
            2026-03-04,+100,출금
            2026-03-04,1000000000000,출금
            2026-03-04 25:60:00,100,출금
            2026-03-04,+300,
            2026-03-05,-150,
        """.trimIndent())
        assertEquals(8, result.skipped)
        assertEquals(StatementTotals(2, 300, 150, mapOf("기타" to 150L)), result.months.single().all)
    }

    @Test fun neverGuessOnConflictingOrUnreadableHeadersAndFiles() {
        for (csv in listOf(
            "거래일,잔액\n20260401,2000",
            "거래일,출금액,입금액\n20260401,1,1",
            "거래일,입금,출금\n20260401,900",
            "거래일,입금,출금,출금\n20260401,0,800,2",
            "승인일,승인금액(USD)\n20260401,200",
            "이용일,이용금액\n20260401,100\n20260402,\"잔액",
            "이용일,이용금액\n20260401,100\n20260402,\"100\"잔액",
            "이용일,이용금액\n20260401,100\u0000",
        )) assertFailsWith<IllegalArgumentException> { parseStatement(csv) }
    }

    @Test fun hardLimitsIncludeRowsColumnsCellLengthAndWholeFile() {
        val good = "이용일,이용금액\n20260401,100\n"
        for (extra in listOf("x".repeat(4097), ",".repeat(96), "\n".repeat(10_000), " ".repeat(STATEMENT_LIMIT))) {
            assertTrue(runCatching { parseStatement(good + extra) }.isFailure)
        }
    }
}
