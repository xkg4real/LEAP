package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.MonthCalendar
import io.github.xkg4real.leap.concept.sums
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 대화가 말하는 날짜와 금액은 오늘 화면의 달력과 같아야 한다. 한 앱에서 두 숫자가 다르면 어느 쪽도 믿을 수 없다. */
class ChatCalendarTest {
    private fun bill(name: String, amount: Long, day: Int) = Expense(name, name, amount, day, service = CUSTOM_SERVICE)
    private fun dated(name: String, amount: Long, first: LocalDate, every: Int = 1, trial: Boolean = false) =
        Expense(name, name, amount, first.dayOfMonth, service = CUSTOM_SERVICE, every = every, first = first.toEpochDay(), trial = trial)
    private fun ask(today: LocalDate, question: String, expenses: List<Expense>, plans: List<BankPlan> = emptyList()) =
        LedgerAssistant(Ledger(emptyList(), expenses, bankPlans = plans), today).ask(question, null).reply

    @Test fun aSubscriptionLeftOutFromNextMonthIsNotCounted() {
        val today = LocalDate.of(2026, 12, 27)
        val book = listOf(bill("넷플", 17_000, 5), bill("통신", 55_000, 25), bill("왓챠", 13_900, 9).copy(excludedFrom = YearMonth.of(2027, 1)))
        val next = ask(today, "다음 달에 뭐 나가?", book)
        assertTrue("72,000원" in next.title && "왓챠" !in next.detail, "$next")
        assertTrue("왓챠" in ask(today, "9일에 뭐 나가?", book).detail)
        // 체험이 끝나기 전에 빼기로 한 것은 이번 달에도 다음 달에도 나가지 않는다.
        val trial = listOf(bill("넷플", 17_000, 5), dated("체험", 9_900, LocalDate.of(2027, 1, 20), trial = true).copy(excludedFrom = YearMonth.of(2027, 1)))
        assertTrue("17,000원" in ask(today, "다음 달에 뭐 나가?", trial).title)
        assertTrue("1건" in ask(today, "이번 달에 몇 건 나가?", trial).title)
    }

    @Test fun aLateDayIsCutOnlyInShortMonths() {
        val february = LocalDate.of(2027, 2, 10)
        val rent = listOf(bill("월세", 500_000, 31))
        assertTrue("31일  월세" in ask(february, "3월에 뭐 나가?", rent).detail)
        assertTrue("30일  월세" in ask(february, "4월에 뭐 나가?", rent).detail)
        assertTrue("월세" in ask(february, "3월 31일에 뭐 나가?", rent).detail.substringBefore("가장 가까운"))
        assertTrue("매월 말일" in ask(february, "월세 며칠마다 나가?", rent).let { it.title + it.detail })
        val yearly = listOf(dated("보험", 300_000, LocalDate.of(2024, 2, 29), every = 12))
        assertTrue("28일  보험" in ask(february, "28일에 뭐 나가?", yearly).detail)
        assertTrue("29일  보험" in ask(LocalDate.of(2028, 2, 10), "29일에 뭐 나가?", yearly).detail)
    }

    @Test fun aYearlyChargeThatPassedThisMonthStillBelongsToIt() {
        val today = LocalDate.of(2026, 12, 27)
        val book = listOf(bill("넷플", 17_000, 5), dated("도메인", 33_000, LocalDate.of(2024, 12, 10), every = 12))
        assertTrue("2건" in ask(today, "이번 달에 몇 건 나가?", book).title)
        assertTrue("도메인" in ask(today, "10일에 뭐 나가?", book).detail.substringBefore("가장 가까운"))
    }

    @Test fun aPlanOnThe31stIsSaidOnTheLastDayOfAShortMonth() {
        val plans = listOf(BankPlan("s", BankKind.SAVINGS, "청년 적금", 300_000, 31))
        assertTrue("28일  청년 적금" in ask(LocalDate.of(2027, 2, 28), "오늘 뭐 나가?", emptyList(), plans).detail)
    }

    @Test fun everyMonthOfALongPeriodIsAdded() {
        val book = listOf(bill("신문", 9_000, 1), bill("넷플", 17_000, 5), bill("통신", 55_000, 25), bill("월세", 500_000, 31))
        assertTrue("1,179,000원" in ask(LocalDate.of(2026, 12, 31), "1월 5일부터 3월 5일까지 뭐 나가?", book).title)
    }

    @Test fun theChatSaysTheSameAsTheCalendar() {
        val random = Random(20261227)
        val days = listOf(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 10), LocalDate.of(2027, 2, 28), LocalDate.of(2028, 2, 29), LocalDate.of(2027, 4, 10))
        val names = listOf("가람", "나루", "다온", "라온", "마루")
        repeat(120) { turn ->
            val today = days[turn % days.size]
            val month = YearMonth.from(today)
            val book = names.take(random.nextInt(1, 6)).map { name ->
                val amount = random.nextInt(1, 900) * 1_000L
                val first = today.plusDays(random.nextInt(-700, 62).toLong())
                val item = when (random.nextInt(4)) {
                    0 -> dated(name, amount, first, every = listOf(2, 3, 12).random(random))
                    1 -> dated(name, amount, today.plusDays(random.nextInt(0, 62).toLong()), trial = true)
                    else -> bill(name, amount, random.nextInt(1, 32))
                }
                item.copy(excludedFrom = month.plusMonths(random.nextInt(1, 9).toLong()))
            }
            for (ahead in 0L..3L) {
                val calendar = MonthCalendar(Ledger(emptyList(), book), month.plusMonths(ahead), today)
                val question = if (ahead == 0L) "이번 달에 몇 건 나가?" else "${calendar.month.monthValue}월에 뭐 나가?"
                val reply = ask(today, question, book)
                val wanted = calendar.days.flatMap { day -> day.payments.map { "${day.date.dayOfMonth}일 ${it.name}" } }
                val told = Regex("(\\d+일) +(\\S+) ·").findAll(reply.detail).map { "${it.groupValues[1]} ${it.groupValues[2]}" }.toList()
                assertEquals(wanted.toSet(), told.toSet(), "$today $question $reply $book")
                if (wanted.isNotEmpty()) assertTrue(calendar.days.flatMap { it.payments }.sums().text() in reply.title + reply.detail, "$today $question $reply $book")
                if (ahead == 0L && wanted.isNotEmpty()) assertTrue("${wanted.size}건" in reply.title, "$today $reply $book")
            }
        }
    }
}
