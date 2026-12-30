package io.github.xkg4real.leap.ownkey

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.CookieHandler
import java.net.CookieManager
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class HttpsTest {
    /** [reply] is null for a server that never answers. Only closing the connection ends the wait. */
    private class Server(private val reply: String?, private val type: String = "application/json") : HttpsURLConnection(URL("https://api.openai.com/v1/responses")) {
        val asked = CountDownLatch(1)
        val closed = CountDownLatch(1)
        override fun connect() = Unit
        override fun disconnect() = closed.countDown()
        override fun usingProxy() = false
        override fun getOutputStream() = ByteArrayOutputStream()
        override fun getResponseCode(): Int {
            asked.countDown()
            if (reply == null) {
                check(closed.await(10, TimeUnit.SECONDS))
                throw IOException("closed")
            }
            return 200
        }
        override fun getContentType() = type
        override fun getContentEncoding(): String? = null
        override fun getInputStream() = reply.orEmpty().byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    private suspend fun Server.post(maxBytes: Int = MAX_BYTES) = Https { this }.post(url.toString(), emptyMap(), "{}".encodeToByteArray(), 1_000, maxBytes)
    private fun json(size: Int) = JSONObject().put("text", "").toString().let { it.replace("\"\"", "\"${"x".repeat(size - it.length)}\"") }

    @Test fun aLargerReplyIsReadOnlyForACallerWhoAskedForItAndBeingTooLargeIsToldApart() = runBlocking {
        val million = 1024 * 1024
        assertEquals(million, Server(json(million)).post(million).body?.length)
        val over = Server(json(million + 1)).post(million)
        assertTrue(over.body == null && over.large)
        assertTrue(Server(json(64 * 1024 + 1)).post().large)
        assertFalse("형식이 다른 답은 큰 답이 아니다", Server("{}", "text/html").post().large)
    }

    @Test fun onlyAWholeJsonReplyOfAnAcceptableSizeIsRead() = runBlocking {
        assertEquals(64 * 1024, Server(json(64 * 1024)).post().body?.length)
        assertNull(Server(json(64 * 1024 + 1)).post().body)
        assertNull(Server("{}", "text/html").post().body)
    }

    @Test fun leavingTheScreenClosesTheConnectionAndIsNotReportedAsAFailure() = runBlocking {
        val server = Server(null)
        val seen = CompletableDeferred<Throwable?>()
        val request = launch(Dispatchers.Default) { seen.complete(runCatching { server.post() }.exceptionOrNull()) }
        assertTrue(server.asked.await(5, TimeUnit.SECONDS))
        request.cancel()
        assertTrue("${seen.await()}", seen.await() is CancellationException)
        assertEquals(0, server.closed.count)
    }

    @Test fun givingUpAfterAWhileIsToldApartFromHavingNoInternet() = runBlocking {
        val server = Server(null)
        val problem = runCatching { withTimeout(300) { server.post() } }.exceptionOrNull()
        assertTrue("$problem", problem is TimeoutCancellationException)
        assertEquals(0, server.closed.count)
    }

    @Test fun nothingIsSentWhileCookiesAreOn() = runBlocking {
        val server = Server("{}")
        CookieHandler.setDefault(CookieManager())
        try {
            assertEquals(HttpsFailure.COOKIES, (runCatching { server.post() }.exceptionOrNull() as HttpsException).why)
        } finally {
            CookieHandler.setDefault(null)
        }
        assertEquals(1, server.asked.count)
    }
}
