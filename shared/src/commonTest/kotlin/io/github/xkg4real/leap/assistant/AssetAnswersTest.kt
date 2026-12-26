package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssetAnswersTest {
    private val now = LocalDate.of(2026, 12, 24)
    private val today = now.toEpochDay()
    private val assets = listOf(
        AssetBalance("정기예금", AssetKind.DEPOSIT, 10_000_000, today - 2, 10_000_000, now.plusDays(20).toEpochDay()),
        AssetBalance("청년 적금", AssetKind.SAVINGS, 3_500_000, today - 2, 3_000_000, now.plusMonths(8).toEpochDay()),
        AssetBalance("주식", AssetKind.INVEST, 4_800_000, today - 1, 5_000_000),
        AssetBalance("전세 대출", AssetKind.LOAN, 6_000_000, today - 2, 6_300_000),
    )
    private fun engine(items: List<AssetBalance> = assets, scope: AssistantScope = AssistantScope.ALL, charges: List<SampleCharge> = emptyList()) =
        Assistant(emptyList(), today, charges, demo = false, scope = scope, assets = items,
            bankPlans = listOf(BankPlan("s", BankKind.SAVINGS, "적금", 500_000, 25), BankPlan("c", BankKind.CMA, "CMA", 200_000, 3)))
    private fun ask(question: String, items: List<AssetBalance> = assets) = engine(items).answer(question)

    @Test fun totalSubtractsLoansAndListsEachKind() {
        for (question in listOf(ASSET_QUESTION, "내 자산 현황 보여줘", "순자산 얼마야", "지금 총자산 알려줘", "내 재산 얼마나 돼?", "자산")) {
            val reply = ask(question)
            assertEquals("순자산 12,300,000원", reply.title, question)
            assertTrue("예금 · 10,000,000원" in reply.detail && "대출 6,000,000원" in reply.detail, reply.detail)
            assertTrue("직접 적은 금액" in reply.detail)
            assertEquals(AssistantLink.Assets, reply.link)
        }
        assertEquals("자산 합계 18,300,000원", ask(ASSET_QUESTION, assets.dropLast(1)).title)
    }

    @Test fun changeComparesOnlyWhatWasRecordedBefore() {
        val reply = ask(ASSET_CHANGE_QUESTION)
        assertEquals("11월 말보다 순자산이 600,000원 늘었어요", reply.title)
        assertTrue("청년 적금 · +500,000원" in reply.detail && "주식 · −200,000원" in reply.detail && "전세 대출 · −300,000원" in reply.detail, reply.detail)
        val added = ask("이번 달 자산 얼마나 늘었어?", assets + AssetBalance("비상금", AssetKind.CASH, 9_000_000, today))
        assertEquals(reply.title, added.title)
        assertTrue("처음 적은 1개" in added.detail)
        assertEquals("아직 견줄 기록이 없어요", ask(ASSET_CHANGE_QUESTION, assets.map { it.copy(before = null) }).title)
        assertEquals("11월 말보다 자산이 200,000원 줄었어요", ask(ASSET_CHANGE_QUESTION, assets.slice(listOf(2))).title)
    }

    @Test fun balanceQuestionsNameOneKindOrOneItem() {
        assertEquals("예금 10,000,000원", ask("예금 얼마 있어?").title)
        assertEquals("적금 3,500,000원", ask("적금 잔액 얼마야?").title)
        assertEquals("적금 3,500,000원", ask("적금 얼마 모았어?").title)
        assertEquals("대출 6,000,000원", ask("대출 얼마 남았어?").title)
        assertEquals("청년 적금 3,500,000원", ask("청년 적금 얼마야?").title)
        assertEquals("기록한 CMA 금액이 없어요", ask("CMA 잔액 얼마야?").title)
        // A monthly transfer is still what these mean.
        assertEquals("12월 적금 납입 예정 500,000원", ask("적금 얼마야?").title)
        assertEquals("12월 CMA 이체 예정 200,000원", ask("CMA 얼마야?").title)
    }

    @Test fun maturityStartsWithTheNearestDate() {
        assertEquals("정기예금 만기 2027년 1월 13일", ask(MATURITY_QUESTION).title)
        assertTrue("20일 남음" in ask(MATURITY_QUESTION).detail)
        assertEquals("청년 적금 만기 2027년 8월 24일", ask("적금 만기 언제야?").title)
        assertEquals("청년 적금 만기 2027년 8월 24일", ask("청년 적금 만기일 알려줘").title)
        assertEquals("기록한 대출 만기일이 없어요", ask("대출 만기 언제야?").title)
        val past = assets.map { it.copy(maturity = today - 3) }.take(1)
        assertTrue("3일 지남" in ask(MATURITY_QUESTION, past).detail)
    }

    @Test fun oldAmountsAreMarked() {
        assertTrue("2026년 11월 1일에 확인한 금액" in ask(ASSET_QUESTION, assets.map { it.copy(checkedDay = LocalDate.of(2026, 11, 1).toEpochDay()) }).detail)
    }

    @Test fun nothingRecordedNeverBecomesZero() {
        for (question in listOf(ASSET_QUESTION, ASSET_CHANGE_QUESTION)) assertEquals("기록한 자산이 없어요", ask(question, emptyList()).title)
        assertFalse("0원" in ask("대출 잔액 얼마야?", emptyList()).title)
    }

    @Test fun aRegisteredChargeKeepsItsQuestion() {
        val loan = SampleCharge("x", "대출", 320_000, 25, true, 320_000, service = CUSTOM_SERVICE)
        assertTrue("320,000원" in engine(charges = listOf(loan)).respond("대출 얼마야?", null).reply.let { it.title + it.detail })
        assertEquals("대출 6,000,000원", engine(charges = listOf(loan)).answer("대출 잔액 얼마야?").title)
    }

    @Test fun adviceIsNotABalanceQuestion() {
        for (question in listOf("투자 뭐 할까?", "어디에 투자해야 돼?", "대출 받아도 돼?", "자산 늘리는 방법", "주식 추천해줘", "예금 금리 얼마야?", "아빠 자산 얼마야?")) {
            assertNull(assetReply(IntentModel.compactQuery(question), assets, now), question)
        }
    }

    @Test fun scopesOnlySeeTheirOwnBalances() {
        fun context(key: String) = AssistantContext(AssistantScope.from(key), emptyList(), emptyList(), emptyList(), DetectionAccess.READY,
            emptyList(), emptyList(), null, assets = assets)
        assertEquals(4, context("asset").assets.size)
        assertEquals(listOf("정기예금", "청년 적금"), context("savings").assets.map { it.name })
        assertTrue(context("expense").assets.isEmpty() && context("bank").assets.isEmpty())
        assertEquals("선택한 범위에서 답하기 어려워요", context("expense").engine(today, false).answer(ASSET_QUESTION).title)
        assertTrue(ASSET_QUESTION in context("asset").prompts && MATURITY_QUESTION in context("savings").prompts)
    }

    @Test fun savingsSpaceSuggestsOnlyQuestionsItCanAnswer() {
        fun context(plans: List<BankPlan>, items: List<AssetBalance>) = AssistantContext(AssistantScope.SAVINGS, emptyList(),
            emptyList(), emptyList(), DetectionAccess.READY, emptyList(), plans, null, assets = items)
        val typed = context(emptyList(), assets)
        assertEquals(listOf("예금 얼마 있어?", "적금 얼마 있어?", MATURITY_QUESTION), typed.prompts)
        for (question in typed.prompts) {
            val reply = typed.engine(today, false).answer(question)
            assertEquals(AssistantLink.Assets, reply.link, question)
            assertFalse("없어요" in reply.title, question)
        }
        val plan = BankPlan("s", BankKind.SAVINGS, "적금", 500_000, 25)
        assertEquals("이번 달 적금 납입액은 얼마야?", context(listOf(plan), assets).prompts.first())
        // 아무것도 없으면 전처럼 납입 일정부터 안내한다.
        assertEquals(listOf("이번 달 적금 납입액은 얼마야?", "적금 납입일 알려줘"), context(emptyList(), emptyList()).prompts)
    }

    @Test fun followUpsStayOnAssets() {
        val app = engine()
        val first = app.respond(ASSET_QUESTION, null)
        assertEquals(Topic.Assets, first.topic)
        assertEquals("11월 말보다 순자산이 600,000원 늘었어요", app.respond("지난달보다 늘었어?", first.topic).reply.title)
        assertEquals("대출 6,000,000원", app.respond("대출은?", first.topic).reply.title)
    }

    @Test fun namesNeverLeaveThePhone() {
        assertFalse(engine().maySend("전세 대출 금리가 궁금해"))
        assertTrue(engine().maySend("이번 달 지출이 궁금해"))
    }
}
