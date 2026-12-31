package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.PlanSnapshot
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LedgerFormatTest {
    private val may = YearMonth.of(2026, 5)
    private val day = LocalDate.of(2026, 5, 20).toEpochDay()
    private val record = FollowUp("r", "netflix", BillingChannel.WEB, day - 9, day, true)
    private val rent = Expense("custom-1", "월세/관리비", 500_000, 31, fixed = true, service = "custom", merchant = "행복빌라", aliases = setOf("행복"))
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25, checkedMonth = "2026-05")
    private val save = BankPlan("save", BankKind.SAVINGS, "여행 적금", 300_000, 5, true, "event")
    private val goal = Goal("goal", "여행", GoalKind.SAVINGS, 1_000_000, may, may.plusMonths(3), setOf("save"), mapOf(may to 300_000))
    private val full = Ledger(
        listOf(record, record.copy(id = "r2").recordResult(Outcome.NO_CHARGE, day, 1_779_235_200_000)),
        listOf(Expense("netflix", "넷플릭스", 17_000, 5, remind = true, excludedFrom = may.plusMonths(1)), rent,
            Expense("claude-2", "Claude", 2_000, 12, service = "claude", label = "회사", currency = Currency.USD,
                every = 12, first = LocalDate.of(2026, 7, 12).toEpochDay(), trial = true)),
        listOf(pay, save), listOf(goal), listOf(CheckTask("task", "점검", day, monthly = true, remind = false, goalId = "goal")),
        listOf(CustomSpace("space", "내 공간", setOf("goal"), setOf("pay"), listOf(PlanSnapshot(day, 3_000_000, 517_000, 300_000, null)))),
        mapOf("idea" to day), listOf(Holding("h", AssetKind.DEPOSIT, "정기예금", mapOf(may to 10_000_000), day, day + 30, true)),
    )

    @Test
    fun everythingSurvivesARoundTrip() {
        val raw = LedgerFormat.encode(full)
        assertEquals(full, LedgerFormat.decode(raw))
        assertEquals(raw, LedgerFormat.encode(LedgerFormat.decode(raw)))
    }

    /** 새 기능을 쓰지 않은 기록은 이전 버전의 앱도 읽을 수 있는 형식으로 남긴다. */
    @Test
    fun usesTheOldestFormatThatHoldsTheData() {
        val empty = Ledger(emptyList(), emptyList())
        val plain = Expense("netflix", "넷플릭스", 17_000, 5)
        fun version(ledger: Ledger) = LedgerFormat.encode(ledger).let {
            assertEquals(ledger, LedgerFormat.decode(it))
            Regex("\"version\":([0-9])").find(it)?.groupValues?.get(1)?.toInt() ?: 1
        }
        assertEquals("[]", LedgerFormat.encode(empty))
        assertEquals(1, version(empty.copy(records = listOf(record))))
        assertEquals(2, version(empty.copy(expenses = listOf(plain))))
        assertEquals(3, version(empty.copy(bankPlans = listOf(pay))))
        assertEquals(4, version(empty.copy(bankPlans = listOf(save), goals = listOf(goal))))
        assertEquals(5, version(empty.copy(ideaPauses = mapOf("idea" to day))))
        assertEquals(6, version(empty.copy(expenses = listOf(plain.copy(label = "가족")))))
        assertEquals(7, version(empty.copy(expenses = listOf(Expense("netflix", "넷플릭스", 0, 1)))))
        assertEquals(7, version(empty.copy(holdings = full.holdings)))
        val posted = goal.copy(additional = mapOf(may to 10_000L))
        assertEquals(8, version(empty.copy(bankPlans = listOf(save), goals = listOf(posted))))
    }

    @Test
    fun readsFilesWrittenByEarlierVersions() {
        val old = """{"id":"r","service":"netflix","channel":"WEB","requested":${day - 9},"due":$day,"remind":true,"outcome":"WAITING"}"""
        assertEquals(Ledger(listOf(record), emptyList()), LedgerFormat.decode("[$old]"))
        // 0.3은 알림 선택을 적지 않았다.
        assertEquals(Ledger(listOf(record), listOf(Expense("netflix", "넷플릭스", 17_000, 5))), LedgerFormat.decode(
            """{"version":2,"records":[$old],"expenses":[{"id":"netflix","name":"넷플릭스","amount":17000,"day":5,"fixed":false}]}"""))
    }

    @Test
    fun rejectsFilesItCannotFullyRead() {
        val raw = LedgerFormat.encode(full)
        for (broken in listOf("", "{}", "null", "3", raw.dropLast(1), raw.replace("\"version\":7", "\"version\":8"), raw.replace("\"version\":7", "\"version\":1"),
            raw.replace("NO_CHARGE", "MAYBE"), raw.replace("\"day\":31", "\"day\":32"), raw.replace("\"id\":\"r2\"", "\"id\":\"r\""),
            raw.replace("[\"save\"]", "[\"save\",\"save\"]"), raw.replace("[\"save\"]", "[\"lost\"]"), raw.replace("\"2026-05\":10000000", "\"2026-5\":10000000"))) {
            assertFailsWith<Exception>(broken) { LedgerFormat.decode(broken) }
        }
    }
}
