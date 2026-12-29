package io.github.xkg4real.leap.online

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.agent.AGENT_EDITION
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentChat
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.ToolSpec
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.gate.AiGate
import io.github.xkg4real.leap.gate.StepFailure
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult
import io.github.xkg4real.leap.secretary.CUT
import io.github.xkg4real.leap.secretary.Passes
import io.github.xkg4real.leap.secretary.REFUSED
import io.github.xkg4real.leap.secretary.SentTalk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.OffsetDateTime

/** 휴대폰의 비서와 회사 키 서버 사이. 무엇이 어떤 모양으로 나가고, 오류마다 무엇을 하고, 언제 나가지 않는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GateBrainTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val steps = JSONObject(File("../ml/steps.json").readText())
    private val backend = Backend()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val passes = Passes()
    private var time = OffsetDateTime.parse("2026-12-29T12:00:00+09:00").toInstant().toEpochMilli()
    private val sent = SentLog(context)
    private fun quota() = Quota(context) { time }
    private val quota = quota()
    private fun line() = GateLine(backend.gateway, scope, "OpenAI", sent, quota, passes, passes.now) { time }

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        backend.close()
        TestKeys.unregister()
        File(context.noBackupFilesDir, "sent.v1").deleteRecursively()
        context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun chat(before: List<Said> = emptyList(), daily: Boolean = false, today: String = "2026-12-29", demo: Boolean = false, shops: Boolean = false) =
        GateBrain(line(), today, demo, shops).open("보내지 않는 지침", listOf(ToolSpec("overview", "보내지 않는 설명", "{}")), before, daily)
    private fun reason(step: AgentStep) = (step as AgentStep.Stopped).reason
    private fun result(id: String, content: String = "{}") = ToolResult(id, "overview", content, kinds = mapOf("정기지출" to 2))
    private fun entry() = sent.read(time).single()

    /** 서버가 내보낸 파일과 견준다. 기록의 종류, 도구 이름, 카드의 식별자를 붙여도 나가는 글은 같다. */
    @Test fun everyRequestIsWordForWordTheOneTheServerTakes() = runBlocking {
        assertEquals("backend/test_steps.py로 파일을 다시 만드세요", AGENT_EDITION, steps.getString("edition"))
        var count = 0
        for (talk in steps.getJSONArray("talks").objects()) {
            lateinit var chat: AgentChat
            for (step in talk.getJSONArray("steps").objects()) {
                val request = step.getJSONObject("request")
                val reply = step.getJSONObject("reply")
                backend.replies.clear()
                backend.sent.clear()
                backend.replies += 200 to reply.toString()
                val got = when {
                    request.has("kind") -> {
                        val before = request.optJSONArray("before")?.objects().orEmpty().map { said ->
                            Said(said.getBoolean("mine"), said.getString("text"), said.optJSONArray("cards")?.objects().orEmpty().map { card ->
                                val rows = card.getJSONArray("rows")
                                Card(Entry.Check("custom:secret-id"), card.getString("title"), List(rows.length()) { rows.getJSONArray(it).run { getString(0) to getString(1) } })
                            }, if (said.has("state")) said.getString("state") else null)
                        }
                        chat = chat(before, request.getString("kind") == "daily", request.getString("today"), request.getBoolean("demo"), request.getBoolean("shops"))
                        chat.say(request.getString("say"), 60_000)
                    }
                    request.has("results") -> chat.answer(request.getJSONArray("results").objects().map {
                        ToolResult(it.getString("id"), "비밀 도구", it.getString("content"), it.optBoolean("failed"), mapOf("비밀 종류" to 3))
                    }, if (request.has("note")) request.getString("note") else null, 60_000)
                    else -> chat.say(request.getString("say"), 60_000)
                }
                assertEquals(talk.getString("name"), request.toString(), backend.asked.single())
                when (got) {
                    is AgentStep.Calls -> assertEquals(reply.getJSONArray("calls").toString(), JSONArray(got.calls.map { JSONObject().put("id", it.id).put("name", it.name).put("arguments", it.arguments) }).toString())
                    is AgentStep.Says -> assertEquals(reply.getString("says"), got.text)
                    is AgentStep.Stopped -> assertEquals(if (reply.getString("stopped") == "refused") REFUSED else CUT, got.reason)
                }
                assertEquals(reply.getInt("left"), quota.left)
                count++
            }
        }
        assertTrue(count > 5)
    }

    /** 문서의 표에 적힌 오류마다 쉬운 말 한 줄로 바꾼다. */
    @Test fun everyErrorBecomesWordsAndEndsTheTalk() = runBlocking {
        val inner = Regex("state|edition|[0-9]{3}|_|HTTP|JSON|token|세션|토큰|서버가 모르는")
        for (error in steps.getJSONArray("errors").objects()) {
            val code = error.getJSONObject("body").getString("code")
            context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
            backend.replies.clear()
            backend.sent.clear()
            backend.replies += error.getInt("status") to error.getJSONObject("body").toString()
            val chat = chat()
            val words = reason(chat.say("질문", 60_000))
            assertFalse("$code: $words", inner.containsMatchIn(words))
            assertTrue("$code: $words", words.endsWith("요."))
            val sent = backend.asked.size
            assertEquals(code, if (code == "session" || code == "busy") 2 else 1, sent)
            // 끝난 대화는 이어지지 않는다.
            assertTrue(chat.say("이어서", 60_000) is AgentStep.Stopped)
            assertTrue(chat.answer(listOf(result("a")), null, 60_000) is AgentStep.Stopped)
            assertEquals(sent, backend.asked.size)
        }
        val words = StepFailure.entries.associateWith { it.words }
        assertTrue("자정" in words.getValue(StepFailure.DAILY_LIMIT) && "자정" in words.getValue(StepFailure.DAILY_COST))
        assertTrue("날짜" in words.getValue(StepFailure.DATE) && "업데이트" in words.getValue(StepFailure.EDITION) && "보내지 않았어요" in words.getValue(StepFailure.PRIVATE))
        assertTrue("다음 달" in words.getValue(StepFailure.MONTHLY_LIMIT))
        for ((why, text) in words) assertFalse("$why", inner.containsMatchIn(text))
    }

    @Test fun aStateIsUsedOnceAndAnAnswerWithoutOneCannotGoOn() = runBlocking {
        backend.calls(Triple("a", "overview", "{}")).says("답")
        val chat = chat()
        assertTrue(chat.say("질문", 60_000) is AgentStep.Calls)
        assertTrue(chat.answer(listOf(result("a")), null, 60_000) is AgentStep.Says)
        assertEquals("state_1", backend.bodies[1].getString("state"))
        backend.replies += 200 to """{"state":null,"says":"긴 답","left":18,"resets_in":60}"""
        assertTrue(chat.say("고쳐 주세요", 60_000) is AgentStep.Says)
        assertEquals("state_2", backend.bodies[2].getString("state"))
        assertTrue("답이 길어" in reason(chat.say("또 고쳐 주세요", 60_000)))
        assertEquals(3, backend.asked.size)
    }

    /** 세션이 도중에 끝나도 같은 대화를 이어 간다. 두 번 나간 것은 내역에 두 번으로 적고, 함께 보낸 기록은 한 번만 센다. */
    @Test fun aSessionThatEndsInTheMiddleGoesOnAndEverySendingIsCounted() = runBlocking {
        backend.calls(Triple("a", "overview", "{}")).fails(401, "session").says("답")
        val chat = chat()
        chat.say("이번 달 얼마 나가?", 60_000)
        assertEquals(1 to SentResult.ANSWERED, entry().run { requests to result })
        assertTrue(chat.answer(listOf(result("a")), null, 60_000) is AgentStep.Says)
        assertEquals(backend.asked[1], backend.asked[2])
        assertEquals(2, backend.sent.count { it.first == "/v1/session" })
        val entry = entry()
        assertEquals(Triple("이번 달 얼마 나가?", 3, mapOf("정기지출" to 2)), Triple(entry.text, entry.requests, entry.kinds))
        assertEquals("LEAP 서버를 거쳐 OpenAI" to SentResult.ANSWERED, entry.provider to entry.result)
    }

    @Test fun whatCannotBeNotedIsNotSent() = runBlocking {
        backend.calls(Triple("a", "overview", "{}")).says("답")
        File(context.noBackupFilesDir, "sent.v1/inside").apply { parentFile!!.mkdirs() }.writeText("x")
        assertEquals(SentTalk.NOT_NOTED, reason(chat().say("질문", 60_000)))
        assertTrue(backend.asked.isEmpty())
        File(context.noBackupFilesDir, "sent.v1").deleteRecursively()
        // 대화하는 사이에 목록을 지웠으면 적을 곳이 없다.
        val chat = chat()
        chat.say("질문", 60_000)
        sent.clear()
        assertEquals(SentTalk.NOT_NOTED, reason(chat.answer(listOf(result("a")), null, 60_000)))
        assertEquals(1, backend.asked.size)
    }

    @Test fun aLateAnswerEndsTheTalkInTime() = runBlocking {
        backend.says("늦은 답")
        backend.hold = 0
        val started = System.nanoTime()
        assertEquals(StepFailure.LATE.words, reason(chat().say("질문", 400)))
        assertTrue(System.nanoTime() - started < 5_000_000_000)
        assertEquals("전달됐는지 알 수 없으므로 내역에는 남는다", SentResult.UNKNOWN, entry().result)
        delay(100)
        assertEquals(1, backend.asked.size)
    }

    @Test fun withoutTheInternetNothingIsNotedAsSent() = runBlocking {
        backend.port = java.net.ServerSocket(0).use { it.localPort }
        assertEquals(StepFailure.NO_SESSION.words, reason(chat().say("질문", 60_000)))
        assertTrue(sent.read(time).isEmpty())
    }

    /** 멈추기를 누르거나 동의를 거두면 기다리던 요청이 끊기고 다음 걸음은 나가지 않는다. */
    @Test fun withdrawingWhileItThinksStopsTheTalk() = runBlocking {
        backend.calls(Triple("a", "overview", "{}")).says("답")
        backend.hold = 1
        val chat = chat()
        chat.say("질문", 60_000)
        supervisorScope {
            val waiting = async(Dispatchers.Default) { chat.answer(listOf(result("a")), null, 60_000) }
            while (backend.asked.size < 2) delay(5)
            val started = System.nanoTime()
            passes.revoke()
            assertTrue(runCatching { waiting.await() }.exceptionOrNull() is CancellationException)
            assertTrue(System.nanoTime() - started < 3_000_000_000)
        }
        // 앞에서 연 길로는 새 대화도 열 수 없다.
        backend.open()
        val old = GateBrain(GateLine(backend.gateway, scope, "OpenAI", sent, quota, passes, passes.now - 1) { time }, "2026-12-29", demo = false, shops = false)
        assertTrue(runCatching { old.open("", emptyList(), emptyList(), false).say("질문", 60_000) }.exceptionOrNull() is CancellationException)
        assertEquals(2, backend.asked.size)
    }

    /** 멈추기를 눌러 부르던 쪽이 떠났다. */
    @Test fun stoppingClosesTheConnectionAndTheTalk() = runBlocking {
        backend.says("늦은 답")
        backend.hold = 0
        val chat = chat()
        val asking = launch(Dispatchers.Default) { chat.say("질문", 60_000) }
        while (backend.asked.isEmpty()) delay(5)
        val started = System.nanoTime()
        asking.cancelAndJoin()
        assertTrue(System.nanoTime() - started < 3_000_000_000)
        backend.open()
        assertTrue(chat.say("이어서", 60_000) is AgentStep.Stopped)
        assertEquals(1, backend.asked.size)
        assertEquals(SentResult.UNKNOWN, entry().result)
    }

    /** 자정이 지나면 남은 횟수는 모르는 것이 되고, 하던 대화는 그대로 이어진다. */
    @Test fun midnightInKoreaStartsANewCountAndTheTalkGoesOn() = runBlocking {
        time = OffsetDateTime.parse("2026-12-29T23:59:50+09:00").toInstant().toEpochMilli()
        backend.calls(Triple("a", "overview", "{}"), left = 0, resets = 10).says("답", left = 20, resets = 86_390)
        val chat = chat()
        chat.say("질문", 60_000)
        assertEquals(0, quota.left)
        assertEquals("앱을 다시 켜도 안다", 0, quota().left)
        time += 20_000
        assertNull(quota.left)
        assertNull(quota().left)
        assertTrue(chat.answer(listOf(result("a")), null, 60_000) is AgentStep.Says)
        assertEquals(20, quota.left)
        // 세계 표준시로는 아직 29일이다.
        time = OffsetDateTime.parse("2026-12-30T08:59:00+09:00").toInstant().toEpochMilli()
        assertEquals(20, quota.left)
    }

    private fun at(text: String) { time = OffsetDateTime.parse(text).toInstant().toEpochMilli() }

    /** 서버의 남은 횟수는 요청을 받은 날의 것이다. 자정을 넘겨 온 0을 새 날의 것으로 적으면 하루 종일 묻지 못한다. */
    @Test fun anAnswerThatCrossesMidnightDoesNotCloseTheNewDay() = runBlocking {
        for (reply in listOf(200, 429)) {
            context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
            val quota = quota()
            val line = GateLine(backend.gateway, scope, "OpenAI", sent, quota, passes, passes.now) { time }
            at("2026-12-29T23:59:50+09:00")
            backend.sent.clear()
            backend.replies.clear()
            backend.hold = 0
            if (reply == 200) backend.says("확인했어요", left = 0, resets = 10) else backend.fails(429, "daily_cost", resets = 10)
            val asking = async(Dispatchers.Default) { GateSecretary(line, Share()) { 0 }.ask("얼마 나가?", emptyList(), book(), {}) }
            while (backend.asked.isEmpty()) delay(5)
            at("2026-12-30T00:00:05+09:00")
            backend.open()
            asking.await()
            assertNull("$reply", quota.left)
            assertFalse(quota.looked)
            at("2026-12-30T18:00:00+09:00")
            backend.hold = Int.MAX_VALUE
            backend.replies.clear()
            backend.says("확인했어요")
            assertTrue(GateSecretary(line, Share()) { 0 }.ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Answered)
        }
    }

    /** 휴대폰의 시계가 서버보다 2분 빠르다. 자정에 맞춰 물었더니 서버는 아직 어제였다. */
    @Test fun aClockThatRunsAheadDoesNotCloseTheNewDay() = runBlocking {
        for (code in listOf("daily_limit", "daily_cost")) {
            context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
            val quota = quota()
            val secretary = GateSecretary(GateLine(backend.gateway, scope, "OpenAI", sent, quota, passes, passes.now) { time }, Share()) { 0 }
            at("2026-12-30T00:00:30+09:00")
            backend.sent.clear()
            backend.replies.clear()
            backend.fails(429, code, resets = 90)
            assertTrue(secretary.ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Failed)
            assertEquals("그동안은 묻지 않는다", 0, quota.left)
            assertTrue(secretary.ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Failed)
            assertEquals(1, backend.asked.size)
            at("2026-12-30T00:02:01+09:00")
            backend.replies.clear()
            backend.says("확인했어요")
            assertTrue(code, secretary.ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Answered)
            assertEquals(19, quota.left)
        }
    }

    /** 앞말에는 조회한 이름과 금액이 있다. 도구를 부르지 않은 답이어도 아무것도 함께 보내지 않은 것이 아니다. */
    @Test fun theWordsOfBeforeAreNotedToo() = runBlocking {
        backend.says("그대로 두셔도 돼요")
        val before = listOf(Said(true, "얼마 나가?"), Said(false, "한빛피트니스에 매달 88,000원이 나가요", listOf(Card(Entry.Check("x"), "한빛피트니스", listOf("금액" to "88,000원")))))
        secretary().ask("그건 줄일 수 있을까?", before, book(), {})
        assertTrue("한빛피트니스" in backend.asked.single() && "88,000" in backend.asked.single())
        assertEquals("앞에서 나눈 말 2번 · 요청 1번", entry().along)
        sent.clear()
        secretary().ask("얼마 나가?", emptyList(), book(), {})
        assertEquals("함께 보낸 기록 없음 · 요청 1번", entry().along)
    }

    /** 서버가 회사에 넘기지 않았다고 분명히 말한 것과, 어디까지 갔는지 모르는 것을 나눠 적는다. */
    @Test fun whatTheServerKeptFromTheCompanyIsNotedAsSuch() = runBlocking {
        val kept = "LEAP 서버까지만 갔고 AI 회사에는 보내지 않았어요"
        for ((status, code) in listOf(422 to "private", 429 to "daily_limit", 429 to "daily_cost", 503 to "monthly_limit", 409 to "edition", 422 to "date", 401 to "session")) {
            sent.clear()
            backend.replies.clear()
            backend.fails(status, code)
            chat().say("질문", 60_000)
            assertEquals(code, kept, entry().result.label)
        }
        for ((status, code) in listOf(503 to "unavailable", 503 to "busy", 413 to "too_long", 500 to "")) {
            sent.clear()
            backend.replies.clear()
            backend.fails(status, code)
            chat().say("질문", 60_000)
            assertEquals(code, SentResult.UNKNOWN, entry().result)
        }
        // 앞 걸음은 이미 회사가 받았다.
        sent.clear()
        backend.replies.clear()
        backend.calls(Triple("a", "overview", "{}")).fails(422, "private")
        backend.sent.clear()
        chat().run { say("질문", 60_000); answer(listOf(result("a")), null, 60_000) }
        assertEquals(SentResult.UNKNOWN, entry().result)
        // 회사가 바쁘다고 해서 다시 보낸 뒤에 거절당했다. 처음 것이 회사까지 갔을 수 있다.
        sent.clear()
        backend.replies.clear()
        backend.sent.clear()
        backend.fails(503, "busy").fails(503, "monthly_limit")
        chat().say("질문", 60_000)
        assertEquals(SentResult.UNKNOWN, entry().result)
    }

    /** 까닭이 어디에 있는지에 따라 할 수 있는 일이 다르다. 조회한 기록은 앞말에 넣지 않으므로 질문까지 버리지 않는다. */
    @Test fun whereTheSecretWasDecidesWhatCanBeDone() = runBlocking {
        val before = listOf(Said(true, "얼마 나가?"), Said(false, "확인했어요"))
        backend.fails(422, "private")
        suspend fun failed(words: List<Said>) = secretary().ask("또 있어?", words, book(), {}) as AgentOutcome.Failed
        failed(emptyList()).run { assertEquals(listOf(true, false, true), listOf(sent, again, secret)); assertTrue("빼고 다시" in reason) }
        failed(before).run { assertEquals(listOf(true, true, true), listOf(sent, again, secret)); assertTrue("앞에서 나눈 말은 빼고 보내요" in reason) }
        backend.replies.clear()
        backend.sent.clear()
        backend.calls(Triple("a", "overview", "{}")).fails(422, "private")
        failed(before).run { assertEquals(listOf(true, false, false), listOf(sent, again, secret)); assertTrue("찾아본 기록에" in reason) }
    }

    /** 정상 앱인지 확인하다가 시간이 다 됐다. 답이 늦은 것이 아니라 보내지 않은 것이다. */
    @Test fun aCheckThatTakesAllTheTimeSendsNothing() = runBlocking {
        val slow = AiGate("https://api.example.com", { "0f8fad5b-d9cb-469f-a165-70867728950e" }, { Thread.sleep(1_500); "proof" },
            connect = { java.net.URL("http://127.0.0.1:${backend.port}${it.path}").openConnection() as java.net.HttpURLConnection })
        backend.says("답")
        val line = GateLine(slow, scope, "OpenAI", sent, quota, passes, passes.now) { time }
        assertEquals(StepFailure.SLOW.words, reason(GateBrain(line, "2026-12-29", demo = false, shops = false).open("", emptyList(), emptyList(), false).say("질문", 300)))
        delay(2_000)
        assertTrue(backend.asked.isEmpty() && sent.read(time).isEmpty())
    }

    /** 한 달 비용을 다 쓴 날에는 질문을 다시 내보내지 않는다. 다음 날에는 다시 물어본다. 상한을 올렸을 수 있다. */
    @Test fun aSpentMonthIsAskedAboutOnceADay() = runBlocking {
        backend.fails(503, "monthly_limit")
        val secretary = secretary()
        repeat(3) { assertTrue("다음 달" in (secretary.ask("얼마 나가?", emptyList(), book(), {}) as AgentOutcome.Failed).reason) }
        assertTrue("다음 달" in (secretary.review(book(), {}) as AgentOutcome.Failed).reason)
        assertEquals(1, backend.asked.size)
        time += 13 * 3_600_000L
        backend.replies.clear()
        backend.says("확인했어요")
        assertTrue(secretary.ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Answered)
    }

    /** 첫 걸음에 답을 받았으면 서버는 오늘의 살펴보기를 썼다고 센다. 그 뒤에 멈추면 오늘은 다시 할 수 없다. */
    @Test fun aLookThatStopsOnItsWayIsOverForToday() = runBlocking {
        backend.calls(Triple("a", "overview", "{}"), left = 20).fails(503, "unavailable")
        val failed = secretary().review(book(), {}) as AgentOutcome.Failed
        assertEquals("오늘은 살펴보다가 멈췄어요. 내일 앱을 열면 다시 살펴볼게요.", failed.reason)
        assertTrue(quota.looked && quota().looked)
        assertEquals("질문은 따로 센다", 20, quota.left)
        // 첫 걸음에서 멈췄으면 다시 해 볼 수 있다.
        time += 24 * 3_600_000L
        backend.replies.clear()
        backend.fails(503, "unavailable")
        assertEquals(StepFailure.UNAVAILABLE.words, (secretary().review(book(today.plusDays(1)), {}) as AgentOutcome.Failed).reason)
        assertFalse(quota.looked)
    }

    @Test fun theLimitsOfTheDayAreRemembered() = runBlocking {
        for ((code, left) in listOf("daily_limit" to 0, "daily_cost" to 0, "monthly_limit" to null, "busy" to null)) {
            context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit().clear().commit()
            val fresh = quota()
            backend.replies.clear()
            backend.fails(if (code.startsWith("daily")) 429 else 503, code)
            GateBrain(GateLine(backend.gateway, scope, "OpenAI", sent, fresh, passes, passes.now) { time }, "2026-12-29", demo = false, shops = false).open("", emptyList(), emptyList(), false).say("질문", 60_000)
            assertEquals(code, left, fresh.left)
            assertEquals("횟수를 다 썼어도 먼저 살펴보기는 따로 센다", code == "daily_cost", fresh.looked)
            assertEquals(code == "monthly_limit", fresh.month)
        }
        backend.replies.clear()
        backend.fails(429, "daily_done")
        assertEquals(StepFailure.DAILY_DONE.words, reason(chat(daily = true).say("살펴봐 주세요", 60_000)))
        assertTrue(quota.looked && quota().looked)
        time += 24 * 3_600_000L
        assertFalse(quota.looked)
    }

    @Test fun nothingLongerThanTheServerTakesIsSent() = runBlocking {
        backend.says("답")
        val card = Card(Entry.Check("x"), "제목".repeat(300), List(40) { if (it == 0) "이름".repeat(300) to "값".repeat(400) else "이름" to "값" })
        chat(listOf(Said(true, "가".repeat(5_000)), Said(false, "나".repeat(5_000), List(20) { card }, "저장".repeat(300)), Said(true, " "))).say("다".repeat(5_000), 60_000)
        val body = backend.bodies.single()
        val (mine, theirs) = body.getJSONArray("before").objects().also { assertEquals("비운 말은 빼고 보낸다", 2, it.size) }
        assertEquals(listOf(4_000, 4_000, 4_000), listOf(mine, theirs).map { it.getString("text").length } + body.getString("say").length)
        val cards = theirs.getJSONArray("cards").objects()
        assertEquals(12, cards.size)
        assertEquals(300 to 30, cards[0].run { getString("title").length to getJSONArray("rows").length() })
        assertEquals(listOf(300, 300), cards[0].getJSONArray("rows").getJSONArray(0).run { listOf(getString(0).length, getString(1).length) })
        assertEquals(300, theirs.getString("state").length)
    }

    // ---- 비서 전체 ----

    private val today = LocalDate.of(2026, 12, 29)
    private fun paid(id: String, shop: String, amount: Long, day: Int) = LocalDate.of(2026, 12, day).toEpochDay().let { Payment(id, "shop", amount, it, it * 86_400_000L, shop = shop) }
    private val ledger = Ledger(emptyList(), listOf(Expense("custom:gym", "한빛피트니스", 88_000, 17), Expense("netflix", "넷플릭스", 13_500, 12)))
    private fun book(day: LocalDate = today, demo: Boolean = false, share: Share = Share()) =
        AgentBook(ledger, day, listOf(paid("p1", "달빛책방", 23_400, 22), paid("p2", "별빛의원", 41_000, 23)), demo = demo, share = share)
    private fun secretary(shops: Boolean = false) = GateSecretary(line(), Share(shops)) { 0 }

    /** 도구가 조회한 것은 거름막을 지난 뒤에만 나간다. 선택 항목을 끄면 결제한 곳의 이름과 한 건의 금액이 없다. */
    @Test fun shopNamesLeaveOnlyWhenTheChoiceIsOn() = runBlocking {
        for (shops in listOf(false, true)) {
            backend.sent.clear()
            backend.replies.clear()
            backend.calls(Triple("a", "spending", """{"month":null,"place":null}"""), Triple("b", "list_charges", """{"month":null,"query":null,"kind":"all"}"""), Triple("c", "overview", "{}")).says("정기지출을 확인했어요")
            val outcome = secretary(shops).ask("달빛책방에서 얼마 썼어?", emptyList(), book(share = Share(shops)), {})
            assertTrue("$outcome", outcome is AgentOutcome.Answered)
            val out = backend.asked.joinToString("\n")
            assertEquals(shops, "달빛책방" in out && "별빛의원" in out)
            assertEquals(shops, "23,400" in out && "41,000" in out)
            assertTrue("등록한 이름은 나간다", "한빛피트니스" in out)
            assertEquals(shops, backend.bodies[0].getBoolean("shops"))
            for (inner in listOf("custom:gym", "\"p1\"", "보내지 않는")) assertFalse(inner, inner in out)
            assertEquals(setOf("id", "content"), backend.bodies[1].getJSONArray("results").objects().flatMap { it.keys().asSequence() }.toSet())
        }
        // 화면이 넓은 범위의 기록을 넘겨도 동의한 만큼만 보낸다.
        backend.sent.clear()
        backend.replies.clear()
        backend.calls(Triple("a", "spending", """{"month":null,"place":null}""")).says("확인했어요")
        secretary(shops = false).ask("얼마 썼어?", emptyList(), book(share = Share(true)), {})
        assertFalse(backend.bodies[0].getBoolean("shops") || "달빛책방" in backend.asked.joinToString())
    }

    /** 날짜와 예시 여부는 질문마다 다르다. */
    @Test fun eachQuestionCarriesItsOwnDay() = runBlocking {
        backend.says("확인했어요")
        val secretary = secretary()
        secretary.ask("얼마 나가?", emptyList(), book(), {})
        secretary.ask("얼마 나가?", emptyList(), book(today.plusDays(1), demo = true), {})
        assertEquals(listOf("2026-12-29" to false, "2026-12-30" to true), backend.bodies.map { it.getString("today") to it.getBoolean("demo") })
        assertEquals("LEAP 서버와 OpenAI" to true, secretary.provider to secretary.relayed)
        assertEquals(19, secretary.left)
    }

    @Test fun onADayThatIsUsedUpTheQuestionStaysOnThePhone() = runBlocking {
        quota.tell(0, time + 12 * 3_600_000L)
        val outcome = secretary().ask("얼마 나가?", emptyList(), book(), {})
        assertTrue("자정" in (outcome as AgentOutcome.Failed).reason)
        assertTrue(backend.sent.isEmpty() && sent.read(time).isEmpty())
        time += 13 * 3_600_000L
        backend.says("확인했어요")
        assertTrue(secretary().ask("얼마 나가?", emptyList(), book(today.plusDays(1)), {}) is AgentOutcome.Answered)
    }

    /** 고쳐 쓰라는 말까지 서버와 이어 간다. 이어 갈 수 없으면 기기의 답으로 바꾼다. */
    @Test fun aWrongAnswerIsSentBackOnceMoreOrGivenUp() = runBlocking {
        backend.says("이번 달에는 999,999원이 나가요").says("확인하지 못했어요")
        val good = secretary().ask("얼마 나가?", emptyList(), book(), {})
        assertEquals("확인하지 못했어요", (good as AgentOutcome.Answered).reply.title)
        assertTrue("999,999" in backend.bodies[1].getString("say"))
        backend.sent.clear()
        backend.replies.clear()
        backend.replies += 200 to """{"state":null,"says":"이번 달에는 999,999원이 나가요","left":3,"resets_in":60}"""
        assertTrue(secretary().ask("얼마 나가?", emptyList(), book(), {}) is AgentOutcome.Failed)
        assertEquals(1, backend.asked.size)
    }
}
