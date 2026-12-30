package io.github.xkg4real.leap.gate

import com.sun.net.httpserver.HttpServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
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
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiGateTest {
    private class Request(val path: String, val body: String, val authorization: String?)

    private val install = "0f8fad5b-d9cb-469f-a165-70867728950e"
    private val question = "넷플 \"저번\"에 얼마\\나갔더라"
    private val requests = mutableListOf<Request>()
    private val sessions = ArrayDeque<Pair<Int, String>>()
    private val routes = ArrayDeque<Pair<Int, String>>()
    private var time = 1_000L
    private val good = """{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}"""

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { call ->
            val path = call.requestURI.path
            requests += Request(path, call.requestBody.readBytes().decodeToString(), call.requestHeaders.getFirst("Authorization"))
            val queue = if (path == "/v1/session") sessions else routes
            val (status, body) = queue.removeFirstOrNull() ?: if (path == "/v1/session") 200 to """{"token": "t${requests.size}", "expires_in": 900}""" else 200 to good
            if (status == 302) call.responseHeaders.add("Location", "/elsewhere")
            val bytes = body.encodeToByteArray()
            call.sendResponseHeaders(status, bytes.size.toLong().takeIf { it > 0 } ?: -1)
            call.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @After fun stop() = server.stop(0)

    // 주소 검사는 https만 받는다. 시험에서만 같은 경로를 이 컴퓨터의 서버로 돌린다.
    private fun local(port: Int): (URL) -> HttpURLConnection = { URL("http://127.0.0.1:$port${it.path}").openConnection() as HttpURLConnection }
    private var kept: String? = null
    private var companies = listOf("openai", "anthropic")
    private fun gate(port: Int = server.address.port, attest: (String) -> String = { "proof:$it" }) =
        AiGate("https://api.example.com", companies, { install }, attest, { kept }, { kept = it }, { time }, local(port))

    @Test fun onlyTheSentenceIsSentAndThreeCodesComeBack() {
        assertEquals(AiGate.Outcome.Codes("SUBSCRIPTIONS", "netflix", "last_month"), gate().route(question))
        val (session, route) = requests
        assertEquals("""{"install":"$install","integrity":"proof:${AiGate.requestHash(install)}","companies":["openai","anthropic"]}""", session.body)
        assertEquals("/v1/route", route.path)
        assertEquals(mapOf("question" to question), fields(route.body))
        assertEquals("Bearer t1", route.authorization)
    }

    private fun fields(json: String) = JSONObject(json).let { body -> body.keys().asSequence().associateWith { body.get(it) } }

    @Test fun aSessionIsReusedUntilItExpiresAndRenewedOnceWhenRefused() {
        val gate = gate()
        repeat(2) { gate.route(question) }
        assertEquals(1, requests.count { it.path == "/v1/session" })
        time += 880_000
        gate.route(question)
        assertEquals(2, requests.count { it.path == "/v1/session" })
        routes += 401 to ""
        assertTrue(gate.route(question) is AiGate.Outcome.Codes)
        assertEquals(3, requests.count { it.path == "/v1/session" })
        requests.clear()
        routes += listOf(401 to "", 401 to "", 401 to "")
        assertEquals(AiGate.Outcome.Unavailable, gate.route(question))
        assertEquals(2, requests.count { it.path == "/v1/route" })
    }

    /** 서버는 처음 온 날을 저장하지 않는다. 휴대폰이 돌려보내지 않으면 날마다 처음 온 설치가 된다. */
    @Test fun whatTheServerGaveToKeepGoesBackWithTheNextSession() {
        fun next(since: String?): JSONObject {
            requests.clear()
            sessions += 200 to """{"token": "t", "expires_in": 900${if (since == null) "" else """, "since": $since"""}}"""
            assertTrue("$since", gate().route(question) is AiGate.Outcome.Codes)
            return JSONObject(requests.first().body)
        }
        assertFalse("받은 적이 없으면 항목도 없다", next("\"2026-12-30.서명\"").has("since"))
        assertEquals(listOf("install", "integrity", "companies", "since"), next("\"둘째\"").keys().asSequence().toList())
        assertEquals("둘째", next(null).getString("since"))
        // 주지 않았거나 이상한 것을 주었으면 전에 받은 것을 그대로 둔다. 세션은 그대로 쓴다.
        for (odd in listOf("3", "null", "\"\"", "[]", "\"${"a".repeat(201)}\"")) assertEquals(odd, "둘째", next(odd).getString("since"))
        next("\"${"a".repeat(200)}\"")
        assertEquals(200, kept!!.length)
        // 휴대폰에 이상한 것이 남아 있으면 보내지 않는다. 서버는 모양이 다른 요청을 통째로 거절한다.
        for (odd in listOf("", "a".repeat(201))) {
            kept = odd
            assertFalse(next(null).has("since"))
        }
    }

    @Test fun aPhoneThatCannotKeepAnythingIsStillAnswered() {
        val gate = AiGate("https://api.example.com", companies, { install }, { "proof" }, { error("읽지 못함") }, { error("저장하지 못함") }, { time }, local(server.address.port))
        sessions += 200 to """{"token": "t", "expires_in": 900, "since": "첫날"}"""
        assertTrue(gate.route(question) is AiGate.Outcome.Codes)
        assertFalse(JSONObject(requests.first().body).has("since"))
        assertEquals("Bearer t", requests.last().authorization)
    }

    /** 서버가 모르는 이름을 보내면 세션을 아예 받지 못한다. 만들 때 멈춰야 안다. */
    @Test fun onlyTheTwoCompaniesTheUserAgreedToAreNamed() {
        companies = listOf("anthropic")
        gate().route(question)
        assertEquals("""["anthropic"]""", JSONObject(requests.first().body).getJSONArray("companies").toString())
        for (wrong in listOf(emptyList(), listOf("OpenAI"), listOf("openai", "openai"), listOf("openai", "leap"), listOf(""))) {
            companies = wrong
            assertThrows("$wrong", IllegalArgumentException::class.java) { gate() }
        }
    }

    @Test fun failuresNeverResendTheSentenceOrFollowARedirect() {
        for (status in listOf(302, 422, 500, 503)) {
            requests.clear()
            routes += status to ""
            assertEquals("$status", AiGate.Outcome.Unavailable, gate().route(question))
            assertEquals("$status", listOf("/v1/session", "/v1/route"), requests.map { it.path })
        }
        routes += 429 to """{"code": "daily_limit"}"""
        assertEquals(AiGate.Outcome.Limit, gate().route(question))
        val closed = ServerSocket(0).use { it.localPort }
        assertEquals(AiGate.Outcome.Unavailable, gate(closed).route(question))
    }

    @Test fun nothingIsSentWithoutASessionOrForAnEmptyOrLongSentence() {
        assertEquals(AiGate.Outcome.Unavailable, gate { error("no Play services") }.route(question))
        for (text in listOf("", "  ", "가".repeat(201))) assertEquals(AiGate.Outcome.Unavailable, gate().route(text))
        assertTrue(requests.isEmpty())
        sessions += 403 to """{"code": "refused"}"""
        assertEquals(AiGate.Outcome.Unavailable, gate().route(question))
        assertEquals(listOf("/v1/session"), requests.map { it.path })
    }

    @Test fun anythingButThreePlainCodesIsDropped() {
        for (body in listOf("", "[]", "{}", good.dropLast(1) + """, "amount": 13500}""", good.replace("netflix", "넷플릭스 13,500원"),
            good.replace("netflix", "a".repeat(33)), """{"intent": "TOTAL", "service": "none"}""", " ".repeat(3_000) + good, "$good {}")) {
            routes += 200 to body
            assertEquals(body.take(80), AiGate.Outcome.Unavailable, gate().route(question))
        }
    }

    @Test fun onlyAnHttpsHostIsAccepted() {
        for (address in listOf("http://api.example.com", "https://api.example.com/path", "https://user@api.example.com", "https://api.example.com:8443", "")) {
            assertThrows(address, IllegalArgumentException::class.java) { AiGate(address, companies, { install }, { "" }, { null }, {}) }
        }
    }

    /** 스택이 작은 스레드에서는 2KB로도 넘친다. 넘친 것은 Exception이 아니라서 잡지 않으면 앱이 꺼진다. */
    @Test fun aReplyNestedTooDeepIsOnlyAFailure() {
        for (deep in listOf("[".repeat(2_000), "{\"a\":".repeat(400))) for (queue in listOf(sessions, routes)) {
            queue += 200 to deep
            var outcome: AiGate.Outcome? = null
            var died: Throwable? = null
            Thread(null, { outcome = gate().route(question) }, "small", 160 * 1024L).apply {
                setUncaughtExceptionHandler { _, why -> died = why }
                start()
                join(10_000)
            }
            assertEquals(null, died)
            assertEquals(AiGate.Outcome.Unavailable, outcome)
            assertTrue("그다음 질문은 그대로 묻는다", gate().route(question) is AiGate.Outcome.Codes)
        }
    }

    /** 규격이 어긋나면 여기서 드러난다. 모델을 부르지 않는 --mock 서버를 실제로 띄운다. */
    @Test fun theRealServerAcceptsWhatThePhoneSends() {
        val port = ServerSocket(0).use { it.localPort }
        val process = ProcessBuilder(System.getenv("LEAP_TEST_PYTHON") ?: "python3", "-m", "backend", "--mock", "--port", "$port")
            .directory(File("..").canonicalFile).redirectErrorStream(true).redirectOutput(File.createTempFile("backend", ".log")).start()
        try {
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
            while (runCatching { URL("http://127.0.0.1:$port/health").openStream().close() }.isFailure) {
                assertTrue("backend did not start", process.isAlive && System.nanoTime() < until)
                Thread.sleep(100)
            }
            assertEquals(AiGate.Outcome.Codes("SUBSCRIPTIONS", "netflix", "last_month"), gate(port) { "local-trial" }.route(question))
            // 서버가 맡긴 글을 받았고, 아래의 세션은 모두 그것을 돌려보낸다.
            assertTrue("$kept", kept!!.length in 1..200)
            assertEquals(AiGate.Outcome.Unavailable, gate(port) { "forged" }.route(question))
            assertEquals(AiGate.Outcome.Unavailable, gate(port) { "local-trial" }.route("카드 1234 5678 확인"))

            // 비서의 대화 하나. 이미 쓴 state는 서버가 받지 않는다.
            val gate = gate(port) { "local-trial" }
            fun step(request: StepRequest) = gate.step(request, 60_000, StepCall { true })
            val edition = JSONObject(File("../ml/steps.json").readText()).getString("edition")
            val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toString()
            val open = StepRequest.Open(daily = false, edition, today, demo = false, shops = false,
                listOf(StepRequest.Past(true, "넷플릭스 지워줘"), StepRequest.Past(false, "지울까요?", listOf(StepRequest.PastCard("넷플릭스 삭제", listOf("금액" to "17,000원"))), "저장 전")), question)
            val asked = step(open) as StepReply.Calls
            assertEquals("overview" to 19, asked.calls.single().name to asked.left)
            assertTrue(asked.resets in 1..86_400)
            val found = StepRequest.Results(asked.state, listOf(StepRequest.Found(asked.calls.single().id, "{}", failed = false)), null)
            val said = step(found) as StepReply.Says
            assertEquals("시험용 서버의 답이에요.", said.text)
            // 고정된 답을 주는 서버라 말을 걸 때마다 도구부터 부른다.
            assertTrue(step(StepRequest.Again(said.state!!, "다시 써 주세요")) is StepReply.Calls)
            assertEquals(StepFailure.STATE, (step(found) as StepReply.Failed).why)
            assertEquals(StepFailure.EDITION, (step(StepRequest.Open(false, "00000000", today, false, false, emptyList(), question)) as StepReply.Failed).why)
            assertEquals(StepFailure.UNVERIFIED, (gate(port) { "forged" }.step(open, 60_000, StepCall { true }) as StepReply.Failed).why)
        } finally {
            process.destroy()
            process.waitFor(5, TimeUnit.SECONDS)
        }
    }

    @Test fun thisModuleIsTheOnlyWayOutAndKnowsNothingAboutTheLedger() {
        assertFalse(File("build.gradle.kts").readText().contains("project("))
        val network = Regex("java\\.net\\.|javax\\.net|okhttp|io\\.ktor|android\\.net\\.http|android\\.webkit|java\\.nio\\.channels|DownloadManager")
        val shipped = listOf("../androidApp/src/main", "../androidApp/src/online", "../androidApp/src/outside", "../assistantUi/src/main", "../shared/src").map(::File)
        shipped.forEach { assertTrue("$it", it.isDirectory) }
        val found = shipped.flatMap { root -> root.walk().filter { it.extension == "kt" && "Test" !in it.path }.toList() }
            .filter { file -> file.readLines().any { !it.trim().startsWith("//") && !it.trim().startsWith("*") && network.containsMatchIn(it) } }
        assertEquals(emptyList<String>(), found.map { it.path })
    }
}
