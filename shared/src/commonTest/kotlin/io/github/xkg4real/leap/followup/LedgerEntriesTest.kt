package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_PRICE
import io.github.xkg4real.leap.concept.progress
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 대화에서 확인받은 기록은 화면에서 저장할 때와 같은 규칙을 따른다. */
class LedgerEntriesTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val netflix = Expense("netflix", "넷플릭스", 13_500, 5, remind = true, aliases = setOf("NETFLIX.COM"))
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)
    private val saving = BankPlan("s", BankKind.SAVINGS, "여행 적금", 500_000, 10)
    private val deposit = Holding("d", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.of(2026, 11) to 1_000_000L), today.minusDays(30).toEpochDay())
    private val month = YearMonth.from(today)
    private val state = Ledger(emptyList(), listOf(netflix), listOf(saving, pay), holdings = listOf(deposit))
    private var made = 0

    private fun Ledger.with(entries: List<Entry>) = recording(entries, today.toEpochDay(), remind = true) { "new-${made++}" }
    private fun refused(vararg entries: Entry, from: Ledger = state) = assertFailsWith<LedgerProblem> { from.with(entries.toList()) }.message
    private fun Ledger.goalProgress() = goals.single().progress(month, bankPlans, expenses)

    private fun new(name: String, amount: Long? = 9_900, day: Int? = 3) = Entry.Charge(null, CUSTOM_SERVICE, name, amount = amount, day = day)

    @Test
    fun aSpokenChangeKeepsEverythingThatWasNotSaid() {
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

    @Test
    fun cyclesTrialsAndBundlesFollowTheFormsRules() {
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

    @Test
    fun nothingIsSavedWhenOneOfSeveralEntriesIsRefused() {
        assertEquals(3, state.with(listOf(new("헬스장"), new("신문"))).expenses.size)
        assertTrue(refused(new("헬스장"), new("헬스장")).contains("같은 이름의 정기지출"))
        assertTrue(refused(new("집", amount = MAX_PRICE + 1)).isNotEmpty())
        assertTrue(refused(Entry.Asset(null, AssetKind.CASH, "정기예금", 100)).contains("같은 이름의 자산"))
        // 되묻는 사이에 다른 화면에서 지운 기록.
        for (gone in listOf(Entry.Charge("x", "netflix", "넷플릭스", amount = 1), Entry.Plan("x", BankKind.CMA, "CMA", amount = 1), Entry.Check("x"),
            Entry.Asset("없는 예금", AssetKind.DEPOSIT, "없는 예금", 1), Entry.Remove(Shelf.CHARGE, "x"), Entry.Remove(Shelf.PLAN, "x"),
            Entry.Remove(Shelf.ASSET, "x"), Entry.Remove(Shelf.GOAL, "x"), Entry.Remove(Shelf.TASK, "x"), Entry.Finish("x"), Entry.Task("x", "점검", null, null))) assertTrue(refused(gone).contains("그 사이에 기록이 바뀌었어요"), "$gone")
    }

    @Test
    fun aGoalIsLinkedToTheSavingsItWasSaidWith() {
        val goal = Entry.Goal("여행 자금", 3_000_000, YearMonth.of(2027, 6), setOf("s"))
        val saved = state.with(listOf(goal))
        assertEquals(setOf("s"), saved.goals.single().planIds)
        assertEquals(428_572L, saved.goalProgress().monthly, "7개월로 나눈 금액")
        assertTrue(refused(goal, from = saved).contains("같은 이름의 목표"))
        // 지운 일정은 목표에서도 빠진다.
        assertEquals(emptySet<String>(), saved.with(listOf(Entry.Remove(Shelf.PLAN, "s"))).goals.single().planIds)
        val checked = saved.with(listOf(Entry.Check("s")))
        assertEquals("2026-12", checked.bankPlans.single { it.id == "s" }.checkedMonth)
        assertEquals(500_000L, checked.goalProgress().value)
    }

    @Test
    fun theSameCancellationIsNotRecordedTwice() {
        val stop = Entry.Stop("netflix", BillingChannel.WEB, today.toEpochDay(), today.plusDays(10).toEpochDay())
        val saved = state.with(listOf(stop))
        assertEquals("netflix" to today.plusDays(10).toEpochDay(), saved.records.single().run { serviceId to dueDay })
        assertTrue(refused(stop, from = saved).contains("같은 날짜로 남긴 해지 기록"))
    }

    @Test
    fun foreignAmountsKeepTheirCurrency() {
        val dollar = Entry.Charge(null, "chatgpt", "ChatGPT", amount = 2_000, currency = Currency.USD, day = 3)
        val saved = state.with(listOf(dollar)).expenses.single { it.service == "chatgpt" }
        assertEquals("chatgpt" to Currency.USD, saved.id to saved.currency)
        assertEquals(Currency.USD, state.with(listOf(dollar, Entry.Charge("chatgpt", "chatgpt", "ChatGPT", day = 9))).expenses.single { it.service == "chatgpt" }.currency)
        // 두 번째 계정은 이름을 달리 붙인다.
        assertEquals(2, state.with(listOf(dollar, dollar.copy(label = "회사"))).expenses.count { it.service == "chatgpt" })
    }

    /** 함께 만든 일정은 아직 식별자가 없어 [Entry.Plan.key]로 가리킨다. */
    @Test
    fun aNewGoalCanPointAtAPlanMadeWithIt() {
        val saved = state.with(listOf(Entry.Plan(null, BankKind.SAVINGS, "노트북 적금", 200_000, 5, key = "new1"),
            Entry.Goal("노트북", 1_200_000, YearMonth.of(2027, 6), setOf("new1", "s"))))
        val plan = saved.bankPlans.single { it.label == "노트북 적금" }
        assertTrue(plan.id != "new1")
        assertEquals(setOf(plan.id, "s"), saved.goals.single().planIds)
        val later = saved.with(listOf(Entry.Plan(null, BankKind.CMA, "모으는 통장", 50_000, 6, key = "new1"),
            Entry.Goal("노트북", 1_000_000, null, id = saved.goals.single().id, linked = setOf("new1"))))
        assertEquals(setOf(later.bankPlans.single { it.label == "모으는 통장" }.id), later.goals.single().planIds)
        assertEquals(YearMonth.of(2027, 6), later.goals.single().deadline)
    }

    @Test
    fun capsHaveNoDeadline() {
        val cap = Entry.Goal("구독 줄이기", 5, null, kind = GoalKind.SUBSCRIPTION_CAP)
        val saved = state.with(listOf(cap))
        assertEquals(month to month, saved.goals.single().run { start to deadline })
        assertEquals(4, saved.with(listOf(cap.copy(target = 4, id = saved.goals.single().id))).goals.single().target)
        assertTrue(refused(cap.copy(target = 100)).isNotEmpty())
    }

    @Test
    fun namesAndKindsCanBeChanged() {
        val gym = Expense("g", "헬스장", 50_000, 7, service = CUSTOM_SERVICE)
        val book = state.copy(expenses = listOf(netflix, gym))
        assertEquals(gym.copy(name = "필라테스", fixed = true), book.with(listOf(Entry.Charge("g", CUSTOM_SERVICE, "헬스장", rename = "필라테스", refixed = true))).expenses.single { it.id == "g" })
        assertEquals("헬스장 · 회사", book.with(listOf(Entry.Charge("g", CUSTOM_SERVICE, "헬스장", label = "회사"))).expenses.single { it.id == "g" }.title)
        assertEquals(saving.copy(label = "제주 적금", kind = BankKind.CMA), book.with(listOf(Entry.Plan("s", BankKind.CMA, "여행 적금", rename = "제주 적금"))).bankPlans.single { it.id == "s" })
        val ended = deposit.copy(maturity = today.plusDays(9).toEpochDay(), remind = true)
        val kept = book.copy(holdings = listOf(ended)).with(listOf(Entry.Asset("정기예금", AssetKind.CASH, "생활비 통장"))).holdings.single()
        assertEquals(ended.copy(kind = AssetKind.CASH, name = "생활비 통장", maturity = null, remind = false), kept)
    }

    @Test
    fun tasksFollowTheFormsRules() {
        val now = today.toEpochDay()
        val once = CheckTask("t", "명세서 확인", now + 9)
        val monthly = CheckTask("m", "가계부 정리", LocalDate.of(2026, 12, 5).toEpochDay(), monthly = true)
        val book = state.copy(tasks = listOf(once, monthly))
        val early = book.with(listOf(Entry.Finish("t"))).tasks.single { it.id == "t" }
        assertTrue(early.done && early.dueDay == now && early.completedDays == listOf(now))
        val next = book.with(listOf(Entry.Finish("m")))
        assertEquals(LocalDate.of(2027, 1, 5).toEpochDay(), next.tasks.single { it.id == "m" }.dueDay)
        assertTrue(refused(Entry.Finish("m"), from = next).contains("날짜가 되기 전에"))
        assertTrue(refused(Entry.Finish("t"), from = book.with(listOf(Entry.Finish("t")))).contains("이미 끝낸"))
        assertTrue(refused(Entry.Task(null, "점검", now - 1, false)).contains("오늘 이후"))
        // 말일 할 일은 짧은 달에서 시작해도 말일로 남는다.
        val last = state.with(listOf(Entry.Task(null, "월말 정리", LocalDate.of(2027, 2, 28).toEpochDay(), true, day = 31))).tasks.single()
        assertEquals(31 to true, last.anchorDay to last.remind)
        val renamed = book.with(listOf(Entry.Task("m", "지출 정리", null, null))).tasks.single { it.id == "m" }
        assertEquals(monthly.copy(title = "지출 정리"), renamed)
        assertEquals(listOf(monthly), book.with(listOf(Entry.Remove(Shelf.TASK, "t"))).tasks)
    }

    /** 제안을 만들 때 본 기록과 지금 기록이 다르면 여러 건 가운데 하나도 저장하지 않는다. */
    @Test
    fun aProposalIsRefusedWhenItsRecordChanged() {
        val asked = Entry.Charge("netflix", "netflix", "넷플릭스", amount = 17_000, basis = state)
        assertEquals(17_000, state.with(listOf(asked)).expenses.single().amount)
        val dearer = state.copy(expenses = listOf(netflix.copy(amount = 15_000)))
        assertTrue(refused(new("헬스장").copy(basis = state), asked, from = dearer).contains("바뀌었어요"))
        assertEquals(17_000, dearer.with(listOf(asked.copy(basis = null))).expenses.single().amount)
        // 앞의 항목이 함께 바꾼 것은 그사이 바뀐 것이 아니다.
        val both = state.with(listOf(Entry.Plan("s", BankKind.SAVINGS, "여행 적금", 600_000, basis = state), Entry.Check("s", state)))
        assertEquals(600_000L to "2026-12", both.bankPlans.single { it.id == "s" }.run { amount to checkedMonth })
    }

    @Test
    fun reviewingAChangedPlanRequiresNewConfirmationButRenamingKeepsIt() {
        val checked = state.with(listOf(Entry.Check(saving.id)))
        val rename = Entry.Plan(saving.id, saving.kind, saving.label, rename = "여름 여행")
        assertEquals(month.toString(), checked.with(listOf(rename)).bankPlans.single { it.id == saving.id }.checkedMonth)
        for (edit in listOf(rename.copy(day = 15), rename.copy(amount = 700_000), rename.copy(kind = BankKind.CMA))) {
            assertEquals(null, checked.with(listOf(edit)).bankPlans.single { it.id == saving.id }.checkedMonth)
        }
    }
}
