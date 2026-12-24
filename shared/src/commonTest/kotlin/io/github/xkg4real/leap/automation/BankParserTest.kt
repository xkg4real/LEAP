package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** 합성 알림만 사용한다. */
class BankParserTest {
    private val raw = RawNotification(Platform.ANDROID, "example.bank", 90_000_000L, key = "raw-key")

    private fun parse(text: String) = BankParser.parse(raw.copy(text = text), "digest", 1)

    private fun expect(text: String, kind: BankKind, incoming: Boolean, amount: Long = 300_000L) {
        assertEquals(BankEvent("digest", raw.sourceApp, kind, amount, 1, raw.postedAtEpochMillis, incoming),
            parse(text), text)
    }

    private fun reject(vararg texts: String) {
        for (text in texts) assertNull(parse(text), text)
    }

    @Test fun maskedNamesAndWordBoundariesAreNotFailureWords() {
        val base = RawNotification(Platform.ANDROID, "example.bank", 86_000_000L)
        fun parse(text: String) = BankParser.parse(base.copy(text = text), "id", 1)
        assertEquals(50_000L, parse("정*아님 입금 50,000원\n잔액 120,000원")?.amount)
        assertEquals(50_000L, parse("출금 50,000원 월세제 한결상사\n잔액 120,000원")?.amount)
        assertNull(parse("입금 50,000원 처리 안 됨"))
        assertNull(parse("출금 50,000원 이체 한도 초과"))
    }

    @Test
    fun explicitSalaryCanVaryInAmountAndDoesNotRetainAccountOrSender() {
        val body = "급여 입금 3,215,000원"
        val notice = raw.copy(title = "입출금 알림", text = body,
            bigText = "$body\n테스트회사 123-***-4567 잔액 7,880,000원")
        assertEquals(BankEvent("digest", "example.bank", BankKind.SALARY, 3_215_000, 1, 90_000_000, true),
            BankParser.parse(notice, "digest", 1))
        expect("월급 +3,341,000원 입금", BankKind.SALARY, true, 3_341_000)
        expect("12월 급여 3,400,100원이 들어왔어요", BankKind.SALARY, true, 3_400_100)
        expect("급여통장 300,000원 출금", BankKind.WITHDRAWAL, false)
        expect("실업급여 입금 300,000원", BankKind.DEPOSIT, true)
        expect("입금 3,215,000원", BankKind.DEPOSIT, true, 3_215_000)
    }

    @Test
    fun recognizesSavingsCmaAndTransfersWithoutInferringRepetition() {
        expect("정기적금 납입 완료 300,000원", BankKind.SAVINGS, false)
        expect("적금 자동이체 출금 300,000원", BankKind.SAVINGS, false)
        expect("적금 입금 300,000원", BankKind.SAVINGS, true)
        expect("cma 자동이체 300,000원", BankKind.CMA, false)
        expect("CMA 계좌로 300,000원 이체 완료", BankKind.CMA, false)
        expect("CMA 출금 -300,000원", BankKind.CMA, false)
        expect("CMA 입금 300,000원", BankKind.CMA, true)
        expect("자동 이체 300,000원", BankKind.TRANSFER, false)
        expect("300,000원 정기송금", BankKind.TRANSFER, false)
        expect("타행이체 300,000원 출금", BankKind.TRANSFER, false)
        expect("송금 완료 300,000원", BankKind.TRANSFER, false)
        expect("300,000원을 보냈어요", BankKind.TRANSFER, false)
    }

    @Test
    fun acceptsOnlyOneTransactionAmountAndIgnoresClearlyLabelledBalances() {
        expect("입출금 알림\n입금 300,000원\n출금 가능 금액 5,120,003원", BankKind.DEPOSIT, true)
        expect("출금 ￦300000 잔액 0원", BankKind.WITHDRAWAL, false)
        expect("입금 KRW 1", BankKind.DEPOSIT, true, 1)
        expect("출금 9,999,999,999원", BankKind.WITHDRAWAL, false, 9_999_999_999)
        reject("입금 0원", "출금 10,000,000,000원", "입금 1.5원", "입금 1,,000원",
            "출금 12,00원", "입금 30만원", "출금 ₩30만원", "입금 -300,000원", "출금 +300,000원",
            "입금 USD 200 잔액 300,000원", "출금 123-456-789원", "입금 123-***-5678",
            "출금 잔액 4,500원", "급여 입금 출금가능금액 300,000원", "입금 300,000원 (잔액)", "오늘 총 입금 300,000원",
            "입금 300,000원 50,000원", "입금 300,000원 출금 100,000원", "입금 30,000원 수수료 500원")
    }

    @Test
    fun excludesFailuresPromotionsFutureTransactionsAndUnclearDirections() {
        for (extra in listOf("인증번호 123456", "OTP", "비밀번호", "거절", "실패", "보류", "취소", "잔액 부족",
            "되지 않았습니다", "안 됨", "미완료", "처리 중", "대기", "예정", "예약", "신청", "광고", "우대 금리")) {
            reject("적금 자동이체 300,000원 $extra", "급여 입금 300,000원 $extra")
        }
        reject("급여 3,000,000원", "300,000원", "CMA 평가금액 300,000원", "적금 300,000원",
            "입출금 알림 300,000원", "입금 출금 300,000원", "급여 출금 300,000원",
            "CMA 적금 자동이체 300,000원", "넷플릭스 13,500원 승인", "자동이체 등록 300,000원",
            "자동이체 300,000원\n인증을 진행해 주세요", "출금 가능 300,000원",
            "적금 납입일 300,000원", "테스트님이 300,000원을 보냈어요")
    }

    @Test
    fun acceptsSpacedCurrencyAndRejectsMisleadingAmountsOrPendingDeposits() {
        expect("급여 KRW\u00a0  300,000 입금\n남은 돈 1,200,000원", BankKind.SALARY, true)
        expect("300,000\t 원을 받으셨어요", BankKind.DEPOSIT, true)
        expect("CMA 출금 300,000원 사용 가능액 12,000원", BankKind.CMA, false)
        reject(
            "입금 2만 5,000원", "출금 1억200원", "출금 KRW 20 만원", "입금 123***5678원", "입금 30만원 출금 500원",
            "입금 300,000원 이체 1.5원", "정기이체 300,000원 외 2건", "입금 13,500원 외 1건",
            "입금될 금액 300,000원", "출금할 금액 300,000원", "입금 남은 돈 300,000원",
            "CMA 출금 300,000원 GBP 5", "입금 300,000원 일회용 번호 345678",
        )
    }

    @Test
    fun skipsMalformedNotificationEnvelopes() {
        val notice = raw.copy(text = "입금 300,000원")
        for (invalid in listOf(notice.copy(isOngoing = true), notice.copy(isGroupSummary = true),
            notice.copy(bigText = "가".repeat(4097)), notice.copy(sourceApp = ""), notice.copy(postedAtEpochMillis = -1))) {
            assertNull(BankParser.parse(invalid, "id", 1))
        }
        assertNull(BankParser.parse(notice, " ", 1))
    }

    @Test
    fun plansRequireAValidLabelPositiveLongAmountAndCalendarDay() {
        val plan = BankPlan("plan", BankKind.SAVINGS, "적", 1, 1)
        assertEquals(false, plan.remind)
        assertNull(plan.eventId)
        assertNull(plan.checkedMonth)
        plan.copy(label = "가".repeat(24), amount = 9_999_999_999, day = 31)
        for (label in listOf("", " ", "가".repeat(25))) assertFailsWith<IllegalArgumentException> { plan.copy(label = label) }
        for (value in listOf(-1L, 0L, 10_000_000_000L)) assertFailsWith<IllegalArgumentException> { plan.copy(amount = value) }
        for (day in listOf(0, 32)) assertFailsWith<IllegalArgumentException> { plan.copy(day = day) }
    }
}
