package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 모델의 답만 정해 둔다. 조회, 계산, 제안과 답 검사는 실제 비서와 같은 길을 지난다. */
class ChargeBindingTest {
    private val today = LocalDate.ofEpochDay(Examples.today)
    private val trip = Examples.ledger(Scenario.TRIP)
    private val share = Share(notices = false)
    private fun book(ledger: Ledger = trip) = AgentBook(ledger, today, demo = true, share = share)

    private fun runTest(block: suspend () -> Unit) {
        var result: Result<Unit>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        checkNotNull(result).getOrThrow()
    }

    private inner class Model(var text: String, val correction: String? = null, val extra: ToolCall? = null) : AgentBrain {
        val runner = AgentRunner(this, "시험", share) { 0L }
        val retries = mutableListOf<String>()

        override fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>, daily: Boolean) = object : AgentChat {
            private var first = true
            private fun reply(value: String): AgentStep = if (!daily) AgentStep.Says(value) else AgentStep.Calls(listOf(
                ToolCall("report${retries.size}", "report_today",
                    """{"items":[{"title":"정기지출 확인","reason":"$value","open":"charges","idea":null}]}""")
            ))

            override suspend fun say(text: String, millis: Long): AgentStep {
                if (first) {
                    first = false
                    return AgentStep.Calls(listOfNotNull(ToolCall("read", "list_charges",
                        """{"kind":"all","month":null,"query":null}"""), extra))
                }
                retries += text
                return reply(correction ?: this@Model.text)
            }

            override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long): AgentStep {
                if (results.first().name == "report_today") {
                    val problem = results.single()
                    assertTrue(problem.failed)
                    retries += problem.content
                    return reply(correction ?: text)
                }
                results.forEach { assertFalse(it.failed, it.content) }
                assertEquals("list_charges", results.first().name)
                return reply(text)
            }
        }

        suspend fun ask(question: String, ledger: Ledger = trip, before: List<Said> = emptyList()) =
            runner.ask(question, before, book(ledger)) {}
    }

    private suspend fun accepted(question: String, text: String, ledger: Ledger = trip, extra: ToolCall? = null): AgentOutcome.Answered {
        val model = Model(text, extra = extra)
        val result = assertIs<AgentOutcome.Answered>(model.ask(question, ledger), text)
        assertEquals(emptyList(), model.retries, text)
        assertEquals(text.substringBefore('\n').trimEnd('.'), result.reply.title, text)
        assertEquals(text.substringAfter('\n', ""), result.reply.detail, text)
        return result
    }

    private suspend fun rejected(question: String, text: String) {
        val model = Model(text)
        assertIs<AgentOutcome.Failed>(model.ask(question), text)
        assertEquals(2, model.retries.size, text)
    }

    /** 같은 두 항목에 바른 답과 값을 뒤바꾼 답을 모두 준다. 어느 쪽도 지어낸 숫자는 없다. */
    private suspend fun eachPair(check: suspend (Expense, Expense) -> Unit) {
        val items = trip.expenses
        assertEquals(5, items.size)
        assertEquals(5, items.map { it.amount }.distinct().size)
        assertEquals(5, items.map { it.day }.distinct().size)
        for ((i, first) in items.withIndex()) for (second in items.drop(i + 1)) check(first, second)
    }

    @Test fun eachChargeHasItsOwnAmount() = runTest {
        eachPair { a, b ->
            val question = "${a.name}, ${b.name} 각각 얼마야?"
            accepted(question, "${a.name} 비용은 ${a.price}, ${b.name} 비용은 ${b.price}이에요.")
            rejected(question, "${a.name} 비용은 ${b.price}, ${b.name} 비용은 ${a.price}이에요.")
        }
    }

    @Test fun eachChargeHasItsOwnDateThisMonth() = runTest {
        eachPair { a, b ->
            val question = "${a.name}, ${b.name} 이번 달 결제일은 각각 언제야?"
            accepted(question, "${a.name} 결제일은 12월 ${a.day}일, ${b.name} 결제일은 12월 ${b.day}일이에요.")
            rejected(question, "${a.name} 결제일은 12월 ${b.day}일, ${b.name} 결제일은 12월 ${a.day}일이에요.")
        }
    }

    private val question = "YouTube Premium이랑 Claude 구독료 각각 얼마야?"
    private val correct = "YouTube Premium은 18,000원, Claude는 9,000원이에요."
    private val swapped = "YouTube Premium은 9,000원, Claude는 18,000원이에요."

    @Test fun bothColumnsOfEachRowAreCheckedInEitherOrder() = runTest {
        val request = "YouTube Premium과 Claude의 이번 달 결제일과 금액을 표로 보여 줘."
        for (dateFirst in listOf(true, false)) {
            fun row(name: String, day: Int, price: String) =
                if (dateFirst) "$name · 12월 ${day}일 · $price" else "$name · $price · 12월 ${day}일"
            fun table(swapDates: Boolean, swapPrices: Boolean) =
                row("YouTube Premium", if (swapDates) 25 else 8, if (swapPrices) "9,000원" else "18,000원") + "\n" +
                    row("Claude", if (swapDates) 8 else 25, if (swapPrices) "18,000원" else "9,000원")
            accepted(request, table(swapDates = false, swapPrices = false))
            rejected(request, table(swapDates = true, swapPrices = false))
            rejected(request, table(swapDates = false, swapPrices = true))
            rejected(request, table(swapDates = true, swapPrices = true))
        }
    }

    @Test fun monthlyBillingDaysAreNotInterchangeable() = runTest {
        val request = "YouTube Premium이랑 Claude는 매달 며칠에 결제돼?"
        accepted(request, "YouTube Premium은 매월 8일, Claude는 매월 25일이에요.")
        rejected(request, "YouTube Premium은 매월 25일, Claude는 매월 8일이에요.")
    }

    @Test fun onlyTheCorrectionIsShown() = runTest {
        val model = Model(swapped, correct)
        val answer = assertIs<AgentOutcome.Answered>(model.ask(question))
        assertEquals(correct.trimEnd('.'), answer.reply.title)
        assertEquals("", answer.reply.detail)
        assertEquals(1, model.retries.size)
        rejected(question, swapped)
        rejected("Claude랑 YouTube Premium 이번 달 결제일이 언제야?", "Claude 결제일은 12월 8일, YouTube Premium 결제일은 12월 25일이에요.")
    }

    @Test fun dailyReviewChecksTheReportedItemsToo() = runTest {
        val model = Model(swapped, correct)
        val result = assertIs<AgentOutcome.Reviewed>(model.runner.review(book()) {})
        assertEquals(correct, result.items.single().reason)
        assertEquals(1, model.retries.size)
        val unchanged = Model(swapped)
        assertIs<AgentOutcome.Failed>(unchanged.runner.review(book()) {})
        assertEquals(2, unchanged.retries.size)
    }

    @Test fun aNewQuestionUsesTheNewLedgerEvenIfBothAmountsAreInTheHistory() = runTest {
        val model = Model(correct)
        val old = assertIs<AgentOutcome.Answered>(model.ask(question))
        val before = listOf(Said(true, question), Said(false, old.reply.title, original = old.original))
        val changed = trip.copy(expenses = trip.expenses.map {
            when (it.id) {
                "youtube" -> it.copy(amount = 9_000)
                "claude" -> it.copy(amount = 18_000)
                else -> it
            }
        })
        model.text = swapped
        assertIs<AgentOutcome.Answered>(model.ask(question, changed, before))
        assertTrue(model.retries.isEmpty())
        model.text = correct
        assertIs<AgentOutcome.Failed>(model.ask(question, changed, before))
        assertEquals(2, model.retries.size)
    }

    @Test fun totalsCalculationsAndAssumptionsAreNotIndividualPrices() = runTest {
        accepted("둘을 더하면?", "YouTube Premium과 Claude의 합계는 27,000원이에요.",
            extra = ToolCall("sum", "calculate", """{"expression":"18,000원 + 9,000원","assume":null}"""))
        accepted("YouTube Premium을 반씩 내면?", "YouTube Premium을 반으로 나누면 9,000원이에요.",
            extra = ToolCall("split", "calculate", """{"expression":"18,000원 / 2","assume":null}"""))
        accepted("YouTube Premium이 더 싸진다면?", "YouTube Premium은 9,000원으로 가정했어요.")
        val assumed = accepted("YouTube Premium이 더 싸진다면?", "YouTube Premium을 11,000원으로 가정하면 두 달에 22,000원이에요.",
            extra = ToolCall("guess", "calculate", """{"expression":"11,000원 * 2","assume":"11,000원"}"""))
        assertTrue(assumed.checked.any { "11,000원" in it.lines })
        accepted("YouTube Premium은 9,000원이야?", "YouTube Premium은 9,000원이 아니라 18,000원이에요.")
        accepted("다음 결제는 언제야?", "YouTube Premium 다음 결제일은 1월 8일이에요.")
    }

    @Test fun sharedCostsAndProposedChangesCanUseAnotherChargesAmount() = runTest {
        accepted("YouTube Premium을 둘이 나눠 내면?", "YouTube Premium은 9,000원씩 둘이 나눠 내요.",
            extra = ToolCall("split", "calculate", """{"expression":"18,000원 / 2","assume":null}"""))
        accepted("두 요금을 서로 바꾸고 싶어.", "YouTube Premium은 9,000원, Claude는 18,000원으로 바꿀까요?")
    }

    @Test fun anAssumptionAtTheEndCanApplyToBothAmounts() = runTest {
        val request = "두 요금이 서로 뒤바뀐 상황을 가정해 줘."
        accepted(request, "YouTube Premium은 9,000원, Claude는 18,000원으로 가정할게요.")
        accepted(request, "YouTube Premium은 9,000원이고 Claude는 18,000원이라고 가정했어요.")
    }

    @Test fun assumptionsAndChangeRequestsDoNotExcuseAnErrorInAnotherSentence() = runTest {
        for (other in listOf("YouTube Premium은 9,000원으로 가정할게요.", "Claude는 18,000원으로 바꿀까요?")) {
            rejected(question, "$other $swapped")
            rejected(question, "$swapped $other")
        }
    }

    @Test fun aMonthlyAverageIsNotTheAnnualCharge() = runTest {
        val yearly = Expense("music", "음악 구독", 108_000, 25, every = 12, first = today.plusDays(5).toEpochDay())
        accepted("음악 구독은 한 달에 얼마야?", "음악 구독 월평균은 9,000원이에요.", trip.copy(expenses = trip.expenses + yearly))
    }

    @Test fun twoAccountsCanShareAName() = runTest {
        val personal = trip.expenses.single { it.id == "claude" }
        val company = personal.copy(id = "work", label = "회사", amount = 18_000, day = 8)
        val both = trip.copy(expenses = trip.expenses + company)
        accepted("Claude 회사 계정은 얼마야?", "Claude 회사 계정은 18,000원이에요.", both)
        accepted("Claude 개인 계정은 얼마야?", "Claude는 9,000원이에요.", both)
    }

    @Test fun aRequestedChangeIsNotAClaimAboutTheCurrentPrice() = runTest {
        val change = ToolCall("edit", "propose_changes", """{"changes":[{"action":"change_charge","id":"c2","amount":"9000"}]}""")
        val result = accepted("YouTube Premium을 9,000원으로 바꿔 줘.", "YouTube Premium은 9,000원으로 변경할까요?", extra = change)
        assertEquals("YouTube Premium", result.reply.cards.single().title)
        assertEquals(18_000L, trip.expenses.single { it.id == "youtube" }.amount)
    }
}
