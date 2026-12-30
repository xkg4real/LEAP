package io.github.xkg4real.leap.gate

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 고장 났거나 빼앗긴 서버가 답을 조금씩 흘려보낸다. 한 글자만 와도 읽기 제한 시간은 새로 시작된다.
 * 어디를 어떻게 끌어도 정한 시간에 끊고, 서버가 돌아오면 그다음 질문은 바로 묻는다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiGateSlowTest {
    private enum class Drip { HEAD, BODY }

    /** 이 주소의 답만 끈다. */
    @Volatile private var slow: Pair<String, Drip>? = null
    private val asked = CopyOnWriteArrayList<String>()
    private val open = CopyOnWriteArrayList<Socket>()
    private val listener = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val replies = mapOf(
        "/v1/session" to """{"token": "t", "expires_in": 900}""",
        "/v1/route" to """{"intent": "PAID", "service": "none", "period": "none"}""",
        "/v1/agent" to """{"state": "s1", "says": "답", "left": 7, "resets_in": 60}""",
    )

    init {
        thread(isDaemon = true) {
            while (true) {
                val socket = try { listener.accept() } catch (_: IOException) { return@thread }
                open += socket
                thread(isDaemon = true) { try { socket.use(::serve) } catch (_: IOException) {} }
            }
        }
    }

    @After fun stop() {
        listener.close()
        open.forEach { it.close() }
    }

    private fun InputStream.line(): String = buildString { while (true) { val next = read(); if (next < 0 || next == '\n'.code) break; append(next.toChar()) } }.trim()

    // 연결을 다시 쓰지 않는다. 끊긴 것과 끊기지 않은 것이 섞이면 무엇을 시험했는지 알 수 없다.
    private fun serve(socket: Socket) {
        val from = socket.getInputStream()
        val path = from.line().split(" ").getOrElse(1) { return }
        val length = generateSequence { from.line().ifEmpty { null } }.toList().first { it.startsWith("Content-Length", ignoreCase = true) }.substringAfter(":").trim().toInt()
        repeat(length) { from.read() }
        asked += path
        val body = replies.getValue(path).encodeToByteArray()
        val head = "HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: ${body.size}\r\n"
        val to = socket.getOutputStream()
        fun drip(bytes: ByteArray) = repeat(200) { n -> to.write(bytes[n % bytes.size].toInt()); to.flush(); Thread.sleep(100) }
        val how = slow?.takeIf { it.first == path }?.second
        if (how == Drip.HEAD) {
            to.write("${head}X-Slow: ".encodeToByteArray())
            drip("a".encodeToByteArray())
        }
        to.write("$head\r\n".encodeToByteArray())
        if (how == Drip.BODY) drip(" ".encodeToByteArray())
        to.write(body)
        to.flush()
    }

    private val question = StepRequest.Open(daily = false, "54593935", "2026-12-29", demo = false, shops = false, emptyList(), "질문")
    /** 여기서는 진짜 시계를 쓴다. 문장과 세션은 [MOST]까지만 기다린다. */
    private fun gate(attest: (String) -> String = { "proof" }) = AiGate("https://api.example.com", listOf("openai"), { "0f8fad5b-d9cb-469f-a165-70867728950e" }, attest, { null }, {}, { System.nanoTime() / 1_000_000 },
        { URL("http://127.0.0.1:${listener.localPort}${it.path}").openConnection() as HttpURLConnection }, rest = 1, most = MOST)
    private fun AiGate.ask(millis: Long = 60_000, call: StepCall = StepCall { true }) = step(question, millis, call)
    private fun why(reply: StepReply) = (reply as StepReply.Failed).why
    private fun <T> within(millis: Long, what: String, work: () -> T): T {
        val done = CountDownLatch(1)
        var result: Result<T>? = null
        val started = System.nanoTime()
        thread(isDaemon = true) { result = runCatching(work); done.countDown() }
        assertTrue("$what: 끝나지 않는다", done.await(millis, TimeUnit.MILLISECONDS))
        assertTrue("$what: ${(System.nanoTime() - started) / 1_000_000}ms", System.nanoTime() - started < millis * 1_000_000)
        return result!!.getOrThrow()
    }

    @Test fun aSessionThatDripsEndsWithTheTimeOfTheStep() {
        for (how in Drip.entries) {
            val gate = gate()
            slow = "/v1/session" to how
            assertEquals("$how", StepFailure.SLOW, why(within(3_000, "$how") { gate.ask(millis = 800) }))
            slow = null
            assertTrue("$how", within(3_000, "$how 다음") { gate.ask() } is StepReply.Says)
        }
        assertEquals("비서의 말은 세션을 받은 뒤에만 나간다", 2, asked.count { it == "/v1/agent" })
    }

    /** 걸음에 시간이 많이 남아 있어도 세션 하나를 오래 붙들지 않는다. 문장 해석도 같은 문을 지난다. */
    @Test fun aSessionThatDripsDoesNotUseUpTheWholeStep() {
        for (how in Drip.entries) {
            val gate = gate()
            slow = "/v1/session" to how
            assertEquals("$how", StepFailure.NO_SESSION, why(within(MOST + 2_000, "$how") { gate.ask(millis = 60_000) }))
            assertEquals("$how", AiGate.Outcome.Unavailable, within(MOST + 2_000, "$how") { gate.route("가") })
            slow = null
            assertTrue("$how", within(3_000, "$how 다음") { gate.route("가") } is AiGate.Outcome.Codes)
        }
    }

    @Test fun aRouteThatDripsIsCutOffAndTheNextOneIsAnswered() {
        for (how in Drip.entries) {
            val gate = gate()
            slow = "/v1/route" to how
            assertEquals("$how", AiGate.Outcome.Unavailable, within(MOST + 2_000, "$how") { gate.route("가") })
            slow = null
            assertTrue("$how", within(3_000, "$how 다음") { gate.route("가") } is AiGate.Outcome.Codes)
        }
    }

    @Test fun aStepThatDripsIsLateEvenWhenOnlyTheHeadersDrip() {
        val gate = gate()
        for (how in Drip.entries) {
            slow = "/v1/agent" to how
            assertEquals("$how", StepFailure.LATE, why(within(3_500, "$how") { gate.ask(millis = MOST) }))
        }
        assertEquals("답을 받지 못한 요청은 다시 보내지 않는다", 2, asked.count { it == "/v1/agent" })
    }

    /** 화면을 떠나거나 동의를 거두면 세션을 여는 연결도 끊는다. */
    @Test fun givingUpCutsTheSessionToo() {
        for (how in Drip.entries) {
            val gate = gate()
            slow = "/v1/session" to how
            asked.clear()
            val call = StepCall { true }
            thread(isDaemon = true) {
                while (asked.isEmpty()) Thread.sleep(5)
                Thread.sleep(200)
                call.cancel()
            }
            assertEquals("$how", StepFailure.CANCELLED, why(within(MOST, "$how") { gate.ask(call = call) }))
            slow = null
            assertTrue("$how", within(3_000, "$how 다음") { gate.ask() } is StepReply.Says)
        }
    }

    /** 정상 앱 확인이 끝나지 않는 동안 온 다른 질문은 끝없이 기다리지 않고, 끝난 뒤의 질문은 그대로 답한다. */
    @Test fun nobodyWaitsForeverBehindACheckThatHangs() {
        val asking = CountDownLatch(1)
        val held = CountDownLatch(1)
        val gate = gate { asking.countDown(); held.await(20, TimeUnit.SECONDS); "proof" }
        var first: StepReply? = null
        val waiting = thread(isDaemon = true) { first = gate.ask() }
        assertTrue(asking.await(5, TimeUnit.SECONDS))
        assertEquals(StepFailure.SLOW, why(within(4_000, "비서") { gate.ask(millis = 10_000) }))
        val ahead = thread(isDaemon = true) { gate.route("가") }
        Thread.sleep(100)
        // 앞의 문장이 문 앞에서 기다리므로, 다음 문장은 그 뒤에서 기다린다.
        assertEquals(AiGate.Outcome.Unavailable, within(2 * MOST + 2_000, "문장") { gate.route("나") })
        assertTrue(asked.isEmpty())
        held.countDown()
        waiting.join(5_000)
        ahead.join(5_000)
        assertTrue(first is StepReply.Says)
        assertTrue(within(3_000, "다음") { gate.route("다") } is AiGate.Outcome.Codes)
        assertEquals("정상 앱 확인과 세션은 하나로 함께 쓴다", 1, asked.count { it == "/v1/session" })
    }

    private companion object { const val MOST = 1_500L }
}
