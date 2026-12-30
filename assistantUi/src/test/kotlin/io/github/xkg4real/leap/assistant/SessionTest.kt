package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentBrain
import io.github.xkg4real.leap.agent.AgentChat
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentRunner
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.ToolCall
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.agent.original
import io.github.xkg4real.leap.concept.CheckTask
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import org.junit.Assert.*
import org.junit.Test
import java.lang.ref.WeakReference

class SessionTest {
    @Test fun theConversationIsKeptUntilTheDayModeOrClear() {
        val session = AssistantSession()
        val seen = Seen(emptyList(), emptyList())
        session.enter(20_000, false)
        session.topic = Topic.Service("netflix")
        session.add(Turn("넷플릭스 얼마야?", Reply("답", ""), seen, null))
        session.enter(20_000, false)
        assertEquals(Topic.Service("netflix"), session.topic)
        // 날짜가 바뀌면 앞의 말을 잇지 않지만 읽던 대화는 남긴다.
        session.enter(20_001, false)
        assertNull(session.topic)
        assertEquals(1, session.history.size)
        // 둘러보기의 예시와 내 기록의 대화는 섞지 않는다.
        session.enter(20_001, true)
        assertTrue(session.history.isEmpty())
        repeat(40) { session.add(Turn("$it", Reply("답", ""), seen, null)) }
        assertEquals(30, session.history.size)
        assertEquals("39", session.history.last().question)
        val before = session.generation
        session.clear()
        assertTrue(session.history.isEmpty() && session.input.isEmpty() && session.generation > before)
    }

    private class Helper : Secretary {
        override val provider = "시험"
        override val share = Share()
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch) = error("묻지 않는다")
        override suspend fun review(book: AgentBook, watch: AgentWatch) = error("묻지 않는다")
    }

    /** 비서는 사용자의 키를 들고 있다. 연결을 끊거나 시간이 지나 키를 잊으면 남아 있는 대화도 놓아주어야 한다. */
    @Test fun theConversationDoesNotHoldASecretaryThatWasTurnedOff() {
        val session = AssistantSession()
        fun talk() = Helper().let {
            session.serve(it)
            session.add(Turn("구독 정리해 줘", Reply("답", ""), Seen(emptyList(), emptyList()), null))
            assertEquals(2, session.told(null, Seen(emptyList(), emptyList()), Share()).size)
            WeakReference<Secretary>(it)
        }
        val gone = talk()
        session.serve(null)
        repeat(20) { if (gone.get() != null) { System.gc(); Thread.sleep(50) } }
        assertNull(gone.get())
        assertEquals(1, session.history.size)
        talk()
    }

    private val today = LocalDate.of(2026, 12, 29)
    private val clinic = Payment("p1", SHOP, 41_000, today.toEpochDay(), 1, shop = "별빛정신과의원")
    private val books = Payment("p2", SHOP, 12_000, today.toEpochDay(), 2, shop = "달빛책방")
    private val counsel = Expense("custom:c", "상담", 41_000, 5, service = CUSTOM_SERVICE, merchant = "별빛정신과의원", aliases = setOf("별빛의원"))
    private fun seen(payments: List<Payment> = emptyList(), expenses: List<Expense> = emptyList(), signals: List<Signal> = emptyList(), hidden: List<String> = emptyList()) =
        Seen(expenses, listOf(payments, signals), noticed = AgentBook(Ledger(emptyList(), expenses), today, payments, signals, hidden = hidden).noticed())
    private fun session(had: Seen) = AssistantSession().apply {
        serve(Helper())
        add(Turn("어디에 많이 썼어?", Reply("별빛정신과의원에 가장 많이 갔어요", ""), had, null, written = Written("시험", emptyList())))
    }

    /** 합계를 보내는 앱(체험판)과 알림에서 읽은 것을 보내지 않는 앱(정식). 둘 다 결제한 곳은 보내지 않는다. */
    private val sums = Share()
    private val nothing = Share(notices = false)

    /** 가게의 이름은 지금 아는 것만 가린다. 내역이나 이어 둔 기록이 사라졌으면 그때 나눈 말의 이름을 가릴 수 없고, 앞뒤 합계를 빼면 한 건의 금액이 나온다. */
    @Test fun wordsFromBeforeTheDetectionsChangedAreNotToldAgain() {
        fun check(had: Seen, now: Seen, vararg cut: Share) {
            val session = session(had)
            for (share in listOf(sums, nothing)) {
                assertEquals("별빛정신과의원에 가장 많이 갔어요", session.told(null, had, share).last().text)
                assertEquals("$share $now", if (share in cut) 0 else 2, session.told(null, now, share).size)
            }
            assertEquals("이름까지 보내기로 했으면 그대로 잇는다", 2, session.told(null, now, Share(shops = true)).size)
        }
        // 감지 내역을 지웠다. 예시를 둘러보는 동안 지운 것도 같다.
        check(seen(listOf(clinic)), seen(), sums, nothing)
        check(seen(listOf(clinic, books)), seen(listOf(books)), sums, nothing)
        check(seen(hidden = listOf("별빛정신과의원")), seen(), sums, nothing)
        // 내역이 없는 동안 결제처가 이어진 정기지출이나 별칭을 지웠다.
        check(seen(expenses = listOf(counsel)), seen(), sums, nothing)
        check(seen(expenses = listOf(counsel)), seen(expenses = listOf(counsel.copy(aliases = emptySet()))), sums, nothing)
        check(seen(expenses = listOf(counsel)), seen(expenses = listOf(counsel.copy(merchant = ""))), sums, nothing)
        // 새 결제가 왔거나 취소됐다. 합계를 보내지 않는 앱에서는 뺄 값이 없다.
        check(seen(listOf(clinic)), seen(listOf(clinic, books)), sums)
        check(seen(listOf(clinic)), seen(listOf(clinic.copy(amount = 21_000))), sums)

        // 내역을 지운 뒤에 나눈 말부터는 다시 이어진다.
        val session = session(seen(listOf(clinic)))
        session.add(Turn("그럼 이번 달은?", Reply("답", ""), seen(), null))
        assertEquals(listOf("그럼 이번 달은?", "앱이 답함"), session.told(null, seen(), sums).map { it.text })
    }

    @Test fun forgettingAnUnmentionedShopKeepsTheConversationButNotDifferencesOfTotals() {
        val had = seen(listOf(clinic, books))
        val session = AssistantSession().apply {
            serve(Helper())
            add(Turn("이번 달 정기지출 얼마야?", Reply("명세서를 확인해 보세요", ""), had, null, written = Written("시험", emptyList())))
        }
        val now = seen(listOf(clinic))
        assertTrue(session.told(null, now, sums).isEmpty())
        assertEquals(listOf("이번 달 정기지출 얼마야?", "명세서를 확인해 보세요"), session.told(null, now, nothing).map { it.text })
    }

    /** 직접 적은 기록이 바뀐 것은 앞말을 끊지 않는다. 감지한 구독을 카드로 등록하면 신호가 사라지고 결제의 이름이 등록한 이름으로 바뀐다. */
    @Test fun savingARecordKeepsTheConversation() {
        val netflix = Payment("n", "netflix", 17_000, today.toEpochDay(), 3)
        val found = seen(listOf(clinic, netflix), signals = listOf(Signal(SignalKind.RECURRING, netflix)))
        for (now in listOf(
            seen(listOf(clinic, netflix), listOf(Expense("netflix", "넷플릭스", 17_000, 5))),
            seen(listOf(clinic, netflix), listOf(Expense("netflix", "넷플릭스", 17_000, 5), Expense("custom:c", "별빛정신과의원", 41_000, 5, service = CUSTOM_SERVICE))),
            seen(listOf(clinic.copy(shop = "상담"), netflix), listOf(Expense("netflix", "넷플릭스", 17_000, 5), counsel)),
        )) for (share in listOf(sums, nothing)) assertEquals("$now", 2, session(found).told(null, now.copy(stops = listOf("해지")), share).size)
        // 지점의 이름만 이어도 상호는 줄인 이름으로 가려진다.
        val branch = Payment("b", SHOP, 9_000, today.toEpochDay(), 4, shop = "한빛피트니스 강남점")
        val gym = Expense("custom:g", "운동", 9_000, 5, service = CUSTOM_SERVICE, aliases = setOf("한빛피트니스 강남점"))
        assertEquals(2, session(seen(listOf(branch))).told(null, seen(listOf(branch.copy(shop = "운동")), listOf(gym)), nothing).size)
    }

    /** 번호와 실제 화면을 함께 검사한다. 앞말을 통째로 빼거나 매번 같은 번호를 써도 실패해야 한다. */
    @Test fun priorNamesStayMaskedWhileRecordsChange() = runBlocking {
        val rng = Random(137)
        val session = AssistantSession()
        var prior = emptyList<Said>()
        var current = ""
        var answer = ""
        var lookUp = false
        val brain = AgentBrain { _, _, before, _ ->
            prior = before
            object : AgentChat {
                override suspend fun say(text: String, millis: Long): AgentStep {
                    current = text
                    return if (lookUp) AgentStep.Calls(listOf(ToolCall("t", "list_tasks", "{}"))) else AgentStep.Says(answer)
                }
                override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long): AgentStep {
                    val result = results.single().content
                    assertFalse(result, "별빛" in result || "달빛" in result)
                    return AgentStep.Says(Regex("""\[가게[0-9]+]""").find(result)!!.value + " 확인하기")
                }
            }
        }
        val runner = AgentRunner(brain, "시험", nothing) { 0L }
        session.serve(runner)
        var continued = 0
        var restored = 0
        repeat(3000) { i ->
            val chosen = if (rng.nextBoolean()) clinic else books
            val shop = requireNotNull(chosen.shop)
            val payments = if (rng.nextBoolean()) listOf(clinic, books).shuffled(rng) else listOf(chosen)
            val expenses = if (rng.nextBoolean()) listOf(counsel) else emptyList()
            lookUp = rng.nextInt(4) == 0
            val tasks = if (lookUp) listOf(CheckTask("t", "$shop 예약", today.toEpochDay())) else emptyList()
            val book = AgentBook(Ledger(emptyList(), expenses, tasks = tasks), today, payments, share = nothing)
            val at = Seen(listOf(tasks, expenses), payments, noticed = book.noticed())
            val question = if (lookUp) "먼저 할 일은?" else "$shop 결제는?"
            answer = "[가게1] 확인하기"
            val outcome = runner.ask(question, session.told(null, at, nothing, book), book) {} as AgentOutcome.Answered
            val wire = prior.map { it.text } + current
            assertTrue("차례 $i $wire", wire.none { "별빛" in it || "달빛" in it })
            assertTrue(prior.all { it.original == null })
            if (prior.isNotEmpty()) continued++
            if (outcome.reply.title == "$shop 확인하기") restored++
            session.add(Turn(question, outcome.reply, at, null, written = Written("시험", emptyList()), original = outcome.original))
        }
        assertTrue(continued > 2500)
        assertEquals(3000, restored)
    }

    @Test fun aDailyAnswerAndADeviceQuestionKeepTheirFirstSpelling() = runBlocking {
        val old = seen(listOf(clinic))
        val book = AgentBook(Ledger(emptyList(), emptyList()), today, listOf(clinic), share = nothing)
        val title = "별빛정신과의원 확인"
        val daily = AgentOutcome.Reviewed(listOf(TodayItem(title, "예약", null, null)), emptyList(), emptyList(), listOf("별빛정신과의원"))
        val session = AssistantSession()
        var sent = emptyList<String>()
        val runner = AgentRunner(AgentBrain { _, _, before, _ ->
            sent = before.map { it.text }
            object : AgentChat {
                override suspend fun say(text: String, millis: Long) = AgentStep.Says("확인해 보세요")
                override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long) = error("조회 없음")
            }
        }, "시험", nothing) { 0L }
        session.serve(runner)
        session.add(Turn(null, Reply(title, "예약"), old, null, written = Written("시험", emptyList()), original = daily.original("$title\n예약")))
        session.add(Turn("달빛책방 얼마야?", Reply("이 답은 기기에만 있어요", ""), old, null))
        runner.ask("다른 일은?", session.told(null, old, nothing, book), book) {}
        assertEquals(listOf("[가게1] 확인\n예약", "달빛책방 얼마야?", "앱이 답함"), sent)
        val both = listOf(clinic, books)
        val next = AgentBook(book.ledger, today, both, share = nothing)
        runner.ask("달빛책방 확인", session.told(null, seen(both), nothing, next), next) {}
        assertEquals(listOf("[가게2] 확인\n예약", "달빛책방 얼마야?", "앱이 답함"), sent)
    }

    @Test fun aLegacyDailyAnswerWithNoMapAndASecretQuestionAreNotRepeated() = runBlocking {
        val old = seen(listOf(clinic))
        val book = AgentBook(Ledger(emptyList(), emptyList()), today, listOf(clinic), share = nothing)
        val session = AssistantSession()
        var sent = emptyList<Said>()
        val runner = AgentRunner(AgentBrain { _, _, before, _ ->
            sent = before
            object : AgentChat {
                override suspend fun say(text: String, millis: Long) = AgentStep.Says("확인해 보세요")
                override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long) = error("조회 없음")
            }
        }, "시험", nothing) { 0L }
        session.serve(runner)
        session.add(Turn(null, Reply("별빛정신과의원 확인", "예약"), old, null, written = Written("시험", emptyList())))
        session.add(Turn("계좌 123-456-789-012", Reply("확인", ""), old, null))
        runner.ask("뭐부터 할까?", session.told(null, old, nothing, book), book) {}
        assertTrue(sent.none { "정신과" in it.text || "123" in it.text })

        val title = "별빛정신과의원 확인"
        val daily = AgentOutcome.Reviewed(emptyList(), emptyList(), emptyList(), listOf("별빛정신과의원"))
        val turn = Turn(null, Reply(title, ""), old, null, written = Written("시험", emptyList()), original = daily.original(title))
        turn.state = CardState.SAVED
        session.add(turn)
        for ((input, expected) in listOf(
            title to "[가게1] 확인",
            // '확인 1234'는 인증번호로 볼 수 있어 제목 전체를 가린다.
            "$title 1234" to "이름을 가린 항목",
            "신한카드 1234" to "신한카드 ····",
        )) {
            turn.entered = Card(Entry.Finish("t"), input, listOf("금액" to "52,000원"))
            repeat(2) {
                runner.ask("저장했어?", session.told(null, old, nothing, book), book) {}
                val reply = sent.last()
                assertEquals("저장함", reply.state)
                assertEquals(expected, reply.cards.single().title)
                assertEquals("52,000원", reply.cards.single().rows.single().second)
            }
        }
    }
}
