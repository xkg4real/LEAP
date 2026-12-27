package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 이번 달에 나가지 않는 연간 결제, 무료 체험, 포함된 구독이 섞였을 때의 답. */
class CycleAnswersTest {
    private val today = LocalDate.of(2026, 12, 15)
    private fun on(text: String) = text.split("-").map { it.toInt() }.let { (year, month, day) -> LocalDate.of(year, month, day) }.toEpochDay()
    private val netflix = SampleCharge("netflix", "넷플릭스", 13_500, 5, false, 13_500, next = on("2027-01-05"))
    private val youtube = SampleCharge("youtube", "YouTube Premium", 14_900, 20, false, 14_900, next = on("2026-12-20"))
    private val tving = SampleCharge("tving", "티빙", 95_000, 5, false, 95_000, every = 12, billed = false, next = on("2027-03-05"))
    private val spotify = SampleCharge("spotify", "Spotify Premium", 10_900, 3, false, 10_900, billed = false, next = on("2027-01-03"), trial = true)
    private val wavve = SampleCharge("wavve", "웨이브", 0, 1, false, 0, billed = false)
    private val insurance = SampleCharge("insurance", "보험료", 120_000, 10, true, 120_000, every = 3, billed = false, next = on("2027-02-10"))
    private val all = listOf(netflix, youtube, tving, spotify, wavve, insurance)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 10)

    private fun ask(text: String, items: List<SampleCharge> = all) =
        Assistant(emptyList(), today.toEpochDay(), items, demo = false, bankPlans = listOf(salary)).respond(text, null).reply

    @Test fun monthlyTotalsSayWhatWasLeftOut() {
        val total = ask("이번 달 정기지출 합계")
        assertEquals("12월 정기지출 예정 28,400원", total.title)
        assertTrue(total.detail.contains("이번 달에 나가지 않는 4건은 뺐어요."), total.detail)
        val fees = ask("이번 달 구독료 얼마야?")
        assertEquals("12월 구독료 예정 28,400원", fees.title)
        assertTrue(fees.detail.contains("3건은 뺐어요"), fees.detail)
        assertFalse(ask("이번 달 정기지출 합계", listOf(netflix)).detail.contains("뺐어요"))
        assertEquals("정기지출을 빼면 2,971,600원 남아요", ask(PAY_QUESTION).title)
        assertEquals("이번 달에 나갈 정기지출이 없어요", ask("이번 달 정기지출 합계", listOf(tving, wavve)).title)
    }

    @Test fun aNamedItemThatIsNotChargedThisMonthGetsItsNextDate() {
        val yearly = ask("티빙 구독료 얼마야?")
        assertEquals("이번 달에는 티빙 결제가 없어요", yearly.title)
        assertTrue(yearly.detail.contains("1년에 95,000원 · 다음 결제 2027년 3월 5일"), yearly.detail)
        assertTrue(ask("스포티파이 구독료 얼마야?").detail.contains("무료 체험 중 · 2027년 1월 3일부터 월 10,900원"))
        assertTrue(ask("웨이브 구독료 얼마야?").detail.contains("다른 요금에 포함돼 따로 내지 않아요"))
        assertTrue(ask("보험료 얼마야?").detail.contains("3개월에 120,000원 · 다음 결제 2027년 2월 10일"))
        assertEquals("12월 넷플릭스 구독료 예정 13,500원", ask("넷플릭스 구독료 얼마야?").title)
    }

    @Test fun aCountSaysHowManyArePaidSeparately() {
        // 구독 개수 목표는 따로 내는 넷만 센다. 같은 화면을 본 사람이 두 숫자를 맞춰 볼 수 있어야 한다.
        val count = ask("구독 몇 개야?")
        assertEquals("구독은 5개예요", count.title)
        assertTrue(count.detail.contains("따로 내는 것은 4개예요."), count.detail)
        assertFalse(ask("구독 몇 개야?", listOf(netflix)).detail.contains("따로 내는 것은"))
    }

    @Test fun yearlyCostUsesEachCycle() {
        val year = ask(YEAR_QUESTION)
        // (13,500 + 14,900 + 10,900) × 12 + 95,000
        assertEquals("구독료가 같다면 1년에 566,600원이에요", year.title)
        assertTrue(year.detail.contains("매달 내는 구독료 39,300원 × 12번") && year.detail.contains("매년 내는 구독료 95,000원 × 1번"), year.detail)
        assertTrue(year.detail.contains("무료 체험이 끝난 뒤 내게 될 1건도 넣었어요."))
        assertTrue(ask(YEAR_QUESTION, listOf(netflix)).detail.startsWith("이번 달 구독료 13,500원 × 12개월"))
        assertEquals("티빙 구독료가 같다면 1년에 95,000원이에요", ask("티빙 구독료 1년이면 얼마야?").title)
    }

    @Test fun cancellingComparesWhatWouldActuallyBePaid() {
        assertEquals("티빙 해지 시 1년에 95,000원 줄어요", ask("티빙 해지하면 얼마 아껴?").title)
        assertEquals("웨이브 요금은 따로 내지 않아요", ask("웨이브 해지하면 얼마 아껴?").title)
        assertEquals("넷플릭스 해지 시 월 13,500원 줄어요", ask("넷플릭스 해지하면 얼마 아껴?").title)
        val both = ask("티빙 해지하면 얼마 아껴?", listOf(tving, tving.copy(id = "t2", label = "부모님", amount = 13_500, every = 1)))
        assertEquals("티빙 2건을 모두 해지하면 1년에 257,000원 줄어요", both.title)
        assertTrue(ask("안 쓰는 구독 있어?").detail.contains("티빙 · 1년에 95,000원"))
    }

    @Test fun trialsAndLongCyclesCanBeAskedDirectly() {
        for (question in listOf("무료 체험 언제 끝나?", "무료체험 있어?", "무료 체험 중인 구독 알려줘", "내 무료 체험 종료일 언제야?")) {
            assertEquals("Spotify Premium 무료 체험은 2027년 1월 3일에 결제로 바뀌어요", ask(question).title, question)
        }
        assertEquals("등록한 무료 체험이 없어요", ask("무료 체험 언제 끝나?", listOf(netflix)).title)
        for (question in listOf("연간 결제 뭐 있어?", "다음 연간 결제 언제야?", "연간 구독 보여줘", "1년에 한 번 결제하는 구독 있어?")) {
            val reply = ask(question)
            assertEquals("다음은 2027년 2월 10일 보험료 120,000원이에요", reply.title, question)
            assertTrue(reply.detail.contains("2027년 3월 5일 · 티빙 · 1년에 95,000원"))
        }
        assertEquals("매월이 아닌 결제가 없어요", ask("연간 결제 뭐 있어?", listOf(netflix)).title)
    }

    @Test fun afterTheLastChargeOfTheMonthTheNextOneIsShown() {
        val reply = ask("다음 결제는 언제야?", listOf(netflix, tving))
        assertEquals("이번 달에 남은 결제 일정이 없어요", reply.title)
        assertTrue(reply.detail.startsWith("다음 예정은 2027년 1월 5일 넷플릭스 13,500원이에요."), reply.detail)
    }
}
