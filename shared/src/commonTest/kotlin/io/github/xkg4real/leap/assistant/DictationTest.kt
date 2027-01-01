package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.*

/** 말한 기록은 확인 카드로만 보여 준다. 말하지 않은 값은 지어내지 않고 되묻는다. */
class DictationTest {
    @Test fun aPlanReviewCannotTurnIntoASimilarlyNamedGoalEdit() {
        val today = LocalDate.of(2026, 12, 31)
        val goal = GoalView("trip", "여행", "", target = 2_400_000, deadline = YearMonth.of(2027, 6))
        val plan = BankPlan("saving", BankKind.SAVINGS, "여행 적금", 500_000, 14)
        val device = Assistant(emptyList(), today.toEpochDay(), emptyList(), demo = false,
            bankPlans = listOf(plan), goals = listOf(goal))
        for (text in listOf(
            "기존 일정만 바꿔줘. 여행 적금 70만 원, 교육 적금 80만 원. 각 일정에 연결된 다음 출금 확인 점검을 일정마다 한 번씩 추가해 줘.",
            "여행 적금을 70만 원으로 바꾸고 다음 납입일에 확인할 일도 챙겨 줘",
            "여행 적금 70만 원으로 바꿔줘. 점검도 한 번 추가해 줘.",
        )) assertTrue(device.respond(text, null).reply.cards.isEmpty(), text)
        val simple = device.respond("여행 적금 70만 원으로 바꿔줘", null).reply.cards
        assertTrue(simple.none { it.entry is Entry.Goal })
        val explicit = device.respond("여행 목표 금액을 80만 원으로 바꿔줘", null)
        assertEquals(800_000L, assertIs<Entry.Goal>(explicit.reply.cards.single().entry).target)
    }

    private val now = LocalDate.of(2026, 12, 26)
    private val netflix = SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = LocalDate.of(2027, 1, 5).toEpochDay())
    private val full = Assistant(emptyList(), now.toEpochDay(), listOf(netflix,
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile"),
        SampleCharge("g1", "ChatGPT", 29_000, 3, false, 29_000, service = "chatgpt", label = "개인"),
        SampleCharge("g2", "ChatGPT", 29_000, 12, false, 29_000, service = "chatgpt", label = "회사")), demo = false,
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25), BankPlan("s", BankKind.SAVINGS, "여행 적금", 500_000, 10)),
        assets = listOf(AssetBalance("정기예금", AssetKind.DEPOSIT, 1_200_000, now.toEpochDay() - 40)))
    private val empty = Assistant(emptyList(), now.toEpochDay(), emptyList(), demo = false)

    private fun entries(text: String, engine: Assistant = empty) = engine.respond(text, null).reply.cards.map { it.entry }
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun charge(service: String, name: String, amount: Long, day: Int, fixed: Boolean = false) =
        Entry.Charge(null, service, name, "", fixed, amount, Currency.KRW, day, 1, null, false)

    @Test fun regularPaymentsAreReadFromEverydayWords() {
        for (text in listOf("넷플릭스 17,000원 매달 5일", "넷플 만칠천원 5일마다 나가", "매달 5일에 넷플릭스 17000원 빠져나가", "넷플릭스 1만7천원 5일 추가해줘",
            "나 요즘 넷플릭스 봐, 매달 5일에 17,000원씩 나가")) assertEquals(listOf(charge("netflix", "넷플릭스", 17_000, 5)), entries(text), text)
        assertEquals(listOf(charge(CUSTOM_SERVICE, "월세", 500_000, 1, fixed = true)), entries("월세 50만원 매달 1일"))
        assertEquals(listOf(charge("netflix", "넷플릭스", 17_000, 5), charge("tving", "티빙", 9_500, 12)), entries("넷플릭스 17000원 5일이랑 티빙 9500원 12일"))
        assertEquals(Entry.Charge(null, "claude", "Claude", "", false, 2_000, Currency.USD, 3, 1, null, false), entries("클로드 20달러 매달 3일").single())
        assertEquals(Entry.Charge(null, "tving", "티빙", "", false, 114_000, Currency.KRW, 5, 12, day(2027, 3, 5), false),
            entries("티빙 연간 11만4천원 내년 3월 5일").single())
        assertEquals(Entry.Charge(null, "spotify", "Spotify Premium", "", false, 10_900, Currency.KRW, 20, 1, day(2027, 1, 20), true),
            entries("스포티파이 한달 무료체험 중이고 1월 20일부터 10,900원").single())
    }

    @Test fun moneyPlansAssetsAndGoalsGoToTheirOwnPlace() {
        assertEquals(Entry.Plan(null, BankKind.SALARY, "월급", 3_000_000, 25), entries("월급 300만원 25일").single())
        for (text in listOf("월급은 삼백이고 25일에 들어와", "월급 300 25일")) assertEquals(3_000_000L, (entries(text).single() as Entry.Plan).amount, text)
        assertEquals(Entry.Plan(null, BankKind.SAVINGS, "적금", 500_000, 10), entries("적금 매달 오십씩 10일").single())
        assertEquals(Entry.Asset(null, AssetKind.DEPOSIT, "예금", 5_000_000), entries("예금 500만원 있어").single())
        assertEquals(Entry.Asset(null, AssetKind.DEPOSIT, "정기예금", 10_000_000, day(2027, 6, 30)), entries("정기예금 1000만원 내년 6월 30일 만기").single())
        assertEquals(Entry.Asset(null, AssetKind.LOAN, "전세대출", 60_000_000), entries("전세대출 6천만원 남았어").single())
        val goal = Entry.Goal("여행 자금", 3_000_000, YearMonth.of(2027, 6))
        assertEquals(goal, entries("내년 6월까지 여행 자금 300만원 모으고 싶어").single())
        assertEquals(goal.copy(planIds = setOf("s")), entries("내년 6월까지 여행 자금 300만원 모으고 싶어", full).single(), "적어 둔 적금을 이어 준다")
    }

    @Test fun existingRecordsAreChangedCheckedOrRemovedInsteadOfAddedAgain() {
        fun changed(text: String) = entries(text, full).single()
        val price = Entry.Charge("n", "netflix", "넷플릭스", "", false, 17_000, Currency.KRW, null, null, null, false)
        for (text in listOf("넷플릭스 17,000원으로 올랐어", "넷플릭스 17,000원으로 바꿔줘", "넷플릭스 17,000원")) assertEquals(price, changed(text), text)
        assertEquals(price.copy(amount = null, currency = null, day = 25), changed("넷플릭스 결제일 25일로 바꿔줘"))
        assertEquals(Entry.Plan("pay", BankKind.SALARY, "월급", 3_200_000, null), changed("월급 20만원 올랐어"))
        // 지금 금액보다 작은 "5천원"은 오른 만큼이고, 더 큰 "17,000원"은 오른 뒤의 금액이다.
        for (text in listOf("넷플릭스 5천원 올려줘", "넷플릭스 5천원 올랐어")) assertEquals(price.copy(amount = 18_500), changed(text), text)
        assertEquals(price, changed("넷플릭스 17000원 올랐네"))
        assertEquals(price.copy(amount = 11_500), changed("넷플릭스 2천원 내려줘"))
        assertEquals(Entry.Asset("정기예금", AssetKind.DEPOSIT, "정기예금", 1_500_000), changed("정기예금 150만원 됐어"))
        assertEquals(Entry.Check("s"), changed("여행 적금 넣었어"))
        assertEquals(Entry.Remove(Shelf.CHARGE, "m"), changed("통신비 지워줘"))
        val which = full.respond("챗지피티 3만원으로 바꿔줘", null)
        assertEquals(listOf("ChatGPT · 개인", "ChatGPT · 회사"), which.reply.choices)
        assertEquals("g2", (full.respond("회사", which.topic).reply.cards.single().entry as Entry.Charge).id)
    }

    @Test fun aCancellationIsRecordedOnlyAfterTheUserSaysItIsDone() {
        val asked = full.respond("넷플릭스 해지 신청했어", null)
        // 결제처를 몰라도 신청한 날과 확인할 날은 적을 수 있다. 결제처는 말하면 채운다.
        assertEquals(Entry.Stop("netflix", BillingChannel.UNKNOWN, now.toEpochDay(), day(2027, 1, 5)), asked.reply.cards.single().entry)
        val card = full.respond("App Store에서 결제했어", asked.topic).reply.cards.single()
        assertEquals(Entry.Stop("netflix", BillingChannel.APPLE, now.toEpochDay(), day(2027, 1, 5)), card.entry)
        for (text in listOf("넷플릭스 해지하고 싶어", "넷플릭스 해지해줘", "넷플릭스 어떻게 해지해?", "넷플릭스 해지했나?", "넷플릭스 해지한 거 맞나")) assertTrue(entries(text, full).isEmpty(), text)
    }

    @Test fun whatIsMissingIsAskedForAndTheAnswerIsPutInItsPlace() {
        val amount = empty.respond("넷플릭스 등록해줘", null)
        assertTrue(amount.reply.title.contains("얼마"))
        val day = empty.respond("17000", amount.topic)
        assertTrue(day.reply.title.contains("며칠"))
        val card = empty.respond("5일", day.topic)
        assertEquals(charge("netflix", "넷플릭스", 17_000, 5), card.reply.cards.single().entry)
        val fixed = empty.respond("아니 만팔천원", card.topic)
        assertEquals(18_000L, (fixed.reply.cards.single().entry as Entry.Charge).amount)
        assertEquals(Act.ACCEPT, empty.respond("응 맞아", fixed.topic).act)
        assertEquals(Act.DECLINE, empty.respond("아니야", fixed.topic).act)
        // 엉뚱한 답에는 값을 지어내지 않고 다시 묻는다.
        assertTrue(empty.respond("글쎄", amount.topic).reply.cards.isEmpty())
        // 다른 이야기를 하면 그 질문에 답한다.
        assertTrue(full.respond("이번 달 정기지출 얼마야?", amount.topic).reply.title.contains("126,500원"))
    }

    @Test fun talkThatIsNotAnOwnRecordNeverMakesACard() {
        for (text in listOf("스타벅스에서 6천원 썼어", "어제 마트에서 3만원 썼어", "친구가 넷플릭스 17,000원 낸대", "누나는 월급이 400만원이래", "만약 넷플릭스가 20,000원으로 오르면 어떡하지",
            "엄마한테 30만원 보내줘", "삼성전자 100만원어치 사줘", "넷플릭스 17,000원 맞아?", "예금 500만원 있으면 이자 얼마야?", "넷플릭스 얼마야?", "오늘 날씨 어때", "안녕"))
            for ((name, engine) in listOf("empty" to empty, "full" to full)) assertTrue(entries(text, engine).isEmpty(), "$name $text")
    }

    @Test fun oneSentenceMayHoldSeveralItemsOrOneItemInTwoParts() {
        assertEquals(listOf(Entry.Plan(null, BankKind.SALARY, "월급", 1_980_000, 5), Entry.Plan(null, BankKind.TRANSFER, "엄마 생활비", 400_000, 6)),
            entries("매월 5일에 월급 198만원 들어오고 매월 6일에 엄마 생활비 40만원 보내드려요"))
        assertEquals(Entry.Plan(null, BankKind.SALARY, "월급", 3_100_000, 25), entries("월급날은 25일이고 월급은 310만원이야").single())
        assertEquals(20, (entries("넷플릭스 결제일 7일에서 20일로 바꿔줘", full).single() as Entry.Charge).day, "뒤에 말한 날이 맞다")
    }

    @Test fun aCardIsCorrectedAcceptedOrDroppedInEverydayWords() {
        val card = full.respond("통신비 52000원으로 바뀜", null)
        val fixed = full.respond("아 오만삼천원이네", card.topic)
        assertEquals(53_000L, (fixed.reply.cards.single().entry as Entry.Charge).amount)
        for (yes in listOf("응", "맞다니까", "예 맞습니다", "네 그렇게요", "ㅇㅇ", "이걸로 해줘")) assertEquals(Act.ACCEPT, full.respond(yes, fixed.topic).act, yes)
        for (no in listOf("아니", "헐 아니 지우지 마", "아냐 관두자", "취소", "됐어")) assertEquals(Act.DECLINE, full.respond(no, fixed.topic).act, no)
        for (other in listOf("오늘 날씨 어때", "음 글쎄")) assertFalse(full.respond(other, fixed.topic).act == Act.ACCEPT, other)
    }

    @Test fun aGoalCanBeRaisedPostponedOrRemovedByTalk() {
        val engine = Assistant(emptyList(), now.toEpochDay(), emptyList(), demo = false,
            goals = listOf(GoalView("g", "여행 자금", "", target = 1_500_000, deadline = YearMonth.of(2027, 6))))
        assertEquals(Entry.Goal("여행 자금", 2_000_000, YearMonth.of(2027, 6), id = "g"), entries("여행 자금 목표 200만원으로 바꿔줘", engine).single())
        assertEquals(Entry.Goal("여행 자금", 1_500_000, YearMonth.of(2027, 9), id = "g"), entries("여행 자금 목표 2027년 9월까지로 미뤄줘", engine).single())
        assertEquals(Entry.Remove(Shelf.GOAL, "g"), entries("여행 자금 목표 지워줘", engine).single())
        assertEquals(Entry.Goal("에어컨", 1_300_000, YearMonth.of(2027, 6)), entries("에어컨 사게 2027년 6월까지 130만원 목표로 잡자").single())
    }

    @Test fun moneyIsNeverSentAndNeverMistakenForAnAsset() {
        for (text in listOf("동생 계좌로 3만원만 쏴줘", "지금 할머니 계좌에 5만원 넣어드려", "엄마한테 10만원 보내줘")) {
            assertEquals(emptyList<Entry>(), entries(text), text)
            assertTrue("대신하지 않아요" in empty.respond(text, null).reply.title, text)
        }
    }
}
