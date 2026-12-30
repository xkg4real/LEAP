package io.github.xkg4real.leap.ownkey

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentRunner
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Checked
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult
import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.EarlyReview
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.secretary.Look
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private val files = listOf("ai-consent.v1", "ai-key.v1", "sent.v1", "daily.v1", "daily.day", "follow-ups.v1")
private fun Context.forget() = files.forEach { File(noBackupFilesDir, it).deleteRecursively() }

private const val NOTHING = """{"items":[]}"""
private fun report(items: String = NOTHING) = Company.ANTHROPIC.calls(Triple("r", "report_today", items))

/** 하루에 한 번만 보내고, 그날의 글만 잠가 두는 약속. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class DailyReviewTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(context.noBackupFilesDir, "daily.v1")
    private val mark = File(context.noBackupFilesDir, "daily.day")
    private val today = LocalDate.of(2026, 12, 29)
    private val ledger = Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 13_500, 12)))
    private fun book(day: LocalDate = today, ledger: Ledger = this.ledger) = AgentBook(ledger, day)

    private val card = Card(Entry.Check("plan"), "월급 확인", listOf("금액" to "3,000,000원"))
    private val found = AgentOutcome.Reviewed(listOf(TodayItem("월급이 들어왔는지 보기", "어제가 월급날이었어요", AssistantLink.BankPlans, "key"),
        TodayItem("구독 살펴보기", "비슷한 구독이 있어요", AssistantLink.Suggestion("idea", "영상 구독 2개"), "idea"), TodayItem("쉬기", "", null, null)),
        listOf(card), listOf(Checked("정기지출", listOf("넷플릭스 13,500원", "외 3건"))))

    private inner class Fake(var answer: AgentOutcome = found) : Secretary {
        override val provider = "Anthropic · Claude Haiku 5.5"
        override val share = Share()
        val asked = mutableListOf<AgentBook>()
        var gate: CompletableDeferred<Unit>? = null
        /** 답을 받은 뒤에는 멈출 수 없는 것과 같다. */
        var stubborn = false
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch) = error("묻지 않는다")
        override suspend fun review(book: AgentBook, watch: AgentWatch): AgentOutcome {
            asked += book
            assertEquals("보내기 전에 날짜를 적었다", "${book.today.toEpochDay()}", mark.readText())
            watch.doing("정기지출을 확인하고 있어요")
            if (stubborn) withContext(NonCancellable) { gate?.await() } else gate?.await()
            return answer
        }
    }

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        TestKeys.unregister()
        context.forget()
    }

    private fun CoroutineScope.review(kept: KeptReview = KeptReview(context), secretary: () -> Secretary?) = EarlyReview(kept, this, GONE, secretary = secretary)

    @Test fun itLooksOnceADayEvenAfterTheAppWasKilled() = runBlocking {
        val secretary = Fake()
        val first = review { secretary }
        first.open(book())
        first.open(book())
        assertEquals(1, secretary.asked.size)
        assertEquals(found, first.today)
        assertNull(first.doing)
        assertNull(first.problem)
        val raw = file.readBytes().decodeToString()
        assertTrue(listOf("월급", "넷플릭스", "Anthropic").none { it in raw })

        // 앱이 꺼졌다 켜졌다. 글과 확인한 기록은 그대로이고 제안 카드는 메모리에만 있었다.
        val again = review { secretary }
        assertNull("읽기 전에는 없다고도 하지 않는다", again.problem)
        again.open(book())
        assertEquals(1, secretary.asked.size)
        assertEquals(found.copy(cards = emptyList()), again.today)
        assertEquals("Anthropic · Claude Haiku 5.5", again.provider)

        // 다음 날에는 어제 것을 지우고 새로 살펴본다.
        secretary.answer = AgentOutcome.Failed("닿지 않았어요")
        again.open(book(today.plusDays(1)))
        assertEquals(2, secretary.asked.size)
        assertNull(again.today)
        assertFalse(file.exists())
        assertEquals("닿지 않았어요", again.problem)
    }

    /** 그 글을 대화에 넣을 때 지금 내역과 견준다. 앱이 꺼졌다 켜져도 그때의 것이 남고, 글에 없는 가게의 이름은 적어 두지 않는다. */
    @Test fun whatWasPaidWhenItLookedIsKeptWithTheWords() = runBlocking {
        val payments = listOf("별빛의원", "달빛책방").mapIndexed { at, shop -> Payment("p$at", SHOP, 23_400, today.toEpochDay(), 0, shop = shop) }
        fun book(payments: List<Payment>) = AgentBook(ledger, today, payments)
        val secretary = Fake(found.copy(items = listOf(TodayItem("별빛의원 결제 확인하기", "이번 달에 46,800원을 썼어요", null, null))))
        review { secretary }.open(book(payments))
        val again = review { secretary }.apply { open(book(payments + payments[0].copy(id = "p3"))) }
        assertEquals(1, secretary.asked.size)
        val kept = assertNotNullValue(again.noticed)
        assertEquals(setOf("별빛의원"), kept.veiled)
        assertTrue(book(payments).noticed().mayRepeat(kept, Share()))
        assertFalse("그 뒤에 결제가 왔다", book(payments + payments[0].copy(id = "p3")).noticed().mayRepeat(kept, Share()))
        assertTrue(book(payments + payments[0].copy(id = "p3")).noticed().mayRepeat(kept, Share(notices = false)))
        assertFalse("그 이름을 더는 가리지 못한다", book(payments.drop(1)).noticed().mayRepeat(kept, Share(notices = false)))
        // 이 칸이 없던 앱에서 쓴 글도 그대로 보인다.
        val file = KeptReview(context)
        file.write(Look(today.toEpochDay(), secretary.provider, found.copy(cards = emptyList()), file.turn, null))
        val old = review { secretary }.apply { open(book(payments)) }
        assertEquals(found.copy(cards = emptyList()), old.today)
        assertNull(old.noticed)
    }
    private fun <T : Any> assertNotNullValue(value: T?): T { assertNotNull(value); return value!! }

    @Test fun theDayIsNotUsedWithoutAKey() = runBlocking {
        val secretary = Fake()
        var ready = false
        val review = review { secretary.takeIf { ready } }
        review.open(book())
        assertFalse(mark.exists())
        assertNull(review.problem)
        ready = true
        review.open(book())
        assertEquals(1, secretary.asked.size)
        assertNotNull(review.today)
    }

    @Test fun ifTheDayCannotBeWrittenNothingIsSent() = runBlocking {
        val secretary = Fake()
        File(mark, "inside").apply { parentFile!!.mkdirs() }.writeText("x")
        val review = review { secretary }
        review.open(book())
        assertTrue(secretary.asked.isEmpty())
        assertTrue("보내지 않았어요" in review.problem!!)
        mark.deleteRecursively()
        review.again(book())
        assertEquals(1, secretary.asked.size)
        assertNull(review.problem)
    }

    /** 날짜를 적는 사이에 연결이나 동의가 바뀌면 보내지 않고, 오늘은 쓰지 않은 것이다. */
    @Test fun aConnectionThatChangesWhileTheDayIsWrittenLeavesTheDayUnused() = runBlocking {
        val before = Fake()
        val after = Fake()
        var asked = 0
        val review = review { if (asked++ == 0) before else after }
        review.open(book())
        assertTrue(before.asked.isEmpty() && after.asked.isEmpty())
        assertFalse(mark.exists())
        review.open(book())
        assertEquals(1, after.asked.size)
    }

    @Test fun aFailureIsNotRepeatedUntilItIsAskedFor() = runBlocking {
        val secretary = Fake(AgentOutcome.Failed("연결한 AI에서 답을 받지 못했어요"))
        val review = review { secretary }
        review.open(book())
        review.open(book(ledger = ledger.copy(expenses = emptyList())))
        assertEquals(1, secretary.asked.size)
        assertEquals("연결한 AI에서 답을 받지 못했어요", review.problem)
        // 앱을 다시 켜도 스스로 보내지 않고, 다시 살펴볼 길은 남는다.
        val later = review { secretary }
        later.open(book())
        assertEquals(1, secretary.asked.size)
        assertNotNull(later.problem)
        secretary.answer = found
        later.again(book())
        assertEquals(2, secretary.asked.size)
        assertEquals(found, later.today)
        assertNull(later.problem)
    }

    /** 화면을 돌리면 부르던 쪽은 취소된다. 요청은 이어지고 새 화면은 같은 요청을 기다린다. */
    @Test fun turningTheScreenNeitherStopsNorRepeatsTheRequest() = runBlocking {
        val secretary = Fake().apply { gate = CompletableDeferred() }
        val review = review { secretary }
        val screen = launch { review.open(book()) }
        while (review.doing != "정기지출을 확인하고 있어요") yield()
        screen.cancelAndJoin()
        assertNotNull(review.doing)
        val next = launch { review.open(book()) }
        yield()
        secretary.gate!!.complete(Unit)
        next.join()
        assertEquals(1, secretary.asked.size)
        assertEquals(found, review.today)
        assertNull(review.doing)
    }

    @Test fun suggestedCardsGoAwayWhenTheRecordsChange() = runBlocking {
        val changed = ledger.copy(expenses = emptyList())
        val once = Fake()
        val review = review { once }
        review.open(book())
        review.open(book(ledger = ledger.copy(ideaPauses = mapOf("key" to 1L))))
        assertEquals("제안을 숨긴 것은 기록이 바뀐 것이 아니다", listOf(card), review.today!!.cards)
        review.open(book(ledger = changed))
        assertEquals(found.copy(cards = emptyList()), review.today)

        // 살펴보는 사이에 바뀌어도 같다.
        context.forget()
        val secretary = Fake().apply { gate = CompletableDeferred() }
        val slow = review { secretary }
        launch { slow.open(book()) }
        while (secretary.asked.isEmpty()) yield()
        val moved = launch { slow.open(book(ledger = changed)) }
        yield()
        secretary.gate!!.complete(Unit)
        moved.join()
        assertEquals(found.copy(cards = emptyList()), slow.today)
    }

    /** 지운 뒤에 늦게 온 답은 화면에도 휴대폰에도 남지 않는다. */
    @Test fun anAnswerThatComesAfterErasingIsDropped() = runBlocking {
        val kept = KeptReview(context)
        val secretary = Fake().apply { gate = CompletableDeferred(); stubborn = true }
        val review = review(kept) { secretary }
        val open = launch { review.open(book()) }
        while (secretary.asked.isEmpty()) yield()
        kept.clear()
        secretary.gate!!.complete(Unit)
        open.join()
        assertNull(review.today)
        assertFalse(file.exists())
        review.open(book())
        assertEquals("지웠다고 하루에 두 번 보내지 않는다", 1, secretary.asked.size)
        assertNotNull(review.problem)
    }

    private suspend fun connected(server: Scripted, kept: KeptReview, shops: Boolean = false) = OwnKeyConnection({ spec.models }, { client(Vendor()) }, { AgentPost(server.https) },
        KeptKey(context), KeptConsent(context), kept, { 0 }).also {
        it.restore()
        it.connect(Company.ANTHROPIC.model, Company.ANTHROPIC.key)
        assertTrue(it.agree(it.asking!!.copy(daily = true, shops = shops)))
    }
    private fun OwnKeyConnection.secretary() = line?.let { AgentRunner(AgentClient(it, SentLog(context)), it.provider, it.share) { 0 } }

    /** 동의를 거두기, 연결 끊기, 이 선택과 결제한 곳까지 보내기와 키 보관 끄기, 모두 지우기. */
    @Test fun everyWayOfStoppingErasesTodaysWords() = runBlocking {
        val ways = listOf<Pair<String, suspend (OwnKeyConnection) -> Unit>>("동의 거두기" to { it.withdraw() }, "연결 끊기" to { it.disconnect() },
            "선택 끄기" to { it.agree(it.agreed!!.copy(daily = false)) }, "결제한 곳 끄기" to { it.agree(it.agreed!!.copy(shops = false)) }, "보관 끄기" to { it.setKeeps(false) }, "모두 지우기" to { it.erase() },
            // 누르자마자 화면을 떠났다.
            "떠나며 거두기" to { connection -> launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { connection.withdraw() }.cancelAndJoin() })
        for ((name, stop) in ways) {
            context.forget()
            val kept = KeptReview(context)
            val connection = connected(Scripted(report()), kept, shops = true)
            var secretary = connection.secretary()
            val review = review(kept) { secretary }
            review.open(book())
            assertNotNull(name, review.today)
            assertTrue(name, file.exists())
            stop(connection)
            secretary = null
            assertFalse(name, file.exists())
            assertNull(name, review.today)
        }
    }

    /** 보내는 것을 줄이지 않았으면 오늘 살펴본 글은 그대로 둔다. */
    @Test fun otherChoicesKeepTodaysWords() = runBlocking {
        val kept = KeptReview(context)
        val connection = connected(Scripted(report()), kept)
        val secretary = connection.secretary()
        val review = review(kept) { secretary }
        review.open(book())
        connection.agree(connection.agreed!!.copy(careful = true))
        connection.agree(connection.agreed!!.copy(shops = true))
        assertNotNull(review.today)
        assertTrue(file.exists())
    }

    @Test fun withdrawingWhileItLooksStopsTheRequest() = runBlocking {
        val kept = KeptReview(context)
        val server = Scripted(Company.ANTHROPIC.calls(Triple("a", "overview", "{}")), null)
        val connection = connected(server, kept)
        val secretary = connection.secretary()
        val review = review(kept) { secretary.takeIf { connection.line != null } }
        val open = launch { review.open(book()) }
        while (server.sent.size < 2) yield()
        connection.withdraw()
        open.join()
        assertTrue(server.sent.last().isClosed)
        assertEquals("거둔 뒤에는 더 보내지 않는다", 2, server.sent.size)
        assertNull(review.today)
        assertNull(review.doing)
        assertFalse(file.exists())
    }

    /** 비서가 고를 수 있는 화면은 앱을 다시 켠 뒤에도 그대로 열린다. */
    @Test fun everyScreenTheSecretaryMayPickSurvivesARestart() = runBlocking {
        val server = Scripted(report(), report("""{"items":[]}"""))
        val names = connected(server, KeptReview(context)).let { connection ->
            connection.secretary()!!.review(book()) { }
            server.sent.single().body.getJSONArray("tools").objects().first { it.getString("name") == "report_today" }
        }.getJSONObject("input_schema").getJSONObject("properties").getJSONObject("items").getJSONObject("items").getJSONObject("properties").getJSONObject("open").getJSONArray("enum")
            .let { all -> List(all.length(), all::getString) }.filter { it != "suggestion" }
        assertTrue(names.size > 5)
        for (name in names) {
            context.forget()
            val items = """{"items":[{"title":"오늘 할 일","reason":"오늘 보는 편이 좋아요","open":"$name","idea":null}]}"""
            val connection = connected(Scripted(report(items)), KeptReview(context))
            val review = review { connection.secretary() }
            // 부를 때마다 새로 만들면 다른 비서로 보인다.
            val fixed = connection.secretary()
            val steady = review { fixed }
            steady.open(book())
            assertNull(review.today)
            assertEquals(name, name == "none", steady.today!!.items.single().link == null)
            review.open(book())
            assertEquals(name, steady.today, review.today)
        }
    }

    /** 앱을 고치며 동의 글이 바뀌면 전의 동의는 없는 것이 된다. 그 동의로 살펴본 글도 남기지 않는다. */
    @Test fun aConsentThatNoLongerCountsLeavesNoWordsBehind() = runBlocking {
        val connection = connected(Scripted(report()), KeptReview(context))
        val secretary = connection.secretary()
        review { secretary }.open(book())
        assertTrue(file.exists())
        KeptConsent(context).write(connection.agreed!!.copy(text = "전에 보여 준 글"))
        val later = connection(Vendor())
        later.restore()
        assertNull(later.agreed)
        assertFalse(file.exists())
    }

    /** 끊긴 동안 누른 ‘다시 살펴보기’의 답이 다시 연결한 뒤까지 남지 않는다. */
    @Test fun reconnectingTakesBackTheWordsAboutALostConnection() = runBlocking {
        val secretary = Fake(AgentOutcome.Failed("닿지 않았어요"))
        var on = true
        val review = review { secretary.takeIf { on } }
        review.open(book())
        on = false
        review.again(book())
        assertTrue("연결이 끊겼어요" in review.problem!!)
        on = true
        review.open(book())
        assertFalse("연결이 끊겼어요" in review.problem!!)
    }

    @Test fun oneEntryIsLeftInTheSentLogForTheDay() = runBlocking {
        val kept = KeptReview(context)
        val connection = connected(Scripted(report()), kept)
        val secretary = connection.secretary()
        review(kept) { secretary }.open(book())
        val entry = SentLog(context).read(System.currentTimeMillis()).single()
        assertEquals("오늘 먼저 살펴보기" to 1, entry.text to entry.requests)
        assertEquals(SentResult.ANSWERED, entry.result)
    }
}

/** 실제 앱에서 연 날의 첫 화면. 키와 동의는 전에 켜 둔 것이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DailyReviewAppTest {
    private val app = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val server = Scripted(report("""{"items":[{"title":"구독료 확인하기","reason":"이번 달 정기지출을 한 번 보세요","open":"charges","idea":null}]}"""), report())

    @get:Rule(order = 0) val before = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            app.fake = server.https
            FollowUpStore.write(app, Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 13_500, 12))))
            KeptKey(app).write(KeptKey.Saved("haiku", KEYS.getValue("haiku")))
            KeptConsent(app).write(AiConsent("Anthropic", daily = true))
        }
        override fun after() {
            app.forget()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun openingTheAppLooksOnceShowsTheCardAndTheCardOpensAScreen() {
        rule.await("오늘 먼저 살펴봤어요")
        rule.onNodeWithText("AI가 만든 답 · Anthropic · Claude Haiku 5.5").assertExists()
        rule.activityRule.scenario.recreate()
        rule.await("구독료 확인하기")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertEquals(1, server.sent.size)
        val body = server.sent.single().text
        assertTrue("report_today" in body)
        assertFalse(KEYS.getValue("haiku") in body)
        rule.tap("구독료 확인하기")
        rule.await("12월 정기지출".takeIf { java.time.LocalDate.now().monthValue == 12 } ?: "${java.time.LocalDate.now().monthValue}월 정기지출")
    }

    @Test fun turningItOffInTheConnectionTakesTheCardAway() {
        rule.await("오늘 먼저 살펴봤어요")
        assertTrue(File(app.noBackupFilesDir, "daily.v1").exists())
        rule.openConnect()
        rule.onNode(hasText(DAILY) and isToggleable()).performScrollTo().performClick()
        rule.waitUntil(6_000) { app.connection.agreed?.daily == false }
        rule.waitUntil(6_000) { !File(app.noBackupFilesDir, "daily.v1").exists() }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.tapTab("오늘")
        rule.onNodeWithText("오늘 먼저 살펴봤어요").assertDoesNotExist()
        assertNull(app.daily)
        assertEquals(1, server.sent.size)
        assertEquals("오늘 먼저 살펴보기", app.sent.read(System.currentTimeMillis()).single().text)
    }

    @Test fun lookingAtTheExampleSendsNothing() {
        rule.await("오늘 먼저 살펴봤어요")
        rule.tapTab("내 정보")
        rule.tap("체험 시나리오")
        rule.tap("일반 사용")
        rule.tap("선택한 상황 체험하기")
        rule.tap("둘러보기")
        rule.waitForIdle()
        rule.onNodeWithText("오늘 먼저 살펴봤어요").assertDoesNotExist()
        assertEquals(1, server.sent.size)
    }
}
