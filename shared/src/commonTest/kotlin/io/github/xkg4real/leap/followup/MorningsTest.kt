package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 앱을 연 날부터 미리 센 아침 알림. 오늘 본 것과 전에 알린 것은 다시 세지 않는다. */
class MorningsTest {
    private val today = LocalDate.of(2027, 3, 10)
    private val now = today.toEpochDay()
    private val empty = Ledger(emptyList(), emptyList())
    private val task = CheckTask("t", "시험 점검", now + 2)
    /** 엿새 뒤부터 갱신을 미리 알려 주는 제안이 나온다. */
    private val yearly = Expense("tving", "시험 구독", 129_000, 23, service = "tving", every = 12, first = now + 13)
    private val renewing = empty.copy(expenses = listOf(yearly))

    /** 며칠 뒤에 몇 가지를 알리는지. */
    private fun Ledger.mornings(reminders: Boolean = false, days: Int = 60) = mornings(today, reminders, days).map { (it.day - now).toInt() to it.count }

    @Test
    fun onlyWhatIsNewAfterTodayIsTold() {
        assertEquals(emptyList(), empty.mornings())
        assertEquals(emptyList(), empty.copy(tasks = listOf(task.copy(dueDay = now), task.copy(id = "late", dueDay = now - 3))).mornings())
        assertEquals(listOf(2 to 1, 6 to 1), renewing.copy(tasks = listOf(task)).mornings())
        assertEquals(listOf(6 to 2), renewing.copy(tasks = listOf(task.copy(dueDay = now + 6))).mornings())
        assertEquals(emptyList(), empty.copy(tasks = listOf(task)).mornings(days = 1))
        // 매달 하는 점검은 다음 달에 새로 생긴 일이다.
        assertEquals(listOf(31, 61).map { it to 1 }, empty.copy(tasks = listOf(CheckTask("t", "시험 점검", now, monthly = true))).mornings(days = 61))
        // 끝낸 점검과 확인한 해지 기록은 할 일이 아니다.
        assertEquals(emptyList(), empty.copy(tasks = listOf(task.copy(completedDays = listOf(now + 2)))).mornings())
        val stop = FollowUp("r", "netflix", BillingChannel.WEB, now - 9, now + 4, remind = false)
        assertEquals(listOf(4 to 1), empty.copy(records = listOf(stop)).mornings())
        assertEquals(emptyList(), empty.copy(records = listOf(stop.recordResult(Outcome.NO_CHARGE, now + 4))).mornings())
    }

    @Test
    fun anIdeaHiddenForTheDayDoesNotComeBackAsNews() {
        val waiting = empty.copy(bankPlans = listOf(BankPlan("p", BankKind.SAVINGS, "시험 적금", 100_000, 10)))
        val idea = waiting.ideas(now).single()
        val hidden = waiting.copy(ideaPauses = mapOf(idea.key to now + 1))
        assertTrue(hidden.ideas(now).isEmpty() && hidden.ideas(now + 1).isNotEmpty())
        assertEquals(waiting.mornings(), hidden.mornings())
        assertTrue(hidden.mornings().none { it.first == 1 })
    }

    /** 두 알림이 한꺼번에 울리지 않는다. 그날 세지 않은 것은 다음 날 아침에 알린다. */
    @Test
    fun onADayWithAScheduleNoticeTheMorningOneWaits() {
        val bill = Expense("mobile", "통신비", 42_000, 12, fixed = true, remind = true)
        val ledger = renewing.copy(expenses = listOf(yearly, bill), tasks = listOf(task))
        assertEquals(listOf(3 to 1, 6 to 1), ledger.mornings(reminders = true))
        assertEquals(listOf(2 to 1, 6 to 1), ledger.mornings(reminders = false), "일정 알림을 껐으면 기다리지 않는다")
    }

    /** 일정 알림이 알리는 점검과 해지 기록은 두 번 알리지 않는다. */
    @Test
    fun whatTheScheduleNoticeTellsIsCountedOnlyWhenThatIsOff() {
        val ledger = empty.copy(records = listOf(FollowUp("r", "chatgpt", BillingChannel.GOOGLE_PLAY, now - 3, now + 5, remind = true)), tasks = listOf(task.copy(remind = true)))
        assertEquals(emptyList(), ledger.mornings(reminders = true))
        assertEquals(listOf(2 to 1, 5 to 1), ledger.mornings(reminders = false))
    }

    @Test
    fun anIdeaPutOffToALaterDayIsCountedOnThatDay() {
        val idea = renewing.ideas(now + 6).single()
        val booked = renewing.copy(tasks = listOf(task.copy(dueDay = now + 9, ideaKey = idea.key)))
        assertEquals(listOf(9 to 1), booked.mornings())
        assertEquals(setOf("check:t:${now + 9}"), booked.chores(now + 9, reminders = false, includePaused = false))
    }

    @Test
    fun theTextSaysOnlyHowMany() {
        assertEquals("LEAP이 살펴본 할 일이 2가지 있어요", morningTitle(2))
        assertTrue((morningTitle(2) + MORNING_TEXT).filter { it.isDigit() } == "2" && subscriptionServices.none { it.name in morningTitle(2) + MORNING_TEXT })
    }
}
