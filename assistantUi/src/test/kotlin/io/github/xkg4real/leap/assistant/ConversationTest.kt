package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.followup.subscriptionServices
import java.time.LocalDate
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import org.junit.Assert.*
import org.junit.Test

class ConversationTest {
    private val netflix = SampleCharge("netflix", "넷플릭스", 13_500, 23, false, 13_500)
    private val charges = listOf(netflix, SampleCharge("claude", "Claude", 9_000, 25, false, 9_000))
    private val plans = listOf(
        BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 5),
        BankPlan("savings", BankKind.SAVINGS, "여행 적금", 500_000, 10),
        BankPlan("cma", BankKind.CMA, "CMA", 300_000, 15),
    )
    private val engine = Assistant(emptyList(), 20_000, charges, demo = false, bankPlans = plans)

    @Test fun recurringExpensesCanBeNarrowedBeforeAnnualizingSubscriptions() {
        val all = charges + SampleCharge("power", "전기요금", 35_000, 10, true, 35_000)
        val expenses = Assistant(emptyList(), 20_000, all, demo = false)
        val start = expenses.respond("이번 달 정기지출 얼마야?", null)
        assertEquals(Topic.Expenses, start.topic)
        assertTrue(expenses.respond("고정비는 얼마야?", start.topic).reply.title.contains("35,000원"))
        val fees = expenses.respond("그중 구독료는?", start.topic)
        assertEquals(Topic.Fees, fees.topic)
        assertTrue(fees.reply.title.contains("22,500원"))
        assertTrue(expenses.respond("그럼 1년이면?", fees.topic).reply.title.contains("270,000원"))
    }

    @Test fun followUpsKeepOneServiceAndAnExplicitSwitchWins() {
        val start = engine.respond("넷플릭스 얼마야?", null)
        assertEquals(Topic.Service("netflix"), start.topic)
        assertTrue(start.reply.title.contains("13,500원"))
        val yearly = engine.respond("그럼 그거 1년이면?", start.topic)
        assertTrue(yearly.reply.title.contains("162,000원"))
        assertEquals(start.topic, yearly.topic)
        val savings = engine.respond("해지하면 얼마나 아껴?", yearly.topic)
        assertEquals(AssistantLink.Guide("netflix"), savings.reply.link)
        val date = engine.respond("결제일은 언제야?", savings.topic)
        assertTrue(date.reply.detail.contains("23일"))
        assertFalse(date.reply.detail.contains("25일"))
        val changed = engine.respond("그럼 클로드는 얼마야?", date.topic)
        assertEquals(Topic.Service("claude"), changed.topic)
        assertTrue(engine.respond("1년에 얼마야?", changed.topic).reply.title.contains("108,000원"))
    }

    @Test fun unscopedAnnualCostAndInvalidRequestsNeverInheritAnUnrelatedService() {
        val previous = Topic.Service("netflix")
        val all = engine.respond(YEAR_QUESTION, previous)
        assertEquals(Topic.Fees, all.topic)
        assertTrue(all.reply.title.contains("270,000원"))
        for (raw in listOf("이체해 줘", "그럼 OTP 1234", "지난달 얼마였어?",
            "그거 1년이면?".padEnd(IntentModel.MAX_LENGTH + 1))) {
            val result = engine.respond(raw, previous)
            assertNull(raw, result.topic)
            assertFalse(raw, (result.reply.title + result.reply.detail).contains("13,500"))
            assertNull(raw, engine.respond("얼마야?", result.topic).topic)
        }
        // 두 가지를 함께 물으면 앞의 주제가 아니라 말한 두 가지만 더한다.
        val both = engine.respond("넷플릭스랑 클로드 얼마야?", previous).reply
        assertTrue(both.title, both.title.contains("22,500원") && both.detail.contains("넷플릭스 · 월 13,500원"))
        // 가리키는 말만 있으면 앞의 서비스로 안내한다. 해지는 대신 하지 않는다.
        val stop = engine.respond("그거 해지해 줘", previous).reply
        assertEquals(AssistantLink.Guide("netflix"), stop.link)
        assertTrue(stop.detail.contains("대신 해지할 수는 없어요"))
    }

    @Test fun planAndItsExplanationAreDerivedFromTheCurrentSnapshot() {
        val budget = engine.respond(PAY_QUESTION, null)
        assertEquals(Topic.Budget, budget.topic)
        val plan = engine.respond("그럼 적금과 CMA까지 빼면?", budget.topic)
        assertEquals(Topic.Allocation, plan.topic)
        assertEquals(monthlyPlan(charges, plans), plan.reply.plan)
        assertEquals(2_177_500L, plan.reply.plan?.unallocated)
        val changed = Assistant(emptyList(), 20_000, listOf(netflix), false, bankPlans = plans)
        val detail = changed.respond("어떻게 계산했어?", plan.topic)
        assertEquals(Topic.Allocation, detail.topic)
        assertTrue(detail.reply.detail.contains("월급 3,000,000원 − 정기지출 13,500원 − 적금 500,000원 − CMA 300,000원 = 2,186,500원"))
        assertFalse(detail.reply.detail.contains("여행 적금"))
    }

    @Test fun bankFollowUpsStayOnTheirSchedule() {
        val start = engine.respond("적금 납입일 알려줘", null)
        assertEquals(Topic.Bank(BankTopic.SAVINGS), start.topic)
        assertTrue(engine.respond("그럼 얼마야?", start.topic).reply.title.contains("500,000원"))
        assertEquals(Topic.Bank(BankTopic.SALARY), engine.respond("월급은 얼마야?", start.topic).topic)
    }

    private val trip = GoalView("g1", "여행 경비", "확인한 금액 520,000원\n45만 원 남음")
    private val house = GoalView("g2", "전세 보증금", "2,000만 원 남음")
    private fun withGoals(vararg goals: GoalView) = Assistant(emptyList(), 20_000, charges, demo = false, bankPlans = plans, goals = goals.toList())

    @Test fun oneConversationAnswersForTheGoalThatWasNamed() {
        val one = withGoals(trip)
        val progress = one.respond("목표 진행 상황 보여줘", null)
        assertEquals(Topic.Goal("g1"), progress.topic)
        assertEquals(Reply(trip.title, trip.detail, AssistantLink.Goal("g1")), progress.reply)
        assertEquals(trip.detail, one.respond("얼마 남았어?", progress.topic).reply.detail)
        assertTrue(one.respond("어떻게 계산했어?", progress.topic).reply.title.contains("목표 종류"))
        assertEquals(trip.detail, one.respond("목표 금액을 달성하려면 매월 얼마를 저축해야 해?", null).reply.detail)
        val two = withGoals(trip, house)
        val which = two.respond("목표 진행 상황 보여줘", null)
        // 여러 목표 가운데 하나를 대신 고르지 않는다.
        assertNull(which.topic)
        assertEquals(listOf("여행 경비 목표 얼마나 남았어?", "전세 보증금 목표 얼마나 남았어?"), which.reply.choices)
        for ((question, goal) in which.reply.choices.zip(listOf(trip, house))) assertEquals(Topic.Goal(goal.id), two.respond(question, null).topic)
        assertEquals("2,000만 원 남음", two.respond("전세 보증금 얼마 남았어?", null).reply.detail)
        assertEquals(house.detail, two.respond("얼마 남았어?", Topic.Goal("g2")).reply.detail)
        val none = withGoals().respond("목표 진행 상황 보여줘", Topic.Goal("g1"))
        assertEquals("아직 정한 목표가 없어요", none.reply.title)
        assertNull(none.topic)
        assertTrue(withGoals(GoalView("x", "PIN 5445", "금액")).respond("목표 진행 상황 보여줘", null).reply.title.contains("없어요"))
    }

    @Test fun checkRequestsNeverExecuteAnInstruction() {
        val goals = withGoals(trip)
        val request = "그럼 다음 점검 예약해 줘"
        assertEquals(AssistantLink.CheckSchedule("g1"), goals.respond(request, Topic.Goal("g1")).reply.link)
        assertEquals(AssistantLink.CheckSchedule(), engine.respond(request, null).reply.link)
        assertEquals(AssistantLink.CheckSchedule(), engine.respond(request, Topic.Goal("gone")).reply.link)
        for (invalid in listOf("점검 예약하고 3만 원 이체해", "점검 예약해 줘 123456", "다음주 수요일 점검 예약")) {
            val reply = goals.respond(invalid, Topic.Goal("g1")).reply
            assertNull(invalid, reply.link)
            assertTrue(invalid, reply.cards.isEmpty())
        }
    }

    @Test fun theConversationIsKeptUntilTheDayModeOrClear() {
        val session = AssistantSession()
        val seen = Seen(emptyList(), emptyList())
        session.enter(20_000, false)
        session.topic = Topic.Service("netflix")
        session.add(Turn("넷플릭스 얼마야?", Reply("답", ""), seen, null))
        session.enter(20_000, false)
        assertEquals(Topic.Service("netflix"), session.topic)
        // 날짜가 바뀌면 앞의 말을 잇지 않지만 읽던 대화는 남긴다.
        session.enter(20_001, false)
        assertNull(session.topic)
        assertEquals(1, session.history.size)
        // 둘러보기의 예시와 내 기록의 대화는 섞지 않는다.
        session.enter(20_001, true)
        assertTrue(session.history.isEmpty())
        repeat(40) { session.add(Turn("$it", Reply("답", ""), seen, null)) }
        assertEquals(30, session.history.size)
        assertEquals("39", session.history.last().question)
        val before = session.generation
        session.clear()
        assertTrue(session.history.isEmpty() && session.input.isEmpty() && session.generation > before)
    }

    @Test fun everyListedServiceCanBeAskedByNameAndFollowedUp() {
        val today = LocalDate.of(2026, 12, 20).toEpochDay()
        for (service in subscriptionServices) {
            val engine = Assistant(emptyList(), today, listOf(SampleCharge(service.id, service.name, 9_900, 25, false, 9_900)), demo = false)
            val first = engine.respond("${service.name} 얼마야?", null)
            assertEquals(service.name, "12월 구독료 예정 9,900원", first.reply.title)
            assertEquals(service.name, Topic.Service(service.id), first.topic)
            assertTrue(service.name, engine.respond("결제일은 언제야?", first.topic).reply.title.startsWith("12월 남은 결제 예정"))
            assertTrue(service.name, engine.respond("1년이면 얼마야?", first.topic).reply.title.contains("118,800원"))
            assertEquals(service.name, "${service.name} 해지 방법", engine.respond("해지 방법은?", first.topic).reply.title)
        }
    }
}
