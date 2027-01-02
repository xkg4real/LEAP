package io.github.xkg4real.leap.rules

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.SavingsGuard
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MoneyRulesTest {
    private val date = LocalDate.of(2028, 2, 26)
    private val today = date.toEpochDay()
    private val month = YearMonth.from(date)
    private val empty = Ledger(emptyList(), emptyList())
    private val subscription = Expense("stream", "나의 구독", 9_900, 31)
    private val salary = BankPlan("pay", BankKind.SALARY, "나의 회사", 3_000_000, 28)
    private val task = CheckTask("t", "내 점검", today + 1)
    private val cash = Holding("wallet", AssetKind.CASH, "나의 계좌", mapOf(month to 249_870L), today)
    private val low = "잔액이 30만 원 미만이면 알려줘"
    private val high = "매월 정기지출이 50만 원을 넘으면 알려줘"

    private fun saved(vararg texts: String) = texts.fold("") { raw, text ->
        assertTrue(MoneyRules.preview(raw, text).canAdd, text)
        MoneyRules.approve(raw, text)
    }

    @Test fun previewDoesNotActivateAndApproveNeverStoresFreeText() {
        val preview = MoneyRules.preview("", low)
        assertTrue(preview.canAdd && "300,000원 미만" in preview.message)
        val ledger = empty.copy(holdings = listOf(cash))
        assertTrue(MoneyRules.evaluate("", ledger, today).history.isEmpty())
        val report = MoneyRules.evaluate(saved(low), ledger, today)
        assertEquals(1, report.history.size)
        assertTrue("300,000원 미만" in report.history.single())
        assertTrue("249,870원" in report.rules.single().detail)
        for (secret in listOf("나의 계좌", "wallet", low, "249870")) assertFalse(secret in report.raw)
    }

    @Test fun alternateSpellingAndEquivalentInclusiveBoundaryAreDuplicates() {
        val raw = saved(low, high, "월급날 2일 전 알림 줘")
        for (same in listOf("현금 300,000원보다 적으면 알려주세요.", "잔액이 299,999원 이하이면 알려줘",
            "정기지출 500,001원 이상이면 알려줘", "급여일 2일 전에 알려주세요")) {
            val preview = MoneyRules.preview(raw, same)
            assertFalse(preview.canAdd)
            assertTrue("같은 조건" in preview.message)
            assertEquals(raw, MoneyRules.approve(raw, same))
        }
    }

    @Test fun relativeLeadWordsNormalizeToDays() {
        for ((word, value) in listOf("하루" to 1, "이틀" to 2, "사흘" to 3, "일주일" to 7)) {
            assertEquals(saved("월급일 ${value}일 전에 알려줘"), saved("월급날 $word 전에 알려주세요"))
            assertEquals(saved("구독 결제 ${value}일 전 알려줘"), saved("구독 갱신 $word 전에 알려줘"))
        }
        assertEquals(saved(low), saved("통장 잔액이 30만원 밑으로 내려가면 알려줘"))
    }

    @Test fun differentThresholdsAndLeadTimesConflictEvenOnStaleApproval() {
        val new = "매달 정기지출 70만 원 초과하면 알려줘"
        assertTrue(MoneyRules.preview("", new).canAdd)
        val raw = saved(high, "구독 갱신일 7일 전에 알려줘")
        for (conflict in listOf(new, "구독 결제 2일 전에 알려줘", "정기지출 50만원 이상이면 알려줘")) {
            assertTrue("겹쳐요" in MoneyRules.preview(raw, conflict).message)
            assertEquals(raw, MoneyRules.approve(raw, conflict))
        }
    }

    @Test fun refusesUnsafeAmbiguousOutOfRangeAndMonthLimitedInstructions() {
        for (bad in listOf(
            "월급날 2일 전에 50만원 이체해줘", "잔액 15만원 미만이면 자동 저축해줘", "$low 그리고 송금해줘", "$low 말고 꺼줘",
            "잔액이 2 5만원 미만이면 알려줘", "잔액이 200,00원 미만이면 알려줘", "이번 달 정기지출 10만원 넘으면 알려줘",
            "잔액이 0원 미만이면 알려줘", "잔액 999999999999억원 미만이면 알려줘", "구독 결제 0일 전에 알려줘",
            "월급날 32일 전 알려줘", "월급날 2일 또는 5일 전 알려줘", "점검일 2일 전 알려줘\n", " ".repeat(161) + low,
        )) {
            assertFalse(MoneyRules.preview("", bad).canAdd, bad)
            assertEquals("", MoneyRules.approve("", bad))
        }
    }

    @Test fun lowBalanceRequiresAllCashUpdatedTodayAndNoPendingReconciliation() {
        val raw = saved(low)
        val loan = cash.copy(id = "debt", kind = AssetKind.LOAN, checkedDay = today - 1)
        val ledger = empty.copy(holdings = listOf(cash, loan))
        assertTrue(MoneyRules.evaluate(raw, empty, today).history.isEmpty())
        assertEquals(1, MoneyRules.evaluate(raw, ledger, today).history.size)
        for (shift in listOf(-1, 1)) {
            val stale = ledger.copy(holdings = listOf(cash, cash.copy(id = "other", checkedDay = today + shift)))
            assertTrue(MoneyRules.evaluate(raw, stale, today).history.isEmpty())
        }
        val pending = ledger.copy(savingsGuard = SavingsGuard(month, false, setOf(cash.id)))
        assertTrue(MoneyRules.evaluate(raw, pending, today).history.isEmpty())
        val deleted = ledger.copy(savingsGuard = SavingsGuard(month, true, emptySet()))
        val skipped = MoneyRules.evaluate(raw, deleted, today)
        assertTrue(skipped.history.isEmpty())
        assertTrue("목표를 지워" in skipped.rules.single().detail)
        val exact = ledger.copy(holdings = listOf(cash.record(300_000, today)))
        assertTrue(MoneyRules.evaluate(raw, exact, today).history.isEmpty())
        assertEquals(1, MoneyRules.evaluate(saved("잔액 30만원 이하일 때 알려줘"), exact, today).history.size)
    }

    @Test fun registeredMonthlyTotalUsesOnlyActiveWonBillsAtTheActualFrequency() {
        val bill = subscription.copy(amount = 500_000)
        val extras = listOf(
            subscription.copy(id = "left", excludedFrom = month), subscription.copy(id = "dollar", currency = Currency.USD),
            subscription.copy(id = "later", first = month.plusMonths(1).atEndOfMonth().toEpochDay(), every = 3),
        )
        val ledger = empty.copy(expenses = extras + bill)
        val raw = saved(high)
        val report = MoneyRules.evaluate(raw, ledger, today)
        assertTrue("외화는 제외" in report.rules.single().detail)
        assertTrue(report.history.isEmpty())
        val above = ledger.copy(expenses = extras + bill.copy(amount = 500_001))
        val first = MoneyRules.evaluate(raw, above, today)
        assertEquals(1, first.history.size)
        assertEquals(first.raw, MoneyRules.evaluate(first.raw, above, today + 1).raw)
        val next = MoneyRules.evaluate(first.raw, above, today + 4)
        assertEquals(2, next.history.size)
        assertEquals(next.raw, MoneyRules.evaluate(next.raw, above, today).raw)
    }

    @Test fun februaryClampsDueDatesGroupsMultipleBillsAndSkipsFixedOrExcludedCharges() {
        val raw = saved("구독 결제 3일 전에 알려줘")
        val ignored = listOf(
            subscription.copy(id = "fixed", fixed = true), subscription.copy(id = "included", amount = 0),
            subscription.copy(id = "past", excludedFrom = month),
        )
        assertTrue(MoneyRules.evaluate(raw, empty.copy(expenses = ignored), today).history.isEmpty())
        val privateBill = subscription.copy(id = "other", day = 29, service = "custom", merchant = "비공개 결제처", aliases = setOf("개인 상호"))
        val ledger = empty.copy(expenses = ignored + subscription + privateBill)
        val report = MoneyRules.evaluate(raw, ledger, today)
        val visible = report.raw + report.rules.single().detail + report.history.single()
        for (secret in listOf(privateBill.merchant, privateBill.name, privateBill.aliases.single())) assertFalse(secret in visible)
        assertTrue("2건" in report.rules.single().detail)
        assertTrue("2월 29일" in report.history.single())
        assertEquals(report.raw, MoneyRules.evaluate(report.raw, ledger, today).raw)
        assertTrue(MoneyRules.evaluate(raw, ledger, today + 1).history.isEmpty())
    }

    @Test fun confirmedSalaryAndCompletedTasksStopWithoutPretendingOtherDepositsAreSalary() {
        val raw = saved("월급일 2일 전에 알려줘", "점검일 1일 전에 알려줘")
        val ledger = empty.copy(bankPlans = listOf(salary), tasks = listOf(task))
        assertEquals(2, MoneyRules.evaluate(raw, ledger, today).history.size)
        val done = ledger.copy(
            bankPlans = listOf(salary.copy(checkedMonth = month.toString()), salary.copy(id = "other", kind = BankKind.DEPOSIT)),
            tasks = listOf(task.complete(today + 1)),
        )
        assertTrue(MoneyRules.evaluate(raw, done, today).history.isEmpty())
        val march = ledger.copy(bankPlans = listOf(salary.copy(day = 1, checkedMonth = month.toString())))
        assertTrue("3월 1일" in MoneyRules.evaluate(raw, march, today + 2).history.single())
    }

    @Test fun examplesRunInStableOrderAcrossRegistrationsAndReloads() {
        val examples = MoneyRules.examples
        val raw = saved(*examples.toTypedArray())
        assertEquals(raw, saved(*examples.reversed().toTypedArray()))
        val ledger = empty.copy(expenses = listOf(subscription.copy(amount = 700_000)), bankPlans = listOf(salary),
            tasks = listOf(task), holdings = listOf(cash))
        val report = MoneyRules.evaluate(raw, ledger, today)
        assertEquals(5, report.rules.size)
        assertEquals(5, report.history.size)
        assertTrue("잔액" in report.history.first())
        assertEquals(report.history, MoneyRules.evaluate(report.raw, ledger, today).history)
        assertTrue(ledger.tasks.single().completedDays.isEmpty())
        assertEquals(null, ledger.bankPlans.single().checkedMonth)
    }

    @Test fun historyIsBoundedAndRemovingAConditionErasesOnlyItsOwnHistory() {
        var raw = saved(low, "점검일 1일 전에 알려줘")
        val ledger = empty.copy(tasks = listOf(task))
        for (offset in 0L..9L) {
            val day = today + offset
            raw = MoneyRules.evaluate(raw, ledger.copy(holdings = listOf(cash.record(100_000, day))), day).raw
        }
        val report = MoneyRules.evaluate(raw, ledger, today + 9)
        assertEquals(7, report.history.size)
        val old = report.rules.first().id
        val kept = MoneyRules.remove(raw, old)
        assertTrue("점검일" in MoneyRules.evaluate(kept, ledger, today + 9).history.single())
        val replaced = MoneyRules.approve(kept, "잔액 50만원 미만이면 알려줘")
        assertEquals(replaced, MoneyRules.remove(replaced, old))
        assertEquals("", MoneyRules.remove(kept, report.rules.last().id))
    }

    @Test fun recommendationsRequireRepeatedPastActionsAndNeverCreateRules() {
        val once = task.copy(completedDays = listOf(today - 1))
        val opted = subscription.copy(remind = true)
        val minimal = empty.copy(expenses = listOf(opted), holdings = listOf(cash), tasks = listOf(once))
        assertTrue(MoneyRules.evaluate("", minimal, today).suggestions.isEmpty())
        val ledger = minimal.copy(
            expenses = listOf(opted, opted.copy(id = "second")),
            holdings = listOf(cash.copy(history = cash.history + (month.minusMonths(1) to 300_000L))),
            tasks = listOf(once.copy(completedDays = listOf(today - 1, today - 45))),
        )
        val result = MoneyRules.evaluate("", ledger, today)
        assertEquals("", result.raw)
        assertTrue(result.rules.isEmpty() && result.history.isEmpty())
        assertEquals(3, result.suggestions.size)
        val accepted = saved(*result.suggestions.map { it.text }.toTypedArray())
        assertTrue(MoneyRules.evaluate(accepted, ledger, today).suggestions.isEmpty())
        assertTrue(result.suggestions.none { "나의" in it.reason || "내 점검" in it.reason })
    }

    @Test fun malformedFutureOrDuplicatedStateIsNeverOverwritten() {
        val valid = saved(low)
        for (bad in listOf("-", "{\"value\":-", " ".repeat(8_193), "[]", "{}", valid + " ",
            valid.replace("300000", "-1"), valid.replace("\"version\":1", "\"version\":2"), valid.replace("CASH", "SEND"),
            valid.replace("[]", "[1,1]"), valid.replace("[]", "[1,2]"), valid.replace("[]", "[9223372036854775807]"),
            listOf(ActiveRule(Condition(Topic.CASH, 1)), ActiveRule(Condition(Topic.CASH, 2))).encode(),
        )) {
            val result = MoneyRules.evaluate(bad, empty, today)
            assertTrue(result.error.isNotEmpty() && result.rules.isEmpty() && result.history.isEmpty())
            assertEquals(bad, result.raw)
            assertEquals(bad, MoneyRules.approve(bad, high))
            assertEquals(bad, MoneyRules.remove(bad, "CASH-300000-0"))
            assertFalse(MoneyRules.preview(bad, high).canAdd)
        }
        assertEquals(valid, MoneyRules.evaluate(valid, empty, Long.MAX_VALUE).raw)
    }
}
