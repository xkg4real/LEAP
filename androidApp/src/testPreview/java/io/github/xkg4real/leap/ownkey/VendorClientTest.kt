package io.github.xkg4real.leap.ownkey

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.assistant.routedQuestion
import io.github.xkg4real.leap.secretary.KeptReview
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

internal val KEYS = mapOf("luna" to "sk-local-synthetic-token-1", "haiku" to "sk-ant-local-synthetic-token-2")
internal const val NETFLIX = """{"intent": "SUBSCRIPTIONS", "service": "netflix", "period": "last_month"}"""

internal const val WATCHA = """{"records": [{"act": "add", "kind": "subscription", "name": "왓챠", "amount": "금액1", "change": "set", "date": "날짜1", "every": "month", "trial": false}]}"""

/** Answers like the vendor and remembers what left the phone. */
internal class Vendor(var status: Int = 200, var error: String = "", var fail: IOException? = null, var text: (String) -> String = { NETFLIX }) {
    val sent = mutableListOf<Request>()
    var raw: String? = null
    var usage: JSONObject? = JSONObject().put("input_tokens", 1_200).put("output_tokens", 20)

    inner class Request(url: URL) : HttpsURLConnection(url) {
        val bytes = ByteArrayOutputStream()
        val body get() = JSONObject(bytes.toString("UTF-8"))
        val question: String get() = if (url.host == "api.openai.com") body.getString("input")
            else body.getJSONArray("messages").getJSONObject(0).getString("content")
        var closed = false
        init { sent += this }
        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getOutputStream() = bytes
        override fun getResponseCode(): Int { fail?.let { throw it }; return status }
        override fun getContentType() = "application/json"
        override fun getContentEncoding(): String? = null
        override fun getErrorStream() = ByteArrayInputStream(error.encodeToByteArray())
        override fun getInputStream(): ByteArrayInputStream {
            val part = JSONObject().put("text", text(question))
            val reply = if (url.host == "api.openai.com") JSONObject().put("status", "completed").put("usage", usage)
                .put("output", JSONArray().put(JSONObject().put("type", "message").put("content", JSONArray().put(part.put("type", "output_text")))))
            else JSONObject().put("stop_reason", "end_turn").put("usage", usage).put("content", JSONArray().put(part.put("type", "text")))
            return (raw ?: reply.toString()).byteInputStream()
        }
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}

internal val spec = RequestSpec(File("../ml/requests.json").readText())
internal fun https(vendor: Vendor) = Https { vendor.Request(it) }
internal fun client(vendor: Vendor) = VendorClient(spec, https = https(vendor))
internal fun connection(vendor: Vendor, agents: Https = https(vendor), now: () -> Long = { 0 }) = ApplicationProvider.getApplicationContext<Context>().let {
    OwnKeyConnection({ spec.models }, { client(vendor) }, { AgentPost(agents) }, KeptKey(it), KeptConsent(it), KeptReview(it), now)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class VendorClientTest {
    @Test fun theRequestIsTheScoredOneWithOnlyTheSentenceAndTheKeyFilledIn() = runBlocking {
        val templates = JSONObject(File("../ml/requests.json").readText()).getJSONArray("models")
        spec.models.forEachIndexed { index, model ->
            val vendor = Vendor()
            val key = KEYS.getValue(model.id)
            val answer = client(vendor).ask(model, key, "넷플 \"저번\"에\n얼마")
            assertEquals(RouteResult.Found("SUBSCRIPTIONS", "netflix", "last_month"), answer.value)
            // 단가는 파일에 적힌 것이다. Anthropic은 미국에서만 처리하게 해서 1.1배다.
            val (input, output) = listOf("price_in", "price_out").map(templates.getJSONObject(index)::getDouble)
            assertEquals((1_200 * input + 20 * output) / 1e6, requireNotNull(answer.cost), 1e-9)
            val request = vendor.sent.single()
            assertEquals(templates.getJSONObject(index).getString("url"), request.url.toString())
            assertEquals("넷플 \"저번\"에\n얼마", request.question)
            val template = templates.getJSONObject(index).getJSONObject("body").toString()
            assertEquals(template, request.body.toString().replace(JSONObject.quote(request.question), "\"{{question}}\""))
            assertFalse(key in request.bytes.toString("UTF-8"))
            val header = if (model.id == "luna") "Authorization" to "Bearer $key" else "x-api-key" to key
            assertEquals(header.second, request.getRequestProperty(header.first))
            assertEquals("LEAP", request.getRequestProperty("User-Agent"))
            assertTrue(request.closed)
            assertFalse(request.instanceFollowRedirects)
        }
    }

    @Test fun aRecordRequestCarriesOnlyTheMaskedSentence() = runBlocking {
        val templates = JSONObject(File("../ml/requests.json").readText()).getJSONArray("models")
        spec.models.forEachIndexed { index, model ->
            val vendor = Vendor { WATCHA }
            val answer = client(vendor).record(model, KEYS.getValue(model.id), "왓챠 [금액1] 매달 [날짜1]")
            assertEquals(listOf(RecordCode.of("add", "subscription", "왓챠", "금액1", "set", "날짜1", "month", false)), answer.value)
            val request = vendor.sent.single()
            val template = templates.getJSONObject(index).getJSONObject("record_body").toString()
            assertEquals(template, request.body.toString().replace(JSONObject.quote(request.question), "\"{{question}}\""))
        }
    }

    @Test fun recordsNameAmountsByNumberAndNothingElseCounts() {
        assertEquals(1, spec.parseRecords(WATCHA)?.size)
        assertEquals(emptyList<RecordCode>(), spec.parseRecords("""{"records": []}"""))
        val one = WATCHA.substringAfter('[').substringBeforeLast(']')
        for (bad in listOf("", "[]", "{}", "$WATCHA{}", WATCHA.replace("금액1", "9900"), WATCHA.replace("금액1", "금액7"), WATCHA.replace("날짜1", "3일"), WATCHA.replace("\"add\"", "\"pay\""),
            WATCHA.replace("subscription", "stock"), WATCHA.replace("false", "\"false\""), WATCHA.replace("\"trial\": false", "\"trial\": false, \"memo\": \"x\""),
            WATCHA.replace(", \"trial\": false", ""), """{"records": [${List(7) { one }.joinToString()}]}"""))
            assertNull(bad, spec.parseRecords(bad))
        // 지시문의 목록과 휴대폰의 목록이 같다.
        val fields = JSONObject(File("../ml/requests.json").readText()).getJSONArray("models").getJSONObject(1).getJSONObject("record_body")
            .getJSONObject("output_config").getJSONObject("format").getJSONObject("schema").getJSONObject("properties").getJSONObject("records")
            .getJSONObject("items").getJSONObject("properties")
        fun list(name: String) = fields.getJSONObject(name).getJSONArray("enum").let { all -> List(all.length()) { all.getString(it) } }
        assertEquals(RecordCode.acts to RecordCode.kinds, list("act").toSet() to list("kind").toSet())
        assertEquals(RecordCode.changes.keys to RecordCode.cycles.keys, list("change").toSet() to list("every").toSet())
        for (amount in list("amount")) for (date in list("date")) assertNotNull(RecordCode.of("add", "bill", "월세", amount, "set", date, "none", false))
        assertEquals((1..RecordCode.MAX).map { "금액$it" } + "none", list("amount").sortedBy { it == "none" })
    }

    @Test fun aFailureIsNamedOnceWithoutTheKeyOrTheQuestion() = runBlocking {
        val key = KEYS.getValue("luna")
        val echo = """{"error": {"message": "Incorrect key $key", "code": "CODE"}}"""
        suspend fun reason(vendor: Vendor): String {
            val error = runCatching { client(vendor).ask(spec.models[0], key, "넷플 저번에 얼마") }.exceptionOrNull() as VendorException
            assertEquals(1, vendor.sent.size)
            assertFalse("넷플" in error.message || key in error.message || "Incorrect" in error.message)
            return error.message
        }
        assertTrue("키가 맞지 않아요" in reason(Vendor(401, echo.replace("CODE", "invalid_api_key"))))
        assertTrue("(오류 401, invalid_api_key)" in reason(Vendor(401, echo.replace("CODE", "invalid_api_key"))))
        assertFalse(key in reason(Vendor(401, echo.replace("CODE", key))))
        assertTrue("크레딧이 없어요" in reason(Vendor(429, echo.replace("CODE", "insufficient_quota"))))
        assertTrue("한도를 넘었어요" in reason(Vendor(429, "not json")))
        assertTrue("크레딧이 없어요" in reason(Vendor(402)))
        assertTrue("권한" in reason(Vendor(403)))
        for (status in listOf(400, 404)) assertTrue("거절" in reason(Vendor(status)))
        for (status in listOf(302, 500, 529)) assertTrue("답하지 못했어요" in reason(Vendor(status)))
        assertTrue("인터넷 연결" in reason(Vendor(fail = IOException(key))))
        assertTrue("제때" in reason(Vendor(fail = SocketTimeoutException())))
        for (bad in listOf("", "{}", """{"status":"incomplete"}""", "x".repeat(70_000)))
            assertTrue("형식" in reason(Vendor().apply { raw = bad }))
    }

    @Test fun classificationAndRecordsUseTheCachePriceOfTheBasicModel() = runBlocking {
        for (company in Company.entries) {
            val vendor = Vendor()
            val model = company.model
            val usage = JSONObject().put("output_tokens", 100)
            if (company == Company.OPENAI) {
                usage.put("input_tokens", 1_000).put("input_tokens_details", JSONObject().put("cached_tokens", 900))
            } else {
                usage.put("input_tokens", 100).put("cache_read_input_tokens", 900)
            }
            vendor.usage = usage
            val factor = if (company == Company.OPENAI) 1.0 else 1.1
            val routed = client(vendor).ask(model, company.key, "구독료 얼마야")
            assertEquals(0.000069 * factor, requireNotNull(routed.cost), 1e-12)
            vendor.text = { WATCHA }
            if (company == Company.OPENAI) {
                usage.put("input_tokens", 1_200).getJSONObject("input_tokens_details").put("cache_write_tokens", 200)
            } else {
                usage.put("cache_creation_input_tokens", 200)
            }
            val recorded = client(vendor).record(model, company.key, "왓챠 금액1 날짜1")
            assertEquals(0.000094 * factor, requireNotNull(recorded.cost), 1e-12)
        }
    }

    @Test fun unknownUsageDoesNotDiscardAValidAnswerOrReportAFreeCall() = runBlocking {
        for (company in Company.entries) {
            val vendor = Vendor()
            for (usage in listOf(null, JSONObject(), JSONObject().put("output_tokens", 1),
                JSONObject().put("input_tokens", 0).put("output_tokens", 0))) {
                vendor.usage = usage
                val answer = client(vendor).ask(company.model, company.key, "내 구독료")
                assertNotNull(answer.value)
                assertNull(answer.cost)
            }
        }
    }

    @Test fun onlyThreeKnownCodesCountAsAnAnswer() {
        assertEquals(RouteResult.Found("SUBSCRIPTIONS", "netflix", "last_month"), spec.parse(NETFLIX))
        for (bad in listOf("", "TOTAL", "[]", "$NETFLIX{}", NETFLIX.replace("netflix", "모름"), NETFLIX.replace("}", ", \"amount\": 1}"),
            NETFLIX.replace("}", ", \"intent\": \"HELP\"}"), """{"intent": "HELP"}""", NETFLIX.replace("\"netflix\"", "1")))
            assertNull(bad, spec.parse(bad))
    }

    @Test fun pastedKeysAreCleanedAndOtherMistakesAreNamed() {
        val (luna, haiku) = spec.models
        val key = "sk-ant-api03-ABCDEFGH_12345678-xyz"
        for (raw in listOf(key, " $key\n", "\"$key\"", key + key, "$key\n$key", "$key $key $key", "\u200b$key\ufeff", key + key + key))
            assertEquals(key, cleanKey(raw))
        assertNull(keyProblem(haiku, key))
        assertTrue("Anthropic 키예요" in keyProblem(luna, key)!!)
        assertTrue("sk-ant-로 시작" in keyProblem(haiku, "sk-proj-1234567890123456")!!)
        assertTrue("한글" in keyProblem(luna, cleanKey("키는 $key"))!!)
        assertTrue("짧아요" in keyProblem(luna, "sk-123")!!)
        assertTrue("관리자용" in keyProblem(haiku, "sk-ant-admin01-1234567890123456")!!)
        assertEquals("", cleanKey(" \n"))
    }
}
