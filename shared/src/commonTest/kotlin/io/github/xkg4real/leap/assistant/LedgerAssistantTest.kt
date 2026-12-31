package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.cancel.chosen
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.concept.asShown
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.recording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LedgerAssistantTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val now = today.toEpochDay()
    private val empty = Ledger(emptyList(), emptyList())
    private val full = Ledger(
        listOf(FollowUp("r", "tving", BillingChannel.WEB, now - 9, now - 1, false).recordResult(Outcome.CHARGED, now)),
        listOf(Expense("netflix", "넷플릭스", 17_000, 28), Expense("mobile", "통신비", 55_000, 27, fixed = true)),
        listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)),
        holdings = listOf(Holding("h", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.from(today) to 10_000_000), now, now + 30)),
    )

    private fun Ledger.ask(question: String) = LedgerAssistant(this, today).ask(question, null)

    @Test
    fun answersFromTheLedger() {
        assertEquals("12월 정기지출 예정 72,000원", full.ask("이번 달 정기지출 얼마야?").reply.title)
        assertEquals("정기지출을 빼면 2,928,000원 남아요", full.ask(PAY_QUESTION).reply.title)
        assertEquals(AnswerScreen.ADD_EXPENSE, empty.ask("이번 달 정기지출 얼마야?").screen)
        assertEquals(AnswerScreen.GUIDE to "netflix", full.ask("넷플릭스 해지 방법 알려줘").let { it.screen to it.target })
        assertEquals(AnswerScreen.RECORD to "r", full.ask("재결제 문의 문구 써줘").let { it.screen to it.target })
    }

    @Test
    fun everySuggestedQuestionHasAnAnswer() {
        for (ledger in listOf(empty, full, full.copy(records = emptyList()), empty.copy(holdings = full.holdings), empty.copy(bankPlans = full.bankPlans))) {
            val assistant = LedgerAssistant(ledger, today)
            val questions = assistant.welcome.asks
            assertTrue(questions.size >= 2 && questions.distinct() == questions)
            for (question in questions) {
                val answer = assistant.ask(question, null)
                assertTrue(answer.reply.understood, question)
                // 권하는 질문이 못 하는 일을 설명하는 답으로 끝나지 않게 한다.
                assertNotEquals("아직 결제 알림을 읽지 않아요", answer.reply.title, question)
                for (next in answer.related) {
                    val follow = assistant.ask(next, answer.topic)
                    assertTrue(follow.reply.understood, "$question → $next")
                    assertNotEquals("아직 결제 알림을 읽지 않아요", follow.reply.title, "$question → $next")
                }
            }
        }
    }

    @Test
    fun saysWhatThisAppCannotDo() {
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask("중복 결제 있어?").reply.title)
        assertEquals("아직 결제 알림을 읽지 않아요", full.ask(COMPARE_QUESTION).reply.title)
        assertNull(full.ask("어디서 결제했어?").screen)
        for (scenario in listOf(Scenario.FIRST, Scenario.NORMAL)) {
            val example = LedgerAssistant(Examples.ledger(scenario), LocalDate.ofEpochDay(Examples.today), demo = true)
            assertEquals("아직 결제 알림을 읽지 않아요", example.ask("가격 인상된 구독 있어?", null).reply.title)
            assertTrue("후보" !in example.ask("이번 달 정기지출 얼마야?", null).reply.detail)
        }
    }

    @Test
    fun aChargeAfterCancellingIsAnsweredFromTheRecords() {
        assertEquals(AnswerScreen.RECORDS, empty.ask("해지했는데 또 결제됐어").screen)
        val charged = full.ask("해지했는데 또 결제됐어")
        assertEquals(AnswerScreen.RECORD to "r", charged.screen to charged.target)
        assertNotNull(charged.reply.draft)
        // 해지 기록이 없는 고정비를 다른 구독의 문의 초안으로 답하지 않는다.
        assertNull(full.ask("통신비 해지했는데 또 결제됐어").reply.draft)
    }

    @Test
    fun goalsAndChecksOpenTheirOwnScreens() {
        assertEquals(AnswerScreen.GOALS, full.ask("목표 달성하려면 매월 얼마 저축해야 해?").screen)
        assertEquals(AnswerScreen.ADD_TASK to null, full.ask("다음 점검 예약해 줘").let { it.screen to it.target })
        val plan = assertNotNull(full.ask(PLAN_QUESTION).reply.plan)
        assertEquals(2_928_000, plan.unallocated)
    }

    @Test
    fun aGoalOpensItsOwnReviewAndCheck() {
        val month = YearMonth.from(today)
        val ledger = full.copy(goals = listOf(Goal("trip", "가족 여행", GoalKind.SAVINGS, 1_200_000, month, month.plusMonths(3))))
        val progress = ledger.ask("목표 진행 상황 보여줘")
        assertEquals(AnswerScreen.GOAL to "trip", progress.screen to progress.target)
        assertTrue("1,200,000원" in progress.reply.detail)
        // 예약한 점검이 없으면 새로 정하고, 있으면 그 점검을 연다.
        fun check(ledger: Ledger) = LedgerAssistant(ledger, today).ask("다음 점검 예약해 줘", progress.topic).let { it.screen to it.target }
        assertEquals(AnswerScreen.ADD_TASK to "trip", check(ledger))
        assertEquals(AnswerScreen.TASK to "t", check(ledger.copy(tasks = listOf(CheckTask("t", "여행 점검", now + 9, goalId = "trip")))))
    }

    @Test
    fun theFirstThingToDoIsTheOneShownOnToday() {
        val first = full.ideas(now, emptyList(), emptyList()).asShown().first()
        val answer = full.ask(FIRST_QUESTION)
        assertEquals(AnswerScreen.IDEA to first.key, answer.screen to answer.target)
        assertTrue(first.title in answer.reply.title && answer.linkLabel == "${first.title} 열기")
        assertEquals("지금 급하게 챙길 일은 없어요", empty.ask(FIRST_QUESTION).reply.title)
    }

    /** 말한 내용은 카드로만 돌아오고, 저장은 확인받은 뒤 화면이 한다. */
    @Test
    fun aSpokenRecordWaitsForConfirmation() {
        val assistant = LedgerAssistant(full, today)
        val said = assistant.ask("티빙 9,500원 매달 3일", null)
        val card = said.reply.cards.single()
        assertEquals("기록하기" to "기록했어요", said.reply.cards.confirmLabel to said.reply.cards.savedLabel)
        assertTrue(card.entry.editable && !said.reply.fromLedger && said.related.isEmpty())
        assertEquals(Act.ACCEPT, assistant.ask("응", said.topic).act)
        assertEquals(Act.DECLINE, assistant.ask("아니", said.topic).act)
        val saved = full.recording(listOf(card.entry), now, remind = true) { "new" }
        assertEquals(9_500, saved.expenses.single { it.service == "tving" }.amount)
        val removal = assistant.ask("통신비 지워줘", null).reply.cards
        assertEquals("지우기" to "지웠어요", removal.confirmLabel to removal.savedLabel)
        assertTrue(!removal.single().entry.editable)
        assertEquals(listOf("넷플릭스 17,000원 매달 5일", "월급 300만원 25일", "예금 500만원 있어"), assistant.welcome.examples)
    }

    @Test
    fun anIncludedSubscriptionHasNoPaymentDayOnTheCard() {
        val answer = empty.ask("티빙 포함 등록해줘")
        val entry = answer.editable as Entry.Charge
        assertEquals(0L, entry.amount)
        assertNull(entry.day)
        assertTrue(empty.recording(listOf(entry), now, remind = true) { "new" }.expenses.single().included)
    }

    @Test
    fun payingSeparatelyNeedsAnExplicitPaymentDay() {
        val bundled = empty.copy(expenses = listOf(Expense("tving", "티빙", 0, 1)))
        val assistant = LedgerAssistant(bundled, today)
        val asked = assistant.ask("티빙 9,500원으로 바꿔줘", null)
        assertTrue(asked.reply.cards.isEmpty() && "며칠" in asked.reply.title, asked.reply.title)
        // 포함된 구독의 저장용 1일과 사용자가 직접 고른 1일을 구별한다.
        for (day in listOf(1, 15)) {
            val answer = assistant.ask("${day}일", asked.topic)
            val entry = answer.editable as Entry.Charge
            assertEquals(day, entry.day)
            assertEquals("매월 ${day}일", answer.reply.cards.single().rows.toMap()["결제일"])
            val paid = bundled.recording(listOf(entry), now, remind = true) { "new" }.expenses.single()
            assertEquals(9_500L to day, paid.amount to paid.day)
        }
    }

    @Test
    fun onlyRecordsThatChangeAnswersMakeThemStale() {
        val assistant = LedgerAssistant(full, today)
        assertTrue(assistant.ask("이번 달 정기지출 얼마야?", null).reply.fromLedger)
        assertTrue(assistant.sees(LedgerAssistant(full.copy(tasks = listOf(CheckTask("t", "점검", now + 9)), ideaPauses = mapOf("a" to now)), today)))
        for (other in listOf(LedgerAssistant(full.copy(expenses = emptyList()), today), LedgerAssistant(full, today.plusDays(1)), LedgerAssistant(full, today, demo = true)))
            assertTrue(!assistant.sees(other))
    }

    /** 권하는 질문을 끝까지 눌러도 막다른 답이 나오지 않는다. */
    @Test
    fun askingForTheNextPaymentEndsPolitely() {
        val assistant = LedgerAssistant(full, today)
        var answer = assistant.ask("다음 결제는 언제야?", null)
        repeat(full.expenses.size - 1) { answer = assistant.ask("그다음은?", answer.topic) }
        assertTrue(answer.reply.title.startsWith("그다음 결제는"), answer.reply.title)
        assertEquals("그다음으로 등록한 결제가 없어요", assistant.ask("그다음은?", answer.topic).reply.title)
    }

    /** 헬스장을 되묻고 답하는 동안, 앞에서 확인을 기다리던 월급 카드를 닫지 않는다. */
    @Test
    fun answeringAQuestionLeavesOtherCardsAlone() {
        val assistant = LedgerAssistant(empty, today)
        val asked = assistant.ask("헬스장 5만원", assistant.ask("월급 300만원 25일", null).topic)
        assertTrue(asked.reply.cards.isEmpty() && asked.act == null)
        val card = assistant.ask("5일", asked.topic)
        assertTrue(card.reply.cards.size == 1 && card.act == null)
        assertNull(assistant.ask("취소", asked.topic).act)
        // 카드를 보여 준 뒤에는 그 카드를 고치거나 닫는다.
        assertEquals(Act.REVISE, assistant.ask("아니 6만원", card.topic).act)
        assertEquals(Act.DECLINE, assistant.ask("취소", card.topic).act)
    }

    @Test
    fun aSavedRecordCanBeTakenBackInWords() {
        val assistant = LedgerAssistant(full, today)
        val saved = assistant.recorded("응", null)
        assertEquals(listOf("되돌려줘", FIRST_QUESTION), saved.related)
        assertEquals(Act.UNDO, assistant.ask("되돌려줘", saved.topic).act)
        assertNull(assistant.recorded("응", "저장하지 못했어요").topic)
    }

    /** 이어서 물을 말은 답한 때가 아니라 지금 주제로 고른다. */
    @Test
    fun followUpsChangeWhenTheSubjectIsForgotten() {
        val assistant = LedgerAssistant(full, today)
        val answer = assistant.ask("넷플릭스 구독료 얼마야?", null)
        assertEquals(answer.related, assistant.related("넷플릭스 구독료 얼마야?", answer.reply, answer.topic))
        assertTrue("해지하면 얼마나 아껴?" in answer.related)
        assertTrue("해지하면 얼마나 아껴?" !in assistant.related("넷플릭스 구독료 얼마야?", answer.reply, null))
        // 말로 저장한 답 뒤에는 되돌리기를 권하고, 되돌려 주제를 잊으면 권하지 않는다.
        val saved = assistant.recorded("응", null)
        assertEquals("되돌려줘", assistant.related("응", saved.reply, saved.topic).first())
        assertTrue("되돌려줘" !in assistant.related("응", saved.reply, null))
        // 단추로 되돌린 답에는 물은 말이 없다.
        val cards = assistant.ask("티빙 9,500원 매달 3일", null).reply.cards
        val back = assistant.undone("", cards, null)
        assertEquals(Reply("티빙 기록을 뺐어요.", "") to null, back.reply to back.topic)
        assertEquals(listOf("이번 달 정기지출 얼마야?", "오늘 확인할 구독은?", "구독료는 얼마야?"), assistant.related("", back.reply, null))
    }

    /** 비서가 만든 카드에 한 "응"도 기기가 처리한다. 다른 말은 앞에 아무 말도 없었을 때처럼 읽는다. */
    @Test
    fun aProposalIsAcceptedOrDeclinedInWords() {
        val assistant = LedgerAssistant(full, today)
        for (yes in listOf("응", "그래 저장해줘", "ㅇㅇ", "네 좋아요")) assertEquals(Act.ACCEPT, assistant.ask(yes, Topic.Proposed).act, yes)
        for (no in listOf("아니", "취소", "안 할래", "나중에")) assertEquals(Act.DECLINE to null, assistant.ask(no, Topic.Proposed).run { act to topic }, no)
        for (other in listOf("이번 달 정기지출 얼마야?", "티빙 9,500원 매달 3일", "되돌려줘", "10일로 바꿔줘", "넷플릭스 지워줘")) {
            val plain = assistant.ask(other, null)
            val asked = assistant.ask(other, Topic.Proposed)
            assertEquals(listOf(plain.act, plain.topic, plain.reply.title, plain.reply.detail), listOf(asked.act, asked.topic, asked.reply.title, asked.reply.detail), other)
            assertNull(asked.act)
        }
        assertEquals(assistant.ask("그럼 얼마야?", null).reply.title, assistant.ask("그럼 얼마야?", Topic.Proposed).reply.title)
        assertTrue(Topic.Proposed.suggestions.isEmpty())
    }

    /** 되돌린 뒤에는 지금 기록이 어떤지 말한다. 앞의 값은 카드에 있던 것만 말한다. */
    @Test
    fun takingARecordBackSaysHowItStandsNow() {
        val ledger = full.copy(expenses = listOf(
            Expense("t", "시험구독", 9_900, 5, service = CUSTOM_SERVICE), Expense("chatgpt", "ChatGPT", 2_000, 3, currency = Currency.USD),
        ), holdings = listOf(Holding("h", AssetKind.DEPOSIT, "시험예금", mapOf(YearMonth.from(today) to 1_000_000L), now - 9)))
        val assistant = LedgerAssistant(ledger, today)
        fun undone(text: String) = undoneReply(assistant.ask(text, null).reply.cards.also { assertTrue(it.isNotEmpty(), text) }, null).also { assertEquals("되돌렸어요", it.title) }.detail
        assertEquals("새봄연습 기록을 뺐어요.", undone("새봄연습 9,900원 매달 5일"))
        assertEquals("시험구독은 다시 9,900원이에요.", undone("시험구독 12,000원으로 바꿔줘"))
        assertEquals("시험구독 결제일은 다시 매월 5일이에요.", undone("시험구독 결제일 20일로 바꿔줘"))
        assertEquals("시험구독은 다시 9,900원이에요. 결제일은 다시 매월 5일이에요.", undone("시험구독 12,000원 20일로 바꿔줘"))
        assertEquals("ChatGPT 금액은 다시 USD 20.00이에요.", undone("챗GPT 25달러로 바꿔줘"))
        assertEquals("시험구독 기록을 다시 넣었어요.", undone("시험구독 지워줘"))
        assertEquals("시험예금은 다시 1,000,000원이에요.", undone("시험예금 120만원으로 바꿔줘"))
        assertEquals("시험예금 확인 날짜를 되돌렸어요. 금액은 1,000,000원 그대로예요.", undone("시험예금 100만원으로 바꿔줘"))
        assertEquals("시험예금 만기는 다시 비어 있어요.", undone("시험예금 만기 내년 3월 5일로 바꿔줘"))
        // 말로 되돌려도 단추를 눌렀을 때와 같은 답이다.
        val cards = assistant.ask("시험구독 12,000원으로 바꿔줘", null).reply.cards
        assertEquals(takenBackReply(cards, null), assistant.undone("되돌려줘", cards, null).reply)
        assertEquals(Reply("시험구독은 다시 9,900원이에요.", ""), takenBackReply(cards, null))
        assertEquals(Reply("기록하기 전 내용으로 돌아갔어요.", ""), takenBackReply(emptyList(), null))
        // 되돌리지 못했거나 카드로 알 수 없으면 값을 말하지 않는다.
        assertEquals(undoneReply(UNDO_TOO_LATE), undoneReply(cards, UNDO_TOO_LATE))
        assertEquals(Reply("되돌리지 못했어요", UNDO_TOO_LATE), takenBackReply(cards, UNDO_TOO_LATE))
        assertEquals(undoneReply(null), undoneReply(listOf(Card(cards.single().entry, "시험구독", listOf("금액" to "12,000원"))), null))
        assertEquals(undoneReply(null), undoneReply(emptyList(), null))
    }

    @Test
    fun severalRecordsTakenBackAreNamedOneByOne() {
        val cards = LedgerAssistant(empty, today).ask("월급 300만원 25일, 적금 50만원 10일", null).reply.cards
        assertEquals("월급 기록을 뺐어요.\n적금 기록을 뺐어요.", undoneReply(cards, null).detail)
        val plan = Card(Entry.Check("p"), "월급", listOf("12월 25일" to "3,000,000원 확인 완료"))
        assertEquals("월급 확인 표시를 뺐어요. 다시 확인 전이에요.", undoneReply(listOf(plan), null).detail)
        val stop = Card(Entry.Stop("netflix", BillingChannel.WEB, now, now + 9), "넷플릭스", listOf("해지 신청일" to "오늘"))
        assertEquals("넷플릭스 해지 기록을 뺐어요.", undoneReply(listOf(stop), null).detail)
    }

    /** 말한 결제처를 화면에서 다시 묻지 않는다. */
    @Test
    fun theGuideKeepsTheChannelThatWasSaid() {
        val assistant = LedgerAssistant(empty, today)
        val asked = assistant.ask("챗GPT 해지 방법 알려줘", null)
        assertEquals(null, asked.channel)
        val answer = assistant.ask("App Store에서 결제했어", asked.topic)
        assertEquals(Triple(AnswerScreen.GUIDE, "chatgpt", BillingChannel.APPLE), Triple(answer.screen, answer.target, answer.channel))
        assertTrue(answer.reply.detail.startsWith("Apple App Store 결제 기준이에요."))
        assertTrue(assistant.ask("서비스에서 직접 결제했어", asked.topic).reply.detail.startsWith("서비스 직접 결제 기준이에요."))
    }

    /** 해지해 달라는 말에는 순서를 여는 답이 아니라 해지할지 묻는 카드가 나온다. */
    @Test
    fun wantingToCancelBringsTheCard() {
        val assistant = LedgerAssistant(full, today)
        val asked = assistant.ask("넷플릭스 해지해 줘", null)
        val offer = assertNotNull(asked.reply.cancel)
        assertEquals(listOf("넷플릭스", "netflix", null, now + 2), listOf(offer.name, offer.chargeId, offer.channel, offer.due))
        assertTrue(asked.screen == null && asked.act == null && !asked.fromLedger)
        // 카드 다음에 결제처를 말하면 그 결제처를 담은 카드가 새로 나온다.
        assertEquals(BillingChannel.APPLE, assistant.ask("애플", asked.topic).reply.cancel?.channel)
        // 이미 신청했다고 적은 구독은 다시 묻지 않고 그 기록을 연다.
        val waiting = full.copy(records = listOf(FollowUp("w", "netflix", BillingChannel.WEB, now - 1, now + 2, false))).ask("넷플릭스 해지해 줘")
        assertEquals(listOf(null, AnswerScreen.RECORD, "w"), listOf(waiting.reply.cancel, waiting.screen, waiting.target))
    }

    /** 카드가 떠 있는 사이에 고친 금액과 날짜를 따르고, 카드에서 고른 것은 그대로 둔다. */
    @Test
    fun theCancelCardFollowsTheChargeItWasMadeFrom() {
        val offer = assertNotNull(full.ask("넷플릭스 해지해 줘").reply.cancel).chosen(BillingChannel.WEB, "example.com")
        assertEquals(offer, LedgerAssistant(full, today).renewed(offer))
        val moved = full.copy(expenses = listOf(Expense("netflix", "넷플릭스", 13_500, 30)))
        val now = LedgerAssistant(moved, today).renewed(offer)
        assertEquals(listOf("금액" to "월 13,500원", "다음 결제일" to "2026년 12월 30일", "1년에 줄어드는 금액" to "162,000원"), now.rows)
        assertEquals(LocalDate.of(2026, 12, 30).toEpochDay(), now.due)
        assertEquals(BillingChannel.WEB to "example.com", now.channel to now.site)
        // 날이 지나면 다음 결제일도 옮겨 간다. 그 정기지출을 지웠으면 앞의 값으로 마칠 수 있다.
        assertEquals(LocalDate.of(2027, 1, 28).toEpochDay(), LedgerAssistant(full, today.plusDays(3)).renewed(offer).due)
        assertEquals(offer, LedgerAssistant(empty, today).renewed(offer))
    }

    /** 한쪽만 적어 둔 사람이 다른 쪽을 물어도 답한다. 결제 알림을 읽는 앱도 같다. */
    @Test
    fun askingAboutAnEmptyGroupStillAnswers() {
        for (kept in listOf(true, false)) {
            val ledger = full.copy(expenses = full.expenses.filter { it.fixed == kept })
            val android = Assistant(emptyList(), now, MonthSchedule(ledger.expenses, today).charges, demo = false)
            for (group in listOf("구독", "고정비", "정기지출")) for (ask in listOf("얼마야?", "제일 비싼 게 뭐야?", "몇 개야?", "언제 빠져?", "뭐 있어?", "평균 얼마야?")) {
                assertTrue(ledger.ask("$group $ask").reply.title.isNotEmpty())
                assertTrue(android.respond("$group $ask", null).reply.title.isNotEmpty())
            }
        }
    }

    @Test
    fun followUpQuestionsKeepTheirSubject() {
        val assistant = LedgerAssistant(full, today)
        val first = assistant.ask("넷플릭스 구독료 얼마야?", null)
        assertNotNull(first.topic)
        for (answer in listOf(assistant.ask("넷플릭스 다음 결제일은 언제야?", null), assistant.ask("언제야?", first.topic)))
            assertTrue("28일" in answer.reply.detail && "17,000원" in answer.reply.detail && "55,000원" !in answer.reply.detail, answer.reply.detail)
        assertNotNull(full.ask("재결제 문의 문구 써줘").reply.draft)
    }
}
