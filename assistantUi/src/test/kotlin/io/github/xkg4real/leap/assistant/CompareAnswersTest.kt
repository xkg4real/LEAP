package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

/** 이번 달과 지난달 비교. 결제와 상점은 모두 합성 자료다. */
class CompareAnswersTest {
    private val today = LocalDate.of(2026, 12, 23)
    private var next = 0
    private fun pay(id: String, amount: Long, month: Int, day: Int, shop: String? = null, currency: Currency = Currency.KRW) =
        LocalDate.of(2026, month, day).toEpochDay().let { date ->
            Payment("p${next++}", id, amount, date, date * 86_400_000L + next * 1_000L, source = "KB Pay", shop = shop, currency = currency)
        }

    private val gym = SampleCharge("custom#1", "우리 헬스장", 55_000, 10, false, 0, CUSTOM_SERVICE, merchant = "한빛피트니스")
    private val rent = SampleCharge("custom#2", "월세", 500_000, 1, true, 0, CUSTOM_SERVICE)
    private val charges = listOf(SampleCharge("netflix", "넷플릭스", 13_500, 5, false, 0), gym, rent)
    private val receipts = listOf(
        pay("netflix", 13_500, 11, 1), pay("netflix", 17_000, 12, 1),
        pay("mobile", 42_000, 11, 25), pay("mobile", 40_000, 12, 21),
        pay("power", 30_000, 11, 24),
        pay("shop", 55_000, 11, 10, "한빛피트니스"), pay("shop", 55_000, 12, 10, "한빛피트니스"),
        pay("shop", 20_000, 11, 12, "새봄마트"), pay("shop", 34_000, 12, 12, "새봄마트"), pay("shop", 8_000, 12, 20, "새봄마트"),
        pay("shop", 90_000, 11, 28, "푸른서점"),
    )

    private fun ask(question: String, items: List<Payment> = receipts, access: DetectionAccess = DetectionAccess.READY) =
        Assistant(emptyList(), today.toEpochDay(), charges, demo = false, receipts = items, access = access).respond(question, null).reply

    @Test fun monthsAreComparedOverTheSameNumberOfDays() {
        val reply = ask(COMPARE_QUESTION)
        // 12월 1~23일 154,000원, 11월 1~23일 88,500원. 24일 이후 결제는 비교에서 빠진다.
        assertEquals("지난달 같은 기간보다 65,500원 늘었어요", reply.title)
        assertTrue(reply.detail, reply.detail.contains("12월 1~23일 154,000원 · 11월 1~23일 88,500원"))
        assertTrue(reply.detail.contains("11월 한 달 전체는 250,500원이에요."))
        assertTrue(reply.detail.contains("구독 72,000원 · 3,500원 늘었어요"))
        assertTrue(reply.detail.contains("일반 결제 42,000원 · 22,000원 늘었어요"))
        assertFalse("11월 1일 결제가 있어 전체 기간을 볼 수 있다", reply.detail.contains("빠져 있을 수"))
        assertEquals(AssistantLink.Compare, reply.link)
        assertEquals("구독 결제가 지난달 같은 기간보다 3,500원 늘었어요", ask("구독료 저번 달보다 늘었어?").title)
    }

    @Test fun aSingleBillIsComparedWithLastMonthsBillEvenIfTheDateMoved() {
        assertEquals("통신비 결제가 지난달보다 2,000원 줄었어요", ask("통신비 지난달보다 더 나왔어?").title)
        val early = ask("전기세 지난달보다 올랐어?")
        assertEquals("전기요금 비교는 아직 일러요", early.title)
        assertTrue(early.detail.contains("12월 0원(0건) · 11월 30,000원(1건)"))
        assertEquals("한빛피트니스 결제가 지난달과 같아요", ask("우리 헬스장 지난달이랑 비교해줘").title)
        assertEquals("보험료 결제 알림이 없어요", ask("보험료 지난달보다 늘었어?").title)
        assertEquals("지난달 티빙 기록이 없어 비교할 수 없어요", ask("티빙 전달 대비 얼마야", receipts + pay("tving", 9_900, 12, 3)).title)
    }

    @Test fun categoriesAndPlacesUseOnlyThisMonth() {
        val categories = ask("이번 달 지출 분류별로 보여줘")
        assertEquals("12월 결제 154,000원", categories.title)
        assertTrue(categories.detail.contains("구독 72,000원\n고정비 40,000원\n일반 결제 42,000원"))
        val top = ask(TOP_QUESTION)
        assertEquals("12월에는 한빛피트니스에 가장 많이 썼어요", top.title)
        assertTrue(top.detail.contains("새봄마트 · 42,000원 · 2건") && !top.detail.contains("푸른서점"))
    }

    @Test fun cancellationsForeignMoneyAndGapsAreStated() {
        val dollars = listOf(pay("chatgpt", 2_000, 11, 5, currency = Currency.USD), pay("chatgpt", 2_200, 12, 5, currency = Currency.USD))
        assertTrue(ask(COMPARE_QUESTION, receipts + dollars).title.endsWith("65,500원 늘었어요, USD 2.00 늘었어요"))
        val void = pay("shop", 34_000, 12, 13, "새봄마트").copy(cancelled = true)
        assertEquals("지난달 같은 기간보다 31,500원 늘었어요", ask(COMPARE_QUESTION, receipts + void).title)
        val late = ask(COMPARE_QUESTION, receipts.filter { it.day >= LocalDate.of(2026, 11, 10).toEpochDay() })
        assertTrue(late.detail.contains("저장된 알림은 2026년 11월 10일부터 있어요."))
        val fresh = ask(COMPARE_QUESTION, receipts.filter { it.day >= LocalDate.of(2026, 12, 1).toEpochDay() })
        assertEquals("지난달 결제 기록이 없어 비교할 수 없어요", fresh.title)
        assertEquals("비교할 결제 알림이 없어요", ask(COMPARE_QUESTION, emptyList()).title)
        assertEquals(AssistantLink.DetectionSettings, ask(COMPARE_QUESTION, emptyList(), DetectionAccess.PAUSED).link)
        assertTrue(ask(COMPARE_QUESTION, access = DetectionAccess.PAUSED).detail.startsWith("자동 감지가 꺼져 있어요."))
        assertEquals(AssistantLink.RetryDetection, ask(COMPARE_QUESTION, access = DetectionAccess.FAILED).link)
    }

    @Test fun monthEndNeverReadsPastTheShorterMonth() {
        val report = SpendingReport(listOf(pay("netflix", 1_000, 11, 30)), emptyList(), LocalDate.of(2026, 12, 31))
        assertEquals(LocalDate.of(2026, 11, 30), report.same.to)
        assertEquals(1, report.same.count)
        // 9월 기록만 남아 있어도 그때부터 감지를 켜 둔 것이므로 지난달이 빠졌다고 하지 않는다.
        val old = SpendingReport(listOf(pay("netflix", 1_000, 9, 28), pay("netflix", 1_000, 11, 20)), emptyList(), today)
        assertFalse(old.partial)
        val january = SpendingReport(receipts, emptyList(), LocalDate.of(2027, 1, 5))
        assertEquals(LocalDate.of(2026, 12, 1), january.previous.from)
    }

    @Test fun everydayWordingsAreRead() {
        val names = listOf("넷플릭스") + CompareQuestion.spoken.keys
        fun read(text: String) = CompareQuestion.read(IntentModel.compactQuery(text), names, today)
        for (text in listOf("이번 달 지난달보다 많이 썼어?", "저번달이랑 비교해서 나 얼마나 더 씀?", "이번달씀씀이늘었나", "12월이랑 11월 지출 비교해줘",
            "전월 같은 기간이랑 쓴 돈 차이", "카드값 지난달보다 몇 퍼센트 늘었어?")) assertEquals(text, Comparison.Months(null), read(text))
        for (text in listOf("구독비 변화 저번달 대비", "정기구독비 전달보다 더 빠졌나요")) assertEquals(text, Comparison.Months(SpendKind.SUBSCRIPTION), read(text))
        assertEquals(Comparison.Months(SpendKind.FIXED), read("고정비 지난달보다 줄었는지 알려줘"))
        assertEquals(Comparison.Item("넷플릭스"), read("넷플릭스값 저번 달보다 올랐냐"))
        assertEquals(Comparison.Categories, read("구독 고정비 일반결제 각각 얼마씩 썼어"))
        assertEquals(Comparison.Places, read("이번 달 가장 큰 지출은 뭐야?"))
    }

    @Test fun otherPeriodsPeopleAndAccountsAreNeverAnsweredAsLastMonth() {
        for (text in listOf(
            "지지난달보다 많이 썼어?", "저저번달이랑 비교해줘", "작년 12월보다 많이 썼어?", "지난주보다 더 썼어?", "이번 주에 지난주보다 덜 썼어?",
            "10월이랑 비교해줘", "최근 3개월 비교해줘", "다음 달은 이번 달보다 덜 쓸까?", "지난달보다 월급 늘었어?", "지난달보다 저축 더 했어?",
            "지난달보다 잔액 줄었어?", "내 또래보다 지난달에 많이 썼어?", "지난달보다 기름값 올랐어?", "지난달보다 환율 올랐어?", "지난달보다 덜 쓰는 방법",
            "지난달보다 지출 줄여줘", "지난달", "지난달 얼마 썼어?", "이번 달 얼마야?", "지난달에 어디에 가장 많이 썼어?", "넷플릭스랑 통신비 지난달보다 늘었어?",
            "평균보다 많이 썼어?", "올해 가장 많이 쓴 곳", "이번 달 구독료 올랐어?", "넷플릭스 이번 달 올랐어?", "집값 지난달보다 올랐어?",
            "구독 종류 보여줘", "고정비 항목별로 보여줘", "지난달보다 이자 많이 냈어?", "넷플릭스 해지하면 지난달보다 줄어?", "지난달보다 싸게 사는 방법",
        )) {
            val read = CompareQuestion.read(IntentModel.compactQuery(text), listOf("넷플릭스") + CompareQuestion.spoken.keys, today)
            assertTrue("$text $read", read == null || read == Comparison.Unclear)
            assertFalse(text, ask(text).title.contains(Regex("지난달.*(보다|과) .*(늘었|줄었|같아)")))
        }
    }

    @Test fun anUnknownSubjectIsGuidedToTheScreenInsteadOfBeingReadAsTotalSpending() {
        for (subject in listOf("배달비", "커피값", "외식비", "택시비", "병원비", "식비", "주유비", "관리비", "학원비", "쇼핑", "기름값", "자동차보험", "물가")) {
            val reply = ask("$subject 지난달보다 늘었어?")
            assertEquals(subject, "무엇을 비교할지 확인하지 못했어요", reply.title)
            assertEquals(AssistantLink.Compare, reply.link)
        }
        // 직접 추가한 항목이면 이름으로 비교한다.
        assertEquals("지난달 월세 기록이 없어 비교할 수 없어요", ask("월세 지난달보다 늘었어?", receipts + pay("shop", 500_000, 12, 1, "월세")).title)
    }

    @Test fun aRenamedItemKeepsMatchingItsShop() {
        val signalless = ask("우리 헬스장 중복 결제 있어?")
        assertEquals("해당하는 감지 내역이 없어요", signalless.title)
        assertEquals("직접 추가한 항목은 해지 기록이 없어요", ask("우리 헬스장 해지 기록 보여줘").title)
    }
}
