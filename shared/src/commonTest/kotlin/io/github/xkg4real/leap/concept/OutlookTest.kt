package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** LEAP의 제안은 지금 형편에서 챙길 만한 것부터 고르고, 근거가 모자라면 말하지 않는다. */
class OutlookTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val month = YearMonth.from(today)
    private fun bill(id: String, amount: Long, day: Int, currency: Currency = Currency.KRW) = Expense(id, id, amount, day, fixed = true, currency = currency)
    private fun cash(amount: Long, checked: LocalDate = today) = Holding("c", AssetKind.CASH, "생활비 통장", mapOf(month to amount), checked.toEpochDay())
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25, checkedMonth = "2026-12")
    /** 기록과 그것을 보는 날. */
    private class Now(val ledger: Ledger, val day: Long, val demo: Boolean = false) {
        fun ideas(signals: List<Signal> = emptyList(), payments: List<Payment> = emptyList()) =
            ledger.ideas(day, signals, emptyList(), demo, payments = payments)
        fun idea(id: String) = ideas().singleOrNull { it.id == id }
        fun cashOutlook() = ledger.cashOutlook(day)
        fun spendingJump(payments: List<Payment>) = ledger.spendingJump(day, payments)
        fun overlap() = ledger.overlap(day)
    }

    private fun state(vararg items: Expense, plans: List<BankPlan> = listOf(pay), held: List<Holding> = emptyList(), at: LocalDate = today, demo: Boolean = false) =
        Now(Ledger(emptyList(), items.toList(), bankPlans = plans, holdings = held), at.toEpochDay(), demo)

    @Test
    fun cashIsComparedWithWhatLeavesBeforeTheNextPayday() {
        // 이번 달 월급은 이미 확인했으므로 다음 월급일은 1월 25일이다.
        val rent = state(bill("월세", 700_000, 1), bill("통신비", 55_000, 22), held = listOf(cash(600_000)))
        assertEquals(CashOutlook(600_000, 755_000, LocalDate.of(2027, 1, 25).toEpochDay(), true, LocalDate.of(2027, 1, 1).toEpochDay(), true), rent.cashOutlook())
        val idea = rent.idea("cash")!!
        assertTrue(listOf("적어 둔 현금 600,000원", "월급 전까지 나갈 돈 755,000원", "2027년 1월 1일부터 155,000원").all { it in idea.reason }, idea.reason)
        assertNull(state(bill("월세", 700_000, 1), held = listOf(cash(700_000))).cashOutlook(), "돈이 충분하면 말하지 않는다")
        assertNull(state(bill("월세", 700_000, 1), held = listOf(cash(1, today.minusDays(8)))).cashOutlook(), "오래된 금액으로는 부족하다고 말하지 않는다")
        assertNull(state(bill("월세", 700_000, 1)).cashOutlook(), "현금을 적지 않았으면 0원으로 보지 않는다")
        // 월급이 며칠 뒤면 그 뒤에 나갈 돈은 세지 않는다.
        val soon = listOf(pay.copy(checkedMonth = null))
        assertNull(state(bill("월세", 700_000, 1), plans = soon, held = listOf(cash(100))).cashOutlook())
        assertNull(state(bill("해외", 700_000, 22, Currency.USD), held = listOf(cash(100))).cashOutlook(), "외화는 원화 현금과 견주지 않는다")
        // 월급 일정이 없으면 7일만 본다. 이체도 나갈 돈이다.
        val move = BankPlan("t", BankKind.SAVINGS, "적금", 300_000, 23)
        val week = state(bill("월세", 700_000, 1), plans = listOf(move), held = listOf(cash(100_000))).cashOutlook()!!
        assertEquals(listOf(300_000L, false, false), listOf(week.leaving, week.payday, week.mostlyBills))
        // 이미 넣었다고 확인한 달은 빼고 센다.
        assertNull(state(plans = listOf(move.copy(checkedMonth = "2026-12")), held = listOf(cash(100_000))).cashOutlook())
    }

    @Test
    fun paymentsInOneWeekAreMentionedOnlyWhenTheyAreALargeShare() {
        val items = arrayOf(bill("관리비", 200_000, 21), bill("통신비", 55_000, 24), bill("보험", 90_000, 27))
        val idea = state(*items).idea("week")!!
        assertEquals("7일 안에 결제 3건", idea.title)
        assertTrue("345,000원" in idea.reason && "12월 21일부터" in idea.reason, idea.reason)
        assertNull(state(*items, bill("월세", 1_500_000, 2)).idea("week"))
        assertNull(state(items[0], items[1]).idea("week"))
        // 날짜가 있는 제안과 없는 제안이 같은 순위여도 순서를 정할 수 있다.
        val both = state(*items, Expense("chatgpt", "ChatGPT", 29_000, 1), Expense("claude", "Claude", 27_000, 2)).ideas().map { it.id }
        assertTrue(both.containsAll(listOf("week", "using")), "$both")
        // 현금이 모자란다고 말할 때는 같은 이야기를 두 번 하지 않는다.
        val short = state(*items, held = listOf(cash(10_000)))
        assertNotNull(short.idea("cash"))
        assertNull(short.idea("week"))
    }

    private fun paid(id: String, date: LocalDate, amount: Long) = Payment(id, "shop", amount, date.toEpochDay(), date.toEpochDay() * 86_400_000L, shop = "가게$id")

    @Test
    fun spendingIsComparedOnlyWithACompleteLastMonth() {
        val before = listOf(paid("a", LocalDate.of(2026, 10, 30), 1_000), paid("b", LocalDate.of(2026, 11, 10), 100_000), paid("z", LocalDate.of(2026, 11, 28), 900_000))
        fun jump(amount: Long, at: LocalDate = today, old: List<Payment> = before) =
            state(at = at).spendingJump(old + paid("c", at.minusDays(1), amount))
        assertEquals(50_000L to 50, jump(150_000)!!.run { more to percent })
        assertNull(jump(129_000), "3만원보다 적은 차이")
        assertNull(state().spendingJump(listOf(before[0], paid("b", LocalDate.of(2026, 11, 10), 1_000_000), paid("c", today, 1_100_000))), "20%보다 적은 차이")
        assertNull(jump(150_000, old = before.drop(1)), "지난달 기록이 중간부터면 견주지 않는다")
        assertNull(state(at = LocalDate.of(2026, 12, 6)).spendingJump(before + paid("c", LocalDate.of(2026, 12, 5), 900_000)), "월초에는 말하지 않는다")
        val idea = state().ideas(payments = before + paid("c", today, 150_000)).single { it.page == IdeaPage.COMPARE }
        assertTrue("50,000원(50%)" in idea.reason, idea.reason)
    }

    @Test
    fun servicesForTheSameUseAreGroupedWithoutGuessingWhetherTheyAreUsed() {
        fun sub(id: String, amount: Long) = Expense(id, id, amount, 5)
        val video = arrayOf(sub("netflix", 13_500), sub("tving", 9_500), sub("wavve", 7_900))
        assertEquals("동영상" to 3, state(*video).overlap()!!.run { label to items.size })
        assertNull(state(video[0], video[1]).overlap())
        assertNull(state(video[0], video[1], video[2].copy(amount = 0, day = 1)).overlap(), "결합 상품에 포함된 것은 돈이 들지 않는다")
        assertEquals("음악", state(sub("melon", 10_900), sub("spotify", 10_900)).overlap()!!.label)
        val two = arrayOf(sub("chatgpt", 29_000), Expense("chatgpt-2", "ChatGPT", 29_000, 7, service = "chatgpt", label = "회사"))
        assertNull(state(*two).overlap(), "한 서비스의 두 계정은 겹치는 서비스가 아니다")
        val idea = state(*video).ideas().single { it.title.startsWith("동영상") }
        assertTrue("30,900원" in idea.reason && "살펴보세요" in idea.reason, idea.reason)
    }

    @Test
    fun urgentMoneyComesFirstAndOneKindCannotFillTheCard() {
        val payment = Payment("p", "netflix", 15_000, today.toEpochDay(), 0)
        val loan = Holding("l", AssetKind.LOAN, "대출", mapOf(month to 6_000_000L), today.toEpochDay())
        val soon = Holding("d", AssetKind.DEPOSIT, "정기예금", mapOf(month to 1_200_000L), today.toEpochDay(), today.plusDays(3).toEpochDay())
        val plans = listOf(BankPlan("a", BankKind.SAVINGS, "적금", 400_000, 10), BankPlan("b", BankKind.CMA, "CMA", 100_000, 12), pay)
        val all = state(bill("월세", 700_000, 1), plans = plans, held = listOf(soon, loan, cash(2_000_000)))
            .ideas(signals = listOf(Signal(SignalKind.INCREASE, payment, previousAmount = 12_000)))
        assertEquals(listOf(0, 1, 2), all.take(3).map { it.rank })
        assertEquals(listOf(IdeaPage.INSIGHTS, IdeaPage.BANK, IdeaPage.ASSET_FORM), all.picks(3).map { it.page })
        assertEquals("확인할 입출금 2건" to "적금 10일, CMA 12일 일정대로 됐는지 확인해 주세요", all[1].let { it.title to it.reason })
        val deposit = all.single { it.id == "d" }
        assertTrue(listOf("1,200,000원", "대출 6,000,000원").all { it in deposit.reason }, deposit.reason)
        // 확인하지 않은 일정이 여럿이면 한 줄로 묶어 다른 제안에 자리를 준다.
        val many = state(plans = plans.dropLast(1) + BankPlan("c", BankKind.TRANSFER, "가족", 50_000, 15) + pay, held = listOf(soon)).ideas()
        assertEquals("확인할 입출금 3건", many.first().title)
        assertEquals("d", many[1].id)
        assertTrue(many.none { it.page == IdeaPage.BANK_FORM })
        val one = state(plans = listOf(plans[0], pay)).ideas().first()
        assertEquals("적금 납입 확인" to "10일 400,000원 일정이에요. 넣었으면 확인해 주세요", one.title to one.reason)
    }

    @Test
    fun missingCashIsNotHiddenBehindScheduleChecks() {
        val soon = Holding("d", AssetKind.DEPOSIT, "정기예금", mapOf(month to 1_000_000L), today.toEpochDay(), today.plusDays(3).toEpochDay())
        val plans = listOf(BankPlan("s", BankKind.SAVINGS, "적금", 500_000, 10), BankPlan("c", BankKind.TRANSFER, "가족", 50_000, 15), pay)
        val all = state(bill("월세", 700_000, 1), plans = plans, held = listOf(soon, cash(200_000))).ideas()
        assertTrue(all.picks(3).any { it.id == "cash" }, all.picks(3).joinToString { it.title })
        assertEquals(all.toSet(), all.asShown().toSet())
        assertEquals(all.picks(3), all.asShown().take(3))
    }

    @Test
    fun aMissingSalaryIsAskedForOnlyOnceThereIsSomethingToSubtract() {
        val items = arrayOf(bill("a", 1_000, 1), bill("b", 1_000, 2), bill("c", 1_000, 3))
        assertEquals("월급을 적어 보세요", state(*items, plans = emptyList()).idea("new:SALARY")?.title)
        assertNull(state(items[0], items[1], plans = emptyList()).idea("new:SALARY"))
        assertNull(state(*items).idea("new:SALARY"))
        assertNull(state(*items, plans = emptyList(), demo = true).idea("new:SALARY"))
    }
}
