package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        val expenses = Assistant(emptyList(), 20_000, all, demo = false, scope = AssistantScope.EXPENSE)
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
        for (raw in listOf("그거 해지해 줘", "이체해 줘", "그럼 OTP 1234", "지난달 얼마였어?",
            "넷플릭스랑 클로드 얼마야?", "그거 1년이면?".padEnd(IntentModel.MAX_LENGTH + 1))) {
            val result = engine.respond(raw, previous)
            assertNull(result.topic, raw)
            assertFalse((result.reply.title + result.reply.detail).contains("13,500"), raw)
            assertNull(engine.respond("얼마야?", result.topic).topic, raw)
        }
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

    @Test fun scopedFollowUpsDoNotBroadenAccess() {
        val savings = Assistant(emptyList(), 20_000, charges, false, bankPlans = plans, scope = AssistantScope.SAVINGS)
        val start = savings.respond("적금 납입일 알려줘", null)
        assertEquals(Topic.Bank(BankTopic.SAVINGS), start.topic)
        assertTrue(savings.respond("그럼 얼마야?", start.topic).reply.title.contains("500,000원"))
        assertNull(savings.respond("월급은 얼마야?", start.topic).topic)
        assertNull(savings.respond("1년이면?", Topic.Service("netflix")).topic)
        assertNull(savings.respond("어떻게 계산했어?", Topic.Allocation).reply.plan)
        val goal = Assistant(emptyList(), 20_000, null, scope = AssistantScope.GOAL, goal = "여행" to "45만 원 남음")
        val progress = goal.respond("목표 진행 상황 보여줘", null)
        assertEquals(Topic.Goal, progress.topic)
        assertEquals("45만 원 남음", goal.respond("얼마 남았어?", progress.topic).reply.detail)
        assertTrue(goal.respond("어떻게 계산했어?", progress.topic).reply.title.contains("목표 종류"))
        val removed = Assistant(emptyList(), 20_000, null, scope = AssistantScope.GOAL)
        assertNull(removed.respond("얼마 남았어?", progress.topic).topic)
    }

    @Test fun checkRequestsRequireAnAllowedScopeAndNeverExecuteAnInstruction() {
        val scoped = Assistant(emptyList(), 20_000, null, scope = AssistantScope.GOAL, goal = "여행" to "45만 원 남음")
        val request = "그럼 다음 점검 예약해 줘"
        assertEquals(AssistantLink.CheckSchedule(true), scoped.respond(request, Topic.Goal).reply.link)
        assertEquals(AssistantLink.CheckSchedule(false), engine.respond(request, null).reply.link)
        for (invalid in listOf("점검 예약하고 3만 원 이체해", "점검 예약해 줘 123456", "다음주 수요일 점검 예약")) {
            assertNull(scoped.respond(invalid, Topic.Goal).reply.link)
        }
        val missing = Assistant(emptyList(), 20_000, null, scope = AssistantScope.GOAL)
        assertNull(missing.respond(request, Topic.Goal).reply.link)
    }

    @Test fun topicIsBoundToOneRouteScopeDayAndMode() {
        val session = AssistantSession()
        val topic = Topic.Service("netflix")
        session.rememberTopic("expense", 20_000, false, topic)
        assertEquals(topic, session.current("expense", 20_000, false))
        assertNull(AssistantSession().current("expense", 20_000, false))
        assertNull(session.current("savings", 20_000, false))
        assertNull(session.current("expense", 20_001, false))
        assertNull(session.current("expense", 20_000, true))
        session.clear()
        assertNull(session.current("expense", 20_000, false))
    }

    @Test fun everyListedServiceCanBeAskedByNameAndFollowedUp() {
        val today = LocalDate.of(2026, 12, 20).toEpochDay()
        for (service in subscriptionServices) {
            val engine = Assistant(emptyList(), today, listOf(SampleCharge(service.id, service.name, 9_900, 25, false, 9_900)), demo = false)
            val first = engine.respond("${service.name} 얼마야?", null)
            assertEquals("12월 구독료 예정 9,900원", first.reply.title, service.name)
            assertEquals(Topic.Service(service.id), first.topic, service.name)
            assertTrue(engine.respond("결제일은 언제야?", first.topic).reply.title.startsWith("12월 남은 결제 예정"), service.name)
            assertTrue(engine.respond("1년이면 얼마야?", first.topic).reply.title.contains("118,800원"), service.name)
            assertEquals("${service.name} 해지 방법", engine.respond("해지 방법은?", first.topic).reply.title, service.name)
        }
    }
}
