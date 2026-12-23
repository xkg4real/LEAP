package io.github.xkg4real.leap.lab

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MobileMistralTest {
    private val token = "local-synthetic-token"
    private val valid = """{"model":"mistral-5-0-flash","choices":[{"finish_reason":"tool_calls","message":{
        "role":"assistant","content":"Do not display this","tool_calls":[{"type":"function",
        "function":{"name":"select_demo_tip","arguments":{"tip":"account_balance"}}}]}}]}"""

    private class Fake(url: URL, val status: Int, val body: String) : HttpsURLConnection(url) {
        val sent = ByteArrayOutputStream()
        var closed = false
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = status
        override fun getContentType() = "application/json"
        override fun getContentEncoding(): String? = null
        override fun getOutputStream() = sent
        override fun getInputStream() = body.byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }

    @Test fun sendsOnlyPublicMenuAndDisplaysOnlyLocalCopy() = runBlocking {
        for (model in MobileModel.entries) {
            lateinit var connection: Fake
            val client = MobileMistral { url ->
                assertEquals("https://api.mistral.ai/v1/chat/completions", url.toString())
                val body = valid.replace("mistral-5-0-flash", model.id)
                Fake(url, 200, if (model == MobileModel.FLASH) body else
                    body.replace("""{"tip":"account_balance"}""", """"{\"tip\":\"account_balance\"}"""")).also { connection = it }
            }
            assertEquals("실제 계좌 잔액은 은행 앱에서 확인하세요.", client.select(token, model, DemoTopic.BUDGET))
            assertTrue(connection.closed)
            assertFalse(connection.instanceFollowRedirects)
            assertFalse(connection.useCaches)
            assertEquals("Bearer $token", connection.getRequestProperty("Authorization"))
            val body = connection.sent.toString("UTF-8")
            val json = JSONObject(body)
            assertEquals(model.id, json.getString("model"))
            assertEquals(1, json.getJSONArray("messages").length())
            for (sensitive in listOf(token, "넷플릭스", "3000000", "history", "ledger", "salary")) {
                assertFalse(body.contains(sensitive))
            }
        }
    }

    @Test fun badResponsesCannotClaimSuccessRetryOrLeakContent() = runBlocking {
        suspend fun expect(status: Int, response: String, expected: DemoFailure) {
            var calls = 0
            val client = MobileMistral { calls++; Fake(it, status, response) }
            val error = runCatching { client.select(token, MobileModel.FLASH, DemoTopic.BUDGET) }.exceptionOrNull()
            assertEquals(expected, (error as? DemoException)?.reason)
            assertEquals(1, calls)
        }
        expect(401, valid, DemoFailure.AUTH)
        expect(402, valid, DemoFailure.BILLING)
        expect(429, valid, DemoFailure.LIMIT)
        expect(404, valid, DemoFailure.MODEL)
        expect(307, valid, DemoFailure.NETWORK)
        for (bad in listOf(
            valid.replace("account_balance", "billing_channel"), valid.replace("select_demo_tip", "transfer"),
            valid.replace("mistral-5-0-flash", "mock"), valid.replace("\"tip\":", "\"tip\":\"account_balance\",\"tip\":"),
            valid.replace("\"tip\":", "\"extra\":123,\"tip\":"), valid + "{}", "x".repeat(65537),
        )) expect(200, bad, DemoFailure.INVALID)
        val never = MobileMistral { error("invalid credential should not start a request") }
        val error = runCatching { never.select("bad\nkey", MobileModel.SMALL, DemoTopic.BUDGET) }.exceptionOrNull()
        assertEquals(DemoFailure.AUTH, (error as? DemoException)?.reason)
    }
}
