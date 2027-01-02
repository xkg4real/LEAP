package io.github.xkg4real.leap.gate

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.URL
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** 비서의 한 걸음. 서버가 내보낸 ml/steps.json과 글자까지 견주고, 문서의 오류 표를 한 줄씩 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiGateStepTest {
    private class Request(val path: String, val body: String, val authorization: String?, val length: String?)

    private val steps = JSONObject(File("../ml/steps.json").readText())
    private val requests = CopyOnWriteArrayList<Request>()
    private val asked get() = requests.filter { it.path == "/v1/agent" }
    private val opened get() = requests.count { it.path == "/v1/session" }
    private var time = 1_000L
    private val sessions = ConcurrentLinkedQueue<Pair<Int, String>>()
    /** 비서의 요청마다 하나씩 쓴다. 다 쓰면 마지막 것을 거듭 쓴다. */
    private val replies = ConcurrentLinkedQueue<(HttpExchange) -> Unit>()

    private val pool = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = pool
        createContext("/") { call ->
            val path = call.requestURI.path
            requests += Request(path, call.requestBody.readBytes().decodeToString(), call.requestHeaders.getFirst("Authorization"), call.requestHeaders.getFirst("Content-Length"))
            when (path) {
                "/v1/session" -> (sessions.poll() ?: (200 to """{"token": "t$opened", "expires_in": 900}""")).let { (status, body) -> call.say(status, body) }
                "/v1/route" -> call.say(200, """{"intent": "PAID", "service": "none", "period": "none"}""")
                else -> (if (replies.size > 1) replies.poll() else replies.peek())!!(call)
            }
        }
        start()
    }

    @After fun stop() {
        server.stop(0)
        pool.shutdownNow()
    }

    private fun HttpExchange.say(status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        sendResponseHeaders(status, bytes.size.toLong().takeIf { it > 0 } ?: -1)
        responseBody.use { it.write(bytes) }
    }
    private fun answer(status: Int, body: String) { replies += { it.say(status, body) } }

    private var port: (String) -> Int = { server.address.port }
    private val attested = AtomicInteger()
    private fun gate(rest: Long = 1, attest: (String) -> String = { "proof" }) = AiGate("https://api.example.com", listOf("openai"), { "0f8fad5b-d9cb-469f-a165-70867728950e" }, { attested.incrementAndGet(); attest(it) }, { null }, {}, { time },
        { URL("http://127.0.0.1:${port(it.path)}${it.path}").openConnection() as HttpURLConnection }, rest)

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun JSONObject.text(name: String) = if (has(name)) getString(name) else null

    /** 파일에 적힌 요청을 앱이 만드는 모양으로 되돌린다. */
    private fun request(from: JSONObject): StepRequest = when {
        from.has("kind") -> StepRequest.Open(from.getString("kind") == "daily", from.getString("edition"), from.getString("today"), from.getBoolean("demo"), from.getBoolean("shops"),
            from.optJSONArray("before")?.objects().orEmpty().map { past ->
                StepRequest.Past(past.getBoolean("mine"), past.getString("text"), past.optJSONArray("cards")?.objects().orEmpty().map { card ->
                    val rows = card.getJSONArray("rows")
                    StepRequest.PastCard(card.getString("title"), List(rows.length()) { rows.getJSONArray(it).run { getString(0) to getString(1) } })
                }, past.text("state"))
            }, from.getString("say"))
        from.has("results") -> StepRequest.Results(from.getString("state"), from.getJSONArray("results").objects().map { StepRequest.Found(it.getString("id"), it.getString("content"), it.optBoolean("failed")) }, from.text("note"))
        else -> StepRequest.Again(from.getString("state"), from.getString("say"))
    }

    private fun told(reply: StepReply): JSONObject = when (reply) {
        is StepReply.Calls -> JSONObject().put("state", reply.state).put("calls", JSONArray(reply.calls.map { JSONObject().put("id", it.id).put("name", it.name).put("arguments", it.arguments) })).put("left", reply.left).put("resets_in", reply.resets)
        is StepReply.Says -> JSONObject().put("state", reply.state ?: JSONObject.NULL).put("says", reply.text).put("left", reply.left).put("resets_in", reply.resets)
        is StepReply.Stopped -> JSONObject().put("stopped", if (reply.refused) "refused" else "cut").put("left", reply.left).put("resets_in", reply.resets)
        is StepReply.Failed -> error("${reply.why}")
    }

    private val open = StepRequest.Open(daily = false, "54593935", "2026-12-29", demo = false, shops = false, emptyList(), "비밀 질문")
    private val good = """{"state": "s1", "says": "답", "left": 7, "resets_in": 60}"""
    private fun AiGate.ask(millis: Long = 60_000, call: StepCall = StepCall { true }) = step(open, millis, call)
    private fun why(reply: StepReply) = (reply as StepReply.Failed).why
    private val limits = listOf(StepFailure.DAILY_LIMIT, StepFailure.DAILY_DONE, StepFailure.DAILY_COST, StepFailure.MONTHLY_LIMIT)

    @Test fun everyRequestIsTheOneTheServerTakesWordForWord() {
        val gate = gate()
        var count = 0
        for (talk in steps.getJSONArray("talks").objects()) for (step in talk.getJSONArray("steps").objects()) {
            replies.clear()
            answer(200, step.getJSONObject("reply").toString())
            val reply = gate.step(request(step.getJSONObject("request")), 60_000, StepCall { true })
            assertEquals(talk.getString("name"), step.getJSONObject("request").toString(), asked.last().body)
            assertEquals(step.getJSONObject("reply").toString(), told(reply).toString())
            assertEquals("Bearer t1", asked.last().authorization)
            // 길이를 적지 않으면 서버가 411로 돌려보낸다.
            assertEquals("${asked.last().body.encodeToByteArray().size}", asked.last().length)
            count++
        }
        assertEquals(count, asked.size)
        assertTrue(count > 5)
        assertEquals(1, opened)
    }

    @Test fun everyRefusalOfTheGuideIsToldApart() {
        val rows = steps.getJSONArray("errors").objects().map { it.getInt("status") to it.getJSONObject("body") }
        val table = StepFailure.entries.filter { it.code.isNotEmpty() }
        assertEquals("서버가 돌려주는 것을 모두 안다", table.toSet(), rows.map { (status, body) -> StepFailure.of(status, body.getString("code")) }.toSet())
        for ((status, body) in rows) {
            requests.clear()
            replies.clear()
            answer(status, body.toString())
            val reply = gate().ask() as StepReply.Failed
            val failure = reply.why
            assertEquals(body.getString("code"), failure.code)
            assertEquals("하루가 지나면 풀리는 것에는 남은 시간이 있다", failure in limits, reply.resets == 43_200)
            assertEquals("$failure", failure !in listOf(StepFailure.TOO_LONG, StepFailure.BUSY, StepFailure.UNAVAILABLE), reply.kept)
            // 다시 보내는 것은 세션을 새로 받았을 때와 서버가 바쁠 때 한 번뿐이다.
            val again = failure == StepFailure.SESSION || failure == StepFailure.BUSY
            assertEquals("$status $body", if (again) 2 else 1, asked.size)
            assertEquals(1, asked.map { it.body }.toSet().size)
            assertEquals(if (failure == StepFailure.SESSION) 2 else 1, opened)
        }
    }

    @Test fun answersThatAreNotFromTheServerAreFailuresToo() {
        for ((reply, expected) in listOf((413 to "") to StepFailure.TOO_LONG, (502 to "<html>Bad Gateway</html>") to StepFailure.UNAVAILABLE, (503 to "") to StepFailure.UNAVAILABLE,
            (429 to """{"code": "daily_limit", "say": "x"}""") to StepFailure.UNAVAILABLE, (429 to """{"code": 3}""") to StepFailure.UNAVAILABLE, (429 to """{"code": "daily_limit", "resets_in": 60, "say": "x"}""") to StepFailure.UNAVAILABLE, (404 to """{"detail":"Not Found"}""") to StepFailure.UNAVAILABLE,
            (500 to " ".repeat(5_000)) to StepFailure.UNAVAILABLE, (204 to "") to StepFailure.UNAVAILABLE)) {
            requests.clear()
            replies.clear()
            answer(reply.first, reply.second)
            assertEquals("$reply", expected, why(gate().ask()))
            assertEquals(1, asked.size)
        }
        // 남은 시간이 이상하면 한도에 걸렸다는 것만 믿는다.
        for (seconds in listOf("0", "86401", "-1", "\"60\"", "1.5", "null")) {
            replies.clear()
            answer(429, """{"code": "daily_limit", "resets_in": $seconds}""")
            (gate().ask() as StepReply.Failed).run { assertEquals(seconds, StepFailure.DAILY_LIMIT to null, why to resets) }
        }
        replies.clear()
        replies += { it.responseHeaders.add("Location", "/elsewhere"); it.say(302, "") }
        assertEquals(StepFailure.UNAVAILABLE, why(gate().ask()))
        assertTrue(requests.none { it.path == "/elsewhere" })
    }

    @Test fun aSessionThatEndsInTheMiddleIsRenewedAndTheSameStateGoesOn() {
        val gate = gate()
        answer(200, """{"state": "s1", "calls": [{"id": "a", "name": "overview", "arguments": "{}"}], "left": 19, "resets_in": 60}""")
        val first = gate.ask() as StepReply.Calls
        replies.clear()
        answer(401, """{"code": "session"}""")
        answer(200, good)
        val next = StepRequest.Results(first.state, listOf(StepRequest.Found("a", "{}", false)), null)
        assertTrue(gate.step(next, 60_000, StepCall { true }) is StepReply.Says)
        val (refused, again) = asked.takeLast(2)
        assertEquals(refused.body, again.body)
        assertEquals(listOf("Bearer t1", "Bearer t2"), listOf(refused.authorization, again.authorization))
        // 시간이 다 된 세션은 거절당하기 전에 새로 받는다.
        time += 880_000
        assertTrue(gate.ask() is StepReply.Says)
        assertEquals("Bearer t3", asked.last().authorization)
    }

    @Test fun aBusyServerIsAskedOnceMoreAndOnlyWhenThereIsTimeForTheAnswer() {
        answer(503, """{"code": "busy"}""")
        answer(200, good)
        assertTrue(gate().ask() is StepReply.Says)
        assertEquals(2, asked.size)
        for ((millis, count) in listOf(22_000L to 2, 21_999L to 1)) {
            requests.clear()
            replies.clear()
            answer(503, """{"code": "busy"}""")
            assertEquals(StepFailure.BUSY, why(gate(rest = 2_000).ask(millis)))
            assertEquals("$millis", count, asked.size)
        }
        // 바쁘다고 한 요청은 회사까지 갔을 수 있어, 다시 보낸 것이 서버에서 멈췄어도 회사에 가지 않았다고 하지 않는다.
        replies.clear()
        answer(503, """{"code": "busy"}""")
        answer(503, """{"code": "monthly_limit", "resets_in": 60}""")
        (gate().ask() as StepReply.Failed).run { assertEquals(Triple(StepFailure.MONTHLY_LIMIT, 60, false), Triple(why, resets, kept)) }
        // 세션이 끝난 것과 겹쳐도 하나씩만 다시 보낸다.
        requests.clear()
        replies.clear()
        for (code in listOf(401 to "session", 503 to "busy", 401 to "session")) answer(code.first, """{"code": "${code.second}"}""")
        assertEquals(StepFailure.SESSION, why(gate().ask()))
        assertEquals(3, asked.size)
    }

    @Test fun aReplyOfAnotherShapeIsNotUsed() {
        val call = """{"id": "a", "name": "overview", "arguments": "{}"}"""
        val calls = """{"state": "s", "calls": [$call], "left": 1, "resets_in": 60}"""
        for (body in listOf("", "[]", "{}", "$good {}", good.dropLast(1), good.dropLast(1) + """, "model": "x"}""", good.replace("7", "\"7\""), good.replace("7", "7.5"), good.replace("7", "-1"), good.replace("7", "null"), good.replace(", \"resets_in\": 60", ""), good.replace("60", "0"), good.replace("60", "86401"), good.replace("60", "\"60\""),
            good.replace("\"s1\"", "3"), good.replace("\"s1\"", "\"\""), good.replace("\"s1\"", "\"가나\""), good.replace("\"s1\"", "\"${"a".repeat(200 * 1024 + 1)}\""), good.replace("\"답\"", "null"), good.replace("\"답\"", "[\"답\"]"),
            """{"says": "답", "left": 7, "resets_in": 60}""", calls.replace("\"s\"", "null"), calls.replace("[$call]", "[]"), calls.replace("[$call]", call), calls.replace("[$call]", "[null]"), calls.replace("\"{}\"", "{}"), calls.replace("\"overview\"", "\"가 나\""),
            calls.replace("\"a\"", "\"\""), calls.replace("\"a\"", "1"), calls.replace(call, call.dropLast(1) + """, "x": 1}"""), calls.replace(call, List(65) { call }.joinToString(",")), calls.replace("\"calls\"", "\"says\": \"답\", \"calls\""),
            """{"stopped": "why", "left": 1, "resets_in": 60}""", """{"stopped": "cut", "resets_in": 60}""", """{"code": "busy"}""", good.replace("답", "가".repeat(200_000)))) {
            requests.clear()
            replies.clear()
            answer(200, body)
            assertEquals(body.take(90), StepFailure.STRANGE, why(gate().ask()))
            assertEquals(1, asked.size)
        }
        replies.clear()
        replies += { it.sendResponseHeaders(200, 2); it.responseBody.use { out -> out.write(byteArrayOf(-1, -2)) } }
        assertEquals(StepFailure.STRANGE, why(gate().ask()))
        for ((body, seen) in listOf("""{"state": null, "says": "답", "left": 0, "resets_in": 86400}""" to StepReply.Says::class, calls to StepReply.Calls::class, calls.replace(call, List(64) { call }.joinToString(",")) to StepReply.Calls::class)) {
            replies.clear()
            answer(200, body)
            assertEquals(seen, gate().ask()::class)
        }
    }

    /** 넘친 스택은 Exception이 아니다. 답의 글과 도구 인자에 든 괄호는 겹친 것이 아니므로 그대로 받는다. */
    @Test fun aReplyNestedTooDeepIsNotUsedAndBracketsInTheTextAre() {
        for (deep in listOf("[", "{\"a\":")) for (status in listOf(200 to StepFailure.STRANGE, 503 to StepFailure.UNAVAILABLE)) {
            replies.clear()
            answer(status.first, deep.repeat(if (status.first == 200) 60_000 else 300))
            assertEquals("$deep $status", status.second, why(gate().ask()))
        }
        val many = "[{".repeat(20_000)
        replies.clear()
        answer(200, JSONObject().put("state", "s").put("says", many).put("left", 1).put("resets_in", 60).toString())
        assertEquals(many, (gate().ask() as StepReply.Says).text)
        replies.clear()
        answer(200, JSONObject().put("state", "s").put("calls", JSONArray(listOf(JSONObject().put("id", "a").put("name", "overview").put("arguments", many)))).put("left", 1).put("resets_in", 60).toString())
        assertEquals(many, (gate().ask() as StepReply.Calls).calls.single().arguments)
    }

    @Test fun anAnswerThatNeverComesIsNotAskedForAgain() {
        val held = CountDownLatch(1)
        replies += { held.await(10, TimeUnit.SECONDS) }
        val started = System.nanoTime()
        assertEquals(StepFailure.LATE, why(gate().ask(300)))
        assertTrue(System.nanoTime() - started < 5_000_000_000)
        assertEquals(1, asked.size)
        held.countDown()
        // 조금씩 흘려보내도 정한 시간을 넘기지 않는다.
        replies.clear()
        replies += { call ->
            call.sendResponseHeaders(200, 0)
            call.responseBody.use { out -> repeat(3) { out.write(32); out.flush(); time += 40_000 } }
        }
        assertEquals(StepFailure.LATE, why(gate().ask()))
        // 답하지 않고 끊었다.
        requests.clear()
        replies.clear()
        replies += { it.close() }
        assertEquals(StepFailure.LOST, why(gate().ask()))
        assertEquals(1, asked.size)
    }

    @Test fun withoutAConnectionNothingIsSent() {
        val closed = ServerSocket(0).use { it.localPort }
        var ready = 0
        port = { if (it == "/v1/agent") closed else server.address.port }
        assertEquals(StepFailure.OFFLINE, why(gate().ask(call = StepCall { ready++; true })))
        port = { closed }
        assertEquals(StepFailure.NO_SESSION, why(gate().ask()))
        assertEquals("연결하지 못했으면 보낸 내역에도 적지 않는다", 0, ready)
        assertTrue(asked.isEmpty())
    }

    @Test fun withoutASessionNothingIsSent() {
        answer(200, good)
        for ((reply, expected) in listOf((403 to """{"code": "refused"}""") to StepFailure.UNVERIFIED, (503 to """{"code": "unavailable"}""") to StepFailure.NO_SESSION, (200 to "{}") to StepFailure.NO_SESSION, (200 to "x") to StepFailure.NO_SESSION)) {
            sessions += reply
            assertEquals(expected, why(gate().ask()))
        }
        assertEquals(StepFailure.NO_SESSION, why(gate { error("no Play services") }.ask()))
        assertTrue(asked.isEmpty())
    }

    /**
     * 답을 받지 못할 질문을 보내면 횟수와 비용만 나간다. 새로 받은 세션은 남아 있어 다시 물으면 바로 보낸다.
     * 정상 앱 확인만으로 시간이 다 갔으면 세션도 열지 않는다. 확인은 준비가 끝나 있어 다시 물으면 금방 된다.
     */
    @Test fun whenTheSessionTookAllTheTimeTheQuestionStaysOnThePhone() {
        answer(200, good)
        for ((took, count) in listOf(40_000L to 1, 40_001L to 0, 57_000L to 0, 61_000L to 0)) {
            requests.clear()
            var slow = true
            val before = attested.get()
            val gate = gate { if (slow) time += took; slow = false; "proof" }
            val asked = mutableListOf<Long>()
            val reply = gate.ask(call = StepCall { asked += time; true })
            assertEquals("$took", count, this.asked.size)
            assertEquals("보내지 않았으면 내역에 적으라고도 하지 않는다", count, asked.size)
            if (count == 0) assertEquals(StepFailure.SLOW, why(reply)) else assertTrue(reply is StepReply.Says)
            assertEquals("$took", if (took < 60_000) 1 else 0, opened)
            assertTrue(gate.ask() is StepReply.Says)
            assertEquals(1, opened)
            assertEquals("$took", if (took < 60_000) 1 else 2, attested.get() - before)
        }
        // 세션을 거절당해 새로 받을 때도 같다.
        requests.clear()
        replies.clear()
        answer(401, """{"code": "session"}""")
        answer(200, good)
        var first = true
        val gate = gate { if (!first) time += 45_000; first = false; "proof" }
        assertEquals(StepFailure.SLOW, why(gate.ask()))
        assertEquals(1, asked.size)
        // 세션을 새로 받지 않았으면 남은 시간이 짧아도 부른 쪽이 정한 대로 보낸다.
        assertTrue(gate.ask(5_000) is StepReply.Says)
    }

    @Test fun aRequestThatIsTooLongStaysOnThePhone() {
        val long = StepRequest.Results("s", List(8) { StepRequest.Found("a$it", "가".repeat(12_000), false) }, null)
        assertEquals(StepFailure.TOO_LONG, why(gate().step(long, 60_000, StepCall { true })))
        assertTrue(requests.isEmpty())
    }

    @Test fun theCallerSaysBeforeEachRequestWhetherItMayGo() {
        for ((status, code) in listOf(401 to "session", 503 to "busy")) {
            requests.clear()
            replies.clear()
            answer(status, """{"code": "$code"}""")
            answer(200, good)
            // 처음에는 되고, 다시 보내기 전에는 안 된다.
            var left = 1
            val sent = mutableListOf<Int>()
            assertEquals(StepFailure.UNSENT, why(gate().ask(call = StepCall { sent += asked.size; left-- > 0 })))
            assertEquals("본문이 나가기 전에 묻는다", listOf(0, 1), sent)
            assertEquals(1, asked.size)
        }
        requests.clear()
        assertEquals(StepFailure.UNSENT, why(gate().ask(call = StepCall { false })))
        assertTrue(asked.isEmpty())
    }

    /** 기다리던 답을 그만두면 연결도 곧바로 끊긴다. */
    @Test fun cancellingClosesTheConnection() {
        val arrived = CountDownLatch(1)
        val held = CountDownLatch(1)
        replies += { arrived.countDown(); held.await(10, TimeUnit.SECONDS) }
        val gate = gate()
        val call = StepCall { true }
        var reply: StepReply? = null
        val waiting = thread { reply = gate.ask(call = call) }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        // 서버가 다 받은 때와 휴대폰이 답을 기다리기 시작하는 때 사이가 아니라, 기다리는 동안에 그만둔다.
        while (waiting.stackTrace.none { it.methodName == "getResponseCode" }) Thread.sleep(5)
        Thread.sleep(50)
        call.cancel()
        waiting.join(3_000)
        assertFalse(waiting.isAlive)
        assertEquals(StepFailure.CANCELLED, why(reply!!))
        held.countDown()
        // 한 번 그만둔 것은 다시 쓸 수 없다.
        assertEquals(StepFailure.CANCELLED, why(gate.ask(call = call)))
        assertEquals(1, asked.size)
    }

    @Test fun cancellingWhileItRestsOrWaitsForASessionSendsNothingMore() {
        answer(503, """{"code": "busy"}""")
        val call = StepCall { true }
        val waiting = thread { assertEquals(StepFailure.CANCELLED, why(gate(rest = 20_000).ask(call = call))) }
        while (asked.isEmpty()) Thread.sleep(5)
        Thread.sleep(50)
        call.cancel()
        waiting.join(3_000)
        assertFalse(waiting.isAlive)
        assertEquals(1, asked.size)

        val held = CountDownLatch(1)
        val early = StepCall { true }
        val gate = gate { held.await(10, TimeUnit.SECONDS); "proof" }
        val slow = thread { gate.ask(call = early) }
        while (attested.get() < 2) Thread.sleep(5)
        early.cancel()
        held.countDown()
        slow.join(3_000)
        assertFalse(slow.isAlive)
        assertEquals(1, asked.size)
    }

    /** 비서가 오래 생각하는 동안에도 문장 하나의 뜻은 바로 물을 수 있다. 정상 앱 확인은 한 번만 한다. */
    @Test fun aSlowStepDoesNotHoldUpTheRoute() {
        val arrived = CountDownLatch(1)
        val held = CountDownLatch(1)
        replies += { arrived.countDown(); held.await(10, TimeUnit.SECONDS); it.say(200, good) }
        val gate = gate()
        var reply: StepReply? = null
        val waiting = thread { reply = gate.ask() }
        assertTrue(arrived.await(5, TimeUnit.SECONDS))
        val started = System.nanoTime()
        assertEquals(AiGate.Outcome.Codes("PAID", "none", "none"), gate.route("가"))
        assertTrue(System.nanoTime() - started < 3_000_000_000)
        assertTrue(waiting.isAlive)
        held.countDown()
        waiting.join(5_000)
        assertTrue(reply is StepReply.Says)
        assertEquals(1, attested.get())
        assertEquals(1, opened)
    }

    @Test fun twoThatStartTogetherShareOneSession() {
        answer(200, good)
        val gate = gate { Thread.sleep(100); "proof" }
        val all = List(4) { n -> thread { if (n % 2 == 0) gate.route("가") else gate.ask() } }
        all.forEach { it.join(5_000) }
        assertEquals(1, attested.get())
        assertEquals(5, requests.size)
        // 함께 거절당해도 새 세션은 하나만 받는다.
        requests.clear()
        val met = CountDownLatch(2)
        replies.clear()
        repeat(2) { replies += { met.countDown(); met.await(5, TimeUnit.SECONDS); it.say(401, """{"code": "session"}""") } }
        answer(200, good)
        List(2) { thread { assertTrue(gate.ask() is StepReply.Says) } }.forEach { it.join(8_000) }
        assertEquals(4, asked.size)
        assertEquals(1, opened)
    }
}
