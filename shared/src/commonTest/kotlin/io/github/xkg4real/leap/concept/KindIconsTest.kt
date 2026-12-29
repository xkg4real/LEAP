package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.payeeMarks
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.guide.ManualPlace
import kotlin.test.Test
import kotlin.test.assertEquals

/** 모르는 이름은 두 앱에서 조용히 영수증 그림이 된다. 앱이 정한 이름은 모두 제 그림이 있어야 한다. */
class KindIconsTest {
    private val today = LocalDate.of(2026, 12, 27).toEpochDay()
    private val month = YearMonth.of(2026, 12)

    @Test
    fun kindsInTheSameListHaveDifferentPictures() {
        val lists = mapOf("자산" to AssetKind.entries.map { it.icon }, "입출금" to BankKind.entries.map { it.icon },
            "목표" to GoalKind.entries.map { it.icon }, "공간" to Space.entries.map { it.picture }, "사용법" to ManualPlace.entries.map { it.icon })
        for ((list, names) in lists) assertEquals(names.size, names.mapNotNull(kindPictures::get).toSet().size, list)
    }

    @Test
    fun everyNameHasItsOwnFile() {
        assertEquals(33, kindPictures.size)
        assertEquals(33, kindPictures.values.toSet().size)
        // 파일 이름이 다른 것은 셋뿐이다.
        assertEquals(mapOf("income" to "kind-salary", "receipt" to "kind-expense", "check" to "kind-done"),
            kindPictures.filter { (name, file) -> file != "kind-$name" })
    }

    @Test
    fun ideasUseThePictureOfTheAssetOrGoalTheyName() {
        fun holding(id: String, kind: AssetKind) = Holding(id, kind, kind.label, mapOf(month to 1_000_000L), today, maturity = today + 5)
        val book = Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 17_000, 28), Expense("tving", "티빙", 13_900, 28)),
            goals = listOf(Goal("g", "구독 하나만", GoalKind.SUBSCRIPTION_CAP, 1, month)),
            holdings = listOf(holding("d", AssetKind.DEPOSIT), holding("s", AssetKind.SAVINGS)))
        val ideas = book.ideas(today)
        assertEquals(mapOf("d" to "deposit", "s" to "savings", "g" to "subs"),
            ideas.filter { it.id in setOf("d", "s", "g") }.associate { it.id to book.icon(it) })
        // 그사이 지운 자산이나 목표의 제안은 처음 그림을 그대로 쓴다.
        val gone = book.copy(goals = emptyList(), holdings = emptyList())
        assertEquals(mapOf("d" to "savings", "s" to "savings", "g" to "goal"),
            ideas.filter { it.id in setOf("d", "s", "g") }.associate { it.id to gone.icon(it) })
    }

    @Test
    fun everyIdeaNamesAPictureThatExists() {
        val written = Ledger(emptyList(), listOf(Expense("rent", "월세", 500_000, 28, fixed = true),
            Expense("netflix", "넷플릭스", 17_000, 29), Expense("tving", "티빙", 13_900, 30), Expense("disney", "디즈니+", 9_900, 30)),
            holdings = listOf(Holding("old", AssetKind.CASH, "통장", mapOf(month.minusMonths(2) to 10_000L), today - 60)))
        val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 25)
        val books = listOf(written, written.copy(bankPlans = listOf(salary))) + Scenario.entries.map(Examples::ledger)
        val names = books.flatMap { book -> listOf(false, true).flatMap { demo -> book.ideas(today, demo = demo).map(book::icon) } }.toSet()
        assertEquals(emptySet(), names - kindPictures.keys - payeeMarks.toSet())
        assertEquals(emptySet(), setOf("bank", "income", "receipt", "subs") - names)
    }
}
