package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.ConceptUiState
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.PlanSnapshot
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MAX_ASSET
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class LedgerTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val file get() = File(context.noBackupFilesDir, "follow-ups.v1")
    private val day = LocalDate.of(2026, 2, 28).toEpochDay()
    private val record = FollowUp("legacy-record", "chatgpt", BillingChannel.GOOGLE_PLAY, day - 3, day, true)
    private val expenses = listOf(
        Expense("mobile", "통신비", 21_000, 27, fixed = true),
        Expense("netflix", "넷플릭스", 12_300, 31),
    )

    @Test fun everySubscriptionAndBillCanCoexistAfterReopening() {
        val all = subscriptionServices.map { Expense(it.id, it.name, 100_000_000, 31) } +
            listOf("insurance", "mobile", "power").map { Expense(it, it, 100_000_000, 31, fixed = true) }
        val ledger = Ledger(emptyList(), all)
        FollowUpStore.write(context, ledger)
        val loaded = FollowUpStore.read(context)
        assertEquals(ledger, loaded)
        assertEquals(2_100_000_000, loaded.expenses.sumOf { it.amount })
    }

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    @Test fun encryptedPlanningUpgradePreservesExistingRecordsAndRejectsStaleOrDanglingWrites() {
        val plan = BankPlan("cma", BankKind.CMA, "여행 이체", 300_000, 24)
        val goal = Goal("trip", "가족 여행", GoalKind.CMA, 1_250_000, YearMonth.of(2026, 2),
            planIds = setOf(plan.id))
        val before = Ledger(listOf(record), expenses, listOf(plan), listOf(goal))
        FollowUpStore.write(context, before)
        assertEquals(before, FollowUpStore.read(context))
        val task = CheckTask("trip-review", "여행 점검", day, monthly = true, remind = true, goalId = goal.id,
            anchorDay = 31).complete(day)
        val idea = CheckTask("review", "계획 확인", day, ideaKey = "idea-reference")
        val snapshot = PlanSnapshot(day, 9_999_999_999L, 33_300, null, plan.amount)
        val space = CustomSpace("saved-trip", "함께 준비", setOf(goal.id), setOf(plan.id), listOf(snapshot))
        val after = before.copy(tasks = listOf(task, idea), spaces = listOf(space),
            ideaPauses = mapOf("pause-reference" to day + 1))
        assertTrue(FollowUpStore.writeIfCurrent(context, before, after))
        assertFalse(FollowUpStore.writeIfCurrent(context, before, before))
        assertEquals(after, FollowUpStore.read(context))
        val bytes = file.readBytes().decodeToString()
        for (text in listOf(task.title, space.title, "idea-reference", "pause-reference", "9999999999")) {
            assertFalse(bytes.contains(text))
        }
        FollowUpStore.save(context, emptyList())
        assertEquals(after.copy(records = emptyList()), FollowUpStore.read(context))
        assertThrows(IllegalArgumentException::class.java) { after.copy(tasks = listOf(task, task)) }
        assertThrows(IllegalArgumentException::class.java) { after.copy(spaces = listOf(space, space)) }
        assertThrows(IllegalArgumentException::class.java) { after.copy(goals = emptyList(), spaces = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { after.copy(goals = emptyList(), tasks = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            after.copy(spaces = listOf(space.copy(planIds = setOf("missing"))))
        }
    }

    @Test fun legacyRecordsSurviveAddingAndRemovingExpenses() {
        val checked = record.copy(id = "checked", requestedDay = day - 10, dueDay = day - 7)
            .recordResult(Outcome.CHARGED, day - 6)
        val records = listOf(record, checked)
        FollowUpStore.save(context, records)
        val original = file.readBytes()
        val legacy = FollowUpStore.read(context)
        assertEquals(Ledger(records, emptyList()), legacy)
        assertArrayEquals(original, file.readBytes())

        val combined = legacy.copy(expenses = expenses)
        FollowUpStore.write(context, combined)
        assertEquals(combined, FollowUpStore.read(context))
        // 알림 수신기에서 쓰는 읽기 경로도 두 형식에서 같은 해지 기록을 반환해야 한다.
        assertEquals(records, FollowUpStore.load(context))
        val bytes = file.readBytes()
        assertFalse(bytes.decodeToString().contains("netflix"))
        assertFalse(bytes.decodeToString().contains("legacy-record"))
        FollowUpStore.write(context, legacy)
        assertEquals(legacy, FollowUpStore.read(context))
        assertEquals(records, FollowUpStore.load(context))
    }

    @Test fun bankPlansRoundTripAlongsideOldSchemasAndSurviveOtherEdits() {
        val savings = BankPlan("goal-1", BankKind.SAVINGS, "여행 적금", 9_999_999_999L, 31,
            remind = true, eventId = "event-savings", checkedMonth = "2028-02")
        val plans = listOf(savings, savings.copy(id = "goal-2", label = "주택 적금", eventId = null,
            checkedMonth = null), BankPlan("payday", BankKind.SALARY, "급여", 3_000_000L, 25))
        for (legacy in listOf(Ledger(listOf(record), emptyList()), Ledger(listOf(record), expenses))) {
            FollowUpStore.write(context, legacy)
            val before = file.readBytes()
            assertEquals(legacy, FollowUpStore.read(context))
            assertArrayEquals(before, file.readBytes())
            val combined = legacy.copy(bankPlans = plans)
            assertTrue(FollowUpStore.writeIfCurrent(context, legacy, combined))
            assertEquals(combined, FollowUpStore.read(context))
            assertFalse(FollowUpStore.writeIfCurrent(context, legacy, legacy))
            val encrypted = file.readBytes().decodeToString()
            assertFalse(encrypted.contains(savings.label) || encrypted.contains("event-savings"))
            FollowUpStore.save(context, emptyList())
            assertEquals(combined.copy(records = emptyList()), FollowUpStore.read(context))
        }
    }

    @Test fun goalsUpgradeExistingLedgersAndKeepHistoryThroughUnrelatedEdits() {
        val start = YearMonth.of(2026, 12)
        val plan = BankPlan("cma", BankKind.CMA, "여행", 300_000L, 20, checkedMonth = "2027-01")
        val before = Ledger(listOf(record), expenses, listOf(plan))
        FollowUpStore.write(context, before)
        val goal = Goal("holiday", "휴가 자금", GoalKind.COMBINED, 10_000_000_000L, start, start.plusMonths(8),
            setOf(plan.id), mapOf(start to 150_000L, start.plusMonths(1) to plan.amount))
        val after = before.copy(goals = listOf(goal))
        assertTrue(FollowUpStore.writeIfCurrent(context, before, after))
        assertEquals(after, FollowUpStore.read(context))
        val encrypted = file.readBytes().decodeToString()
        assertFalse(encrypted.contains(goal.title) || encrypted.contains(goal.id))
        assertFalse(FollowUpStore.writeIfCurrent(context, before, before))
        FollowUpStore.save(context, emptyList())
        assertEquals(after.copy(records = emptyList()), FollowUpStore.read(context))
        assertThrows(IllegalArgumentException::class.java) { after.copy(goals = listOf(goal, goal)) }
        assertThrows(IllegalArgumentException::class.java) { after.copy(bankPlans = emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { after.copy(bankPlans = listOf(plan.copy(kind = BankKind.SALARY))) }
        val cap = Goal("cap", "지출 관리", GoalKind.EXPENSE_CAP, 100_000L, start)
        val onlyGoals = Ledger(emptyList(), emptyList(), goals = listOf(cap))
        FollowUpStore.write(context, onlyGoals)
        assertEquals(onlyGoals, FollowUpStore.read(context))
    }

    @Test fun duplicatePlanAndEventIdsAndInvalidMonthsAreRejected() {
        val plan = BankPlan("cma", BankKind.CMA, "예비비", 120_000L, 20, eventId = "event-1")
        fun ledger(vararg plans: BankPlan) = Ledger(emptyList(), emptyList(), plans.toList())
        assertThrows(IllegalArgumentException::class.java) { ledger(plan, plan.copy(eventId = null)) }
        assertThrows(IllegalArgumentException::class.java) { ledger(plan, plan.copy(id = "another")) }
        assertThrows(IllegalArgumentException::class.java) { ledger(plan.copy(id = " ")) }
        assertThrows(IllegalArgumentException::class.java) { ledger(plan.copy(eventId = "")) }
        for (invalid in listOf("", "2028-2", "2028-00", "2028-13", "2028-01-01")) {
            assertThrows(IllegalArgumentException::class.java) { ledger(plan.copy(checkedMonth = invalid)) }
        }
    }

    @Test fun staleScreenCannotReplaceAConcurrentWriteOrLoseItsReminder() {
        val snapshot = FollowUpStore.read(context)
        val latest = Ledger(listOf(record), listOf(expenses.first().copy(remind = true)))
        assertTrue(FollowUpStore.writeIfCurrent(context, snapshot, latest))
        assertFalse(FollowUpStore.writeIfCurrent(context, snapshot, snapshot.copy(expenses = expenses)))
        assertEquals(latest, FollowUpStore.read(context))
    }

    @Test fun expensesRemainWhenAllFollowUpsAreDeleted() {
        val combined = Ledger(listOf(record), expenses)
        FollowUpStore.write(context, combined)
        val remaining = combined.copy(records = emptyList())
        FollowUpStore.write(context, remaining)
        assertTrue(FollowUpStore.load(context).isEmpty())
        assertEquals(remaining, FollowUpStore.read(context))
    }

    @Test fun onlyExplicitlyExcludedExpensesStopCountingAfterTheirLastMonth() {
        val december = LocalDate.of(2026, 12, 31)
        val january = YearMonth.from(december).plusMonths(1)
        val chat = Expense("chatgpt", "ChatGPT", 20_000, 31, remind = true)
        val checked = record.recordResult(Outcome.NO_CHARGE, day)
        val ledger = Ledger(listOf(checked), expenses + chat)
        fun state(date: LocalDate, data: Ledger) = ConceptUiState(
            today = date.toEpochDay(), expenses = data.expenses, records = data.records, candidate = null, demo = false,
        )
        val next = january.atEndOfMonth()
        assertEquals(53_300, state(next, ledger).total)
        val scheduled = ledger.copy(expenses = expenses + chat.copy(excludedFrom = january))
        FollowUpStore.write(context, scheduled)
        val saved = FollowUpStore.read(context)
        assertEquals(scheduled, saved)
        assertEquals(53_300, state(december, saved).total)
        assertTrue(state(december, saved).hasReminder)
        val after = state(next, saved)
        assertEquals(expenses, after.activeExpenses)
        assertEquals(33_300, after.total)
        assertEquals(12_300, after.subscriptions)
        assertFalse(after.hasReminder)
        assertEquals(33_300, state(next.plusMonths(12), saved).total)
    }

    @Test fun cyclesTrialsIncludedItemsAndLinkedShopsSurviveReopening() {
        val first = LocalDate.of(2026, 3, 31).toEpochDay()
        val new = listOf(
            Expense("tving", "티빙", 95_000, 31, every = 12, first = first, remind = true),
            Expense("spotify", "Spotify Premium", 10_900, 31, first = first, trial = true),
            Expense("wavve", "웨이브", 0, 1),
            Expense("claude", "Claude", 9_000, 25, aliases = setOf("ANTHROPIC KR", "클로드 정기")),
        )
        // 새 항목을 하나씩만 써도 v7으로 남고, 지우면 이전 형식으로 돌아간다.
        for (item in new) {
            val ledger = Ledger(listOf(record), expenses + item)
            FollowUpStore.write(context, ledger)
            assertEquals(ledger, FollowUpStore.read(context))
        }
        val all = Ledger(listOf(record), expenses + new)
        FollowUpStore.write(context, all)
        assertEquals(all, FollowUpStore.read(context))
        FollowUpStore.write(context, all.copy(expenses = expenses))
        assertEquals(Ledger(listOf(record), expenses), FollowUpStore.read(context))
    }

    @Test fun recordedBalancesSurviveUnrelatedEditsAndLeaveNoTraceWhenRemoved() {
        val day = LocalDate.of(2026, 12, 24).toEpochDay()
        val assets = listOf(
            Holding("a", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.of(2026, 11) to 0L, YearMonth.of(2026, 12) to 5_000_000L), day,
                LocalDate.of(2027, 2, 28).toEpochDay(), remind = true),
            Holding("b", AssetKind.LOAN, "전세 대출", mapOf(YearMonth.of(2026, 12) to MAX_ASSET), day),
        )
        val ledger = Ledger(listOf(record), expenses, holdings = assets)
        FollowUpStore.write(context, ledger)
        assertEquals(ledger, FollowUpStore.read(context))
        FollowUpStore.save(context, emptyList())
        assertEquals(assets, FollowUpStore.read(context).holdings)
        assertFalse(File(context.noBackupFilesDir, "follow-ups.v1").readBytes().decodeToString().contains("정기예금"))
        FollowUpStore.write(context, ledger.copy(holdings = emptyList()))
        assertEquals(Ledger(listOf(record), expenses), FollowUpStore.read(context))
        assertThrows(IllegalArgumentException::class.java) { ledger.copy(holdings = listOf(assets[0], assets[0])) }
    }

    @Test fun corruptLedgerIsNotTreatedAsEmptyOrReplacedOnRead() {
        FollowUpStore.write(context, Ledger(listOf(record), expenses))
        val original = file.readBytes()
        val altered = original.copyOf().apply { this[lastIndex] = last().inc() }
        for (invalid in listOf(altered, original.copyOf(5))) {
            file.writeBytes(invalid)
            assertThrows(Exception::class.java) { FollowUpStore.read(context) }
            assertThrows(Exception::class.java) { FollowUpStore.load(context) }
            assertArrayEquals(invalid, file.readBytes())
        }
    }

    @Test fun missingKeyCannotOverwriteExistingLedger() {
        FollowUpStore.write(context, Ledger(listOf(record), expenses))
        val original = file.readBytes()
        TestKeys.unregister()
        TestKeys.register()
        assertThrows(Exception::class.java) { FollowUpStore.read(context) }
        assertThrows(Exception::class.java) { FollowUpStore.write(context, Ledger(emptyList(), expenses)) }
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun monthEndClampsOnlyTheDisplayedDayAndTodayIsStillPlanned() {
        fun state(date: LocalDate) = ConceptUiState(
            today = date.toEpochDay(), expenses = expenses, records = emptyList(), candidate = null, demo = false,
        )

        for (lastDay in listOf(LocalDate.of(2026, 2, 28), LocalDate.of(2028, 2, 29))) {
            val february = state(lastDay)
            assertEquals(lastDay.dayOfMonth, february.thisMonth.single { it.id == "netflix" }.day)
            assertEquals(31, february.expenses.single { it.id == "netflix" }.day)
            assertEquals(21_000, february.paid)
            assertEquals(12_300, february.planned)
            val march = state(lastDay.plusDays(1))
            assertEquals(31, march.thisMonth.single { it.id == "netflix" }.day)
            assertEquals(0, march.paid)
            assertEquals(33_300, march.planned)
        }
    }
}
