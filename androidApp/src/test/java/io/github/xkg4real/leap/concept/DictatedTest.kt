package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Test

/** 대화에서 확인받은 기록은 화면에서 저장할 때와 같은 규칙을 따른다. */
class DictatedTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val netflix = Expense("netflix", "넷플릭스", 13_500, 5, remind = true, aliases = setOf("NETFLIX.COM"))
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)
    private val saving = BankPlan("s", BankKind.SAVINGS, "여행 적금", 500_000, 10)
    private val deposit = Holding("d", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.of(2026, 11) to 1_000_000L), today.minusDays(30).toEpochDay())
    private val state = ConceptUiState(today = today.toEpochDay(), expenses = listOf(netflix), records = emptyList(), candidate = null,
        demo = false, bankPlans = listOf(saving, pay), holdings = listOf(deposit))

    private fun refused(vararg entries: Entry, from: ConceptUiState = state) =
        assertThrows(Refused::class.java) { from.with(entries.toList()) }.reason

    private fun new(name: String, amount: Long? = 9_900, day: Int? = 3) = Entry.Charge(null, CUSTOM_SERVICE, name, amount = amount, day = day)

    @Test fun aSpokenChangeKeepsEverythingThatWasNotSaid() {
        val dearer = state.with(listOf(Entry.Charge("netflix", "netflix", "넷플릭스", amount = 17_000))).expenses.single()
        assertEquals(netflix.copy(amount = 17_000, previous = 17_000), dearer)
        val moved = state.with(listOf(Entry.Charge("netflix", "netflix", "넷플릭스", day = 25))).expenses.single()
        assertEquals(netflix.copy(day = 25, previous = 13_500), moved)
        val plan = state.with(listOf(Entry.Plan("pay", BankKind.SALARY, "월급", day = 20))).bankPlans.single { it.id == "pay" }
        assertEquals(pay.copy(day = 20), plan)
        val asset = state.with(listOf(Entry.Asset("정기예금", AssetKind.DEPOSIT, "정기예금", amount = 1_200_000))).holdings.single()
        assertEquals(mapOf(YearMonth.of(2026, 11) to 1_000_000L, YearMonth.of(2026, 12) to 1_200_000L), asset.history)
        assertEquals(today.toEpochDay(), asset.checkedDay)
    }

    @Test fun cyclesTrialsAndBundlesFollowTheFormsRules() {
        val yearly = Entry.Charge("netflix", "netflix", "넷플릭스", amount = 170_000, every = 12, first = LocalDate.of(2027, 3, 5).toEpochDay())
        val item = state.with(listOf(yearly)).expenses.single()
        assertEquals(Triple(12, 5, LocalDate.of(2027, 3, 5).toEpochDay()), Triple(item.every, item.day, item.first))
        // 연간 구독의 금액만 고치면 주기와 날짜가 남는다.
        val changed = state.with(listOf(yearly)).with(listOf(Entry.Charge("netflix", "netflix", "넷플릭스", amount = 180_000))).expenses.single()
        assertEquals(item.copy(amount = 180_000, previous = 180_000), changed)
        val trial = Entry.Charge(null, "tving", "티빙", amount = 9_500, day = 26, first = today.toEpochDay(), trial = true)
        val free = state.with(listOf(Entry.Charge("netflix", "netflix", "넷플릭스", amount = 0))).expenses.single()
        assertTrue(free.included && !free.remind)
        assertTrue(refused(Entry.Charge("netflix", "netflix", "넷플릭스", first = today.toEpochDay(), trial = true)).contains("내일 이후"))
        assertEquals(listOf("tving"), state.with(listOf(trial.copy(first = today.plusDays(3).toEpochDay()))).expenses.map { it.id } - "netflix")
    }

    @Test fun nothingIsSavedWhenOneOfSeveralEntriesIsRefused() {
        assertEquals(3, state.with(listOf(new("헬스장"), new("신문"))).expenses.size)
        assertTrue(refused(new("헬스장"), new("헬스장")).contains("같은 이름의 정기지출"))
        assertTrue(refused(new("집", amount = MAX_PRICE + 1)).isNotEmpty())
        assertTrue(refused(Entry.Asset(null, AssetKind.CASH, "정기예금", 100)).contains("같은 이름의 자산"))
        // 되묻는 사이에 다른 화면에서 지운 기록.
        for (gone in listOf(Entry.Charge("x", "netflix", "넷플릭스", amount = 1), Entry.Plan("x", BankKind.CMA, "CMA", amount = 1), Entry.Check("x"),
            Entry.Asset("없는 예금", AssetKind.DEPOSIT, "없는 예금", 1), Entry.Remove(Shelf.CHARGE, "x"), Entry.Remove(Shelf.PLAN, "x"),
            Entry.Remove(Shelf.ASSET, "x"), Entry.Remove(Shelf.GOAL, "x"))) assertTrue("$gone", refused(gone).contains("그 사이에 기록이 바뀌었어요"))
    }

    @Test fun aGoalIsLinkedToTheSavingsItWasSaidWith() {
        val goal = Entry.Goal("여행 자금", 3_000_000, YearMonth.of(2027, 6), setOf("s"))
        val saved = state.with(listOf(goal))
        assertEquals(setOf("s"), saved.goals.single().planIds)
        assertEquals("7개월로 나눈 금액", 428_572L, saved.goalProgress(saved.goals.single()).monthly)
        assertTrue(refused(goal, from = saved).contains("같은 이름의 목표"))
        // 지운 일정은 목표에서도 빠진다.
        assertEquals(emptySet<String>(), saved.with(listOf(Entry.Remove(Shelf.PLAN, "s"))).goals.single().planIds)
        val checked = saved.with(listOf(Entry.Check("s")))
        assertEquals("2026-12", checked.bankPlans.single { it.id == "s" }.checkedMonth)
        assertEquals(500_000L, checked.goalProgress(checked.goals.single()).value)
    }

    @Test fun theSameCancellationIsNotRecordedTwice() {
        val stop = Entry.Stop("netflix", BillingChannel.WEB, today.toEpochDay(), today.plusDays(10).toEpochDay())
        val saved = state.with(listOf(stop))
        assertEquals("netflix" to today.plusDays(10).toEpochDay(), saved.records.single().run { serviceId to dueDay })
        assertTrue(refused(stop, from = saved).contains("같은 날짜로 남긴 해지 기록"))
    }

    @Test fun undoWorksOnlyUntilSomethingElseChanges() {
        val vm = ConceptModel()
        val before = vm.state
        fun record(entry: Entry): Recorded { var out: Recorded? = null; vm.record(listOf(entry)) { out = it }; return out!! }
        fun undo(done: Recorded): Boolean { var out: Boolean? = null; (done as Recorded.Done).undo { out = it }; return out!! }
        val first = record(new("헬스장"))
        assertEquals(before.expenses.size + 1, vm.state.expenses.size)
        assertTrue(undo(first))
        assertEquals(before.expenses, vm.state.expenses)
        val second = record(new("헬스장"))
        record(new("신문"))
        assertFalse("나중에 적은 기록을 지우지 않는다", undo(second))
        assertEquals(before.expenses.size + 2, vm.state.expenses.size)
        val same = vm.state
        assertTrue((record(new("신문")) as Recorded.Failed).reason.contains("같은 이름"))
        assertEquals(same.expenses, vm.state.expenses)
    }

    @Test fun foreignAmountsKeepTheirCurrency() {
        val dollar = Entry.Charge(null, "chatgpt", "ChatGPT", amount = 2_000, currency = Currency.USD, day = 3)
        val saved = state.with(listOf(dollar)).expenses.single { it.service == "chatgpt" }
        assertEquals("chatgpt" to Currency.USD, saved.id to saved.currency)
        assertEquals(Currency.USD, state.with(listOf(dollar, Entry.Charge("chatgpt", "chatgpt", "ChatGPT", day = 9))).expenses.single { it.service == "chatgpt" }.currency)
        // 두 번째 계정은 이름을 달리 붙인다.
        assertEquals(2, state.with(listOf(dollar, dollar.copy(label = "회사"))).expenses.count { it.service == "chatgpt" })
    }
}
