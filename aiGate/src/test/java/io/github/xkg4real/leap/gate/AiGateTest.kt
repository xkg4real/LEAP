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
    private fun gate(port: Int = server.address.port, attest: (String) -> String = { "proof:$it" }) =
        AiGate("https://api.example.com", { install }, attest, { time }, local(port))

    @Test fun onlyTheSentenceIsSentAndThreeCodesComeBack() {
        assertEquals(AiGate.Outcome.Codes("SUBSCRIPTIONS", "netflix", "last_month"), gate().route(question))
        val (session, route) = requests
        assertEquals(mapOf("install" to install, "integrity" to "proof:${AiGate.requestHash(install)}"), fields(session.body))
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
            good.replace("netflix", "a".repeat(33)), """{"intent": "TOTAL", "service": "none"}""", " ".repeat(3_000) + good)) {
            routes += 200 to body
            assertEquals(body.take(80), AiGate.Outcome.Unavailable, gate().route(question))
        }
    }

    @Test fun onlyAnHttpsHostIsAccepted() {
        for (address in listOf("http://api.example.com", "https://api.example.com/path", "https://user@api.example.com", "https://api.example.com:8443", "")) {
            assertThrows(address, IllegalArgumentException::class.java) { AiGate(address, { install }, { "" }) }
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
