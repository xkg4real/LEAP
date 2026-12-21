package io.github.xkg4real.leap.lab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DemoClientTest {
    private val pairing = "00001234"
    private val start = """{"type":"start","source":"mock"}""" + "\n"
    private val delta = """{"type":"delta","text":"예산\n"}""" + "\n"
    private val done = """{"type":"done"}""" + "\n"

    private fun serve(
        payload: String,
        status: Int = 200,
        mime: String = "application/x-ndjson; charset=utf-8",
        readTimeout: Int = 3000,
        pauseMs: Long = 0,
        request: suspend (DemoClient) -> Unit,
    ) {
        runBlocking {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
                listener.soTimeout = 4000
                val server = async(Dispatchers.IO) {
                    listener.accept().use { socket ->
                        socket.soTimeout = 4000
                        val input = socket.getInputStream().bufferedReader()
                        assertEquals("POST /v1/demo HTTP/1.1", input.readLine())
                        val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
                            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                        assertEquals("Bearer $pairing", headers["authorization"])
                        assertEquals("application/json", headers["content-type"])
                        assertEquals("LEAP-Lab", headers["user-agent"])
                        assertEquals("identity", headers["accept-encoding"])
                        assertEquals("no-store", headers["cache-control"])
                        assertEquals(null, headers["cookie"])
                        val body = CharArray(headers.getValue("content-length").toInt()) { input.read().toChar() }
                        val response = "HTTP/1.1 $status Response\r\nContent-Type: $mime\r\n" +
                            "Location: /other\r\nConnection: close\r\n\r\n$payload"
                        socket.getOutputStream().write(response.encodeToByteArray())
                        if (pauseMs > 0) delay(pauseMs)
                        body.concatToString()
                    }
                }
                request(DemoClient(listener.localPort, readTimeout))
                assertEquals("""{"topic":"budget","history":[]}""", server.await())
            }
        }
    }

    private suspend fun DemoClient.ask(start: (DemoSource) -> Unit = {}, delta: (String) -> Unit = {}) {
        stream(pairing, DemoTopic.BUDGET, start, delta)
    }

    @Test fun postsOnlyCurrentTopicAndMapsPairedServerSourcesOnCallerContext() {
        val labels = mapOf(
            "mock" to "PC 서버 · 모의 응답",
            "mistral" to "Mistral 5 Flash · 안내 선택",
            "mistral-small" to "Mistral Small 4 · 안내 선택",
        )
        for ((id, label) in labels) {
            serve(start.replace("mock", id) + delta + delta + done) { client ->
                val caller = Thread.currentThread()
                val received = mutableListOf<String>()
                client.ask(
                    { assertSame(caller, Thread.currentThread()); received.add(it.label) },
                    { assertSame(caller, Thread.currentThread()); received.add(it) },
                )
                assertEquals(listOf(label, "예산\n", "예산\n"), received)
            }
        }
    }

    @Test fun invalidCredentialsNeverReachTransport() = runBlocking {
        for (invalid in listOf("", "0000123", "123456789", "1234567\n", "１２３４５６７８")) {
            val result = runCatching { DemoClient().stream(invalid, DemoTopic.CANCEL, {}, {}) }
            assertEquals(DemoFailure.PAIRING, (result.exceptionOrNull() as? DemoException)?.reason)
        }
    }

    private suspend fun DemoClient.expect(reason: DemoFailure) {
        val failure = runCatching { ask() }.exceptionOrNull()
        assertEquals(reason, (failure as? DemoException)?.reason)
    }

    @Test fun rejectsMalformedTruncatedAndOversizedResponses() {
        for (body in listOf(
            delta + done, start + start + delta + done, start + done, start + delta,
            start + delta + done + done, start + delta + done + delta,
            start.replace("mock", "other") + delta + done,
            start.replace("mock", "mistral-small ") + delta + done,
            start + """{"type":"delta","text":1}""" + "\n" + done,
            start + """{"type":"delta","text":"a","text":"b"}""" + "\n" + done,
            start + delta.trim() + "{}\n" + done,
            start + delta.replace("예산", "\\u00XX") + done,
            start + delta.replace("예산", "\\q") + done,
            start + delta.replace("예산", "\\u202e") + done,
            start + delta.replace("예산", "\\ud800") + done,
            start + delta.replace("예산", "\\u0000") + done,
            start + delta.replace("예산", " ") + done,
            start + delta.replace("예산", "x".repeat(1024)).repeat(2) + done,
            start + "x".repeat(17_000),
        )) serve(body) { it.expect(DemoFailure.INVALID) }
        serve(start + delta + done, mime = "application/json") { it.expect(DemoFailure.INVALID) }
    }

    @Test fun mapsHttpUpstreamAndTimeoutFailuresWithoutFollowingRedirects() {
        serve("", 401) { it.expect(DemoFailure.PAIRING) }
        serve("", 429) { it.expect(DemoFailure.LIMIT) }
        serve("", 307) { it.expect(DemoFailure.UNAVAILABLE) }
        serve(start + """{"type":"error","code":"upstream"}""" + "\n") { it.expect(DemoFailure.UNAVAILABLE) }
        serve(start, readTimeout = 100, pauseMs = 400) { it.expect(DemoFailure.UNAVAILABLE) }
    }

    @Test fun cancellingAMidstreamRequestDoesNotBecomeAnApiError() {
        serve(start, pauseMs = 500) { client ->
            val received = CompletableDeferred<DemoSource>()
            withTimeout(3000) {
                val job = launch { client.ask({ received.complete(it) }, { error("Unexpected delta") }) }
                assertEquals(DemoSource.MOCK, received.await())
                job.cancel()
                job.join()
                assertTrue(job.isCancelled)
            }
        }
    }
}
