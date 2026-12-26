package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class TodayTest {
    private val day = LocalDate.of(2028, 2, 29).toEpochDay()
    private val empty = ConceptUiState(today = day, expenses = emptyList(), records = emptyList(),
        candidate = null, demo = false)
    private val period = empty.currentMonth
    private val savings = BankPlan("a", BankKind.SAVINGS, "적금", 400_000, 31)
    private val salary = BankPlan("b", BankKind.SALARY, "급여", 3_000_000, 20, checkedMonth = period.toString())
    private val cma = BankPlan("c", BankKind.CMA, "CMA", 250_000, 25, checkedMonth = period.toString())
    private val goal = Goal("t", "여행", GoalKind.COMBINED, 800_000, period, planIds = setOf("a", "c"))

    @Test fun ideasPrioritizeAlertsAndOnlyShowEachReviewOnce() {
        val payment = Payment("p", "netflix", 15_000, day, 0)
        val alerts = listOf(
            Signal(SignalKind.RECURRING, payment.copy(id = "other"), count = 3),
            Signal(SignalKind.RECHARGE, payment, reviewId = "review"),
            Signal(SignalKind.INCREASE, payment, previousAmount = 12_000),
        )
        val ideas = empty.copy(bankPlans = listOf(savings, salary, cma), goals = listOf(goal))
            .ideas(alerts, emptyList())
        assertEquals(listOf(Priority.BILLING, Priority.DUE, Priority.REVIEW, Priority.PLAN), ideas.map { it.priority })
        assertTrue(ideas.first().reason.contains("3,000원"))
        assertEquals("plan:a", ideas[1].id)
        assertTrue(ideas[1].title, ideas[1].title.endsWith("납입 확인"))
        assertTrue(ideas[1].reason, ideas[1].reason.startsWith("29일 "))
        assertTrue(ideas.last().reason.contains("150,000원"))
    }

    @Test fun pendingDepositsOnlyReduceTheSuggestedGapAndDoNotIncreaseProgress() {
        val affordable = goal.copy(target = 650_000)
        val state = empty.copy(bankPlans = listOf(savings, cma), goals = listOf(affordable))
        assertEquals(250_000L, state.goalProgress(affordable).value)
        assertEquals(listOf(Priority.DUE), state.ideas(emptyList(), emptyList()).map { it.priority })
        val checked = state.copy(bankPlans = listOf(savings.copy(checkedMonth = period.toString()), cma))
        assertEquals(650_000L, checked.goalProgress(affordable).value)
        assertTrue(checked.ideas(emptyList(), emptyList()).isEmpty())
    }

    @Test fun confirmingTheMonthlyPlanNeverTriggersASecondContribution() {
        val planned = savings.copy(amount = 100_000)
        val trip = goal.copy(target = 1_200_000, deadline = period.plusMonths(11))
        val state = empty.copy(goals = listOf(trip), bankPlans = listOf(planned))
        val checked = state.copy(bankPlans = listOf(planned.copy(checkedMonth = period.toString())))
        assertEquals(100_000L, state.goalProgress(trip).monthly)
        assertEquals(100_000L, checked.goalProgress(trip).monthly)
        assertTrue(checked.ideas(emptyList(), emptyList()).isEmpty())
    }

    @Test fun spacesSeparateCashFlowsAndOnlyCountConfirmedCma() {
        val transfer = BankPlan("d", BankKind.TRANSFER, "가족", 120_000, 12)
        val state = empty.copy(bankPlans = listOf(transfer, savings, salary, cma, cma.copy(id = "e", checkedMonth = null)))
        assertEquals("3,000,000원", Space.BANK.metric(state).first)
        assertEquals("0원", Space.SAVINGS.metric(state).first)
        assertEquals("250,000원", Space.ASSET.metric(state).first)
        assertEquals("0원", Space.EXPENSE.metric(state).first)
        assertEquals(state.bankPlans.size, Space.entries.sumOf { it.plans(state).size })
    }

    @Test fun savingsCardShowsWhatTheUserTypedIntoAssets() {
        fun held(id: String, kind: AssetKind, amount: Long) = Holding(id, kind, id, mapOf(period to amount), day)
        val state = empty.copy(holdings = listOf(held("a", AssetKind.DEPOSIT, 5_000_000), held("b", AssetKind.SAVINGS, 300_000),
            held("c", AssetKind.INVEST, 3_000_000), held("d", AssetKind.LOAN, 1_500_000)))
        assertEquals("5,300,000원" to "직접 적은 금액", Space.SAVINGS.metric(state))
        val paid = savings.copy(checkedMonth = period.toString())
        assertEquals("5,300,000원" to "직접 적은 금액 · 납입 확인 1/2건",
            Space.SAVINGS.metric(state.copy(bankPlans = listOf(paid, savings.copy(id = "z")))))
        // 해지해 0원으로 남긴 통장만 있으면 이번 달 납입액으로 돌아간다.
        val closed = empty.copy(holdings = listOf(held("a", AssetKind.DEPOSIT, 0)), bankPlans = listOf(paid))
        assertEquals("400,000원" to "납입 확인 1/1건", Space.SAVINGS.metric(closed))
    }

    @Test fun emptySpacesSayThatNothingIsRegistered() {
        assertEquals("0원" to "등록한 지출이 없어요", Space.EXPENSE.metric(empty))
        assertEquals("0원" to "등록한 일정이 없어요", Space.BANK.metric(empty))
        assertEquals("0원" to "등록한 일정이 없어요", Space.SAVINGS.metric(empty))
        assertEquals("0원" to "적은 자산이 없어요", Space.ASSET.metric(empty))
    }

    @Test fun salaryReceiptIsOnlyASuggestionAndStopsAfterConfirmation() {
        val event = BankEvent("event", "test", BankKind.SALARY, 3_000_000, day, 12345, incoming = true)
        val receipt = BankRow(event, null, null, null, null)
        val idea = empty.ideas(emptyList(), listOf(receipt)).single()
        assertEquals("event:event", idea.id)
        assertTrue(idea.title.contains("추정"))
        assertTrue(empty.copy(bankPlans = listOf(salary)).ideas(emptyList(), listOf(receipt)).isEmpty())
        assertTrue(empty.ideas(emptyList(), listOf(receipt.copy(opposite = event.copy(incoming = false)))).isEmpty())
    }

    @Test fun spaceLayoutKeepsOneVisibleAndRejectsUnexpectedPreferenceValues() {
        val layout = SpaceLayout(pinned = Space.SAVINGS).moveUp(Space.BANK).toggle(Space.ASSET)
        assertEquals(listOf(Space.SAVINGS, Space.BANK, Space.EXPENSE), layout.visible)
        assertEquals(layout, SpaceLayout.decode(layout.encode()))
        val one = layout.toggle(Space.EXPENSE).toggle(Space.SAVINGS)
        assertNull(one.pinned)
        assertEquals(one, one.toggle(Space.BANK))
        for (value in listOf("unknown", "bank,bank,savings,asset", "-bank,-expense,-savings,-asset")) {
            assertEquals(SpaceLayout(), SpaceLayout.decode(value))
        }
    }
}
