package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.caption
import io.github.xkg4real.leap.followup.pausingIdea
import io.github.xkg4real.leap.followup.recordEvent
import io.github.xkg4real.leap.followup.reviewing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodayBoardTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val record = FollowUp("r", "netflix", BillingChannel.WEB, now - 9, now, true)
    private val later = record.copy(id = "later", dueDay = now + 4)
    private val charged = record.copy(id = "charged").recordResult(Outcome.CHARGED, now)
    private fun expense(id: String, day: Int) = Expense(id, id, 1_000, day)
    private fun ledger(records: List<FollowUp> = emptyList(), vararg expenses: Expense) = Ledger(records, expenses.toList())
    private fun board(book: Ledger) = TodayBoard(book, today)

    @Test
    fun saysTheMostUrgentThingFirst() {
        assertEquals(Headline.START, board(ledger()).headline)
        // 입출금이나 자산만 적은 사람도 구독을 등록하는 첫 화면을 본다.
        assertEquals(Headline.START, board(ledger().copy(bankPlans = listOf(BankPlan("p", BankKind.SALARY, "월급", 1, 25)))).headline)
        assertEquals(Headline.DUE, board(ledger(listOf(charged, record, later), expense("a", 25))).headline)
        assertEquals(Headline.CHARGED, board(ledger(listOf(charged, later), expense("a", 25))).headline)
        assertEquals(Headline.NEXT, board(ledger(listOf(later), expense("a", 20))).headline)
        assertEquals(Headline.REVIEW, board(ledger(listOf(later), expense("a", 5))).headline)
        assertEquals(Headline.ALL_PASSED, board(ledger(emptyList(), expense("a", 5))).headline)
        assertEquals(Headline.NONE_THIS_MONTH, board(ledger(emptyList(), expense("a", 5).copy(every = 12, first = now + 40))).headline)
        assertEquals(Headline.REVIEWED, board(ledger(listOf(record.recordResult(Outcome.NO_CHARGE, now)))).headline)
        // 합계에서 모두 뺐을 뿐 해지 기록은 없다. 하지 않은 확인을 마쳤다고 하지 않는다.
        val gone = expense("a", 25).copy(excludedFrom = month)
        assertEquals(Headline.NONE_THIS_MONTH, board(ledger(emptyList(), gone)).headline)
        assertEquals(Headline.REVIEWED, board(ledger(listOf(record.recordResult(Outcome.NO_CHARGE, now)), gone)).headline)
        assertEquals(Headline.EXPLORE, TodayBoard(ledger(), today, demo = true).headline)
    }

    @Test
    fun doesNotListTodaysPaymentsAgainBelowTheCalendar() {
        val calm = board(ledger(listOf(later), expense("b", 28), expense("a", 20), expense("past", 3)))
        assertEquals(listOf("a", "b"), calm.upcoming.map { it.id })
        assertEquals(listOf("b"), calm.later.map { it.id })
        assertEquals("later", calm.reviewLater?.id)
        assertFalse(calm.urgent)
        val busy = board(ledger(listOf(record, later), expense("a", 20)))
        assertEquals(emptyList(), busy.later)
        assertEquals("later", busy.reviewLater?.id)
        assertTrue(busy.urgent)
        // 달력이 없어도 급한 기록이 있으면 안내 대신 확인일을 따로 적는다.
        assertEquals("later", board(ledger(listOf(record, later))).reviewLater?.id)
        assertNull(board(ledger(listOf(later))).reviewLater)
        // 확인한 뒤에 결제 알림이 온 기록은 다시 볼 것으로 센다.
        val checked = record.recordResult(Outcome.NO_CHARGE, now)
        assertEquals(listOf("r"), TodayBoard(ledger(listOf(checked)), today, setOf("r")).due.map { it.id })
        assertEquals(listOf("r"), ledger(listOf(checked)).reviewing(setOf("r")).map { it.id })
        assertEquals(emptyList(), ledger(listOf(checked)).reviewing())
    }

    @Test
    fun aGuideTakesThePlaceOfTheCalendar() {
        fun guide(book: Ledger, demo: Boolean = false) = TodayBoard(book, today, demo = demo).run { calendar to guide }
        val checked = ledger(listOf(record.recordResult(Outcome.NO_CHARGE, now)))
        val salary = listOf(BankPlan("p", BankKind.SALARY, "월급", 1, 25))
        val gone = ledger(emptyList(), expense("a", 25).copy(excludedFrom = month))
        assertEquals(false to TodayGuide.REVIEW, guide(ledger(listOf(later))))
        assertEquals(false to TodayGuide.REVIEW, guide(ledger(listOf(later)), demo = true))
        assertEquals(false to TodayGuide.NONE_THIS_MONTH, guide(gone))
        assertEquals(false to TodayGuide.REVIEWED, guide(checked))
        assertEquals(false to TodayGuide.EXPLORE, guide(ledger(), demo = true))
        // 첫 화면과 급한 기록은 저마다 다른 카드가 말한다.
        for (book in listOf(ledger(), ledger(listOf(record)), ledger(listOf(charged, later)))) assertEquals(false to null, guide(book))
        // 달력이 있으면 해지 기록을 모두 확인했다는 말만 남긴다.
        assertEquals(true to TodayGuide.REVIEWED, guide(checked.copy(bankPlans = salary)))
        for (book in listOf(ledger(), ledger(listOf(later)), gone)) assertEquals(true to null, guide(book.copy(bankPlans = salary)))
        assertEquals(true to null, guide(ledger().copy(bankPlans = salary), demo = true))
        assertEquals(true to null, guide(ledger(listOf(later), expense("a", 5))))
    }

    @Test
    fun saysWhyNothingIsChargedOnlyWhenTheMonthIsEmpty() {
        val yearly = expense("year", 5).copy(every = 12, first = now + 40)
        assertEquals(listOf("year"), board(ledger(emptyList(), yearly)).absent.map { it.id })
        assertEquals(emptyList(), board(ledger(emptyList(), yearly, expense("past", 3))).absent)
        assertEquals(emptyList(), board(ledger(emptyList(), yearly.copy(excludedFrom = month))).absent)
    }

    @Test
    fun knowsWhetherWrittenThingsPushTheFirstButtonDown() {
        val asset = Holding("h", AssetKind.DEPOSIT, "예금", mapOf(month to 1L), now)
        for (quiet in listOf(ledger(), ledger().copy(holdings = listOf(asset, asset.copy(id = "far", maturity = now + 730))),
            ledger().copy(tasks = listOf(CheckTask("t", "점검", now).complete(now))))) assertFalse(quiet.fillsToday(today))
        // 상한을 지키고 있는 목표처럼 제안이 없는 기록도 제 카드가 나온다.
        for (book in listOf(ledger(emptyList(), expense("a", 5).copy(excludedFrom = month)), ledger(listOf(record)),
            ledger().copy(goals = listOf(Goal("g", "구독 하나만", GoalKind.SUBSCRIPTION_CAP, 1, month))), ledger().copy(tasks = listOf(CheckTask("t", "점검", now + 90))),
            ledger().copy(holdings = listOf(asset.copy(maturity = now + 90))))) assertTrue(book.fillsToday(today), "$book")
        // 제안을 모두 숨겨도 다시 보기 단추가 있는 카드는 남는다.
        val stale = ledger().copy(holdings = listOf(asset.copy(history = mapOf(month.minusMonths(2) to 1L), checkedDay = now - 60)))
        assertTrue(stale.fillsToday(today))
        val hidden = stale.ideas(now).fold(stale) { book, idea -> book.pausingIdea(idea.key, now) }
        assertEquals(emptyList(), hidden.ideas(now))
        assertTrue(hidden.fillsToday(today))
    }

    @Test
    fun theBellCountsOnlyRecordsWithRemindersOn() {
        val plan = BankPlan("p", BankKind.SALARY, "월급", 1, 20)
        val asset = Holding("h", AssetKind.DEPOSIT, "예금", mapOf(month to 1L), now, now + 7)
        val quiet = ledger(listOf(record.copy(remind = false)), expense("a", 20)).copy(bankPlans = listOf(plan), holdings = listOf(asset),
            tasks = listOf(CheckTask("t", "점검", now)))
        assertFalse(quiet.hasReminder(today))
        // 화면에는 알림을 켜지 않은 것도 오늘 화면과 똑같이 보여 준다. 한쪽에서만 '확인할 것이 없다'고 하지 않는다.
        assertEquals(listOf("r"), quiet.recordsToReview(now).map { it.id })
        assertEquals(board(quiet).due, quiet.recordsToReview(now))
        assertEquals(listOf("p") to listOf("h"), quiet.bankToday(today).map { it.id } to quiet.maturing(now).map { it.id })
        assertTrue(quiet.copy(records = listOf(record)).hasReminder(today))
        assertTrue(quiet.copy(bankPlans = listOf(plan.copy(remind = true))).hasReminder(today))
        assertTrue(quiet.copy(holdings = listOf(asset.copy(remind = true))).hasReminder(today))
        assertTrue(quiet.copy(tasks = listOf(CheckTask("t", "점검", now, remind = true))).hasReminder(today))
        assertTrue(quiet.copy(expenses = listOf(expense("a", 20).copy(remind = true))).hasReminder(today))
        assertEquals(emptyList(), quiet.copy(bankPlans = listOf(plan.copy(checkedMonth = month.toString()))).bankToday(today))
        // 31일 일정은 짧은 달의 말일에 온다.
        val short = LocalDate.of(2027, 2, 28)
        assertEquals(listOf("p"), quiet.copy(bankPlans = listOf(plan.copy(day = 31))).bankToday(short).map { it.id })
    }

    @Test
    fun recordRowsAndActivityUseTheSameWords() {
        assertEquals("오늘 · 직접 결제", record.caption(now))
        assertEquals("어제 · 직접 결제", record.caption(now + 1))
        assertEquals("12월 24일 · 직접 결제", later.caption(now))
        assertEquals("넷플릭스 · 해지 신청 기록", recordEvent(null, record))
        assertEquals("넷플릭스 · 날짜 및 알림 수정", recordEvent(record, record.copy(dueDay = now + 1)))
        assertEquals("넷플릭스 · 추가 결제 확인", recordEvent(record, charged))
        assertEquals("넷플릭스 · 확인 전으로 복원", recordEvent(charged, record))
    }
}
