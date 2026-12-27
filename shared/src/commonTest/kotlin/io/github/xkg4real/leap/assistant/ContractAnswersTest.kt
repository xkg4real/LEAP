package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 같은 서비스의 여러 계정, 직접 추가한 항목, 외화가 섞인 일정. */
class ContractAnswersTest {
    private val mine = SampleCharge("netflix", "넷플릭스", 13_500, 5, false, 13_500)
    private val parents = SampleCharge("netflix#2", "넷플릭스", 17_000, 20, false, 17_000, "netflix", "부모님")
    private val gym = SampleCharge("custom#1", "한빛헬스장", 55_000, 25, false, 55_000, CUSTOM_SERVICE)
    private val rent = SampleCharge("custom#2", "월세", 700_000, 28, true, 700_000, CUSTOM_SERVICE)
    private val chat = SampleCharge("chatgpt", "ChatGPT", 2_000, 27, false, 2_000, currency = Currency.USD)
    private val charges = listOf(mine, parents, gym, rent, chat)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 10)

    private fun ask(text: String, items: List<SampleCharge> = charges) = Assistant(emptyList(),
        LocalDate.of(2026, 12, 15).toEpochDay(), items, demo = false, bankPlans = listOf(salary)).respond(text, null).reply

    @Test fun totalsKeepForeignChargesApart() {
        val total = ask("이번 달 정기지출 합계")
        assertEquals("12월 정기지출 예정 785,500원 + USD 20.00", total.title)
        assertTrue(total.detail.contains("구독료 85,500원 + USD 20.00 · 고정비 700,000원"))
        assertEquals("구독료가 같다면 1년에 1,026,000원 + USD 240.00이에요", ask("구독료 1년이면 얼마야?").title)
        assertTrue(ask("다음 결제는 언제야?").detail.contains("27일  ChatGPT · USD 20.00"))
        assertEquals("12월 ChatGPT 구독료 예정 USD 20.00", ask("ChatGPT 구독료 얼마야?", listOf(chat)).title)
    }

    @Test fun salaryCalculationsNeverConvertForeignCharges() {
        for (question in listOf(PAY_QUESTION, PLAN_QUESTION, "월급에서 고정비 빼면 얼마 남아?")) {
            assertTrue(ask(question).detail.contains("외화 USD 20.00는 환산하지 않아 계산에서 뺐어요."), question)
            assertFalse(ask(question, listOf(mine, rent)).detail.contains("외화"), question)
        }
        assertEquals("정기지출을 빼면 2,214,500원 남아요", ask(PAY_QUESTION).title)
        val only = ask(PAY_QUESTION, listOf(chat))
        assertEquals("정기지출을 먼저 등록해 주세요", only.title)
        assertTrue(only.detail.contains("USD 20.00"))
    }

    @Test fun accountsOfOneServiceAreCountedTogetherUnlessNamed() {
        val both = ask("넷플릭스 구독료 얼마야?")
        assertEquals("12월 넷플릭스 구독료 예정 30,500원", both.title)
        assertTrue(both.detail.contains("20일  넷플릭스 · 부모님 · 17,000원"))
        assertEquals("넷플릭스 · 부모님 월 17,000원", ask("부모님 넷플릭스 구독료 얼마야?").title)
        val stop = ask("넷플릭스 해지하면 얼마 아껴?")
        assertEquals("넷플릭스 2건을 모두 해지하면 월 30,500원 줄어요", stop.title)
        assertTrue(stop.detail.contains("넷플릭스 · 부모님 · 월 17,000원") && stop.detail.contains("366,000원"))
        assertEquals("넷플릭스 해지 시 월 13,500원 줄어요", ask("넷플릭스 해지하면 얼마 아껴?", listOf(mine)).title)
    }

    @Test fun itemsTheUserAddedCanBeAskedByName() {
        for (question in listOf("한빛헬스장 얼마야?", "한빛 헬스장 구독료 얼마야?", "이번 달 한빛헬스장 구독료")) {
            assertEquals("12월 한빛헬스장 구독료 예정 55,000원", ask(question).title, question)
        }
        assertEquals("12월 월세 예정 700,000원", ask("월세 얼마야?").title)
        assertEquals("한빛헬스장 결제일 · 매월 25일", ask("한빛헬스장 결제일이 언제야?").title)
        assertEquals("한빛헬스장 해지 시 월 55,000원 줄어요", ask("한빛헬스장 해지하면 얼마 아껴?").title)
        assertEquals("한빛헬스장 구독료가 같다면 1년에 660,000원이에요", ask("한빛헬스장 구독료 1년이면 얼마야?").title)
        assertEquals("결제처에서 해지 방법을 확인해 주세요", ask("한빛헬스장 해지 방법 알려줘").title)
        assertEquals("넷플릭스, 한빛헬스장 합계 월 85,500원", ask("한빛헬스장이랑 넷플릭스 구독료 얼마야?").title)
        // 등록하지 않은 이름은 전체 합계로 바꿔 답하지 않는다.
        assertFalse(ask("새봄요가 구독료 얼마야?").title.contains("원"))
        assertFalse(ask("한빛헬스장 구독료 얼마야?", listOf(mine)).title.contains("원"))
    }

    @Test fun ordinaryWordsUsedAsNamesDoNotChangeGeneralQuestions() {
        val names = listOf("구독", "보험", "이번 달", "넷플릭스 가족", "a", "정기지출").mapIndexed { i, name ->
            SampleCharge("custom#$i", name, 1_000L * (i + 1), 25, false, 0, CUSTOM_SERVICE)
        }
        assertTrue(OwnNames(names).items.isEmpty())
        assertEquals("12월 구독료 예정 21,000원", ask("이번 달 구독료 얼마야?", names).title)
        assertEquals("12월 정기지출 예정 21,000원", ask("이번 달 정기지출 합계", names).title)
    }

    @Test fun largeAmountsDoNotOverflow() {
        val many = List(30) { SampleCharge("custom#$it", "항목$it", 100_000_000, 20, true, 0, CUSTOM_SERVICE) }
        assertEquals("12월 정기지출 예정 3,000,000,000원", ask("이번 달 정기지출 합계", many).title)
        assertEquals("정기지출이 월급보다 2,997,000,000원 많아요", ask(PAY_QUESTION, many).title)
    }
}
